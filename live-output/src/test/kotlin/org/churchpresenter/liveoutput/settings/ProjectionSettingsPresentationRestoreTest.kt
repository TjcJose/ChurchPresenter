@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package org.churchpresenter.liveoutput.settings

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The Projection setting that decides whether Clear brings a covered presentation back. */
class ProjectionSettingsPresentationRestoreTest {

    private fun ComposeUiTest.restoreSwitch() = onNodeWithText("Restore the presentation on Clear")

    @Test
    fun `Clear restore is on by default and says what it does`() = projectionTab { get ->
        assertTrue(get().projectionSettings.restorePresentationOnClear, "a covered slide comes back by default")
        restoreSwitch().performScrollTo().assertIsOn()
        onNodeWithText("Clear again for a black screen", substring = true).assertExists()
    }

    @Test
    fun `the Clear restore switch stores each change`() = projectionTab { get ->
        restoreSwitch().performScrollTo().assertIsOn()

        restoreSwitch().performClick()
        waitForIdle()
        assertEquals(false, get().projectionSettings.restorePresentationOnClear, "the switch must store the change")
        restoreSwitch().assertIsOff()

        restoreSwitch().performClick()
        waitForIdle()
        assertEquals(true, get().projectionSettings.restorePresentationOnClear, "and switch it back")
        restoreSwitch().assertIsOn()
    }
}
