package org.churchpresenter.audiorecorder

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import org.churchpresenter.audiorecorder.engine.WaveformStyle
import org.churchpresenter.strings.generated.resources.Res
import org.churchpresenter.strings.generated.resources.recorder_level_left
import org.churchpresenter.strings.generated.resources.recorder_level_right
import org.jetbrains.compose.resources.stringResource

// These live in their own file so AudioRecorderTab stays at a size detekt accepts: the level strip
// is a small self-contained display (two meters over the waveform), not part of the tab's layout.

private val METER_GREEN = Color(0xFF4CAF50)
private val METER_YELLOW = Color(0xFFFFC107)
private val METER_RED = Color(0xFFF44336)
private val METER_TRACK = Color(0xFF000000).copy(alpha = 0.18f)
private const val METER_YELLOW_AT = 0.78f
private const val METER_RED_AT = 0.92f
private const val METER_GAP_RATIO = 0.22f
private const val METER_MIN_SEGMENTS = 16
private const val METER_MAX_SEGMENTS = 48

/** The vertical distance between the top of one LED block and the next, in dp. */
private val METER_SEGMENT_PITCH = 3.dp

private val WAVE_GREEN = Color(0xFF4CAF50)
private val WAVE_TRACK = Color(0xFF2E7D32).copy(alpha = 0.25f)
private const val MIN_WAVE_HALF_HEIGHT = 1.5f

// A short voice-like burst so the style picker's thumbnails look like a real recording.
private val WAVEFORM_PREVIEW_LEVELS = listOf(
    0.20f, 0.45f, 0.80f, 0.50f, 0.30f, 0.15f, 0.60f, 0.90f, 0.70f, 0.40f,
    0.25f, 0.10f, 0.50f, 0.75f, 0.55f, 0.30f, 0.80f, 0.95f, 0.60f, 0.35f,
    0.20f, 0.40f, 0.70f, 0.50f,
)

/**
 * The recording level strip: two vertical LED meters beside the scrolling waveform, like a mixer's
 * channel meters. Each meter's blocks climb with the per-channel peak-hold level and turn
 * yellow/red near full scale, so a loud input is visible before it clips; the waveform to the right
 * scrolls left as recording proceeds.
 */
@Suppress("FunctionNaming")
@Composable
internal fun RecordingLevelDisplay(
    left: Float,
    right: Float,
    leftPeakHold: Float,
    rightPeakHold: Float,
    levels: List<Float>,
    style: WaveformStyle,
    modifier: Modifier = Modifier,
) {
    // Two vertical channel meters on the left (a mixer's channel meters) beside the scrolling
    // waveform, so the level reads up-and-down instead of across.
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        VerticalLevelMeter(
            stringResource(Res.string.recorder_level_left), left, leftPeakHold,
        )
        Spacer(Modifier.width(10.dp))
        VerticalLevelMeter(
            stringResource(Res.string.recorder_level_right), right, rightPeakHold,
        )
        Spacer(Modifier.width(12.dp))
        RecordingWaveform(levels, style, Modifier.weight(1f).height(48.dp))
    }
}

/**
 * One channel's meter: a small L/R label and a vertical segmented bar that climbs with the level,
 * with a thin peak-hold marker line at the loudest recent level (see [LevelMeterBar]).
 */
@Suppress("FunctionNaming")
@Composable
private fun VerticalLevelMeter(
    label: String,
    level: Float,
    peakHold: Float,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(14.dp))
        Spacer(Modifier.width(4.dp))
        LevelMeterBar(level, peakHold, Modifier.width(14.dp).height(48.dp))
    }
}

/**
 * A vertical LED meter: discrete blocks stacked bottom to top, green/yellow/red by how near full
 * scale they are, so the bar climbs as the level rises like a mixer's channel meter. A 2px marker
 * line sits at [peakHold], the Audacity-style recent-peak marker that keeps the loudest recent
 * moment visible after the bar itself has fallen.
 */
@Suppress("FunctionNaming")
@Composable
internal fun LevelMeterBar(level: Float, peakHold: Float, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val lvl = level.coerceIn(0f, 1f)
        val count = (size.height / METER_SEGMENT_PITCH.toPx()).toInt()
            .coerceIn(METER_MIN_SEGMENTS, METER_MAX_SEGMENTS)
        val step = size.height / count
        val segmentHeight = (step - step * METER_GAP_RATIO).coerceAtLeast(1f)
        val lit = (lvl * count).roundToInt().coerceIn(0, count)
        val radius = CornerRadius(segmentHeight / 2f, segmentHeight / 2f)
        for (i in 0 until count) {
            // i = 0 is the bottom (quiet, green) and count-1 the top (loud, red): the bar climbs.
            val y = size.height - (i + 1) * step
            val color = if (i < lit) segmentColor(i, count) else METER_TRACK
            drawRoundRect(
                color = color,
                topLeft = Offset(0f, y),
                size = Size(size.width, segmentHeight),
                cornerRadius = radius,
            )
        }
        // The peak-hold marker: a thin horizontal line at the recent peak, over the bar. It uses
        // the segment colour at its own height so a hot peak reads red and a cool one green.
        val hold = peakHold.coerceIn(0f, 1f)
        if (hold > 0f) {
            val y = (size.height - hold * size.height).coerceIn(0f, size.height - 1f)
            val markerIndex = (hold * count).roundToInt().coerceIn(0, count - 1)
            drawLine(
                color = segmentColor(markerIndex, count),
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 2f,
            )
        }
    }
}

/** The colour of a lit segment: the last blocks go yellow, then red, so clipping reads at a glance. */
private fun segmentColor(index: Int, count: Int): Color {
    val position = index / (count - 1).coerceAtLeast(1).toFloat()
    return when {
        position >= METER_RED_AT -> METER_RED
        position >= METER_YELLOW_AT -> METER_YELLOW
        else -> METER_GREEN
    }
}

/**
 * The waveform, in the chosen [style]. Each sample is drawn at a fixed slot width, newest on the
 * right, so the strip scrolls left as recording proceeds instead of re-scaling into thinner bars.
 * Public so the main window's floating level indicator can draw the same waveform the operator
 * picked in the config dialog ([style]), in the same [color] the strip uses.
 */
@Suppress("FunctionNaming")
@Composable
fun RecordingWaveform(
    levels: List<Float>,
    style: WaveformStyle,
    modifier: Modifier = Modifier,
    color: Color = WAVE_GREEN,
    showTrack: Boolean = true,
    slots: Int = AudioRecorderViewModel.WAVEFORM_SAMPLES,
    /**
     * Pad leading slots so the strip fills from the right (newest flush to the edge) even before the
     * buffer is full.
     */
    fillFromRight: Boolean = false,
) {
    Canvas(modifier = modifier) {
        if (showTrack) drawWaveformTrack()
        if (levels.isEmpty()) return@Canvas
        val shown = levels.takeLast(slots)
        val padded = if (fillFromRight && shown.size < slots) {
            List(slots - shown.size) { 0f } + shown
        } else {
            shown
        }
        drawWaveform(padded, style, slotWidth = size.width / slots, color = color)
    }
}

/** A small thumbnail of [style], used by the style picker so the choices are visible at a glance. */
@Suppress("FunctionNaming")
@Composable
internal fun WaveformPreview(style: WaveformStyle, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        drawWaveformTrack()
        val levels = WAVEFORM_PREVIEW_LEVELS
        drawWaveform(levels, style, slotWidth = size.width / levels.size, color = WAVE_GREEN)
    }
}

/** The faint centre line shared by the live waveform and the previews. */
private fun DrawScope.drawWaveformTrack() {
    val mid = size.height / 2f
    drawLine(
        color = WAVE_TRACK,
        start = Offset(0f, mid),
        end = Offset(size.width, mid),
        strokeWidth = 2f,
    )
}

/** Draws the sample strip in [style], one sample per [slotWidth], mirrored around the centre. */
private fun DrawScope.drawWaveform(levels: List<Float>, style: WaveformStyle, slotWidth: Float, color: Color) {
    val mid = size.height / 2f
    val xAt = { index: Int -> index * slotWidth + slotWidth / 2f }
    val halfHeightAt = { index: Int ->
        (size.height * levels[index].coerceIn(0f, 1f) / 2f).coerceAtLeast(MIN_WAVE_HALF_HEIGHT)
    }
    when (style) {
        WaveformStyle.BARS -> {
            // Leave less space than the bar's own width: a wide gap makes the ticks read as isolated
            // dots, while 70% bars with 30% gaps read as a connected waveform. The gap scales with
            // the slot (no fixed pixel cap).
            val gap = slotWidth * 0.3f
            val barWidth = (slotWidth - gap).coerceAtLeast(1f)
            levels.indices.forEach { index ->
                val halfHeight = halfHeightAt(index)
                val x = xAt(index)
                drawLine(
                    color = color,
                    start = Offset(x, mid - halfHeight),
                    end = Offset(x, mid + halfHeight),
                    strokeWidth = barWidth,
                    cap = StrokeCap.Round,
                )
            }
        }
        WaveformStyle.SOLID -> {
            // A filled, symmetric waveform: the top envelope left-to-right, then the bottom
            // envelope right-to-left, closed into one shape (an audio editor's solid view). A
            // vertical gradient keeps the centre line solid and fades the loud extremes slightly,
            // so the fill reads as one body instead of a flat slab.
            val edge = color.copy(alpha = 0.55f)
            val path = Path()
            levels.indices.forEach { index ->
                val x = xAt(index)
                val y = mid - halfHeightAt(index)
                if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            for (index in levels.indices.reversed()) {
                path.lineTo(xAt(index), mid + halfHeightAt(index))
            }
            path.close()
            val fill = Brush.verticalGradient(
                colors = listOf(edge, color, edge),
                startY = 0f,
                endY = size.height,
            )
            drawPath(path, brush = fill)
        }
        WaveformStyle.THIN -> {
            // A thin outline along the waveform's envelope, mirrored around the centre line.
            val path = Path()
            levels.indices.forEach { index ->
                val x = xAt(index)
                val y = mid - halfHeightAt(index)
                if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            for (index in levels.indices.reversed()) {
                path.lineTo(xAt(index), mid + halfHeightAt(index))
            }
            drawPath(
                path,
                color = color,
                style = Stroke(width = 2f, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }
}
