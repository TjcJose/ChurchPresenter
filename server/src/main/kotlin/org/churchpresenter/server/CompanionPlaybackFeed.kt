package org.churchpresenter.server

import org.churchpresenter.settings.ClientPlaybackSettings
import org.churchpresenter.settings.utils.Constants

fun CompanionServer.updateClientPlaybackSettings(settings: ClientPlaybackSettings) {
    clientPlaybackEnabled = settings.enabled
    clientPlaybackModule = settings.module
    if (!settings.enabled) {
        activePlaybackClientId = null
        updatePlaybackState(PlaybackStateDto())
    }
}

fun CompanionServer.updateHymns(hymns: List<HymnDto>) {
    val catalog = HymnCatalogResponse(hymns = hymns, total = hymns.size)
    _hymnCatalog.value = catalog
    broadcast(WebSocketMessage(type = Constants.WS_EVENT_HYMNS_UPDATED, payload = ""))
}

fun CompanionServer.updatePlaybackState(state: PlaybackStateDto) {
    _playbackState.value = state
    broadcast(WebSocketMessage(
        type = Constants.WS_EVENT_PLAYBACK_CHANGED,
        payload = json.encodeToString(PlaybackStateDto.serializer(), state),
    ))
}

internal fun CompanionServer.claimPlaybackController(clientId: String): Boolean {
    val active = activePlaybackClientId
    if (active == null || active == clientId) {
        activePlaybackClientId = clientId
        return true
    }
    return false
}
