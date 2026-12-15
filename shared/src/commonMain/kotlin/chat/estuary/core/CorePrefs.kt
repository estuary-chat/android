package chat.estuary.core

import chat.estuary.prefs.AppPrefs

/**
 * The preferences the core itself follows, rather than the UI: whether links sent on WhatsApp get
 * a preview, and whether WhatsApp's Status and Channels are kept and fetched at all.
 */
internal data class CorePrefs(
    val sendLinkPreviews: Boolean,
    val whatsAppStatus: Boolean,
    val whatsAppChannels: Boolean,
) {
    constructor(prefs: AppPrefs) : this(prefs.sendLinkPreviews, prefs.whatsAppStatus, prefs.whatsAppChannels)
}

/** Hands [prefs] to the core (before it starts, and again whenever they change). */
internal fun EstuaryCore.applyPrefs(prefs: CorePrefs) {
    setSendLinkPreviews(prefs.sendLinkPreviews)
    setWhatsappUpdates(prefs.whatsAppStatus, prefs.whatsAppChannels)
}
