package org.churchpresenter.audiorecorder

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.churchpresenter.audiorecorder.engine.RecorderError
import org.churchpresenter.audiorecorder.engine.RecorderState
import org.churchpresenter.settings.AppSettings
import org.churchpresenter.strings.generated.resources.Res
import org.churchpresenter.strings.generated.resources.recorder_config
import org.churchpresenter.strings.generated.resources.recorder_device
import org.churchpresenter.strings.generated.resources.recorder_last_file
import org.churchpresenter.strings.generated.resources.recorder_mic_hint
import org.churchpresenter.strings.generated.resources.recorder_no_device
import org.churchpresenter.strings.generated.resources.recorder_no_ffmpeg
import org.churchpresenter.strings.generated.resources.recorder_open_file
import org.churchpresenter.strings.generated.resources.recorder_open_folder
import org.churchpresenter.strings.generated.resources.recorder_pause
import org.churchpresenter.strings.generated.resources.recorder_refresh_devices
import org.churchpresenter.strings.generated.resources.recorder_rename_failed
import org.churchpresenter.strings.generated.resources.recorder_rename_file
import org.churchpresenter.strings.generated.resources.recorder_resume
import org.churchpresenter.strings.generated.resources.recorder_sermon_title
import org.churchpresenter.strings.generated.resources.recorder_speaker
import org.churchpresenter.strings.generated.resources.recorder_start
import org.churchpresenter.strings.generated.resources.recorder_status_error
import org.churchpresenter.strings.generated.resources.recorder_status_idle
import org.churchpresenter.strings.generated.resources.recorder_status_paused
import org.churchpresenter.strings.generated.resources.recorder_status_recording
import org.churchpresenter.strings.generated.resources.recorder_status_stopping
import org.churchpresenter.strings.generated.resources.recorder_stop
import org.churchpresenter.strings.generated.resources.recorder_title
import org.churchpresenter.strings.generated.resources.recorder_title_placeholder
import org.churchpresenter.strings.generated.resources.recorder_speaker_placeholder
import org.churchpresenter.strings.generated.resources.recorder_upload_failed
import org.churchpresenter.strings.generated.resources.recorder_uploaded_to
import org.churchpresenter.strings.generated.resources.recorder_file_name_preview
import org.churchpresenter.strings.generated.resources.recorder_err_failed
import org.churchpresenter.strings.generated.resources.recorder_err_merge
import org.churchpresenter.strings.generated.resources.recorder_err_no_device
import org.churchpresenter.strings.generated.resources.recorder_err_no_system_sound
import org.churchpresenter.strings.generated.resources.recorder_err_segment
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import java.awt.Desktop
import java.io.File
import java.time.LocalDateTime
import org.churchpresenter.audiorecorder.engine.RecordingFileNamer

/** The transport button and status dot colour while recording, shared by the record and resume states. */
private val RECORD_RED = Color(0xFFD32F2F)

// One screen's worth of form + status + transport in a single composable: the parts are already
// factored into the Card bodies and the private sub-composables below, so the length is layout, not
// logic depth.
@Suppress("LongMethod", "FunctionNaming")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioRecorderTab(
    modifier: Modifier = Modifier,
    appSettings: AppSettings,
    onSettingsChange: ((AppSettings) -> AppSettings) -> Unit,
    viewModel: AudioRecorderViewModel,
) {
    val currentSettings by rememberUpdatedState(appSettings)
    val currentSaver by rememberUpdatedState(onSettingsChange)
    LaunchedEffect(Unit) {
        viewModel.bind(settingsProvider = { currentSettings }, saver = { f -> currentSaver(f) })
        viewModel.refreshDevices()
    }

    var showConfig by remember { mutableStateOf(false) }

    val state = viewModel.state
    val isIdle = state is RecorderState.Idle || state is RecorderState.Error
    val isRecording = state is RecorderState.Recording
    val isPaused = state is RecorderState.Paused
    // The device and the config stay locked while a recording runs, but the speaker and title stay
    // editable: they only name the file, and the recording takes the latest names when it ends.
    val canEdit = isIdle
    val canEditNames = state !is RecorderState.Stopping

    Column(
        modifier = modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Title row with the config button on its right end.
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(Res.string.recorder_title), style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.width(12.dp))
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { showConfig = true }, enabled = canEdit) {
                Icon(
                    Icons.Filled.Settings,
                    contentDescription = stringResource(Res.string.recorder_config),
                )
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
            ),
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // Input device -- the mixer/USB interface is one of them.
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(Res.string.recorder_device), modifier = Modifier.width(120.dp))
                    DeviceDropdown(
                        devices = viewModel.devices,
                        selectedId = viewModel.selectedDeviceId,
                        enabled = canEdit,
                        onSelect = { viewModel.selectDevice(it) },
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { viewModel.refreshDevices() }, enabled = canEdit) {
                        Icon(
                            Icons.Filled.Refresh,
                            contentDescription = stringResource(Res.string.recorder_refresh_devices),
                        )
                    }
                }
                Text(
                    stringResource(Res.string.recorder_mic_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                // Who is speaking and on what -- both become part of the file name, and the rename
                // button beside the title renames the last recording on disk to match what is typed.
                RecordingNameRow(viewModel = viewModel, namesEditable = canEditNames)

                // The file name the next recording will be saved as. Shown even while recording: the
                // speaker and title stay editable then, so the name the operator sees is the name
                // the finished recording takes (the auto-rename applies it at the end).
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(Res.string.recorder_file_name_preview), modifier = Modifier.width(120.dp))
                    Text(
                        previewFileName(viewModel),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                }

                // Whether the last finished recording reached the shared folder, and where it now
                // lives. Fixed-height so the card does not grow and push the status card down.
                Box(modifier = Modifier.fillMaxWidth().height(18.dp)) {
                    when (val upload = viewModel.sharedUpload) {
                        is SharedUpload.Uploaded -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                stringResource(Res.string.recorder_uploaded_to),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                upload.path,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        SharedUpload.Failed -> Text(
                            stringResource(Res.string.recorder_upload_failed),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        SharedUpload.NotConfigured, null -> Unit
                    }
                }
            }
        }

        // Status + timer + transport controls.
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val statusText = when (state) {
                    is RecorderState.Idle -> stringResource(Res.string.recorder_status_idle)
                    is RecorderState.Recording -> stringResource(Res.string.recorder_status_recording)
                    is RecorderState.Paused -> stringResource(Res.string.recorder_status_paused)
                    is RecorderState.Stopping -> stringResource(Res.string.recorder_status_stopping)
                    is RecorderState.Error -> stringResource(Res.string.recorder_status_error)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val dotColor = when (state) {
                        is RecorderState.Recording -> RECORD_RED
                        is RecorderState.Paused -> Color(0xFFF9A825)
                        is RecorderState.Error -> RECORD_RED
                        else -> MaterialTheme.colorScheme.outline
                    }
                    Icon(
                        Icons.Filled.FiberManualRecord,
                        contentDescription = null,
                        tint = dotColor,
                        modifier = Modifier.width(16.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(statusText, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.width(24.dp))
                    Text(formatDuration(viewModel.elapsedNanos), style = MaterialTheme.typography.headlineMedium)
                }

                // Messages live in a fixed-height slot so the error / no-ffmpeg / no-device lines
                // never push the controls and waveform up or down while the state changes.
                Box(modifier = Modifier.fillMaxWidth().height(48.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (state is RecorderState.Error) {
                            val err = state
                            Text(
                                stringResource(err.reason.messageRes()),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            // The raw ffmpeg output stays out of the sentence above; it is offered
                            // as a small, ellipsized detail line so the operator can still diagnose.
                            err.detail?.takeIf { it.isNotBlank() }?.let { d ->
                                Text(
                                    d,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (!viewModel.ffmpegAvailable) {
                            Text(
                                stringResource(Res.string.recorder_no_ffmpeg),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        if (canEdit && viewModel.devices.isEmpty()) {
                            Text(
                                stringResource(Res.string.recorder_no_device),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }

                // Controls.
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isIdle) {
                        Button(
                            onClick = { viewModel.start() },
                            enabled = viewModel.ffmpegAvailable,
                            colors = ButtonDefaults.buttonColors(containerColor = RECORD_RED),
                        ) {
                            Icon(Icons.Filled.FiberManualRecord, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(Res.string.recorder_start))
                        }
                    } else if (isRecording) {
                        OutlinedButton(onClick = { viewModel.pause() }) {
                            Icon(Icons.Filled.Pause, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(Res.string.recorder_pause))
                        }
                        Button(
                            onClick = { viewModel.stop() },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                        ) {
                            Icon(Icons.Filled.Stop, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(Res.string.recorder_stop))
                        }
                    } else if (isPaused) {
                        Button(
                            onClick = { viewModel.resume() },
                            colors = ButtonDefaults.buttonColors(containerColor = RECORD_RED),
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(Res.string.recorder_resume))
                        }
                        Button(
                            onClick = { viewModel.stop() },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                        ) {
                            Icon(Icons.Filled.Stop, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(Res.string.recorder_stop))
                        }
                    }

                    val last = viewModel.lastSavedFile
                    if (isIdle && last != null) {
                        OutlinedButton(onClick = { openFile(File(last)) }) {
                            Icon(Icons.Filled.OpenInNew, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(Res.string.recorder_open_file))
                        }
                        OutlinedButton(onClick = { openFolder(File(last)) }) {
                            Icon(Icons.Filled.FolderOpen, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(Res.string.recorder_open_folder))
                        }
                    }
                }

                // The last-recording line keeps a fixed-height slot too, so the waveform below it
                // never shifts when a recording finishes and the line appears.
                Box(modifier = Modifier.fillMaxWidth().height(20.dp)) {
                    val lastText = lastSavedText(viewModel, state)
                    if (isIdle && lastText != null) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text(
                                stringResource(Res.string.recorder_last_file),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                lastText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                // The stereo meters and waveform sit in their own fixed-height strip at the bottom
                // of the card, below the last-recording line: when the buttons and the last-file line
                // appear and disappear, this strip's position does not move.
                RecordingLevelDisplay(
                    left = viewModel.leftLevel,
                    right = viewModel.rightLevel,
                    leftPeakHold = viewModel.leftPeakHold,
                    rightPeakHold = viewModel.rightPeakHold,
                    levels = viewModel.recentLevels,
                    style = viewModel.waveformStyle,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    if (showConfig) {
        RecordingConfigDialog(
            viewModel = viewModel,
            onDismiss = { showConfig = false },
        )
    }
}

/**
 * The speaker and title fields plus the rename button, kept together because the button's enabled
 * state and its failure line belong with the fields it works on. [namesEditable] is true whenever a
 * recording is not mid-save: the fields may be edited during a recording, and the file takes the
 * latest names when it ends.
 */
@Suppress("FunctionNaming")
@Composable
private fun RecordingNameRow(viewModel: AudioRecorderViewModel, namesEditable: Boolean) {
    // The last rename attempt failed (usually the file is open elsewhere); cleared when the operator
    // types again or the next rename succeeds.
    var renameFailed by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // The speaker gets the smaller share (names are short); beside the title, a button renames
        // the last recording on disk to match what is typed: the file keeps the day it was recorded
        // under, with its speaker/title segments replaced. It is offered only once a recording has
        // finished and the name would actually change.
        Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                OutlinedTextField(
                    value = viewModel.speaker,
                    onValueChange = {
                        viewModel.updateSpeaker(it)
                        renameFailed = false
                    },
                    label = { Text(stringResource(Res.string.recorder_speaker)) },
                    placeholder = { Text(stringResource(Res.string.recorder_speaker_placeholder)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    enabled = namesEditable,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(2f)) {
                OutlinedTextField(
                    value = viewModel.title,
                    onValueChange = {
                        viewModel.updateTitle(it)
                        renameFailed = false
                    },
                    label = { Text(stringResource(Res.string.recorder_sermon_title)) },
                    placeholder = { Text(stringResource(Res.string.recorder_title_placeholder)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    enabled = namesEditable,
                )
            }
            Spacer(Modifier.width(12.dp))
            OutlinedButton(
                onClick = { renameFailed = viewModel.renameLastRecording() == null },
                enabled = viewModel.state is RecorderState.Idle &&
                    viewModel.lastSavedFile != null &&
                    viewModel.renamePending,
            ) {
                Icon(
                    Icons.Filled.DriveFileRenameOutline,
                    contentDescription = null,
                    modifier = Modifier.width(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(stringResource(Res.string.recorder_rename_file))
            }
        }
        if (renameFailed) {
            Text(
                stringResource(Res.string.recorder_rename_failed),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/** The name the next recording is saved as, without any collision number. */
private fun previewFileName(viewModel: AudioRecorderViewModel): String {
    val dir = File(viewModel.outputDirectory.ifBlank {
        AudioRecorderViewModel.defaultRecordingsDir().absolutePath
    })
    val name = RecordingFileNamer.resolve(
        LocalDateTime.now(), dir, viewModel.format.ext,
        speaker = viewModel.speaker, title = viewModel.title,
        exists = { false },
    ).name
    return name
}

private fun lastSavedText(viewModel: AudioRecorderViewModel, state: RecorderState): String? =
    viewModel.lastSavedFile ?: (state as? RecorderState.Error)?.lastFile

/** The short, user-facing sentence for each failure reason -- never the raw ffmpeg output. */
private fun RecorderError.messageRes(): StringResource = when (this) {
    RecorderError.FFMPEG_NOT_FOUND -> Res.string.recorder_no_ffmpeg
    RecorderError.DEVICE_NOT_FOUND -> Res.string.recorder_err_no_device
    RecorderError.NO_SYSTEM_SOUND_DEVICE -> Res.string.recorder_err_no_system_sound
    RecorderError.SEGMENT_NOT_SAVED -> Res.string.recorder_err_segment
    RecorderError.RECORDING_FAILED -> Res.string.recorder_err_failed
    RecorderError.MERGE_FAILED -> Res.string.recorder_err_merge
}

private fun formatDuration(nanos: Long): String {
    val totalSeconds = (nanos / 1_000_000_000L).coerceAtLeast(0)
    val h = totalSeconds / 3600
    val m = (totalSeconds % 3600) / 60
    val s = totalSeconds % 60
    return "%02d:%02d:%02d".format(h, m, s)
}

private fun openFile(file: File) {
    runCatching {
        if (file.isFile && Desktop.isDesktopSupported()) Desktop.getDesktop().open(file)
    }
}

private fun openFolder(file: File) {
    runCatching {
        val dir = if (file.isDirectory) file else (file.parentFile ?: file)
        if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(dir)
    }
}
