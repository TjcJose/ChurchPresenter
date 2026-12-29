package org.churchpresenter.audiorecorder

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import org.churchpresenter.audiorecorder.engine.AudioFormat
import org.churchpresenter.audiorecorder.engine.AudioInputDevice
import org.churchpresenter.audiorecorder.engine.AudioSource
import org.churchpresenter.audiorecorder.engine.WaveformStyle
import org.churchpresenter.strings.generated.resources.Res
import org.churchpresenter.strings.generated.resources.cancel
import org.churchpresenter.strings.generated.resources.close
import org.churchpresenter.strings.generated.resources.recorder_bitrate
import org.churchpresenter.strings.generated.resources.recorder_auto_gain
import org.churchpresenter.strings.generated.resources.recorder_choose_folder
import org.churchpresenter.strings.generated.resources.recorder_config
import org.churchpresenter.strings.generated.resources.recorder_device_default
import org.churchpresenter.strings.generated.resources.recorder_format
import org.churchpresenter.strings.generated.resources.recorder_gain
import org.churchpresenter.strings.generated.resources.recorder_level_indicator_always
import org.churchpresenter.strings.generated.resources.recorder_output_folder
import org.churchpresenter.strings.generated.resources.recorder_shared_folder
import org.churchpresenter.strings.generated.resources.recorder_source_system
import org.churchpresenter.strings.generated.resources.recorder_waveform
import org.churchpresenter.strings.generated.resources.recorder_waveform_bars
import org.churchpresenter.strings.generated.resources.recorder_waveform_solid
import org.churchpresenter.strings.generated.resources.recorder_waveform_thin
import org.jetbrains.compose.resources.stringResource
import java.io.File
import javax.swing.JFileChooser

/**
 * The config behind the gear: format, bitrate and where recordings are written, plus the small
 * dropdowns it uses. These live in their own file so the tab file stays at a size detekt accepts.
 */
// PascalCase because Compose builds the UI from these; the same convention as the repo's other tabs,
// which detekt exempts by annotation only where the annotation resolves (see theme's AppShape).
@Suppress("FunctionNaming")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RecordingConfigDialog(
    viewModel: AudioRecorderViewModel,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    stringResource(Res.string.recorder_config),
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(Res.string.close))
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                // The two behaviour toggles share a line so the dialog is not a stack of single
                // checkboxes; the second (level indicator) was its own row before.
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Checkbox(
                        checked = viewModel.autoGain,
                        onCheckedChange = { viewModel.selectAutoGain(it) },
                    )
                    Text(stringResource(Res.string.recorder_auto_gain), style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.width(24.dp))
                    Checkbox(
                        checked = viewModel.showLevelIndicatorAlways,
                        onCheckedChange = { viewModel.selectShowLevelIndicatorAlways(it) },
                    )
                    Text(
                        stringResource(Res.string.recorder_level_indicator_always),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                // Manual gain: boost a quiet input or tame a loud one. Persisted, so it survives a
                // restart; applied when the next recording starts (the ffmpeg volume filter is fixed
                // for a run).
                val minGain = AudioRecorderViewModel.MIN_GAIN_DB.toFloat()
                val maxGain = AudioRecorderViewModel.MAX_GAIN_DB.toFloat()
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(Res.string.recorder_gain), modifier = Modifier.width(110.dp))
                    Slider(
                        value = viewModel.gainDb.toFloat(),
                        onValueChange = { viewModel.selectGain(it.roundToInt()) },
                        valueRange = minGain..maxGain,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(gainLabel(viewModel.gainDb), modifier = Modifier.width(52.dp))
                }
                // Format and bitrate sit below the gain: the recording choices read better grouped
                // under the level controls than at the top.
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(Res.string.recorder_format), modifier = Modifier.width(110.dp))
                    FormatDropdown(
                        selected = viewModel.format,
                        onSelect = { viewModel.selectFormat(it) },
                        modifier = Modifier.width(150.dp),
                    )
                    Spacer(Modifier.width(16.dp))
                    if (viewModel.format == AudioFormat.MP3 || viewModel.format == AudioFormat.OGG) {
                        Text(stringResource(Res.string.recorder_bitrate), modifier = Modifier.width(56.dp))
                        BitrateDropdown(
                            selected = viewModel.bitrateKbps,
                            onSelect = { viewModel.selectBitrate(it) },
                            modifier = Modifier.width(130.dp),
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(Res.string.recorder_waveform), modifier = Modifier.width(110.dp))
                    WaveformStylePicker(
                        selected = viewModel.waveformStyle,
                        onSelect = { viewModel.selectWaveformStyle(it) },
                        modifier = Modifier.weight(1f),
                    )
                }
                FolderFieldRow(
                    label = stringResource(Res.string.recorder_output_folder),
                    value = viewModel.outputDirectory,
                    onValueChange = { viewModel.updateOutputDirectory(it) },
                )
                FolderFieldRow(
                    label = stringResource(Res.string.recorder_shared_folder),
                    value = viewModel.sharedFolder,
                    onValueChange = { viewModel.updateSharedFolder(it) },
                )
            }
        },
        confirmButton = {
            OutlinedButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) }
        },
    )
}

/**
 * A label on the left with a folder field and a "choose" button on the right, the layout every
 * folder setting in the dialog shares so the label column lines up (the old layout had the output
 * label above its field, which looked different from the rows beside it).
 */
@Suppress("FunctionNaming")
@Composable
private fun FolderFieldRow(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, modifier = Modifier.width(110.dp))
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.weight(1f),
            singleLine = true,
        )
        Spacer(Modifier.width(8.dp))
        OutlinedButton(onClick = { pickDirectory(value)?.let(onValueChange) }) {
            Text(stringResource(Res.string.recorder_choose_folder))
        }
    }
}

@Suppress("FunctionNaming")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DeviceDropdown(
    devices: List<AudioInputDevice>,
    selectedId: String,
    enabled: Boolean,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedLabel = when {
        selectedId == AudioSource.SYSTEM_DEVICE_ID -> stringResource(Res.string.recorder_source_system)
        else -> devices.firstOrNull { it.id == selectedId }?.label
            ?: stringResource(Res.string.recorder_device_default)
    }
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { if (enabled) expanded = !expanded },
        modifier = modifier,
    ) {
        OutlinedTextField(
            value = selectedLabel,
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.menuAnchor().fillMaxWidth(),
            singleLine = true,
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(Res.string.recorder_device_default)) },
                onClick = { onSelect(""); expanded = false },
            )
            // The computer's own sound, looped back -- not a physical input.
            DropdownMenuItem(
                text = { Text(stringResource(Res.string.recorder_source_system)) },
                onClick = { onSelect(AudioSource.SYSTEM_DEVICE_ID); expanded = false },
            )
            devices.forEach { d ->
                DropdownMenuItem(
                    text = { Text(d.label) },
                    onClick = { onSelect(d.id); expanded = false },
                )
            }
        }
    }
}

@Suppress("FunctionNaming")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FormatDropdown(
    selected: AudioFormat,
    onSelect: (AudioFormat) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val options = listOf(AudioFormat.MP3, AudioFormat.WAV)
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = !expanded }, modifier = modifier) {
        OutlinedTextField(
            value = selected.label,
            onValueChange = {},
            readOnly = true,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.menuAnchor().fillMaxWidth(),
            singleLine = true,
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { f ->
                DropdownMenuItem(text = { Text(f.label) }, onClick = { onSelect(f); expanded = false })
            }
        }
    }
}

@Suppress("FunctionNaming")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BitrateDropdown(
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val options = listOf(128, 192, 256, 320)
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = !expanded }, modifier = modifier) {
        OutlinedTextField(
            value = "$selected kbps",
            onValueChange = {},
            readOnly = true,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.menuAnchor().fillMaxWidth(),
            singleLine = true,
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { b ->
                DropdownMenuItem(text = { Text("$b kbps") }, onClick = { onSelect(b); expanded = false })
            }
        }
    }
}

internal fun pickDirectory(current: String): String? {
    val chooser = JFileChooser(
        current.takeIf { it.isNotBlank() }?.let { File(it) } ?: File(System.getProperty("user.home"))
    )
    chooser.fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
    return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
        chooser.selectedFile?.absolutePath
    } else null
}

/**
 * The three clickable waveform choices, labelled by the dialog's row so the label column lines up
 * with the other settings. One of them is always selected.
 */
@Suppress("FunctionNaming")
@Composable
internal fun WaveformStylePicker(
    selected: WaveformStyle,
    onSelect: (WaveformStyle) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = modifier) {
        WaveformStyle.entries.forEach { style ->
            WaveformStyleOption(
                style = style,
                selected = style == selected,
                onClick = { onSelect(style) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/** One clickable waveform choice: a small live preview of the style, with its name beneath. */
@Suppress("FunctionNaming")
@Composable
private fun WaveformStyleOption(
    style: WaveformStyle,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(8.dp)
    val border = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    Column(
        modifier = modifier
            .clip(shape)
            .border(2.dp, border, shape)
            .clickable(onClick = onClick)
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        WaveformPreview(style, Modifier.fillMaxWidth().height(28.dp))
        Text(waveformStyleLabel(style), style = MaterialTheme.typography.labelSmall)
    }
}

/** The user-facing name of a [WaveformStyle], from resources so the picker follows the locale. */
@Composable
private fun waveformStyleLabel(style: WaveformStyle): String = stringResource(
    when (style) {
        WaveformStyle.BARS -> Res.string.recorder_waveform_bars
        WaveformStyle.SOLID -> Res.string.recorder_waveform_solid
        WaveformStyle.THIN -> Res.string.recorder_waveform_thin
    },
)

private fun gainLabel(db: Int): String =
    if (db > 0) "+$db dB" else if (db < 0) "$db dB" else "0 dB"
