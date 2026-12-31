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
import kotlin.test.assertNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking

/**
 * The hymn tab's projection follows the operator, not the selection.
 *
 * Every hymn is its own presentation in the shared [PresentationViewModel], so switching hymns
 * changes the selected presentation's name. That switch must not drag the projection around: a
 * manual selection (clicking a title) only loads the new hymn's slides and leaves the previous
 * hymn's projection alone. Only going live with a new hymn puts it up, and that replaces the
 * previous hymn's projection rather than leaving the two side by side.
 */
class HymnProjectionReclaimTest {

    @Test
    fun `clicking another hymn while one is on air leaves the previous hymn on the projection`() =
        runComposeUiTest {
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

            // The first hymn loads, and its folder becomes the selected presentation.
            waitUntil("the first hymn's slides load", 10_000) { slidesViewModel.slideFiles.isNotEmpty() }
            assertEquals(firstFolder.name, slidesViewModel.selectedPresentation?.name)

            // The first hymn goes live.
            output.setLiveSlide(firstFolder.name, 0)
            output.setPresentingMode(Presenting.PRESENTATION)

            // The operator browses to the second hymn by clicking its title.
            viewModel.select(second)

            // Browsing must not push the new hymn over the projection: the previous hymn stays up,
            // exactly as it was, and no slide of the new hymn is sent.
            waitForIdle()
            assertEquals(firstFolder.name, output.slideOnAir?.first, "the previous hymn stays on the projection")
            assertNull(output.selectedSlide.value, "browsing does not push the new hymn's slide")
        }

    @Test
    fun `going live on a new hymn closes the previous hymn's projection`() {
        runBlocking {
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

            // The first hymn loads and goes live: its folder is the projection.
            slidesViewModel.loadImageFolder(firstFolder)
            hymnGoLiveAtSlide(slidesViewModel, output, 0, {}, this)
            output.awaitOnAir(firstFolder.name)
            assertEquals(firstFolder.name, output.slideOnAir?.first, "the first hymn is on the projection")
            assertNotNull(output.selectedSlide.value, "the first hymn's slide is shown")

            // The operator goes live with the second hymn while the first is still up.
            viewModel.select(second)
            slidesViewModel.loadImageFolder(secondFolder)
            hymnGoLiveAtSlide(slidesViewModel, output, 0, {}, this)
            output.awaitOnAir(secondFolder.name)

            // Going live with a new hymn closes the previous one: the new hymn is on air instead, and
            // its slide is what the projection shows.
            assertEquals(
                secondFolder.name,
                output.slideOnAir?.first,
                "the new hymn replaces the previous one on the projection",
            )
            assertNotNull(output.selectedSlide.value, "the new hymn's slide is shown")
        }
    }

    /**
     * Waits for [RecordingSlidesOutput.slideOnAir] to be [folderName] with a slide shown, the way
     * the go-live helper applies its bitmaps after naming the deck.
     */
    private suspend fun RecordingSlidesOutput.awaitOnAir(folderName: String) {
        val deadline = System.currentTimeMillis() + 5_000
        while ((slideOnAir?.first != folderName || selectedSlide.value == null) &&
            System.currentTimeMillis() < deadline
        ) {
            delay(10)
        }
    }

    @Test
    fun `reopening the hymn tab keeps the page the operator left`() = runComposeUiTest {
        val folder = imageFolder("001", slides = 3)
        val hymn = HymnItem("001", "Alpha", folder, null, null)
        val viewModel = HymnViewModel(library = { listOf(hymn) }).apply {
            rescan()
            select(hymn)
        }
        val slidesViewModel = PresentationViewModel(AppSettings())
        val output = RecordingSlidesOutput()
        val showPane = mutableStateOf(true)

        setContent {
            MaterialTheme {
                if (showPane.value) {
                    HymnSlidePane(
                        hymn = viewModel.selectedHymn,
                        slidesViewModel = slidesViewModel,
                        presenterManager = output,
                        viewModel = viewModel,
                    )
                }
            }
        }

        // The hymn loads, and the operator pages to slide 2.
        waitUntil("the hymn's slides load", 10_000) { slidesViewModel.slideFiles.isNotEmpty() }
        slidesViewModel.selectSlide(1)
        assertEquals(1, slidesViewModel.selectedSlideIndex, "the operator is on slide 2")

        // The tab is rebuilt on a switch away and back (it leaves composition), so the pane is
        // disposed and re-composed with the same hymn. The page must not jump back to slide 1.
        runOnIdle { showPane.value = false }
        waitForIdle()
        runOnIdle { showPane.value = true }
        waitForIdle()

        assertEquals(
            1,
            slidesViewModel.selectedSlideIndex,
            "reopening the hymn must not jump back to page 1",
        )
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
        assertNull(output.slideOnAir)
        assertNull(output.selectedSlide.value)
    }

    // ── Fixtures ────────────────────────────────────────────────────────────────────────────────

    /** A folder with one genuinely decodable JPEG, as a hymn's slides folder would be. */
    private fun imageFolder(name: String, slides: Int = 1): File =
        Files.createTempDirectory("cp-hymn-$name").toFile().also { dir ->
            repeat(slides) { index ->
                ImageIO.write(BufferedImage(16, 9, BufferedImage.TYPE_INT_RGB), "jpg", File(dir, "${index + 1}.jpg"))
            }
        }

    /** Records what the hymn pane told the output, and reports the same state back. */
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
