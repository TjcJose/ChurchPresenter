package org.churchpresenter.liveoutput

import org.churchpresenter.liveshow.Layer
import org.churchpresenter.sharedui.models.Presenting

/**
 * The presentation held under whatever covers it: the slide identity, the bitmaps and visual fields
 * the outputs draw, and its animated player with the build step it had reached. Other content can
 * cover a presentation more than once; only the first one is held, and the next Clear brings it back.
 */
internal class PresentationRestoreState(
    private val manager: PresenterManager,
    private val context: PresenterContext,
    private val slides: LiveSlidesState,
    private val playback: PresentationPlaybackState,
) {
    /** Whether Clear restores a covered presentation instead of blanking the display. */
    var enabled: Boolean = true
        set(value) {
            field = value
            if (!value) drop()
        }

    /** The presentation under other content, if any. */
    internal var suspended: SuspendedPresentation? = null
        private set

    /**
     * Whether the next Clear brings a presentation back instead of blanking the display. Clear uses
     * this before it fades anything: fading the covering content first would leave a black gap where
     * the restored slide should appear.
     */
    internal fun willRestoreOnClear(): Boolean = enabled && (suspended != null || overlaysRemain())

    /**
     * Holds the live presentation before the covering content overwrites its fields and player. The
     * player is parked rather than closed: its build step is part of what the next Clear restores.
     */
    fun suspend() {
        // A second cover must not replace the presentation held under the first with an
        // intermediate picture or deck that was only passing through.
        if (suspended != null) return
        if (!enabled || context.slideMode.value != Presenting.PRESENTATION) return
        suspended = SuspendedPresentation(
            slide = slides.liveSlide.value,
            selectedSlide = manager.selectedSlide.value,
            displayedSlide = manager.displayedSlide.value,
            previousDisplayedSlide = manager.previousDisplayedSlide.value,
            nextSlide = manager.nextSlide.value,
            presenterNotes = manager.presenterNotes.value,
            slideTransitionAlpha = manager.slideTransitionAlpha.value,
            slideSlideOffset = manager.slideSlideOffset.value,
            slideFrozen = manager.slideFrozen.value,
            animationType = manager.animationType.value,
            frame = manager.presentationFrame.value,
        )
        playback.suspendPlayback()
        slides.clearLiveSlide()
    }

    /**
     * [suspend] for another item's slide taking over within PRESENTATION mode -- a hymn folder, or
     * a different deck. [newFileName] is the incoming item's identity, so returning to the
     * presentation held under the first cover drops the stale hold: it is live again, and the next
     * cover must re-capture the current state (and park the fresh player) rather than leaving the
     * re-created player running over the covering content.
     */
    fun suspendForNewSlide(newFileName: String?) {
        if (!enabled || context.slideMode.value != Presenting.PRESENTATION) return
        if (suspended?.slide?.fileName == newFileName) {
            drop()
            return
        }
        suspend()
    }

    /** Lets go of a held presentation, e.g. when the display is blacked or the setting is turned off. */
    fun drop() {
        suspended = null
        playback.discardSuspendedPlayback()
    }

    /**
     * Brings the covered presentation back, or takes the overlays off a presentation still live
     * underneath. False means there is nothing to restore and the caller should clear the display.
     */
    fun restore(): Boolean {
        if (!willRestoreOnClear()) return false
        val held = suspended
        if (held != null) {
            suspended = null
            slides.clearLiveSlide()
            // Put every visible field back before the mode changes, so no output can compose a
            // presentation frame with the covering content's slide or an empty player frame.
            playback.resumeSuspended(held.frame)
            manager.setAnimationType(held.animationType)
            manager.setSelectedSlide(held.selectedSlide)
            manager.setDisplayedSlide(held.displayedSlide)
            manager.setPreviousDisplayedSlide(held.previousDisplayedSlide)
            manager.setNextSlide(held.nextSlide)
            manager.setPresenterNotes(held.presenterNotes)
            manager.setSlideTransitionAlpha(held.slideTransitionAlpha)
            manager.setSlideSlideOffset(held.slideSlideOffset)
            manager.setSlideFrozen(held.slideFrozen)
            held.slide?.let { manager.setLiveSlide(it.fileName, it.index) }
            manager.setPresentingMode(Presenting.PRESENTATION)
            return true
        }
        // One Clear takes down overlays over a presentation; the next one blacks the display.
        if (overlaysRemain()) {
            manager.setPresentingMode(Presenting.PRESENTATION)
            return true
        }
        return false
    }

    private fun overlaysRemain(): Boolean {
        if (context.slideMode.value != Presenting.PRESENTATION) return false
        if (manager.overlays.value.isNotEmpty()) return true
        return manager.liveShow.program.value.keys.any { it == Layer.MESSAGES || it == Layer.PROPS }
    }
}
