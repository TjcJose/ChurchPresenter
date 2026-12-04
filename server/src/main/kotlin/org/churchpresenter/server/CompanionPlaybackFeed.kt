package org.churchpresenter.server

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.churchpresenter.settings.ClientPlaybackSettings
import org.churchpresenter.settings.utils.Constants

/** How long the operator has to answer a pending client-playback claim on the desktop. */
private const val PLAYBACK_CLAIM_TIMEOUT_MS = 5_000L

/** What the server did with a client's request to be the one driving the module. */
internal enum class PlaybackClaimDecision { CLAIMED, WAITING, BUSY }

fun CompanionServer.updateClientPlaybackSettings(settings: ClientPlaybackSettings) {
    val enabledChanged = settings.enabled != clientPlaybackEnabled
    clientPlaybackEnabled = settings.enabled
    _clientPlaybackEnabled.value = settings.enabled
    clientPlaybackModule = settings.module
    if (!settings.enabled) {
        activePlaybackClientId = null
        _playbackClaim.value = null
        updatePlaybackState(PlaybackStateDto())
    }
    // Every connected client mirrors the toggle, so a phone shows the same state the desk does. Only
    // when it actually changed: the desktop calls this on every recomposition, and an unchanged value
    // would otherwise resend a frame every phone has already taken.
    if (enabledChanged) {
        broadcast(WebSocketMessage(
            type = Constants.WS_EVENT_PLAYBACK_SETTINGS,
            payload = """{"enabled":${settings.enabled}}""",
        ))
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

/** The desk refused a claim without asking the operator; tells every client why. */
internal fun CompanionServer.refusePlaybackClaim(reason: String) {
    broadcast(WebSocketMessage(type = Constants.WS_EVENT_PLAYBACK_REFUSED, payload = reason))
}

/**
 * A client asks to be the one device driving the module.
 *
 * When nobody holds the claim, it is granted at once (nothing live) or the operator is asked on the
 * desktop (live). When someone else holds it, the server is the only one that decides: the operator
 * is asked on the desktop and, if nobody answers within five seconds, the claim is granted anyway.
 * A second device therefore never wedges behind a stale claim — including one left behind by a phone
 * whose app was reinstalled or its data cleared. The client only ever waits for the server to answer.
 */
internal fun CompanionServer.requestPlaybackClaim(clientId: String): PlaybackClaimDecision {
    // A device that already holds the claim gets it straight back, even while the desk is live: a
    // reconnect (or a return from the background) must not re-prompt the operator for something
    // that was never given up.
    if (activePlaybackClientId == clientId) {
        announcePlaybackClaim(clientId)
        return PlaybackClaimDecision.CLAIMED
    }
    if (!presentationIsLive && claimPlaybackController(clientId)) {
        announcePlaybackClaim(clientId)
        return PlaybackClaimDecision.CLAIMED
    }
    _playbackClaim.value = PlaybackClaimRequest(clientId = clientId)
    broadcast(WebSocketMessage(type = Constants.WS_EVENT_PLAYBACK_WAITING, payload = ""))
    scope.launch {
        delay(PLAYBACK_CLAIM_TIMEOUT_MS)
        if (_playbackClaim.value?.clientId == clientId) resolvePlaybackClaim(accepted = true)
    }
    return PlaybackClaimDecision.WAITING
}

/** The operator's answer on the desktop; a timeout answers "yes", so the client takes over. */
fun CompanionServer.resolvePlaybackClaim(accepted: Boolean) {
    val claim = _playbackClaim.value ?: return
    _playbackClaim.value = null
    if (accepted) {
        // A yes is a transfer, so it overrides whoever held the claim (which the operator just saw
        // and approved). Setting it directly keeps the announced deviceId and the stored controller
        // in lockstep; claimPlaybackController alone would refuse a second client and leave them
        // disagreeing.
        activePlaybackClientId = claim.clientId
        announcePlaybackClaim(claim.clientId)
    } else {
        broadcast(WebSocketMessage(type = Constants.WS_EVENT_PLAYBACK_DENIED, payload = ""))
    }
}

private fun CompanionServer.announcePlaybackClaim(clientId: String) {
    updatePlaybackState(_playbackState.value.copy(deviceId = clientId))
    broadcast(WebSocketMessage(type = Constants.WS_EVENT_PLAYBACK_CLAIMED, payload = ""))
}
