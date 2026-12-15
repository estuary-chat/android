package chat.estuary.ui.timeline

import chat.estuary.app.AppServices
import chat.estuary.core.EventContent
import chat.estuary.core.MediaInfo
import chat.estuary.core.MessageBody
import chat.estuary.core.TimelineEvent
import chat.estuary.platform.FileToSave
import kotlinx.coroutines.launch

/** The file of [event] (a picture, video, audio or file message), if it has one. */
fun TimelineEvent.attachedMedia(): MediaInfo? = ((content as? EventContent.Message)?.body as? MessageBody.Media)?.media

/**
 * Saves the files of [events] (an album, a selection) for the user, as "Save to device" does one:
 * each downloaded first if need be, then one message for all.
 */
fun saveMediaForUser(app: AppServices, accountId: String, events: List<TimelineEvent>) {
    val media = events.mapNotNull { it.attachedMedia() }
    if (media.isEmpty() || accountId.isEmpty()) return
    app.appScope.launch {
        val files = media.mapNotNull { info ->
            runCatching { app.core.get().loadMedia(accountId, info.source) }.getOrNull()
                ?.let { path -> FileToSave(path, info.mimetype, info.filename) }
        }
        app.platform.saveAllForUser(files, total = media.size)
    }
}
