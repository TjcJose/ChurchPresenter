package org.churchpresenter.liveoutput

import androidx.compose.ui.graphics.ImageBitmap
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.churchpresenter.core.models.presentation.AnimationType
import org.churchpresenter.sharedui.models.Presenting
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * A presentation under other content is held, not thrown away: one Clear brings back the same
 * slide and the same animated player (with its build step), and only the next Clear blacks the
 * display. Switching to another deck counts as covering the one already on air.
 */
class PresenterManagerPresentationRestoreTest {

    private val managers = mutableListOf<PresenterManager>()

    @AfterTest
    fun tearDown() {
        managers.forEach {
            it.presentationRestoreEnabled = false // releases a held player, if any
            it.clearPresentationPlayback()          // releases the active one, if any
        }
        managers.clear()
    }

    private fun manager(): PresenterManager = PresenterManager().also { managers.add(it) }

    private fun livePresentation(
        pm: PresenterManager,
        fileName: String = "sermon.pptx",
        index: Int = 4,
    ): Triple<ImageBitmap, ImageBitmap, ImageBitmap> {
        val slide = ImageBitmap(4, 4)
        val previous = ImageBitmap(3, 3)
        val next = ImageBitmap(5, 5)
        pm.setPresentingMode(Presenting.PRESENTATION)
        pm.setLiveSlide(fileName, index)
        pm.setSelectedSlide(slide)
        pm.setDisplayedSlide(slide)
        pm.setPreviousDisplayedSlide(previous)
        pm.setNextSlide(next)
        pm.setPresenterNotes("notes for $index")
        pm.setSlideTransitionAlpha(0.4f)
        pm.setSlideSlideOffset(0.6f)
        pm.setSlideFrozen(true)
        pm.setAnimationType(AnimationType.FADE)
        return Triple(slide, previous, next)
    }

    private fun parkedPlayer(): PresentationPlayer = mockk<PresentationPlayer>(relaxed = true).also {
        every { it.currentSlideIndex } returns 4
    }

    @Test
    fun `switching to other content holds the slide and parks, rather than closes, the player`() {
        val pm = manager()
        val (slide, previous, next) = livePresentation(pm)
        val player = parkedPlayer()
        pm.playback.presentationPlayer = player

        pm.setPresentingMode(Presenting.BIBLE)

        val held = pm.presentationRestore.suspended ?: error("the presentation should have been held")
        assertEquals(LiveSlide("sermon.pptx", 4), held.slide)
        assertSame(slide, held.selectedSlide)
        assertSame(previous, held.previousDisplayedSlide)
        assertSame(next, held.nextSlide)
        assertEquals(0.4f, held.slideTransitionAlpha)
        assertEquals(0.6f, held.slideSlideOffset)
        assertTrue(held.slideFrozen)
        assertEquals(AnimationType.FADE, held.animationType)
        assertNull(pm.liveSlide.value, "the covered slide must not show under the other content")
        assertSame(player, pm.playback.suspendedPlayer)
        assertNull(pm.playback.presentationPlayer)
        verify(exactly = 0) { player.close() }
    }

    @Test
    fun `Clear knows it will restore before the covering content starts fading`() {
        val pm = manager()
        livePresentation(pm)
        assertFalse(pm.presentationRestore.willRestoreOnClear())

        pm.setPresentingMode(Presenting.BIBLE)
        assertTrue(
            pm.presentationRestore.willRestoreOnClear(),
            "Clear must know a slide is held before it plays the bible fade-out",
        )
        assertTrue(pm.presentationRestore.restore())
        assertFalse(pm.presentationRestore.willRestoreOnClear())

        pm.setPresentingMode(Presenting.LOWER_THIRD)
        assertTrue(
            pm.presentationRestore.willRestoreOnClear(),
            "an overlay over the presentation also comes down before a second Clear blacks the display",
        )
    }

    @Test
    fun `first Clear restores the slide and its build step, second Clear blacks the display`() {
        val pm = manager()
        val (slide, previous, next) = livePresentation(pm)
        val player = parkedPlayer()
        pm.playback.presentationPlayer = player
        pm.setPresentingMode(Presenting.LYRICS)

        assertTrue(pm.presentationRestore.restore())

        assertEquals(Presenting.PRESENTATION, pm.slideContent.value)
        assertEquals(LiveSlide("sermon.pptx", 4), pm.liveSlide.value)
        assertSame(slide, pm.selectedSlide.value)
        assertSame(slide, pm.displayedSlide.value)
        assertSame(previous, pm.previousDisplayedSlide.value)
        assertSame(next, pm.nextSlide.value)
        assertEquals("notes for 4", pm.presenterNotes.value)
        assertEquals(0.4f, pm.slideTransitionAlpha.value)
        assertEquals(0.6f, pm.slideSlideOffset.value)
        assertTrue(pm.slideFrozen.value)
        assertEquals(AnimationType.FADE, pm.animationType.value)
        assertSame(player, pm.playback.presentationPlayer)
        assertNull(pm.playback.suspendedPlayer)
        assertNull(pm.presentationRestore.suspended)
        verify(exactly = 0) { player.close() }
        verify(exactly = 0) { player.showSlide(any(), any()) }

        pm.setPresentingMode(Presenting.NONE)

        assertEquals(Presenting.NONE, pm.slideContent.value)
        verify(exactly = 1) { player.close() }
    }

    @Test
    fun `another deck covers the one on air instead of replacing it`() {
        val pm = manager()
        val (slide, _, _) = livePresentation(pm)
        val player = parkedPlayer()
        pm.playback.presentationPlayer = player

        // The deck's name is set before its bitmap arrives; that is when the old one is still intact.
        pm.setLiveSlide("hymn-folder", 0)
        pm.setSelectedSlide(ImageBitmap(2, 2))

        val held = pm.presentationRestore.suspended ?: error("the first deck should have been held")
        assertEquals(LiveSlide("sermon.pptx", 4), held.slide)
        assertSame(slide, held.selectedSlide)
        assertEquals(LiveSlide("hymn-folder", 0), pm.liveSlide.value)
        assertSame(player, pm.playback.suspendedPlayer)
        assertTrue(pm.presentationRestore.restore())
        assertEquals(LiveSlide("sermon.pptx", 4), pm.liveSlide.value)
    }

    @Test
    fun `returning to the held presentation lets the next cover re-capture the fresh player`() {
        val pm = manager()
        val (slide, _, _) = livePresentation(pm)
        val first = parkedPlayer()
        pm.playback.presentationPlayer = first

        // First cover: the presentation is held and its player parked.
        pm.setLiveSlide("hymn-folder", 0)
        pm.setSelectedSlide(ImageBitmap(2, 2))
        assertSame(first, pm.playback.suspendedPlayer)
        assertNull(pm.playback.presentationPlayer)

        // Return to the same presentation: a fresh player is created, as presentationShowSlide would.
        val reshown = parkedPlayer()
        pm.playback.presentationPlayer = reshown
        pm.setLiveSlide("sermon.pptx", 5)
        pm.setSelectedSlide(slide)
        assertNull(pm.presentationRestore.suspended, "the stale hold is dropped when the presentation returns")
        assertSame(reshown, pm.playback.presentationPlayer, "the fresh player keeps running")

        // Second cover: the fresh player must be parked so its frame does not draw over the hymn.
        pm.setLiveSlide("hymn-folder", 1)
        pm.setSelectedSlide(ImageBitmap(2, 2))

        assertEquals(LiveSlide("sermon.pptx", 5), pm.presentationRestore.suspended?.slide)
        assertSame(reshown, pm.playback.suspendedPlayer, "the fresh player is parked on the second cover")
        assertNull(pm.playback.presentationPlayer)
        assertNull(pm.presentationFrame.value, "the re-shown frame must not keep drawing")
        verify(exactly = 1) { first.close() }
    }

    @Test
    fun `a second cover does not replace the presentation held under the first`() {
        val pm = manager()
        val (slide, _, _) = livePresentation(pm)
        val player = parkedPlayer()
        pm.playback.presentationPlayer = player

        pm.setLiveSlide("hymn-folder", 0)
        pm.setPresentingMode(Presenting.BIBLE)

        val held = pm.presentationRestore.suspended ?: error("the first presentation should still be held")
        assertEquals(LiveSlide("sermon.pptx", 4), held.slide)
        assertSame(slide, held.selectedSlide)
        assertSame(player, pm.playback.suspendedPlayer)
        assertTrue(pm.presentationRestore.restore())
        assertEquals(LiveSlide("sermon.pptx", 4), pm.liveSlide.value)
    }

    @Test
    fun `turning the setting off releases the held presentation and clears as before`() {
        val pm = manager()
        livePresentation(pm)
        val player = parkedPlayer()
        pm.playback.presentationPlayer = player
        pm.presentationRestoreEnabled = false

        pm.setPresentingMode(Presenting.BIBLE)

        assertNull(pm.presentationRestore.suspended)
        assertNull(pm.playback.suspendedPlayer)
        verify(exactly = 1) { player.close() }
        assertFalse(pm.presentationRestore.restore())
        assertEquals(Presenting.BIBLE, pm.slideContent.value)
    }

    @Test
    fun `a display blacked directly drops the held presentation`() {
        val pm = manager()
        livePresentation(pm)
        val player = parkedPlayer()
        pm.playback.presentationPlayer = player
        pm.setPresentingMode(Presenting.BIBLE)

        pm.setPresentingMode(Presenting.NONE)

        assertNull(pm.presentationRestore.suspended)
        assertNull(pm.playback.suspendedPlayer)
        verify(exactly = 1) { player.close() }
        assertFalse(pm.presentationRestore.restore())
    }

    @Test
    fun `an overlay over a presentation comes down first, and the next Clear blacks the display`() {
        val pm = manager()
        livePresentation(pm)

        pm.setPresentingMode(Presenting.LOWER_THIRD)
        assertTrue(Presenting.LOWER_THIRD in pm.overlays.value)
        assertTrue(pm.presentationRestore.restore())

        assertTrue(pm.overlays.value.isEmpty())
        assertEquals(Presenting.PRESENTATION, pm.slideContent.value)
        assertFalse(pm.presentationRestore.restore(), "nothing is left above the presentation")
    }
}
