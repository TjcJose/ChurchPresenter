@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package org.churchpresenter.hymn

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.test.v2.runComposeUiTest
import org.churchpresenter.core.models.presentation.AnimationType
import org.churchpresenter.presentationengine.model.Deck
import org.churchpresenter.settings.AppSettings
import org.churchpresenter.settings.HymnSettings
import org.churchpresenter.sharedui.models.Presenting
import org.churchpresenter.slides.SlidesOutput
import org.churchpresenter.slides.presenter.PresentationFrame
import org.churchpresenter.slides.viewmodel.PresentationViewModel
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * The hymn tab reclaims the projection when the hymn on air changes.
 *
 * Every hymn is its own presentation in the shared [PresentationViewModel], so switching hymns
 * changes the selected presentation's name. The output's own-deck gate ([SlidesOutput] reading
 * [DeckOutput.slideOnAir] against the selected presentation) therefore sees a "different deck" and
 * refuses to push the new hymn, leaving the previous hymn on the projection. The pane must re-point
 * the on-air deck at the new hymn before the live effect runs, so the gate admits it.
 */
class HymnProjectionReclaimTest {

    @Test
    fun `a hymn selected while another is on air reclaims the projection`() = runComposeUiTest {
        val firstFolder = imageFolder("001")
        val secondFolder = imageFolder("002")
        val first = HymnItem("001", "Alpha", firstFolder, null, null)
        val second = HymnItem("002", "Bravo", secondFolder, null, null)
        val viewModel = HymnViewModel(library = { listOf(first, second) }).apply {
            rescan()
            select(first)
        }
        val slidesViewModel = PresentationViewModel(AppSettings())
        val output = RecordingSlidesOutput()

        setContent {
            MaterialTheme {
                HymnSlidePane(
                    hymn = viewModel.selectedHymn,
                    slidesViewModel = slidesViewModel,
                    presenterManager = output,
                    viewModel = viewModel,
                )
            }
        }

        // The first hymn loads and its folder becomes the selected presentation.
        waitUntil("the first hymn's slides load", 10_000) { slidesViewModel.slideFiles.isNotEmpty() }
        assertEquals(firstFolder.name, slidesViewModel.selectedPresentation?.name)

        // The first hymn goes live.
        output.setLiveSlide(firstFolder.name, 0)
        output.setPresentingMode(Presenting.PRESENTATION)

        // The operator switches to the second hymn.
        viewModel.select(second)

        // The projection must follow: the on-air deck is re-pointed at the second hymn and its
        // slide is pushed, instead of the gate refusing it and leaving the first hymn up.
        waitUntil("the projection is reclaimed by the new hymn", 10_000) {
            output.slideOnAir?.first == secondFolder.name
        }
        waitUntil("the new hymn's slide is pushed", 10_000) { output.selectedSlide.value != null }
        assertEquals(secondFolder.name, output.slideOnAir?.first)
        assertNotNull(output.selectedSlide.value, "the new hymn's slide is the one on screen")
    }

    @Test
    fun `switching hymns while nothing is on air does not start the projection`() = runComposeUiTest {
        val firstFolder = imageFolder("001")
        val secondFolder = imageFolder("002")
        val first = HymnItem("001", "Alpha", firstFolder, null, null)
        val second = HymnItem("002", "Bravo", secondFolder, null, null)
        val viewModel = HymnViewModel(library = { listOf(first, second) }).apply {
            rescan()
            select(first)
        }
        val slidesViewModel = PresentationViewModel(AppSettings())
        val output = RecordingSlidesOutput()

        setContent {
            MaterialTheme {
                HymnSlidePane(
                    hymn = viewModel.selectedHymn,
                    slidesViewModel = slidesViewModel,
                    presenterManager = output,
                    viewModel = viewModel,
                )
            }
        }

        waitUntil("the first hymn's slides load", 10_000) { slidesViewModel.slideFiles.isNotEmpty() }

        viewModel.select(second)

        // Nothing was on air, so the second hymn must not take over a screen by itself.
        waitForIdle()
        assertEquals(null, output.slideOnAir)
        assertEquals(null, output.selectedSlide.value)
    }

    // ── Fixtures ────────────────────────────────────────────────────────────────────────────────

    /** A folder with one genuinely decodable JPEG, as a hymn's slides folder would be. */
    private fun imageFolder(name: String): File =
        Files.createTempDirectory("cp-hymn-$name").toFile().also { dir ->
            ImageIO.write(BufferedImage(16, 9, BufferedImage.TYPE_INT_RGB), "jpg", File(dir, "1.jpg"))
        }

    /**
     * Records what the hymn pane told the output, and reports the same state back, so the test
     * asserts on the projection following the selection rather than on a silent stub.
     */
    private class RecordingSlidesOutput : SlidesOutput {
        private val mode = mutableStateOf(Presenting.NONE)
        private val locks = mutableStateOf<Map<Int, Presenting>>(emptyMap())

        override val presentationFrame: MutableState<PresentationFrame?> = mutableStateOf(null)
        override val screenLocks: State<Map<Int, Presenting>> = locks

        val liveSlide = mutableStateOf<Pair<String?, Int>?>(null)
        override val slideOnAir: Pair<String?, Int>? get() = liveSlide.value

        val selectedSlide = mutableStateOf<ImageBitmap?>(null)
        val nextSlide = mutableStateOf<ImageBitmap?>(null)
        val presenterNotes = mutableStateOf("")

        override fun isLive(mode: Presenting): Boolean = mode != Presenting.NONE && this.mode.value == mode

        override fun setPresentingMode(mode: Presenting) {
            this.mode.value = mode
        }

        override fun setShowPresenterWindow(show: Boolean) = Unit

        override fun setAnimationType(type: AnimationType) = Unit

        override fun setTransitionDuration(duration: Int) = Unit

        override fun setSelectedImagePath(imagePath: String?) = Unit

        override fun setNextImagePath(path: String?) = Unit

        override fun setSelectedSlide(slide: ImageBitmap?) {
            selectedSlide.value = slide
        }

        override fun setNextSlide(slide: ImageBitmap?) {
            nextSlide.value = slide
        }

        override fun setLiveSlide(fileName: String?, index: Int) {
            liveSlide.value = fileName to index
        }

        override fun setPresenterNotes(notes: String) {
            presenterNotes.value = notes
        }

        override fun presentationShowSlide(deck: Deck, slideIndex: Int, enterAtLastStep: Boolean) = Unit

        override fun advancePresentationStep(deck: Deck, slideIndex: Int): Boolean = false

        override fun rewindPresentationStep(deck: Deck, slideIndex: Int): Boolean = false

        override fun clearPresentationPlayback() = Unit
    }
}
