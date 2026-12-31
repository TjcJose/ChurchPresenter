package org.churchpresenter.app.churchpresenter

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.unit.dp
import org.churchpresenter.audiorecorder.engine.WaveformStyle
import org.churchpresenter.sharedui.models.Tabs
import org.churchpresenter.statistics.StatisticsManager
import org.churchpresenter.theme.noteTabNavigation
import org.churchpresenter.theme.LocalFocusVisibility
import org.churchpresenter.bibletab.VerseSequenceLog
import org.churchpresenter.sharedui.utils.LocalShortcuts
import org.churchpresenter.companionsurface.CompanionSatelliteViewModel
import org.churchpresenter.media.viewmodel.LocalMediaViewModel
import org.churchpresenter.liveoutput.PresenterManager
import org.churchpresenter.qa.QAManager
import org.churchpresenter.stt.STTManager
import org.churchpresenter.settings.AppSettings
import org.churchpresenter.settings.KeyboardShortcutSettings
import org.churchpresenter.settings.QuickBackground
import org.churchpresenter.theme.ThemeMode
import org.churchpresenter.sharedui.composables.FocusIdleAutoRefocus
import org.churchpresenter.sharedui.composables.FocusIdleTracker
import org.churchpresenter.sharedui.composables.LocalFocusIdleAutoRefocus
import org.churchpresenter.sharedui.composables.focusIdleInputHook
import java.awt.Window as AwtWindow

/**
 * The main window's content: the Schedule, the tabs and the live preview, and everything that wires
 * them to each other and to the live output.
 *
 * This function only assembles the screen. Its wiring lives beside it, each piece an extension of the
 * [MainDesktopScope] it builds here on every composition:
 * - [MainDesktopState] and [MainDesktopViewModels] — what the screen remembers and owns;
 * - [LeadingEffects], [ContentPublishWiring], [InstanceLinkMirrorWiring], [BibleWiring] and
 *   [TrailingEffects] — the effects that tie the ViewModels together, in their original order;
 * - [keyContext] and [panelSlots] — what the layout pieces show and run, built from the scope;
 * - [MainDesktopDialogs] — the dialogs the screen opens itself.
 *
 * The layout pieces take plain state and callbacks, never the scope or a view model:
 * [handleMainDesktopKey] — the window's shortcuts and hidden key sequences; [MainDesktopPanels] — the
 * three resizable panels, holding [ScheduleSidebar], [MainTabArea] and [PreviewSidebar].
 *
 * @param hostWindow The hosting AWT window — lets tabs force window focus back when AWT's focus
 *   tracking wedges (see PresentationTab's focus-lost rescue banner).
 * @param livePreviewAppSettings Same as [appSettings] except backgroundSettings may be swapped for a
 *   mirrored-from-primary copy (Instance Link) — used ONLY by the live preview, never for editing or
 *   persistence, so the Options dialog still shows this instance's own local background settings.
 * @param onRequestDeveloperMenuUnlock Invoked after D is pressed seven times in a row, revealing the
 *   Developer menu in packaged builds for this session.
 */
@Composable
fun MainDesktop(
    modifier: Modifier = Modifier,
    hostWindow: AwtWindow? = null,
    appSettings: AppSettings,
    livePreviewAppSettings: AppSettings = appSettings,
    activeQuickBackground: QuickBackground? = null,
    onQuickBackgroundPicked: (QuickBackground?) -> Unit = {},
    presenterManager: PresenterManager,
    statisticsManager: StatisticsManager? = null,
    verseSequenceLog: VerseSequenceLog? = null,
    live: LiveOutputCallbacks,
    service: ServicePlanLink = ServicePlanLink(),
    publish: MainDesktopPublishers = MainDesktopPublishers(),
    flows: RemoteControlFlows = RemoteControlFlows(),
    link: InstanceLinkBridge = InstanceLinkBridge(),
    web: WebAccessState = WebAccessState(),
    playback: PlaybackCommands = PlaybackCommands(),
    onShowSettings: () -> Unit = {},
    onShowBackgroundSettings: () -> Unit = {},
    onShowBibleSettings: () -> Unit = {},
    onSettingsChange: ((AppSettings) -> AppSettings) -> Unit = {},
    theme: ThemeMode = ThemeMode.SYSTEM,
    qaManager: QAManager? = null,
    onOpenLottieGen: (outputDir: String, onFileSaved: (() -> Unit)?) -> Unit = { _, _ -> },
    sttManager: STTManager? = null,
    dialogDismissSignal: Int = 0,
    companionSatelliteViewModel: CompanionSatelliteViewModel,
    onRequestDeveloperMenuUnlock: () -> Unit = {},
    signage: SignageTabInput? = null,
    /** Whether a client currently drives the playback controller -- the sidebar's cast toggle reads it. */
    clientPlaybackControlling: State<Boolean> = remember { mutableStateOf(false) },
) {
    val state = rememberMainDesktopState()
    val vms = rememberMainDesktopViewModels(appSettings, publish, link, live.devMode)
    val hasCompanionTabConnections = appSettings.companionSatelliteConnections
        .any { it.showInTab && it.host.isNotBlank() }
    val visibleTabs = remember(
        appSettings.hiddenTabs,
        appSettings.tabOrder,
        state.showCrosswordTab,
        hasCompanionTabConnections,
    ) {
        computeVisibleTabs(
            appSettings.hiddenTabs,
            state.showCrosswordTab,
            hasCompanionTabConnections,
            appSettings.tabOrder,
        )
    }
    val mediaViewModel = LocalMediaViewModel.current
    val clickerScope = rememberCoroutineScope()
    val shortcuts = LocalShortcuts.current
    val owned = remember(state, vms, mediaViewModel, visibleTabs, clickerScope, shortcuts) {
        MainDesktopOwned(
            state = state,
            vms = vms,
            mediaViewModel = mediaViewModel,
            visibleTabs = visibleTabs,
            clickerScope = clickerScope,
            shortcuts = shortcuts,
        )
    }
    // Remembered, keyed on everything it holds: a new scope on every recomposition would hand the
    // pieces new lambdas each time, and a click handler keyed on its lambda would restart.
    val scope = remember(
        hostWindow, appSettings, livePreviewAppSettings, activeQuickBackground, onQuickBackgroundPicked,
        presenterManager, statisticsManager, verseSequenceLog, live, service, publish, flows, link, web, playback,
        onShowSettings, onShowBackgroundSettings, onShowBibleSettings, onSettingsChange, theme, qaManager, onOpenLottieGen,
        sttManager, dialogDismissSignal, companionSatelliteViewModel, onRequestDeveloperMenuUnlock, signage, owned,
        clientPlaybackControlling
    ) {
        MainDesktopScope(
            hostWindow = hostWindow,
            appSettings = appSettings,
            livePreviewAppSettings = livePreviewAppSettings,
            activeQuickBackground = activeQuickBackground,
            onQuickBackgroundPicked = onQuickBackgroundPicked,
            presenterManager = presenterManager,
            statisticsManager = statisticsManager,
            verseSequenceLog = verseSequenceLog,
            live = live,
            service = service,
            publish = publish,
            flows = flows,
            link = link,
            web = web,
            playback = playback,
            onShowSettings = onShowSettings,
            onShowBackgroundSettings = onShowBackgroundSettings,
            onShowBibleSettings = onShowBibleSettings,
            onSettingsChange = onSettingsChange,
            theme = theme,
            qaManager = qaManager,
            onOpenLottieGen = onOpenLottieGen,
            sttManager = sttManager,
            dialogDismissSignal = dialogDismissSignal,
            companionSatelliteViewModel = companionSatelliteViewModel,
            onRequestDeveloperMenuUnlock = onRequestDeveloperMenuUnlock,
            signage = signage,
            owned = owned,
            clientPlaybackControlling = clientPlaybackControlling,
        )
    }
    with(scope) {
        LeadingEffects()
        ContentPublishWiring()
        InstanceLinkMirrorWiring()
        BibleWiring()
        TrailingEffects()
        PlaybackWiring()

        // The window root tracks key/click/scroll input so a tab's rescue can re-focus after idle.
        IdleAwareWindowRoot(
            keyboard = appSettings.keyboardShortcutSettings,
            modifier = modifier.fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .noteTabNavigation(LocalFocusVisibility.current)
                .focusRequester(mainFocusRequester)
                .focusable(),
            onKey = { keyEvent -> handleMainDesktopKey(keyEvent, keyContext()) },
        ) {
            MainDesktopPanels(appSettings, onSettingsChange, remember(scope) { panelSlots() })
            // While a recording is running, a round level disc sits to the left of the Wick lamp,
            // drawing the live level in the operator's chosen waveform; with the "always" switch it
            // stays even when idle. Clicking it opens the Recording tab.
            RecordingLevelIndicatorOverlay(
                state = audioRecorderViewModel.state,
                levels = audioRecorderViewModel.recentLevels,
                // Read the waveform and the "always" switch straight from the persisted settings
                // rather than the ViewModel's copy, which only loads once the Recording tab is first
                // opened: the indicator has to respect them from the moment the app starts.
                style = WaveformStyle.fromName(appSettings.audioRecordingSettings.waveformStyle),
                always = appSettings.audioRecordingSettings.showLevelIndicatorAlways,
                onClick = { selectTab(Tabs.RECORDING) },
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 92.dp, bottom = 16.dp),
            )
        }

        MainDesktopDialogs()
    }
}

/**
 * The main window's root: the window-level idle tracker behind the tabs' focus-lost rescue, and the
 * content the tracker wraps. The tracker marks any key, click or scroll as operator input; a tab's
 * rescue reads it to re-focus itself after the operator has been idle (see [FocusIdleAutoRefocus]).
 */
@Composable
private fun IdleAwareWindowRoot(
    keyboard: KeyboardShortcutSettings,
    modifier: Modifier,
    onKey: (KeyEvent) -> Boolean,
    content: @Composable BoxScope.() -> Unit,
) {
    val idleTracker = remember { FocusIdleTracker() }
    val idleAutoRefocus = remember(keyboard) {
        if (keyboard.refocusOnIdle) {
            FocusIdleAutoRefocus(idleTracker, keyboard.refocusIdleSeconds * 1000L)
        } else {
            null
        }
    }
    CompositionLocalProvider(LocalFocusIdleAutoRefocus provides idleAutoRefocus) {
        Box(
            modifier = modifier
                .focusIdleInputHook(idleTracker)
                .onPreviewKeyEvent { keyEvent ->
                    idleTracker.markInput()
                    onKey(keyEvent)
                },
        ) {
            content()
        }
    }
}
