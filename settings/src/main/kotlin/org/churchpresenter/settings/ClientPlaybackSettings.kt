package org.churchpresenter.settings

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/** Client playback mode: trusted devices may drive a module (phase 1: Hymn) over the companion API. */
@Serializable
data class ClientPlaybackSettings(
    /**
     * Runtime-only: the operator toggles casting from the preview toolbar or the settings tab, and it
     * must not survive a restart -- the desk always comes up ready to be driven, so a phone never
     * finds casting silently off after the desk was reopened. Not serialized (see [Transient]); on
     * every launch the default here is what the server uses.
     */
    @Transient
    val enabled: Boolean = true,
    /** Which module a client may drive. Phase 1 supports only [Constants.CLIENT_PLAYBACK_MODULE_HYMN]. */
    val module: String = "hymn",
)
