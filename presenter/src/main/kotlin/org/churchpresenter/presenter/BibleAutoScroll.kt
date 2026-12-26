package org.churchpresenter.presenter

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import org.churchpresenter.core.models.bible.BibleScrollOverride
import org.churchpresenter.core.models.bible.BibleScrollPhase
import kotlinx.coroutines.isActive
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.max

/**
 * Auto-scrolls overflowing Bible content upward (reading style) and stops when the last line is
 * fully visible. Driven by settings (delay/speed) and manual [override]. Speed changes apply live
 * because the frame loop recomputes the duration from the current speed on every pass.
 *
 * The moving content is measured with `wrapContentHeight(unbounded = true)` -- the same pattern
 * `SlideAcross` uses -- so a range taller than the viewport reports its real height and the
 * difference becomes the scroll travel, instead of being clamped to the viewport and collapsing
 * the scroll to zero.
 */
@Composable
internal fun BibleAutoScrollBox(
    enabled: Boolean,
    delaySeconds: Int,
    speedSecondsPerScreen: Int,
    override: BibleScrollOverride,
    onOverrideChange: (BibleScrollOverride) -> Unit,
    onPhaseChange: (BibleScrollPhase) -> Unit,
    contentKey: Any?,
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.TopCenter,
    /** Whether the range scrolls on its own. When false the box is still scrollable -- the operator
     *  drives it with the up/down buttons -- but it never starts moving by itself. This is what
     *  turning auto-scroll off means now: keep the configured font size and scroll by hand, rather
     *  than shrink the verse to fit. */
    autoPlay: Boolean = true,
    content: @Composable () -> Unit,
) {
    var viewportHeight by remember { mutableIntStateOf(0) }
    var contentHeight by remember { mutableIntStateOf(0) }
    val maxOffset = max(0, contentHeight - viewportHeight).toFloat()
    val canScroll = enabled && maxOffset > 1f && viewportHeight > 0

    val offset = remember { Animatable(0f) }
    var playing by remember { mutableStateOf(false) }
    var paused by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }

    val currentOnOverride by rememberUpdatedState(onOverrideChange)
    val currentOnPhase by rememberUpdatedState(onPhaseChange)
    val currentSpeed by rememberUpdatedState(speedSecondsPerScreen.coerceAtLeast(1))
    val currentDelay by rememberUpdatedState(delaySeconds.coerceAtLeast(0))
    val currentCanScroll by rememberUpdatedState(canScroll)
    val currentMaxOffset by rememberUpdatedState(maxOffset)

    // Reset when content changes (new verse/range) or scrolling becomes impossible.
    LaunchedEffect(contentKey) {
        playing = false
        paused = false
        finished = false
        offset.snapTo(0f)
    }
    LaunchedEffect(canScroll) {
        if (!canScroll) {
            playing = false
            paused = false
            finished = false
            offset.snapTo(0f)
        } else if (offset.value > maxOffset) {
            offset.snapTo(maxOffset)
        }
    }

    // Manual overrides from the operator.
    LaunchedEffect(override) {
        when (override) {
            BibleScrollOverride.AUTO -> { /* follow auto rules */ }
            BibleScrollOverride.PLAY_NOW -> {
                if (finished) {
                    offset.snapTo(0f)
                    finished = false
                }
                paused = false
                playing = true
            }
            BibleScrollOverride.PAUSED -> paused = true
            BibleScrollOverride.TOP -> {
                paused = false
                playing = false
                finished = false
                offset.snapTo(0f)
                currentOnOverride(BibleScrollOverride.AUTO)
            }
            BibleScrollOverride.UP, BibleScrollOverride.DOWN -> {
                paused = true
                playing = false
                val step = (viewportHeight.toFloat() * 0.15f).coerceAtLeast(48f)
                val delta = if (override == BibleScrollOverride.UP) -step else step
                val target = (offset.value + delta).coerceIn(0f, currentMaxOffset)
                offset.animateTo(target)
                finished = target >= currentMaxOffset - 1f && currentMaxOffset > 1f
                currentOnOverride(BibleScrollOverride.PAUSED)
            }
        }
    }

    // Report the phase so the control UI can label the button.
    var lastReported by remember { mutableStateOf(BibleScrollPhase.IDLE) }
    LaunchedEffect(canScroll, playing, paused, finished, offset.value) {
        val phase = when {
            !currentCanScroll -> BibleScrollPhase.IDLE
            paused -> BibleScrollPhase.PAUSED
            finished -> BibleScrollPhase.ENDED
            playing -> BibleScrollPhase.SCROLLING
            else -> BibleScrollPhase.WAITING
        }
        if (phase != lastReported) {
            lastReported = phase
            currentOnPhase(phase)
        }
    }

    // Auto / play loop. Restarts on any state change; delay only applies to the first auto start.
    LaunchedEffect(contentKey, canScroll, override, playing, paused, finished) {
        if (!canScroll) return@LaunchedEffect
        if (paused) return@LaunchedEffect
        if (finished && offset.value >= maxOffset - 1f) return@LaunchedEffect

        if (override == BibleScrollOverride.AUTO && !playing && offset.value <= 0.5f) {
            // Auto-scroll off: the range is still scrollable, but only by hand -- the up/down and
            // play buttons drive it. Never start moving on its own.
            if (!autoPlay) return@LaunchedEffect
            val delayMs = currentDelay * 1000L
            if (delayMs > 0) delay(delayMs)
            playing = true
            return@LaunchedEffect
        }

        while (isActive && !paused) {
            val target = currentMaxOffset
            val remaining = target - offset.value
            if (remaining <= 0.5f) {
                offset.snapTo(target)
                finished = true
                playing = false
                break
            }
            val speedPxPerSec = (viewportHeight.toFloat() / currentSpeed.toFloat()).coerceAtLeast(1f)
            val durationMs = ((remaining / speedPxPerSec) * 1000f).toInt().coerceAtLeast(16)
            val start = offset.value
            val startNanos = withFrameNanos { it }
            while (isActive && !paused) {
                val nowNanos = withFrameNanos { it }
                val elapsedMs = (nowNanos - startNanos) / 1_000_000f
                val progress = (elapsedMs / durationMs.toFloat()).coerceIn(0f, 1f)
                val next = start + (target - start) * progress
                offset.snapTo(next.coerceAtMost(target))
                if (progress >= 1f || offset.value >= target - 0.5f) {
                    offset.snapTo(target)
                    finished = true
                    playing = false
                    break
                }
                // A speed change re-computes the duration; restart the pass on the next frame.
                val nowSpeedPx = (viewportHeight.toFloat() / currentSpeed.toFloat()).coerceAtLeast(1f)
                val expected = ((target - start) / nowSpeedPx * 1000f).toInt().coerceAtLeast(16)
                if (abs(expected - durationMs) > 100) break
            }
        }
    }

    // The viewport is fixed to the available size and clips. It never grows to the content size,
    // because a taller-than-viewport container gets centered by its parent and pushes verse 1 above
    // the visible area.
    //
    // The moving block is always placed at the viewport's top-start and shifted only by -offset.
    // It is laid out at the VIEWPORT height (never the content height) so no parent can center an
    // oversized block; the real content is measured unbounded inside it and may overflow, which the
    // viewport clips. maxOffset = contentHeight - viewportHeight.
    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { viewportHeight = it.height },
        contentAlignment = Alignment.TopStart,
    ) {
        if (enabled) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .layout { measurable, constraints ->
                        val placeable = measurable.measure(
                            constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity),
                        )
                        val vp = if (constraints.maxHeight == Constraints.Infinity) viewportHeight else constraints.maxHeight
                        val reportedH = if (vp > 0) vp else placeable.height
                        val contentH = placeable.height
                        // Overflow: pin to top so verse 1 starts at the viewport top. Fits: center.
                        val top = if (contentH <= reportedH) ((reportedH - contentH) / 2) else 0
                        layout(constraints.maxWidth, reportedH) {
                            placeable.place(0, top)
                        }
                    }
                    .graphicsLayer { translationY = -offset.value },
            ) {
                // Measure real content height (unbounded) for scroll range.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .wrapContentHeight(unbounded = true)
                        .onSizeChanged { contentHeight = it.height },
                    contentAlignment = Alignment.TopCenter,
                ) {
                    content()
                }
            }
        } else {
            // Lower third / auto-scroll off: keep the ordinary bounded layout untouched.
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = contentAlignment) {
                content()
            }
        }
    }
}
