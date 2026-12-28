package org.churchpresenter.app.churchpresenter

import androidx.compose.runtime.State
import kotlinx.coroutines.CoroutineScope
import org.churchpresenter.statistics.StatisticsManager
import org.churchpresenter.bibletab.VerseSequenceLog
import org.churchpresenter.sharedui.models.Presenting
import org.churchpresenter.sharedui.models.Tabs
import org.churchpresenter.sharedui.utils.ShortcutMap
import org.churchpresenter.companionsurface.CompanionSatelliteViewModel
import org.churchpresenter.media.viewmodel.MediaViewModel
import org.churchpresenter.liveoutput.PresenterManager
import org.churchpresenter.qa.QAManager
import org.churchpresenter.stt.STTManager
import org.churchpresenter.settings.AppSettings
import org.churchpresenter.settings.QuickBackground
import org.churchpresenter.theme.ThemeMode
import java.awt.Window as AwtWindow

/** What the main screen owns rather than takes: its state, its ViewModels, and the values derived per composition. */
internal class MainDesktopOwned(
    val state: MainDesktopState,
    val vms: MainDesktopViewModels,
    val mediaViewModel: MediaViewModel?,
    val visibleTabs: List<Tabs>,
    /** Runs the clicker-key (Page Down/Up) slide advances from the root key handler. */
    val clickerScope: CoroutineScope,
    val shortcuts: ShortcutMap,
)

/**
 * Everything MainDesktop's pieces read, for one composition: its parameters, its state and its
 * ViewModels, under the names the screen has always used for them.
 */
@Suppress("LongParameterList", "TooManyFunctions")
internal class MainDesktopScope(
    val hostWindow: AwtWindow?,
    val appSettings: AppSettings,
    val livePreviewAppSettings: AppSettings,
    val activeQuickBackground: QuickBackground?,
    val onQuickBackgroundPicked: (QuickBackground?) -> Unit,
    val presenterManager: PresenterManager,
    val statisticsManager: StatisticsManager?,
    val verseSequenceLog: VerseSequenceLog?,
    val live: LiveOutputCallbacks,
    val service: ServicePlanLink,
    val publish: MainDesktopPublishers,
    val flows: RemoteControlFlows,
    val link: InstanceLinkBridge,
    val web: WebAccessState,
    val playback: PlaybackCommands,
    val onShowSettings: () -> Unit,
    val onShowBackgroundSettings: () -> Unit,
    val onShowBibleSettings: () -> Unit,
    val onSettingsChange: ((AppSettings) -> AppSettings) -> Unit,
    val theme: ThemeMode,
    val qaManager: QAManager?,
    val onOpenLottieGen: (outputDir: String, onFileSaved: (() -> Unit)?) -> Unit,
    val sttManager: STTManager?,
    val dialogDismissSignal: Int,
    val companionSatelliteViewModel: CompanionSatelliteViewModel,
    val onRequestDeveloperMenuUnlock: () -> Unit,
    val clientPlaybackControlling: State<Boolean>,
    val signage: SignageTabInput?,
    private val owned: MainDesktopOwned,
) {
    val state = owned.state
    val mediaViewModel = owned.mediaViewModel
    val visibleTabs = owned.visibleTabs
    val clickerScope = owned.clickerScope
    val shortcuts = owned.shortcuts

    // Clamp synchronously so no composition pass ever sees an out-of-bounds index.
    val effectiveTabIndex get() = clampedTabIndex(state.selectedTabIndex, visibleTabs)
    val currentTab get() = visibleTabs[effectiveTabIndex]
    val slideContent: Presenting get() = presenterManager.slideContent.value
    val mainFocusRequester = state.mainFocusRequester

    // Core modules (eager).
    val presentationViewModel = owned.vms.presentationViewModel
    val hymnViewModel = owned.vms.hymnViewModel
    val hymnPresentationViewModel = owned.vms.hymnPresentationViewModel
    val bibleViewModel = owned.vms.bibleViewModel
    val bibleEngineClient = owned.vms.bibleEngineClient
    val audioRecorderViewModel = owned.vms.audioRecorderViewModel
    val scheduleViewModel = owned.vms.scheduleViewModel

    // Non-core modules (lazy): accessors create on first use, *IfCreated accessors never create.
    fun picturesViewModel() = owned.vms.picturesViewModel()
    fun sceneViewModel() = owned.vms.sceneViewModel()
    fun songsViewModel() = owned.vms.songsViewModel()
    fun dictionaryViewModel() = owned.vms.dictionaryViewModel()
    fun picturesViewModelIfCreated() = owned.vms.picturesViewModelIfCreated()
    fun sceneViewModelIfCreated() = owned.vms.sceneViewModelIfCreated()
    fun songsViewModelIfCreated() = owned.vms.songsViewModelIfCreated()
    fun dictionaryViewModelIfCreated() = owned.vms.dictionaryViewModelIfCreated()

    /** True when a tab is enabled (not hidden) in settings. */
    fun isTabEnabled(tab: Tabs): Boolean = tab.name !in appSettings.hiddenTabs

    /** The Schedule tab's actions as they stand now, for a toolbar lambda built earlier. */
    val currentScheduleActions get() = state.scheduleActions

    fun selectTab(tab: Tabs) {
        state.selectedTabIndex = resolveTabSelection(tab, visibleTabs, state.selectedTabIndex)
    }

    suspend fun pushCurrentSlideIfLive() =
        pushPresentationSlideIfLive(presentationViewModel.slideCursor(link), presenterManager)

    fun clearOutput() =
        clearAllOutputs(presenterManager, appSettings.projectionSettings, link, mediaViewModel?.let { it::pause })
}
