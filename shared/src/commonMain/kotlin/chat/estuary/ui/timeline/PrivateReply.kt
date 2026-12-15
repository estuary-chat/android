package chat.estuary.ui.timeline

import chat.estuary.core.ChatRef
import chat.estuary.core.MediaUpload
import chat.estuary.core.TimelineEvent

/** "Reply privately": the group message ([event] in [fromChat]) to quote in the direct chat. */
data class PrivateReply(val fromChat: ChatRef, val event: TimelineEvent)

/**
 * What a message being sent replies to: message [eventId] of this chat, or with [fromChat] one of
 * that chat, replied to privately ("Reply privately").
 */
data class ReplyTarget(val eventId: String, val fromChat: String? = null)

/** This file, sent as a reply to [target] (none: not a reply). */
fun MediaUpload.replying(target: ReplyTarget?): MediaUpload =
    copy(replyTo = target?.eventId, replyFromChat = target?.fromChat)
