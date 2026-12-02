package org.churchpresenter.settings

import kotlinx.serialization.Serializable

/** Client playback mode: trusted devices may drive a module (phase 1: Hymn) over the companion API. */
@Serializable
data class ClientPlaybackSettings(
    val enabled: Boolean = false,
    /** Which module a client may drive. Phase 1 supports only [Constants.CLIENT_PLAYBACK_MODULE_HYMN]. */
    val module: String = "hymn",
)
