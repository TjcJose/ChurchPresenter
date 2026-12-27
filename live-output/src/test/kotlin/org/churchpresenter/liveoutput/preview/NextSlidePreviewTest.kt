@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package org.churchpresenter.liveoutput.preview

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import org.churchpresenter.liveoutput.PresenterManager
import org.churchpresenter.sharedui.models.Presenting
import org.churchpresenter.settings.AppSettings
import kotlin.test.Test

/**
 * The operator's look-ahead: a presentation tile draws the next slide on a screen the same size as
 * the tile's own picture, so what is coming can be prepared for without stepping off the live
 * frame. Only the tile showing a slide deck with another slide to follow draws it -- a tile on the
 * last slide, or showing anything else, leaves the look-ahead off.
 */
class NextSlidePreviewTest {

    private fun presentingManager(nextSlide: ImageBitmap?): PresenterManager =
        PresenterManager().apply {
            setPresentingMode(Presenting.PRESENTATION)
            setDisplayedSlide(ImageBitmap(16, 16))
            setNextSlide(nextSlide)
        }

    @Test
    fun `a presentation tile draws the next slide screen`() = runComposeUiTest {
        mainClock.autoAdvance = false
        setContent {
            MaterialTheme {
                LivePreviewPanel(
                    presenterManager = presentingManager(ImageBitmap(16, 16)),
                    appSettings = AppSettings(),
                )
            }
        }
        mainClock.advanceTimeBy(100)
        onNodeWithTag(NEXT_SLIDE_PREVIEW_TAG).assertExists()
    }

    @Test
    fun `a presentation tile on the last slide draws no next slide screen`() = runComposeUiTest {
        mainClock.autoAdvance = false
        setContent {
            MaterialTheme {
                LivePreviewPanel(
                    presenterManager = presentingManager(null),
                    appSettings = AppSettings(),
                )
            }
        }
        mainClock.advanceTimeBy(100)
        onNodeWithTag(NEXT_SLIDE_PREVIEW_TAG).assertDoesNotExist()
    }

    @Test
    fun `a tile showing anything else draws no next slide screen`() = runComposeUiTest {
        mainClock.autoAdvance = false
        val manager = PresenterManager().apply {
            setPresentingMode(Presenting.BIBLE)
            setNextSlide(ImageBitmap(16, 16))
        }
        setContent {
            MaterialTheme {
                LivePreviewPanel(presenterManager = manager, appSettings = AppSettings())
            }
        }
        mainClock.advanceTimeBy(100)
        onNodeWithTag(NEXT_SLIDE_PREVIEW_TAG).assertDoesNotExist()
    }
}
