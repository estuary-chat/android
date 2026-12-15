package chat.estuary.ui.media

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import chat.estuary.app.AppServices
import chat.estuary.app.LocalApp
import chat.estuary.core.CoreException
import chat.estuary.core.userMessage
import chat.estuary.platform.localDecimalText
import chat.estuary.ui.common.LruCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.compose.runtime.mutableStateMapOf
import chat.estuary.core.avatarChangesFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// Files of messages and avatars come from the core's cache as paths (on the web they'd be keys
// into the browser's storage): screens pass paths, and images load them with Coil.

/** Where a message's file is. */
sealed interface MediaLoad {
    data object Idle : MediaLoad
    data object Loading : MediaLoad
    data class Ready(val path: String) : MediaLoad
    data class Failed(val message: String) : MediaLoad
}

/** Files already downloaded in this process: shown at once, without a loading flash. Main thread. */
private val loaded = LruCache<String, String>(512)

/** Forgets which files were downloaded (some were deleted, see Settings › Storage). */
fun forgetLoadedMedia() = loaded.evictAll()

/** Downloads in progress, so two handles of one file (a bubble and the viewer) share one. */
private val inFlight = MutableStateFlow<Map<String, Deferred<Result<String>>>>(emptyMap())

/**
 * [load] for [key], or waits for the load of [key] already running. If that one is cancelled
 * (its screen went away), loads it here instead.
 */
private suspend fun loadShared(scope: CoroutineScope, key: String, load: suspend () -> String): String {
    while (true) {
        val mine = scope.async(start = CoroutineStart.LAZY) {
            try {
                Result.success(load())
            } catch (e: CoreException) {
                Result.failure(e)
            }
        }
        var running: Deferred<Result<String>> = mine
        inFlight.update { now ->
            val other = now[key]
            if (other != null) {
                running = other
                now
            } else {
                running = mine
                now + (key to mine)
            }
        }
        if (running === mine) {
            mine.invokeOnCompletion { inFlight.update { now -> if (now[key] === mine) now - key else now } }
            mine.start()
        } else {
            mine.cancel()
        }
        try {
            return running.await().getOrThrow()
        } catch (e: CancellationException) {
            currentCoroutineContext().ensureActive()
        }
    }
}

/** Downloads one file (or thumbnail) through the core's cache, once [start]ed. */
class MediaHandle(
    private val scope: CoroutineScope,
    private val key: String,
    /** The file's path if it is already on the device (never downloads). */
    private val cached: suspend () -> String?,
    private val load: suspend () -> String,
) {
    var state: MediaLoad by mutableStateOf(loaded[key]?.let { MediaLoad.Ready(it) } ?: MediaLoad.Idle)
        private set

    /** Downloaded by this handle just now: it wasn't on the device before. */
    var fresh by mutableStateOf(false)
        private set

    private var probed = false

    /** The file, once it's on the device. */
    val path: String? get() = (state as? MediaLoad.Ready)?.path

    fun start() {
        if (state is MediaLoad.Loading || state is MediaLoad.Ready) return
        state = MediaLoad.Loading
        scope.launch {
            state = try {
                val known = cached()
                val path = known ?: loadShared(scope, key, load)
                loaded.put(key, path)
                if (known == null) fresh = true
                MediaLoad.Ready(path)
            } catch (e: CoreException) {
                MediaLoad.Failed(e.userMessage())
            }
        }
    }

    /** Shows the file if it was downloaded before, without downloading it. */
    fun probe() {
        if (state != MediaLoad.Idle || probed) return
        probed = true
        scope.launch {
            val path = try {
                cached()
            } catch (_: CoreException) {
                null
            } ?: return@launch
            if (state == MediaLoad.Idle) {
                loaded.put(key, path)
                state = MediaLoad.Ready(path)
            }
        }
    }
}

/**
 * A message's file or thumbnail ([source] from `MediaInfo`): fetched right away if [auto], else
 * shown only if it was downloaded before (until [MediaHandle.start]).
 */
@Composable
fun rememberMedia(accountId: String, source: String?, auto: Boolean = true): MediaHandle? {
    if (source == null) return null
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val handle = remember(accountId, source) {
        MediaHandle(
            scope,
            "$accountId|$source",
            cached = { app.core.get().cachedMediaPath(accountId, source) },
            load = { app.core.get().loadMedia(accountId, source) },
        )
    }
    LaunchedEffect(handle, auto) { if (auto) handle.start() else handle.probe() }
    return handle
}

/**
 * Avatars: asked of the core again after [AVATAR_RECHECK_MS] (it fetches them again after three
 * days, only those shown),
 * when the network says a picture changed (WhatsApp's are the person's or group's id, the same
 * whatever the picture), and when the picture is opened full size.
 */
private object Avatars {
    /** Path ("" for "has none") and when it was asked for. Main thread. */
    val known = LruCache<String, KnownAvatar>(1024)

    /** Loads running, by key. */
    val inFlight = MutableStateFlow<Map<String, Deferred<String?>>>(emptyMap())

    /** Bumped when a picture changed, so avatars on screen look again. */
    var generation by mutableIntStateOf(0)

    /** Bumped to make an avatar ask the core again, by key. */
    val reloads = mutableStateMapOf<String, Int>()

    /**
     * Bumped once an avatar shown before has been asked for again: its file may hold a new
     * picture (Coil keys files by when they changed, so the image is loaded again then).
     */
    val versions = mutableStateMapOf<String, Int>()

    /** Whether the core's avatar changes are followed (once per process). Main thread. */
    private var watching = false

    fun reload(key: String) {
        known.remove(key)
        reloads[key] = (reloads[key] ?: 0) + 1
    }

    fun watch(app: AppServices) {
        if (watching) return
        watching = true
        app.appScope.launch {
            while (true) {
                try {
                    app.core.get().avatarChangesFlow().collect { (accountId, avatar) ->
                        withContext(Dispatchers.Main) { reload("$accountId|$avatar") }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // The core isn't up (yet): follow it again in a moment.
                }
                delay(5_000)
            }
        }
    }
}

private class KnownAvatar(val path: String, val atMs: Long)

/** How long an avatar is shown before the core is asked for it again (from its disk copy, mostly). */
private const val AVATAR_RECHECK_MS = 6 * 60 * 60 * 1000L

private fun nowMs(): Long = kotlin.time.Clock.System.now().toEpochMilliseconds()

/**
 * How many times [avatarUrl]'s picture may have been replaced on disk while shown: images of it
 * are keyed by this, so they load the new picture.
 */
@Composable
fun avatarVersion(accountId: String?, avatarUrl: String?): Int =
    if (accountId == null || avatarUrl == null) 0 else Avatars.versions["$accountId|$avatarUrl"] ?: 0

/** [avatarUrl] was just fetched anew (opened full size): avatars of it on screen look again. */
fun avatarRefreshed(accountId: String, avatarUrl: String) = Avatars.reload("$accountId|$avatarUrl")

/** Drops the cached picture of [avatarUrl] (it changed), here and in the core. */
suspend fun forgetAvatar(app: AppServices, accountId: String, avatarUrl: String) {
    try {
        app.core.get().forgetAvatar(accountId, avatarUrl)
    } catch (_: CoreException) {
        // Nothing cached.
    }
    Avatars.known.remove("$accountId|$avatarUrl")
    Avatars.generation++
}

/** The picture of [avatarUrl] (an `avatar_url` from the core), or `null` while loading / if none. */
@Composable
fun rememberAvatarPath(accountId: String?, avatarUrl: String?): String? {
    if (accountId == null || avatarUrl == null) return null
    val key = "$accountId|$avatarUrl"
    val app = LocalApp.current
    val generation = Avatars.generation
    val reload = Avatars.reloads[key] ?: 0
    var path by remember(key, generation) { mutableStateOf(Avatars.known[key]?.path) }
    LaunchedEffect(key, generation, reload) {
        Avatars.watch(app)
        val known = Avatars.known[key]
        if (known != null && nowMs() - known.atMs < AVATAR_RECHECK_MS) {
            path = known.path
            return@LaunchedEffect
        }
        val load = Avatars.inFlight.value[key] ?: run {
            val mine = app.appScope.async(start = CoroutineStart.LAZY) {
                try {
                    app.core.get().loadAvatar(accountId, avatarUrl).orEmpty()
                } catch (_: CoreException) {
                    null
                }
            }
            mine.invokeOnCompletion { Avatars.inFlight.update { now -> if (now[key] === mine) now - key else now } }
            var winner: Deferred<String?> = mine
            Avatars.inFlight.update { now ->
                val other = now[key]
                winner = other ?: mine
                if (other != null) now else now + (key to mine)
            }
            if (winner !== mine) mine.cancel()
            winner
        }
        load.start()
        val result = load.await()
        if (result != null) {
            Avatars.known.put(key, KnownAvatar(result, nowMs()))
            // Shown before: the file may hold a new picture now.
            if (path != null) Avatars.versions[key] = (Avatars.versions[key] ?: 0) + 1
        }
        path = result ?: path
    }
    return path?.takeIf { it.isNotEmpty() }
}

/** "2.4 MB" */
fun formatSize(bytes: ULong?): String? {
    val size = bytes?.toLong() ?: return null
    return when {
        size < 1024 -> "$size B"
        size < 1024 * 1024 -> "${size / 1024} KB"
        else -> localDecimalText(size / (1024.0 * 1024.0), 1) + " MB"
    }
}

/** "1:05" */
fun formatDuration(ms: Long): String {
    val seconds = (ms / 1000).coerceAtLeast(0)
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}
