package org.churchpresenter.server

import kotlin.test.Test
import kotlin.test.assertEquals

/** The announcement pacing, which starts fast so a freshly started desk is found quickly. */
class CompanionDiscoveryTest {

    @Test
    fun `the fast rate is used throughout the startup window`() {
        assertEquals(DISCOVERY_FAST_INTERVAL_MS, announceIntervalMs(0))
        assertEquals(DISCOVERY_FAST_INTERVAL_MS, announceIntervalMs(DISCOVERY_FAST_WINDOW_MS - 1))
    }

    @Test
    fun `the steady rate is used once the startup window is over`() {
        assertEquals(DISCOVERY_STEADY_INTERVAL_MS, announceIntervalMs(DISCOVERY_FAST_WINDOW_MS))
        assertEquals(DISCOVERY_STEADY_INTERVAL_MS, announceIntervalMs(DISCOVERY_FAST_WINDOW_MS * 2))
    }

    @Test
    fun `the burst starts immediately and repeats`() {
        assertEquals(0L, DISCOVERY_BURST_DELAYS_MS.first())
        assertEquals(4, DISCOVERY_BURST_DELAYS_MS.size)
    }
}
