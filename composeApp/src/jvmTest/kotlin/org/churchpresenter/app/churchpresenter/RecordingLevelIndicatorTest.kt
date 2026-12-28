@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package org.churchpresenter.app.churchpresenter

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.v2.runComposeUiTest
import org.churchpresenter.audiorecorder.engine.RecorderError
import org.churchpresenter.audiorecorder.engine.RecorderState
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The floating recording-level indicator: it is composed only while a recording is running or
 * paused, and while running it draws the live level chart behind an accessible label.
 */
class RecordingLevelIndicatorTest {

    private val label = "Recording level"

    // A rolling strip of samples: quiet, loud, near-full-scale and mid, so the chart shows its range.
    private val levels = listOf(0.1f, 0.5f, 0.9f, 0.3f)
    private val quietLevels = listOf(0.2f, 0.4f)

    /** Past the pulse's first frame so the infinite animation is not the only thing on the clock. */
    private fun ComposeUiTest.settle() {
        mainClock.advanceTimeBy(SETTLE_MS, ignoreFrameDuration = true)
        waitForIdle()
    }

    private companion object {
        const val SETTLE_MS = 1000L
    }

    @Test
    fun `recording draws the level chart behind its label`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                RecordingLevelIndicator(
                    state = RecorderState.Recording(0L, outputFile = "out.mp3"),
                    levels = levels,
                )
            }
        }
        settle()
        onNodeWithContentDescription(label).assertExists()
    }

    @Test
    fun `paused still shows the indicator so the operator knows a take is waiting`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                RecordingLevelIndicator(
                    state = RecorderState.Paused(0L, "out.mp3", 1, emptyList()),
                    levels = quietLevels,
                )
            }
        }
        settle()
        onNodeWithContentDescription(label).assertExists()
    }

    @Test
    fun `the indicator is only shown while recording or paused`() {
        assertFalse(shouldShowRecordingIndicator(RecorderState.Idle))
        assertTrue(shouldShowRecordingIndicator(RecorderState.Recording(0L, outputFile = "out.mp3")))
        assertTrue(shouldShowRecordingIndicator(RecorderState.Paused(0L, "out.mp3", 1, emptyList())))
        assertFalse(shouldShowRecordingIndicator(RecorderState.Stopping("out.mp3")))
        assertFalse(shouldShowRecordingIndicator(RecorderState.Error(RecorderError.RECORDING_FAILED)))
    }
}
