package org.churchpresenter.liveoutput

import androidx.compose.ui.graphics.ImageBitmap
import org.churchpresenter.core.models.presentation.AnimationType
import org.churchpresenter.slides.presenter.PresentationFrame

/**
 * What a presentation needs to come back exactly as it was covered: the slide identity, every bitmap
 * and visual field the outputs draw, and the last animated frame. The player itself is held beside
 * this in [PresentationPlaybackState], so its build step is not replayed on return.
 */
internal data class SuspendedPresentation(
    val slide: LiveSlide?,
    val selectedSlide: ImageBitmap?,
    val displayedSlide: ImageBitmap?,
    val previousDisplayedSlide: ImageBitmap?,
    val nextSlide: ImageBitmap?,
    val presenterNotes: String,
    val slideTransitionAlpha: Float,
    val slideSlideOffset: Float,
    val slideFrozen: Boolean,
    val animationType: AnimationType,
    val frame: PresentationFrame?,
)
