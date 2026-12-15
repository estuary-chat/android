package chat.estuary.core

import chat.estuary.platform.ioDispatcher
import chat.estuary.prefs.AppPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Lifecycle of the Rust core as the UI sees it. */
sealed interface CoreState {
    data object Starting : CoreState
    data class Failed(val message: String) : CoreState
    data class Running(val accounts: List<Account>) : CoreState
}

/**
 * The process-wide [EstuaryCore], made off the main thread on first use by [create] (each app
 * knows where its data lives and how its store key is kept), then given the app's [prefs] (those
 * it follows itself, see [CorePrefs]) and started; changes reach the core as they happen. [state]
 * starts the core straight away, on another thread: make the prefs before this.
 */
class CoreRuntime(
    scope: CoroutineScope,
    create: suspend () -> EstuaryCore,
    onFailure: (Throwable) -> Unit = {},
    prefs: () -> StateFlow<AppPrefs>,
) : CoreHolder {
    private val core: Deferred<EstuaryCore> =
        scope.async(ioDispatcher, start = CoroutineStart.LAZY) {
            val appPrefs = prefs()
            val core = create()
            // Before accounts connect: what arrives then is kept (or not) as the user chose.
            core.applyPrefs(CorePrefs(appPrefs.value))
            core.start()
            scope.launch {
                appPrefs.map { CorePrefs(it) }.distinctUntilChanged().drop(1).collect { core.applyPrefs(it) }
            }
            core
        }

    override suspend fun get(): EstuaryCore = core.await()

    /** [CoreState.Running] once saved accounts are restored; then follows accounts being added and removed. */
    override val state: StateFlow<CoreState> = flow<CoreState> {
        emitAll(get().accountsFlow().map { CoreState.Running(it) })
    }
        .catch { e ->
            onFailure(e)
            emit(CoreState.Failed(e.toString()))
        }
        .stateIn(scope, SharingStarted.Eagerly, CoreState.Starting)

    private val oauthRedirect = MutableStateFlow<String?>(null)

    override val pendingOAuthRedirect: StateFlow<String?> = oauthRedirect.asStateFlow()

    override fun deliverOAuthRedirect(url: String) {
        oauthRedirect.value = url
    }

    override fun consumeOAuthRedirect(): String? {
        while (true) {
            val current = oauthRedirect.value ?: return null
            if (oauthRedirect.compareAndSet(current, null)) return current
        }
    }
}
