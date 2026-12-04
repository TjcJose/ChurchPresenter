package org.churchpresenter.server

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.churchpresenter.settings.ClientPlaybackSettings
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Who may drive the Hymn playback: the server is the only authority on whether it is presenting,
 * the claim is granted at once when it is not, and asked about on the desktop when it is -- with a
 * five-second timeout that grants the claim either way.
 */
class CompanionServerPlaybackClaimTest {

    private lateinit var server: CompanionServer

    @BeforeTest
    fun setUp() {
        server = CompanionServer(shutdownGraceMs = 0)
        server.updateClientPlaybackSettings(ClientPlaybackSettings(enabled = true, module = "hymn"))
    }

    @AfterTest
    fun tearDown() {
        runCatching { server.stop() }
    }

    @Test
    fun `claiming while nothing is live grants the client at once`() {
        server._presentationIsLive = false
        assertEquals(PlaybackClaimDecision.CLAIMED, server.requestPlaybackClaim("tablet-1"))
        assertEquals("tablet-1", server.activePlaybackClientId)
        assertNull(server._playbackClaim.value)
        assertEquals("tablet-1", server.playbackState.value.deviceId)
    }

    @Test
    fun `claiming while the desk is live asks the operator instead`() {
        server._presentationIsLive = true
        assertEquals(PlaybackClaimDecision.WAITING, server.requestPlaybackClaim("tablet-1"))
        assertNull(server.activePlaybackClientId)
        assertEquals("tablet-1", server._playbackClaim.value?.clientId)
    }

    @Test
    fun `a yes answer grants the claim`() {
        server._presentationIsLive = true
        server.requestPlaybackClaim("tablet-1")
        server.resolvePlaybackClaim(accepted = true)
        assertEquals("tablet-1", server.activePlaybackClientId)
        assertNull(server._playbackClaim.value)
    }

    @Test
    fun `a no answer refuses the claim`() {
        server._presentationIsLive = true
        server.requestPlaybackClaim("tablet-1")
        server.resolvePlaybackClaim(accepted = false)
        assertNull(server.activePlaybackClientId)
        assertNull(server._playbackClaim.value)
    }

    @Test
    fun `a claim times out into a grant`() {
        server._presentationIsLive = true
        server.requestPlaybackClaim("tablet-1")
        runBlocking { delay(5_500) }
        assertEquals("tablet-1", server.activePlaybackClientId)
        assertNull(server._playbackClaim.value)
    }

    @Test
    fun `a second client is asked about while the first holds the claim`() {
        server._presentationIsLive = false
        assertEquals(PlaybackClaimDecision.CLAIMED, server.requestPlaybackClaim("tablet-1"))
        // Nothing live and another device holds the claim: the second device waits for the desk's
        // five-second answer instead of being silently refused, so a stale claim can never wedge it.
        assertEquals(PlaybackClaimDecision.WAITING, server.requestPlaybackClaim("tablet-2"))
        assertEquals("tablet-1", server.activePlaybackClientId)
        assertEquals("tablet-2", server._playbackClaim.value?.clientId)
        server.resolvePlaybackClaim(accepted = true)
        assertEquals("tablet-2", server.activePlaybackClientId)
    }

    @Test
    fun `a client that already holds the claim gets it back at once while live`() {
        server._presentationIsLive = false
        assertEquals(PlaybackClaimDecision.CLAIMED, server.requestPlaybackClaim("tablet-1"))
        // The desk goes live, then the client reconnects and re-claims: no second prompt.
        server._presentationIsLive = true
        assertEquals(PlaybackClaimDecision.CLAIMED, server.requestPlaybackClaim("tablet-1"))
        assertEquals("tablet-1", server.activePlaybackClientId)
        assertNull(server._playbackClaim.value)
    }

    @Test
    fun `a yes answer takes the claim over from another client`() {
        server._presentationIsLive = false
        assertEquals(PlaybackClaimDecision.CLAIMED, server.requestPlaybackClaim("tablet-1"))
        server._presentationIsLive = true
        assertEquals(PlaybackClaimDecision.WAITING, server.requestPlaybackClaim("tablet-2"))
        assertEquals("tablet-1", server.activePlaybackClientId)
        server.resolvePlaybackClaim(accepted = true)
        assertEquals("tablet-2", server.activePlaybackClientId)
        assertEquals("tablet-2", server.playbackState.value.deviceId)
    }

    @Test
    fun `turning the mode off clears the claim and the controller`() {
        server._presentationIsLive = true
        server.requestPlaybackClaim("tablet-1")
        server.updateClientPlaybackSettings(ClientPlaybackSettings(enabled = false, module = "hymn"))
        assertNull(server.activePlaybackClientId)
        assertNull(server._playbackClaim.value)
    }

    @Test
    fun `re-enabling after turning the mode off lets the same device claim again`() {
        server._presentationIsLive = false
        assertEquals(PlaybackClaimDecision.CLAIMED, server.requestPlaybackClaim("tablet-1"))
        server.updateClientPlaybackSettings(ClientPlaybackSettings(enabled = false, module = "hymn"))
        assertNull(server.activePlaybackClientId)
        // The operator switches casting back on: the same device may drive the desk again, and
        // nothing about the off/on cycle should leave it wedged behind a stale claim.
        server.updateClientPlaybackSettings(ClientPlaybackSettings(enabled = true, module = "hymn"))
        assertEquals(PlaybackClaimDecision.CLAIMED, server.requestPlaybackClaim("tablet-1"))
        assertEquals("tablet-1", server.activePlaybackClientId)
    }
}
