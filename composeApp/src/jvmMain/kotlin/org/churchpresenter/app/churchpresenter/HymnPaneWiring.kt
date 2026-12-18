package org.churchpresenter.app.churchpresenter

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import org.churchpresenter.hymn.HymnTab
import org.churchpresenter.media.composables.isVlcAvailable

/*
 * The Hymn tab as the main screen composes it: the hymnbook's own pane, wired to the Schedule and
 * to the presentation output the way the Presentation tab is.
 */

@Composable
internal fun MainDesktopScope.HymnTabPane() {
    HymnTab(
        modifier = Modifier.fillMaxSize(),
        appSettings = appSettings,
        viewModel = hymnViewModel,
        slidesViewModel = hymnPresentationViewModel,
        presenterManager = presenterManager.slidesOutput,
        onAddToSchedule = { filePath, fileName, slideCount, fileType, hymnNumber ->
            // A hymn row opens on its first slide: the Hymn tab's own page is not part of the ask.
            currentScheduleActions.addPresentation(filePath, fileName, slideCount, fileType, hymnNumber, 0)
        },
        onSettingsChange = onSettingsChange,
        vlcAvailable = isVlcAvailable,
        selectedHymnItem = state.selectedHymnItem,
        selectedHymnItemVersion = state.selectedHymnItemVersion,
        goLive = state.selectedHymnItemGoLive,
        onHymnGoLiveHandled = { state.selectedHymnItemGoLive = false },
    )
}
