package org.churchpresenter.app.churchpresenter

import org.churchpresenter.app.churchpresenter.remote.RemoteSongSelection
import org.churchpresenter.bibletab.getVersesForDisplay
import org.churchpresenter.bibletab.resolveBookIndex
import org.churchpresenter.bibletab.LiveReference
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.Flow

import org.churchpresenter.settings.AppSettings
import org.churchpresenter.statistics.StatisticsManager
import org.churchpresenter.slides.data.RecentPresentationFiles
import org.churchpresenter.core.models.schedule.ScheduleItem
import org.churchpresenter.sharedui.models.Presenting
import org.churchpresenter.server.SelectBibleVerseRequest
import org.churchpresenter.sharedui.models.Tabs
import org.churchpresenter.bibletab.BibleViewModel
import org.churchpresenter.slides.viewmodel.PicturesViewModel
import org.churchpresenter.slides.viewmodel.PresentationViewModel
import org.churchpresenter.liveoutput.PresenterManager
import java.io.File
import org.churchpresenter.bibletab.logLiveReference

/**
 * Everything the app does because a *remote* asked it to — a Companion button, a phone, a linked
 * instance — collected out of `MainDesktop`'s body.
 *
 * Each block is one command flow and what it drives. They are wiring by nature: the bodies are
 * calls onto the view models that own the state, so this takes those rather than a callback per
 * command, which would only move the same lines to the call site. `MainDesktop` is the documented
 * place where view models are wired top-down; this stays inside that, and no other file should
 * take one.
 */
@Composable
internal fun RemoteCommandEffects(
    appSettings: AppSettings,
    picturesViewModel: PicturesViewModel?,
    presentationViewModel: PresentationViewModel,
    bibleViewModel: BibleViewModel,
    presenterManager: PresenterManager,
    resolveImageFile: ((folderId: String, index: Int) -> File?)?,
    onSettingsChange: ((AppSettings) -> AppSettings) -> Unit,
    onSongItemSelected: (RemoteSongSelection) -> Unit,
    onPictureItemSelected: (ScheduleItem.PictureItem) -> Unit,
    onPresentationItemSelected: (ScheduleItem.PresentationItem) -> Unit,
    onMediaItemSelected: (ScheduleItem.MediaItem) -> Unit,
    onSelectTab: (Tabs) -> Unit,
    pushCurrentSlideIfLive: suspend () -> Unit,
    remotePresentationPlayPauseFlow: Flow<Unit>? = null,
    remotePresentationLoopToggleFlow: Flow<Unit>? = null,
    remotePresentationGotoFlow: Flow<Int>? = null,
    selectPictureImageFlow: Flow<Pair<String, Int>>? = null,
    nextPictureFlow: Flow<Unit>? = null,
    previousPictureFlow: Flow<Unit>? = null,
    nextSlideFlow: Flow<Unit>? = null,
    previousSlideFlow: Flow<Unit>? = null,
    selectSlideFlow: Flow<Pair<String, Int>>? = null,
    selectBibleVerseFlow: Flow<SelectBibleVerseRequest>? = null,
    remoteSelectSongFlow: Flow<RemoteSongSelection>? = null,
    remoteSelectPictureFlow: Flow<ScheduleItem.PictureItem>? = null,
    remoteSelectPresentationFlow: Flow<ScheduleItem.PresentationItem>? = null,
    remoteSelectMediaFlow: Flow<ScheduleItem.MediaItem>? = null,
    uploadPresentationFlow: Flow<File>? = null,
    statisticsManager: StatisticsManager? = null,
    /** While a client drives the Hymn playback, the presentation paging belongs to it. */
    suppressRemoteSlidePaging: () -> Boolean = { false },
) {
    RemotePresentationEffects(
        presentationViewModel = presentationViewModel,
        presenterManager = presenterManager,
        onSettingsChange = onSettingsChange,
        onSelectTab = onSelectTab,
        pushCurrentSlideIfLive = pushCurrentSlideIfLive,
        remotePresentationPlayPauseFlow = remotePresentationPlayPauseFlow,
        remotePresentationLoopToggleFlow = remotePresentationLoopToggleFlow,
        remotePresentationGotoFlow = remotePresentationGotoFlow,
        nextSlideFlow = nextSlideFlow,
        previousSlideFlow = previousSlideFlow,
        selectSlideFlow = selectSlideFlow,
        uploadPresentationFlow = uploadPresentationFlow,
        suppressRemoteSlidePaging = suppressRemoteSlidePaging,
    )
    RemotePictureEffects(
        picturesViewModel = picturesViewModel,
        presenterManager = presenterManager,
        resolveImageFile = resolveImageFile,
        selectPictureImageFlow = selectPictureImageFlow,
        nextPictureFlow = nextPictureFlow,
        previousPictureFlow = previousPictureFlow,
    )
    RemoteBibleEffects(
        appSettings = appSettings,
        bibleViewModel = bibleViewModel,
        presenterManager = presenterManager,
        selectBibleVerseFlow = selectBibleVerseFlow,
        statisticsManager = statisticsManager,
    )
    RemoteTabSelectionEffects(
        onSongItemSelected = onSongItemSelected,
        onPictureItemSelected = onPictureItemSelected,
        onPresentationItemSelected = onPresentationItemSelected,
        onMediaItemSelected = onMediaItemSelected,
        onSelectTab = onSelectTab,
        remoteSelectSongFlow = remoteSelectSongFlow,
        remoteSelectPictureFlow = remoteSelectPictureFlow,
        remoteSelectPresentationFlow = remoteSelectPresentationFlow,
        remoteSelectMediaFlow = remoteSelectMediaFlow,
    )
}

/**
 * The deck: play/pause, loop, go to a slide, step through, and a deck uploaded from a phone.
 *
 * Every one of these ends at [PresentationViewModel] or at the presenter, and `pushCurrentSlideIfLive`
 * is what tells the clients where the deck ended up.
 */
@Composable
private fun RemotePresentationEffects(
    presentationViewModel: PresentationViewModel,
    presenterManager: PresenterManager,
    onSettingsChange: ((AppSettings) -> AppSettings) -> Unit,
    onSelectTab: (Tabs) -> Unit,
    pushCurrentSlideIfLive: suspend () -> Unit,
    remotePresentationPlayPauseFlow: Flow<Unit>?,
    remotePresentationLoopToggleFlow: Flow<Unit>?,
    remotePresentationGotoFlow: Flow<Int>?,
    nextSlideFlow: Flow<Unit>?,
    previousSlideFlow: Flow<Unit>?,
    selectSlideFlow: Flow<Pair<String, Int>>?,
    uploadPresentationFlow: Flow<File>?,
    suppressRemoteSlidePaging: () -> Boolean = { false },
) {
    LaunchedEffect(remotePresentationPlayPauseFlow) {
        remotePresentationPlayPauseFlow?.collect { presentationViewModel.togglePlayPause() }
    }
    LaunchedEffect(remotePresentationLoopToggleFlow) {
        remotePresentationLoopToggleFlow?.collect {
            presentationViewModel.isLooping = !presentationViewModel.isLooping
            onSettingsChange { s ->
                s.copy(presentationSettings = s.presentationSettings.copy(isLooping = presentationViewModel.isLooping))
            }
        }
    }
    LaunchedEffect(remotePresentationGotoFlow) {
        remotePresentationGotoFlow?.collect { index ->
            if (isValidSlideIndex(index, presentationViewModel.slideFiles.size)) {
                presentationViewModel.selectSlide(index)
            }
        }
    }
    LaunchedEffect(nextSlideFlow) {
        nextSlideFlow?.collect {
            if (suppressRemoteSlidePaging()) return@collect
            presentationViewModel.nextSlide()
            pushCurrentSlideIfLive()
        }
    }
    LaunchedEffect(previousSlideFlow) {
        previousSlideFlow?.collect {
            if (suppressRemoteSlidePaging()) return@collect
            presentationViewModel.previousSlide()
            pushCurrentSlideIfLive()
        }
    }
    LaunchedEffect(selectSlideFlow) {
        selectSlideFlow?.collect { (_, index) ->
            if (index in presentationViewModel.slideFiles.indices) {
                presentationViewModel.selectSlide(index)
                val (bitmap, nextBitmap) = decodeSlideBitmaps(
                    presentationViewModel.slideFiles,
                    index,
                    presentationViewModel.nextShownSlideIndex(index),
                )
                // The slide's file is gone from the cache: leave what is on the output alone.
                if (bitmap == null) return@collect
                presenterManager.setLiveSlide(presentationViewModel.selectedPresentation?.name, index)
                presenterManager.setSelectedSlide(bitmap)
                presenterManager.setNextSlide(nextBitmap)
                presenterManager.setPresenterNotes(presenterNotesAt(presentationViewModel.slideNotes, index))
                if (shouldTakePresentationLive(presenterManager.slideContent.value)) {
                    presenterManager.setPresentingMode(Presenting.PRESENTATION)
                    presenterManager.setShowPresenterWindow(true)
                }
                presentationViewModel.deck?.let { presenterManager.presentationShowSlide(it, index) }
                    ?: presenterManager.clearPresentationPlayback()
            }
        }
    }
    LaunchedEffect(uploadPresentationFlow) {
        uploadPresentationFlow?.collect { file ->
            presentationViewModel.addPresentation(file)
            RecentPresentationFiles.add(file.absolutePath)
            // Switch to the Presentations tab so the user can see the newly loaded file
            onSelectTab(Tabs.PRESENTATION)
        }
    }
}

/**
 * The slideshow: one image chosen by id, and stepping through the folder.
 *
 * The chosen-image path is the long one because a phone can pick from a folder this machine is not
 * showing — see the comments inside it.
 */
@Composable
private fun RemotePictureEffects(
    picturesViewModel: PicturesViewModel?,
    presenterManager: PresenterManager,
    resolveImageFile: ((folderId: String, index: Int) -> File?)?,
    selectPictureImageFlow: Flow<Pair<String, Int>>?,
    nextPictureFlow: Flow<Unit>?,
    previousPictureFlow: Flow<Unit>?,
) {
    LaunchedEffect(selectPictureImageFlow, picturesViewModel) {
        val vm = picturesViewModel ?: return@LaunchedEffect
        selectPictureImageFlow?.collect { (folderId, index) ->
            val activeFolderId = vm.selectedFolder?.let { stableFileId(it) }
            val imageFile = resolveImageFile?.invoke(folderId, index)
            if (isUsableImageFile(imageFile) && imageFile != null) {
                if (shouldSwitchPictureFolder(folderId, activeFolderId)) {
                    vm.selectFolder(imageFile.parentFile)
                }
                if (index in vm.images.indices) {
                    vm.selectedImageIndex = index
                }
                presenterManager.setSelectedImagePath(imageFile.absolutePath)
                val nextIdx = nextImageIndex(index, vm.images.size)
                presenterManager.setNextImagePath(vm.images.getOrNull(nextIdx)?.absolutePath)
                presenterManager.setPresentingMode(Presenting.PICTURES)
                presenterManager.setShowPresenterWindow(true)
            } else {
                val images = vm.images
                if (index in images.indices) {
                    vm.selectedImageIndex = index
                    val currentImage = vm.getCurrentImageFile()
                    if (currentImage != null) {
                        presenterManager.setSelectedImagePath(currentImage.absolutePath)
                        presenterManager.setNextImagePath(
                            vm.images.getOrNull(nextImageIndex(index, images.size))?.absolutePath
                        )
                        presenterManager.setPresentingMode(Presenting.PICTURES)
                        presenterManager.setShowPresenterWindow(true)
                    }
                }
            }
        }
    }
    LaunchedEffect(nextPictureFlow, picturesViewModel) {
        val vm = picturesViewModel ?: return@LaunchedEffect
        nextPictureFlow?.collect {
            vm.nextImage()
            vm.syncWithPresenter(presenterManager.slidesOutput)
        }
    }
    LaunchedEffect(previousPictureFlow, picturesViewModel) {
        val vm = picturesViewModel ?: return@LaunchedEffect
        previousPictureFlow?.collect {
            vm.previousImage()
            vm.syncWithPresenter(presenterManager.slidesOutput)
        }
    }
}

/**
 * A verse put on screen by a remote, and the reference logged as having gone live.
 *
 * Each verse shown is recorded for the usage statistics and CCLI report, exactly as the Bible
 * tab records its own go-lives — a verse a phone projects is just as much in front of the
 * congregation. It is recorded under the translation that was shown: the phone's own when it
 * sent its text, this machine's otherwise.
 */
@Composable
private fun RemoteBibleEffects(
    appSettings: AppSettings,
    bibleViewModel: BibleViewModel,
    presenterManager: PresenterManager,
    selectBibleVerseFlow: Flow<SelectBibleVerseRequest>?,
    statisticsManager: StatisticsManager?,
) {
    LaunchedEffect(selectBibleVerseFlow) {
        selectBibleVerseFlow?.collect { req ->
            val primaryBible = bibleViewModel.primaryBible.value

            // By the canonical book number where the client sends one, else by name: a phone reading
            // an Arabic Bible names the book in Arabic, which this machine's list cannot match.
            val bookIndex = bibleViewModel.resolveBookIndex(req.bookName, req.bookId)
            // This machine's own name for the book, so the lookup below works in any language.
            val localBookName = bibleViewModel.books.value.getOrNull(bookIndex) ?: req.bookName

            val resolved = bibleViewModel.getVersesForDisplay(localBookName, req.chapter, req.verseNumber)
            val verses = remoteSelectedVerses(
                resolved = resolved,
                request = req,
                translationFileName = appSettings.bibleSettings.translationList().firstOrNull()?.fileName.orEmpty(),
                bibleAbbreviation = primaryBible?.getBibleAbbreviation() ?: "",
                bibleName = primaryBible?.getBibleTitle() ?: "",
            )

            presenterManager.setSelectedVerses(verses)
            presenterManager.setPresentingMode(Presenting.BIBLE)
            presenterManager.setShowPresenterWindow(true)
            verses.firstOrNull()?.let { shown ->
                for (number in remoteVerseNumbers(req)) {
                    statisticsManager?.recordVerseDisplay(shown.bibleName, shown.bookName, shown.chapter, number)
                }
            }
            if (bookIndex >= 0) {
                // Capture the full span the client asked for: parse req.verseRange ("1-3", "2,4,5")
                // and take its max as the end, rather than hardcoding null (which dropped the range).
                val verseEnd = parseVerseRangeEnd(req.verseRange, req.verseNumber)
                bibleViewModel.logLiveReference(LiveReference(
                    displayBookIndex = bookIndex,
                    chapter    = req.chapter,
                    verseStart = req.verseNumber,
                    verseEnd   = verseEnd,
                    source     = "remote",
                    autoFollow = bibleViewModel.autoFollowEnabled.value,
                ))
            }
        }
    }
}

/**
 * The four content types a remote can hand to a tab.
 *
 * Each is the same shape — take the item, then bring its tab forward — and each exists because a
 * remote go-live only flips the presenting mode; the tab still has to load the real content.
 */
@Composable
private fun RemoteTabSelectionEffects(
    onSongItemSelected: (RemoteSongSelection) -> Unit,
    onPictureItemSelected: (ScheduleItem.PictureItem) -> Unit,
    onPresentationItemSelected: (ScheduleItem.PresentationItem) -> Unit,
    onMediaItemSelected: (ScheduleItem.MediaItem) -> Unit,
    onSelectTab: (Tabs) -> Unit,
    remoteSelectSongFlow: Flow<RemoteSongSelection>?,
    remoteSelectPictureFlow: Flow<ScheduleItem.PictureItem>?,
    remoteSelectPresentationFlow: Flow<ScheduleItem.PresentationItem>?,
    remoteSelectMediaFlow: Flow<ScheduleItem.MediaItem>?,
) {
    LaunchedEffect(remoteSelectSongFlow) {
        remoteSelectSongFlow?.collect { selection ->
            onSongItemSelected(selection)
            onSelectTab(Tabs.SONGS)
        }
    }
    LaunchedEffect(remoteSelectPictureFlow) {
        remoteSelectPictureFlow?.collect { pictureItem ->
            onPictureItemSelected(pictureItem)
            onSelectTab(Tabs.PICTURES)
        }
    }
    LaunchedEffect(remoteSelectPresentationFlow) {
        remoteSelectPresentationFlow?.collect { presentationItem ->
            onPresentationItemSelected(presentationItem)
            onSelectTab(Tabs.PRESENTATION)
        }
    }
    LaunchedEffect(remoteSelectMediaFlow) {
        remoteSelectMediaFlow?.collect { mediaItem ->
            onMediaItemSelected(mediaItem)
            onSelectTab(Tabs.MEDIA)
        }
    }
}
