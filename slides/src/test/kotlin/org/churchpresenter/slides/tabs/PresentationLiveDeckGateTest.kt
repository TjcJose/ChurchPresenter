@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package org.churchpresenter.slides.tabs

import org.churchpresenter.settings.AppSettings
import org.churchpresenter.sharedui.models.Presenting
import org.churchpresenter.slides.FakeSlidesOutput
import org.churchpresenter.slides.SlidesOutput
import org.churchpresenter.slides.viewmodel.PresentationViewModel
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The gate the Presentation and Hymn tabs share before they push a slide to the output.
 *
 * The Presentation tab drives the output whenever any presentation is on air, cued or locked to a
 * screen. The Hymn tab shares that same output, so without a narrower gate switching to it while a
 * deck plays would push the hymn's page over the deck. That tab passes `ownDeckOnly`, which must
 * admit only the hymn's own deck -- on air, or cued -- and stay silent for any other deck.
 */
class PresentationLiveDeckGateTest {

    private lateinit var vm: PresentationViewModel

    @AfterTest
    fun cleanUp() {
        if (::vm.isInitialized) runCatching { vm.dispose() }
    }

    /** A viewmodel whose selected presentation is an image folder named [name]. */
    private fun viewModel(named: String): PresentationViewModel {
        val folder = Files.createTempDirectory("cp-live-gate-$named").toFile()
        File(folder, "a.png").writeText("x")
        vm = PresentationViewModel(AppSettings())
        vm.loadImageFolder(folder)
        return vm
    }

    private val hymn = viewModel("hymn")
    private val folderName = hymn.selectedPresentation?.name!!

    private fun onAir(deckName: String): FakeSlidesOutput =
        FakeSlidesOutput().apply {
            setPresentingMode(Presenting.PRESENTATION)
            setLiveSlide(deckName, 0)
        }

    private fun cued(): SlidesOutput = object : SlidesOutput by FakeSlidesOutput() {
        override val presentationCued: Boolean get() = true
    }

    // ── The Presentation tab (ownDeckOnly = false) ────────────────────────────────

    @Test
    fun `the tab's own deck on air admits the Presentation tab`() {
        assertTrue(onAir(folderName).showingPresentationFor(hymn, ownDeckOnly = false))
    }

    @Test
    fun `a different deck on air is not taken over by the Presentation tab`() {
        // A hymn plays as a presentation; opening a deck in the Presentation tab must not
        // overwrite it. Only an explicit Enter / double-click / Go Live takes over.
        assertFalse(onAir("other.pptx").showingPresentationFor(hymn, ownDeckOnly = false))
    }

    @Test
    fun `a cued presentation admits the Presentation tab`() {
        assertTrue(cued().showingPresentationFor(hymn, ownDeckOnly = false))
    }

    @Test
    fun `a screen locked to a presentation admits the Presentation tab`() {
        val out = FakeSlidesOutput().apply { setScreenLock(0, Presenting.PRESENTATION) }
        assertTrue(out.showingPresentationFor(hymn, ownDeckOnly = false))
    }

    @Test
    fun `no presentation on the output stays silent on the Presentation tab`() {
        assertFalse(FakeSlidesOutput().showingPresentationFor(hymn, ownDeckOnly = false))
    }

    // ── The Hymn tab (ownDeckOnly = true) ─────────────────────────────────────────

    @Test
    fun `the hymn's own deck on air admits the Hymn tab`() {
        assertTrue(onAir(folderName).showingPresentationFor(hymn, ownDeckOnly = true))
    }

    @Test
    fun `a different deck on air is not taken over by the Hymn tab`() {
        assertFalse(onAir("sunday.pptx").showingPresentationFor(hymn, ownDeckOnly = true))
    }

    @Test
    fun `the hymn cued on Preview admits the Hymn tab`() {
        assertTrue(cued().showingPresentationFor(hymn, ownDeckOnly = true))
    }

    @Test
    fun `nothing on the output keeps the Hymn tab silent`() {
        assertFalse(FakeSlidesOutput().showingPresentationFor(hymn, ownDeckOnly = true))
    }

    @Test
    fun `a screen locked to a presentation does not admit the Hymn tab`() {
        val out = FakeSlidesOutput().apply { setScreenLock(0, Presenting.PRESENTATION) }
        assertFalse(out.showingPresentationFor(hymn, ownDeckOnly = true))
    }
}
