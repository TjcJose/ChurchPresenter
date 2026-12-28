package org.churchpresenter.app.churchpresenter

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.churchpresenter.audiorecorder.engine.RecorderState
import org.churchpresenter.strings.generated.resources.Res
import org.churchpresenter.strings.generated.resources.recorder_level_indicator
import org.jetbrains.compose.resources.stringResource

// A small floating button in the main window's corner, like Wick's lamp, that draws the live
// recording level as a scrolling bar chart so the operator can see at a glance that audio is being
// captured (and how loudly) without opening the Recording tab. It appears only while a recording is
// in progress (or paused); otherwise it stays out of the way.

private val INDICATOR_RECORDING = Color(0xFFE53935)
private val INDICATOR_PAUSED = Color(0xFFF9A825)
private val INDICATOR_IDLE = Color(0xFF9E9E9E)
private val INDICATOR_BAR_GREEN = Color(0xFF4CAF50)
private val INDICATOR_BAR_TRACK = Color(0xFF000000).copy(alpha = 0.15f)

private val INDICATOR_SHAPE = RoundedCornerShape(16.dp)
private val INDICATOR_SIZE = 56.dp
private val INDICATOR_SHADOW = 8.dp
private val INDICATOR_BORDER = 2.dp
private val INDICATOR_PADDING = 10.dp
private const val INDICATOR_BG_ALPHA = 0.92f
private const val INDICATOR_PULSE_ALPHA = 0.55f
private const val INDICATOR_PULSE_MS = 700
private const val INDICATOR_PAUSED_BAR_ALPHA = 0.45f
private const val INDICATOR_BARS = 14
private const val INDICATOR_BAR_GAP_RATIO = 0.30f
private const val INDICATOR_MIN_BAR = 0.06f
private const val INDICATOR_RED_AT = 0.92f
private const val INDICATOR_AMBER_AT = 0.78f

/**
 * A floating recording-level indicator: a small rounded button with a live bar chart inside. It
 * draws the rolling [levels] as vertical bars, newest on the right, so the strip scrolls left while
 * recording. The border and the bar colour change with [state] (red while recording, amber while
 * paused), and the whole thing pulses while recording so it reads as "live" even at a distance.
 */
@Composable
internal fun RecordingLevelIndicator(
    state: RecorderState,
    levels: List<Float>,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {},
) {
    val recording = state is RecorderState.Recording
    val paused = state is RecorderState.Paused

    val accent = when {
        recording -> INDICATOR_RECORDING
        paused -> INDICATOR_PAUSED
        else -> INDICATOR_IDLE
    }

    // A gentle pulse while recording: the button breathes so a glance from across the room reads it.
    // The transition is always composed (Compose forbids conditional calls); its value is only read
    // while recording, so an idle or paused button is steady.
    val pulseTransition = rememberInfiniteTransition(label = "recLevelPulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = INDICATOR_PULSE_ALPHA,
        animationSpec = infiniteRepeatable(tween(INDICATOR_PULSE_MS), RepeatMode.Reverse),
        label = "recLevelPulseAlpha",
    )
    val pulse = if (recording) pulseAlpha else 1f
    val label = stringResource(Res.string.recorder_level_indicator)

    Box(
        modifier = modifier
            .size(INDICATOR_SIZE)
            .shadow(INDICATOR_SHADOW, INDICATOR_SHAPE)
            .background(
                MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = INDICATOR_BG_ALPHA),
                INDICATOR_SHAPE,
            )
            .border(INDICATOR_BORDER, accent.copy(alpha = pulse), INDICATOR_SHAPE)
            .clickable(onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        BarChart(levels, recording, paused, Modifier.fillMaxSize().padding(INDICATOR_PADDING))
    }
}

/** The live bar chart: [INDICATOR_BARS] vertical bars from the rolling [levels], newest on the right. */
@Composable
private fun BarChart(
    levels: List<Float>,
    recording: Boolean,
    paused: Boolean,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val count = INDICATOR_BARS
        val slot = size.width / count
        val gap = slot * INDICATOR_BAR_GAP_RATIO
        val barWidth = (slot - gap).coerceAtLeast(1f)
        val radius = CornerRadius(barWidth / 2f, barWidth / 2f)
        // Newest samples on the right: show the last [count] levels, oldest at the left edge.
        val shown = levels.takeLast(count)
        for (i in 0 until count) {
            val index = shown.size - count + i
            val level = if (index >= 0) shown[index].coerceIn(0f, 1f) else 0f
            val height = (size.height * level).coerceAtLeast(size.height * INDICATOR_MIN_BAR)
            val x = i * slot + gap / 2f
            val y = size.height - height
            val color = when {
                !recording && !paused -> INDICATOR_BAR_TRACK
                paused -> INDICATOR_BAR_GREEN.copy(alpha = INDICATOR_PAUSED_BAR_ALPHA)
                else -> barColor(level)
            }
            drawRoundRect(color, Offset(x, y), Size(barWidth, height), cornerRadius = radius)
        }
    }
}

/** The bar colour by how hot the sample is: green low, amber mid, red near full scale. */
private fun DrawScope.barColor(level: Float): Color = when {
    level >= INDICATOR_RED_AT -> INDICATOR_RECORDING
    level >= INDICATOR_AMBER_AT -> INDICATOR_PAUSED
    else -> INDICATOR_BAR_GREEN
}

/** Whether the indicator should be shown at all: only while a recording is in progress or paused. */
internal fun shouldShowRecordingIndicator(state: RecorderState): Boolean =
    state is RecorderState.Recording || state is RecorderState.Paused

/**
 * The floating indicator, gated: composed only while a recording is in progress or paused, so the
 * operator can see the live level without opening the Recording tab. Clicking it opens that tab.
 */
@Composable
internal fun RecordingLevelIndicatorOverlay(
    state: RecorderState,
    levels: List<Float>,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {},
) {
    if (shouldShowRecordingIndicator(state)) {
        RecordingLevelIndicator(state = state, levels = levels, modifier = modifier, onClick = onClick)
    }
}
