package org.churchpresenter.app.churchpresenter

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.churchpresenter.audiorecorder.RecordingWaveform
import org.churchpresenter.audiorecorder.engine.RecorderState
import org.churchpresenter.audiorecorder.engine.WaveformStyle
import org.churchpresenter.strings.generated.resources.Res
import org.churchpresenter.strings.generated.resources.recorder_level_indicator
import org.jetbrains.compose.resources.stringResource

// A small floating level "screen" in the main window's corner: a dark disc (the recording level's
// own body, deliberately not the Wick lamp's green) that draws the live level as a waveform so the
// operator can see at a glance that audio is being captured (and how loudly) without opening the
// Recording tab. Clicking it opens that tab.

// The dark disc: a subtle top-lit gradient so it reads as a round meter rather than a flat button.
private val INDICATOR_BG_TOP = Color(0xFF2E333B)
private val INDICATOR_BG_BOTTOM = Color(0xFF1F232A)
private val INDICATOR_BORDER = Color(0xFFFFFFFF).copy(alpha = 0.18f)

// The waveform colour follows the recorder: green while live, amber while paused, faint while idle.
private val INDICATOR_WAVE_RECORDING = Color(0xFF4CAF50)
private val INDICATOR_WAVE_PAUSED = Color(0xFFFFC107)
private val INDICATOR_WAVE_IDLE = Color(0xFFFFFFFF).copy(alpha = 0.4f)

private val INDICATOR_SIZE = 60.dp // the same round footprint as Wick's lamp
private val INDICATOR_SHADOW = 8.dp
private val INDICATOR_PADDING = 12.dp

// A small window keeps the bars readable at the indicator's size: 200 slots would merge into a
// single blob on a 36dp strip, so it shows the last few moments instead.
private const val INDICATOR_SLOTS = 24

/**
 * A floating recording-level indicator: a round dark disc the same size as Wick's lamp, with the
 * live level drawn inside in the waveform [style] the operator picked in the config dialog — newest
 * samples on the right, so the strip scrolls left while recording. The waveform colour reads the
 * recorder's state: green while live, amber while paused, faint while idle; the whole thing is a
 * calm neutral button (no red, no Wick green) so it sits beside the lamp without fighting it.
 */
@Composable
internal fun RecordingLevelIndicator(
    state: RecorderState,
    levels: List<Float>,
    style: WaveformStyle,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {},
) {
    val waveColor = when {
        state is RecorderState.Recording -> INDICATOR_WAVE_RECORDING
        state is RecorderState.Paused -> INDICATOR_WAVE_PAUSED
        else -> INDICATOR_WAVE_IDLE
    }
    val label = stringResource(Res.string.recorder_level_indicator)

    Box(
        modifier = modifier
            .size(INDICATOR_SIZE)
            .shadow(INDICATOR_SHADOW, CircleShape)
            .clip(CircleShape)
            .drawBehind {
                drawCircle(
                    Brush.verticalGradient(
                        colors = listOf(INDICATOR_BG_TOP, INDICATOR_BG_BOTTOM),
                        startY = 0f,
                        endY = size.height,
                    ),
                )
            }
            .border(1.dp, INDICATOR_BORDER, CircleShape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.fillMaxSize().padding(INDICATOR_PADDING)) {
            // A faint centre line even when idle, so the disc reads as a level strip at rest rather
            // than an empty button. It stays under the live waveform once the level arrives.
            Canvas(Modifier.fillMaxSize()) {
                val mid = size.height / 2f
                drawLine(
                    color = waveColor.copy(alpha = 0.35f),
                    start = Offset(0f, mid),
                    end = Offset(size.width, mid),
                    strokeWidth = 2f,
                )
            }
            RecordingWaveform(
                levels = levels,
                style = style,
                color = waveColor,
                showTrack = false,
                slots = INDICATOR_SLOTS,
                fillFromRight = true,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** Whether the indicator should be shown: always (the config switch) or only while recording/paused. */
internal fun shouldShowRecordingIndicator(state: RecorderState, always: Boolean): Boolean =
    always || state is RecorderState.Recording || state is RecorderState.Paused

/**
 * The floating indicator, gated: composed only while a recording is in progress or paused — or
 * always, if the operator turned on the config's "show always" switch — so it is available without
 * opening the Recording tab. Clicking it opens that tab.
 */
@Composable
internal fun RecordingLevelIndicatorOverlay(
    state: RecorderState,
    levels: List<Float>,
    style: WaveformStyle,
    always: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {},
) {
    if (shouldShowRecordingIndicator(state, always)) {
        RecordingLevelIndicator(
            state = state,
            levels = levels,
            style = style,
            modifier = modifier,
            onClick = onClick,
        )
    }
}
