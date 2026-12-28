package org.churchpresenter.app.churchpresenter

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import org.churchpresenter.settings.utils.AppDataDir
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import org.churchpresenter.bibletab.BibleEngineClient
import org.churchpresenter.bibletab.BibleViewModel
import org.churchpresenter.dictionary.DictionaryViewModel
import org.churchpresenter.audiorecorder.AudioRecorderViewModel
import org.churchpresenter.hymn.HymnViewModel
import org.churchpresenter.slides.viewmodel.PicturesViewModel
import org.churchpresenter.slides.viewmodel.PresentationViewModel
import org.churchpresenter.canvas.SceneViewModel
import org.churchpresenter.schedule.ScheduleViewModel
import org.churchpresenter.songs.SongsViewModel
import org.churchpresenter.server.InstanceLinkLogSide
import org.churchpresenter.server.InstanceLinkLogger
import org.churchpresenter.bibletab.onEngineScripture
import org.churchpresenter.bibletab.onEngineVersion
import org.churchpresenter.settings.AppSettings

/**
 * The ViewModels the main screen owns, created once and disposed with it.
 *
 * Core modules (Bible, Presentation, Hymn, Recording, Schedule) are created eagerly. Non-core
 * modules are created lazily on first access so hidden/unused tabs do not load their data or
 * native resources. This holder stays only in MainDesktop's own wiring/layout files.
 */
internal class MainDesktopViewModels(
    private val appSettings: AppSettings,
    private val publish: State<MainDesktopPublishers>,
    private val link: State<InstanceLinkBridge>,
    private val settings: State<AppSettings>,
    private val devMode: State<Boolean>,
) {
    // Core modules: always available.
    val presentationViewModel = PresentationViewModel(appSettings)

    val hymnViewModel = HymnViewModel()
    val hymnPresentationViewModel = PresentationViewModel(appSettings)

    val bibleViewModel = BibleViewModel(
        appSettings,
        onBibleLoaded = { bible, translation -> publish.value.onBibleLoaded?.invoke(bible, translation) },
        onSecondaryBibleFilePathChanged = { path -> link.value.onSecondaryBibleFilePathChanged?.invoke(path) },
        onBibleFilePathsChanged = { paths -> link.value.onBibleFilePathsChanged?.invoke(paths) },
        remoteSyncLog = { event, fields -> InstanceLinkLogger.log(InstanceLinkLogSide.FOLLOWER, event, fields) },
        verseEditsFolder = { if (devMode.value) AppDataDir.resolvedThisRun() else null },
    )

    /** The Bible Lookup Engine client - feeds detected scripture into the Bible tab. */
    val bibleEngineClient = BibleEngineClient(onScripture = { e ->
        bibleViewModel.onEngineScripture(e)
    }, onVersion = { version ->
        bibleViewModel.onEngineVersion(version)
    }).also { client ->
        bibleViewModel.onTextMatchLevelChanged = { level -> client.setLevel(level.name.lowercase()) }
        bibleViewModel.onContinuationSpeedChanged = { speed -> client.setContinuationSpeed(speed.name.lowercase()) }
    }

    val audioRecorderViewModel = AudioRecorderViewModel()
    val scheduleViewModel = ScheduleViewModel(
        onScheduleChanged = { items -> publish.value.onScheduleChanged?.invoke(items) },
        scheduleFolder = { settings.value.scheduleStorageDirectory },
    )

    // Non-core modules: created only when first used (visible tab opened / feature invoked). A
    // snapshot-state slot so the wiring that reads *IfCreated recomposes the moment a tab opens.
    private var picturesViewModelOrNull = mutableStateOf<PicturesViewModel?>(null)
    private var sceneViewModelOrNull = mutableStateOf<SceneViewModel?>(null)
    private var songsViewModelOrNull = mutableStateOf<SongsViewModel?>(null)
    private var dictionaryViewModelOrNull = mutableStateOf<DictionaryViewModel?>(null)

    fun picturesViewModel(): PicturesViewModel =
        picturesViewModelOrNull.value ?: PicturesViewModel(appSettings)
            .also { picturesViewModelOrNull.value = it }

    fun sceneViewModel(): SceneViewModel =
        sceneViewModelOrNull.value ?: SceneViewModel().also { sceneViewModelOrNull.value = it }

    fun songsViewModel(): SongsViewModel =
        songsViewModelOrNull.value ?: SongsViewModel(
            appSettings,
            onSongsLoaded = { songs -> publish.value.onSongsLoaded?.invoke(songs) },
            remoteSyncLog = { event, fields -> InstanceLinkLogger.log(InstanceLinkLogSide.FOLLOWER, event, fields) },
        ).also { songsViewModelOrNull.value = it }

    fun dictionaryViewModel(): DictionaryViewModel =
        dictionaryViewModelOrNull.value ?: DictionaryViewModel().also { dictionaryViewModelOrNull.value = it }

    fun picturesViewModelIfCreated(): PicturesViewModel? = picturesViewModelOrNull.value
    fun sceneViewModelIfCreated(): SceneViewModel? = sceneViewModelOrNull.value
    fun songsViewModelIfCreated(): SongsViewModel? = songsViewModelOrNull.value
    fun dictionaryViewModelIfCreated(): DictionaryViewModel? = dictionaryViewModelOrNull.value

    /** Disposes them newest first, the order their separate disposal effects used to run in. */
    fun dispose() {
        scheduleViewModel.dispose()
        audioRecorderViewModel.dispose()
        dictionaryViewModelOrNull.value?.dispose()
        bibleEngineClient.dispose()
        bibleViewModel.dispose()
        songsViewModelOrNull.value?.dispose()
        hymnPresentationViewModel.dispose()
        hymnViewModel.dispose()
        presentationViewModel.dispose()
        picturesViewModelOrNull.value?.dispose()
    }
}

@Composable
internal fun rememberMainDesktopViewModels(
    appSettings: AppSettings,
    publish: MainDesktopPublishers,
    link: InstanceLinkBridge,
    devMode: Boolean,
): MainDesktopViewModels {
    val currentPublish = rememberUpdatedState(publish)
    val currentLink = rememberUpdatedState(link)
    val currentSettings = rememberUpdatedState(appSettings)
    val currentDevMode = rememberUpdatedState(devMode)
    val vms = remember {
        MainDesktopViewModels(appSettings, currentPublish, currentLink, currentSettings, currentDevMode)
    }
    DisposableEffect(Unit) { onDispose { vms.dispose() } }
    return vms
}
