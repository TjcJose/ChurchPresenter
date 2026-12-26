package org.churchpresenter.slides.tabs

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.type
import org.churchpresenter.slides.data.RecentPresentationFiles
import org.churchpresenter.settings.AppSettings
import org.churchpresenter.core.models.schedule.ScheduleItem
import org.churchpresenter.sharedui.models.Presenting
import org.churchpresenter.sharedui.models.ShortcutAction
import org.churchpresenter.sharedui.utils.ShortcutMap
import org.churchpresenter.slides.viewmodel.PresentationViewModel
import org.churchpresenter.slides.SlidesOutput
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.compose.runtime.MutableState
import kotlinx.coroutines.CoroutineScope
import org.churchpresenter.sharedui.composables.FocusLostRescueState
import org.churchpresenter.slides.PresentationSlidesLoaded

/**
 * Everything the Presentation tab's pieces read, for one composition: its parameters, the focus
 * and remote-dialog state it remembers, and its step-aware navigation.
 */
@Suppress("LongParameterList")
internal class PresentationTabScope(
    val appSettings: AppSettings,
    val onAddToSchedule: ((
        filePath: String, fileName: String, slideCount: Int, fileType: String, slideIndex: Int,
    ) -> Unit)?,
    val onSavePreset: ((filePath: String, fileName: String, slideCount: Int, fileType: String) -> Unit)?,
    val onInstanceLinkSendProject: ((ScheduleItem) -> Unit)?,
    private val onInstanceLinkSendNextSlide: (() -> Unit)?,
    private val onInstanceLinkSendPreviousSlide: (() -> Unit)?,
    val instanceLinkFetchPresentationSlideBytes: (suspend (id: String, index: Int) -> ByteArray?)?,
    val selectedPresentationItem: ScheduleItem.PresentationItem?,
    val selectedPresentationItemVersion: Int,
    val presenterManager: SlidesOutput?,
    val onSlidesLoaded: PresentationSlidesLoaded?,
    val onSettingsChange: ((AppSettings) -> AppSettings) -> Unit,
    val presentationFrozen: Boolean,
    val onFreezeToggle: () -> Unit,
    val onClearPresentation: () -> Unit,
    val vlcAvailable: Boolean,
    val vlcArchMismatch: Boolean,
    val vlcLoadFailed: Boolean,
    val scope: CoroutineScope,
    val focusRequester: FocusRequester,
    val focusRescue: FocusLostRescueState,
    val shortcuts: ShortcutMap,
    val wentLive: (ScheduleItem) -> Unit,
    val presentationFileDialogTitle: String,
    showRemoteDialogState: MutableState<Boolean>,
) {
    var showRemoteDialog by showRemoteDialogState

    // Step-aware navigation: while the live output is showing exactly the selected slide of the
    // selected deck, next/prev first advances/rewinds its build steps (PowerPoint click
    // semantics). The identity/visibility guard lives in PresenterManager — in every other
    // situation (not live, cleared display, different deck/slide) arrows change slides.
    fun goNext(viewModel: PresentationViewModel) {
        val deck = viewModel.deck
        val stepped = deck != null && presenterManager
            ?.advancePresentationStep(deck, viewModel.selectedSlideIndex) == true
        if (!stepped) viewModel.nextSlide(onInstanceLinkSendNextSlide)
    }
    fun goPrevious(viewModel: PresentationViewModel) {
        val deck = viewModel.deck
        val stepped = deck != null && presenterManager
            ?.rewindPresentationStep(deck, viewModel.selectedSlideIndex) == true
        if (!stepped) viewModel.previousSlide(onInstanceLinkSendPreviousSlide)
    }

    /** The tab's key handler: slides, play/pause and blank, and Instance Link next/previous. */
    fun handleKey(viewModel: PresentationViewModel, keyEvent: KeyEvent): Boolean {
        if (keyEvent.type != KeyEventType.KeyDown) return false
        if (viewModel.slideFiles.isEmpty()) {
            // Instance Link Controller mode: next/prev must still reach the primary's own
            // live presentation even though this Controller's own slide list is empty — the
            // normal case, since Controller mode doesn't mirror the primary's content.
            val hasInstanceLinkNav = onInstanceLinkSendNextSlide != null || onInstanceLinkSendPreviousSlide != null
            return if (hasInstanceLinkNav) {
                when {
                    goesBack(shortcuts, keyEvent) -> { viewModel.previousSlide(onInstanceLinkSendPreviousSlide); true }
                    goesForward(shortcuts, keyEvent) -> { viewModel.nextSlide(onInstanceLinkSendNextSlide); true }
                    else -> false
                }
            } else false
        }
        return when {
            goesBack(shortcuts, keyEvent) -> { goPrevious(viewModel); true }
            goesForward(shortcuts, keyEvent) -> { goNext(viewModel); true }
            shortcuts.matches(ShortcutAction.PRESENTATION_PLAY_PAUSE, keyEvent) -> { viewModel.togglePlayPause(); true }
            // Clicker blank-screen button ('b' or '.' depending on model): toggle the
            // same Blank Output state as the eye button — a truly blank output
            // (PowerPoint's own 'B'), NOT Clear Display, which shows the configured
            // background instead.
            shortcuts.matches(ShortcutAction.PRESENTATION_BLANK, keyEvent) -> {
                if (presenterManager?.isLive(Presenting.PRESENTATION) == true) {
                    onFreezeToggle()
                    true
                } else false
            }
            else -> false
        }
    }
}

/** Loads what the Schedule hands the tab, publishes what it loads, and keeps the live slide in step. */
@Composable
internal fun PresentationTabScope.PresentationLoadEffects(viewModel: PresentationViewModel) {
    LaunchedEffect(selectedPresentationItem, selectedPresentationItemVersion) {
        selectedPresentationItem?.let { item ->
            val file = File(item.filePath)
            if (withContext(Dispatchers.IO) { file.exists() }) {
                viewModel.loadPresentationByPath(item.filePath, item.slideIndex)
                focusRequester.requestFocus()
            } else if (instanceLinkFetchPresentationSlideBytes != null) {
                // A mirrored schedule item's local path only exists on the primary's disk (e.g. a
                // network drive mounted differently, or not mounted at all, here) — fetch bytes over
                // Instance Link instead, same reasoning as MediaTab's instanceLinkMediaStreamUrl.
                // item.id is the schedule UUID the primary already maps to its own file-hash id
                // (CompanionServer._scheduleItemToPresentationId), populated when this exact item was
                // added to the primary's schedule — which is how it got mirrored to us in the first place.
                viewModel.loadPresentationFromRemote(
                    scheduleItemId = item.id,
                    filePath = item.filePath,
                    slideCount = item.slideCount,
                    fetchBytes = { index -> instanceLinkFetchPresentationSlideBytes(item.id, index) },
                    slideIndex = item.slideIndex,
                )
                focusRequester.requestFocus()
            }
        }
    }

    // Startup: remove slide caches for presentations not in recents or pinned
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val keepPaths = (RecentPresentationFiles.files + RecentPresentationFiles.pinned).toSet()
            PresentationViewModel.cleanupOrphanedCaches(keepPaths)
        }
    }

    // Fires on every load completion (fresh render or cache hit) — never fires O(N) times per slide
    LaunchedEffect(viewModel.loadGeneration) {
        if (viewModel.loadGeneration > 0) {
            val f = viewModel.selectedPresentation
            if (f != null && viewModel.slideFiles.isNotEmpty()) {
                val id = f.absolutePath.hashCode().toUInt().toString(16)
                onSlidesLoaded?.invoke(
                    id,
                    f.absolutePath,
                    f.nameWithoutExtension,
                    f.extension.lowercase(),
                    viewModel.slideFiles.toList(),
                    viewModel.slideNotes.toList(),
                )
            }
            // Arrow-key navigation needs the tab to hold keyboard focus. Previously only the
            // schedule-item path requested it, so decks opened via the file dialog or the
            // recents bar had dead arrow keys until the user clicked into a focusable control.
            focusRequester.requestFocus()
        }
    }
}

@Composable
internal fun PresentationTabScope.PresentationLiveEffects(viewModel: PresentationViewModel) {
    LaunchedEffect(viewModel.isPlaying, viewModel.selectedSlideIndex, viewModel.autoScrollInterval) {
        if (viewModel.isPlaying && viewModel.slideFiles.isNotEmpty()) {
            delay((viewModel.autoScrollInterval * PRESENTATION_MILLIS_PER_SECOND).toLong())
            // Auto-play steps through builds too: only when the live slide has no build step
            // left does the interval move to the next slide (same identity guard as goNext).
            val deck = viewModel.deck
            val liveStepAdvanced = deck != null && presenterManager
                ?.advancePresentationStep(deck, viewModel.selectedSlideIndex) == true
            if (!liveStepAdvanced) viewModel.nextSlide()
        }
    }

    PresentationLiveSlideEffect(viewModel, presenterManager)

    PresentationNextSlideEffect(viewModel, presenterManager)

    LaunchedEffect(viewModel.animationType, viewModel.transitionDuration) {
        presenterManager?.setAnimationType(viewModel.animationType)
        presenterManager?.setTransitionDuration(viewModel.transitionDuration.toInt())
    }
}

/**
 * Keeps a live Presentation output on the slide the viewmodel has selected.
 *
 * The Presentation tab runs this as one of its [PresentationLiveEffects]; the Hymn tab drives the
 * same [PresentationViewModel] and output and runs it on its own, so its arrow keys page the
 * projected slide rather than only the thumbnails. Nothing is pushed until a screen is actually on
 * the presentation — live, cued, or locked to it — so selecting a slide before going live stays
 * silent, and the viewmodel's play/pause, hidden-slide and animation effects remain the tab's own.
 */
@Composable
fun PresentationLiveSlideEffect(
    viewModel: PresentationViewModel,
    presenterManager: SlidesOutput?,
    /** When true, the output is driven only while [viewModel]'s own deck is what it is showing (on
     *  air or cued) -- never to take over a screen a different deck (the Presentation tab's) is on.
     *  The Hymn tab shares this output, so switching to it while a presentation plays must not push
     *  the hymn's page over it; only when the hymn itself is on air do its keys page the projection. */
    ownDeckOnly: Boolean = false,
) {
    // Trigger on the selected slide's actual file path rather than the slide-count: while a deck
    // is loaded its slides land one at a time, but only the selected slide must drive the
    // projection. Keying on the count re-fired this effect on every arrival, re-decoded the same
    // slide into a fresh bitmap and re-ran the transition, which read as a repeated flash.
    val idx = viewModel.selectedSlideIndex
    val selectedSlidePath = viewModel.slideFiles.getOrNull(idx)?.absolutePath
    LaunchedEffect(idx, selectedSlidePath) {
        val manager = presenterManager ?: return@LaunchedEffect
        val idx = viewModel.selectedSlideIndex
        val enterAtLastStep = viewModel.consumeEnteredViaPreviousSlide()
        val onPresentation = manager.showingPresentationFor(viewModel, ownDeckOnly)
        if (onPresentation && viewModel.slideFiles.isNotEmpty()) {
            // Decode the selected and the next slide in parallel: they are independent, and doing
            // them one after the other made a page turn wait for both full-resolution decodes.
            // The push order below is unchanged, so the projection still flips exactly once.
            val nextFile = viewModel.nextShownSlideIndex(idx)?.let { viewModel.slideFiles.getOrNull(it) }
            val bitmapDeferred = async(Dispatchers.IO) {
                viewModel.slideFiles.getOrNull(idx)?.let { f ->
                    try {
                        org.jetbrains.skia.Image.makeFromEncoded(f.readBytes()).toComposeImageBitmap()
                    } catch (_: Exception) {
                        null
                    }
                }
            }
            val nextBitmapDeferred = async(Dispatchers.IO) {
                nextFile?.let { f ->
                    try {
                        org.jetbrains.skia.Image.makeFromEncoded(f.readBytes()).toComposeImageBitmap()
                    } catch (_: Exception) {
                        null
                    }
                }
            }
            val bitmap = bitmapDeferred.await()
            val nextBitmap = nextBitmapDeferred.await()
            manager.setLiveSlide(viewModel.selectedPresentation?.name, idx)
            manager.setSelectedSlide(bitmap)
            manager.setNextSlide(nextBitmap)
            manager.setPresenterNotes(viewModel.slideNotes.getOrElse(idx) { "" })
            // Animated playback: point the player at the new slide (no-op → static path
            // when the slide has no timeline or the deck is remote/unparsed).
            viewModel.deck?.let { manager.presentationShowSlide(it, idx, enterAtLastStep) }
                ?: manager.clearPresentationPlayback()
        }
    }
}

/**
 * Hiding or showing a slide changes which one comes next, so the next slide is refreshed -- and
 * only that. Re-pushing the live slide here restarted its transition, which read as a flash, so
 * this effect deliberately leaves the displayed slide alone.
 *
 * The Presentation tab runs this with its other live effects; the Hymn tab runs it beside
 * [PresentationLiveSlideEffect], since hiding slides is offered there too.
 */
@Composable
fun PresentationNextSlideEffect(
    viewModel: PresentationViewModel,
    presenterManager: SlidesOutput?,
    /** Same gate as [PresentationLiveSlideEffect]: while true, only this deck's own projection is
     *  refreshed, so a tab sharing the output (the Hymn tab) doesn't overwrite another deck's next
     *  slide. */
    ownDeckOnly: Boolean = false,
) {
    LaunchedEffect(viewModel.hiddenSlides) {
        val manager = presenterManager ?: return@LaunchedEffect
        val onPresentation = manager.showingPresentationFor(viewModel, ownDeckOnly)
        if (!onPresentation) return@LaunchedEffect
        val nextFile = viewModel.nextShownSlideIndex()?.let { viewModel.slideFiles.getOrNull(it) }
        val nextBitmap = nextFile?.let { f ->
            withContext(Dispatchers.IO) {
                try {
                    org.jetbrains.skia.Image.makeFromEncoded(f.readBytes()).toComposeImageBitmap()
                } catch (_: Exception) {
                    null
                }
            }
        }
        manager.setNextSlide(nextBitmap)
    }
}

/**
 * Whether [this] is showing a presentation the tab may drive -- the gate both live-slide effects
 * check before pushing.
 *
 * The deck on air must be the one [viewModel] holds, or be cued on Preview, or a screen must be
 * locked to a presentation. It is deliberately **not** "any presentation is live": the Hymn tab
 * plays a hymn as a presentation too, so a tab whose own deck is not the one on air -- the
 * Presentation tab with a different deck opened while a hymn plays, or the Hymn tab while a deck
 * plays -- must stay silent rather than overwrite the live screen. A deck only takes over on an
 * explicit Enter, double-click or Go Live ([goLive]), never merely because it was opened.
 *
 * [ownDeckOnly] narrows this further for the Hymn tab: a screen locked to a presentation is not its
 * to drive, so switching to the Hymn tab never replaces a locked deck's screen.
 */
internal fun SlidesOutput.showingPresentationFor(
    viewModel: PresentationViewModel,
    ownDeckOnly: Boolean,
): Boolean {
    val ownDeckOnAir = slideOnAir?.first == viewModel.selectedPresentation?.name
    val lockedToPresentation =
        screenLocks.value.values.any { it == Presenting.PRESENTATION }
    return when {
        ownDeckOnAir || presentationCued -> true
        ownDeckOnly -> false
        else -> lockedToPresentation
    }
}
