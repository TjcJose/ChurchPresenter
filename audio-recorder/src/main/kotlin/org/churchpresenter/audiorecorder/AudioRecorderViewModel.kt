package org.churchpresenter.audiorecorder

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.churchpresenter.audiorecorder.engine.AudioDeviceCatalog
import org.churchpresenter.audiorecorder.engine.AudioFormat
import org.churchpresenter.audiorecorder.engine.AudioInputDevice
import org.churchpresenter.audiorecorder.engine.AudioRecordingRequest
import org.churchpresenter.audiorecorder.engine.AudioSource
import org.churchpresenter.audiorecorder.engine.FfmpegRecordingCommand
import org.churchpresenter.audiorecorder.engine.RecorderError
import org.churchpresenter.audiorecorder.engine.RecorderState
import org.churchpresenter.audiorecorder.engine.RecordingFileNamer
import org.churchpresenter.audiorecorder.engine.RecordingProcess
import org.churchpresenter.audiorecorder.engine.StereoLevel
import org.churchpresenter.audiorecorder.engine.WaveformStyle
import org.churchpresenter.settings.AppSettings
import org.churchpresenter.settings.AudioRecordingSettings
import org.churchpresenter.sharedui.utils.FfmpegBinary
import org.churchpresenter.sharedui.utils.readCommandOutput
import java.io.File
import java.io.IOException
import java.time.LocalDateTime

/** The outcome of copying a finished recording into the configured [AudioRecorderViewModel.sharedFolder]. */
sealed interface SharedUpload {
    /** The recording was copied; [path] is where it now lives. */
    data class Uploaded(val path: String) : SharedUpload

    /** No shared folder was configured (left blank), so nothing was copied. */
    data object NotConfigured : SharedUpload

    /** The copy failed: the folder is missing/unwritable or the file is locked. */
    data object Failed : SharedUpload
}

// One state holder for the whole recorder: device selection, naming, the recording state machine
// (start/pause/resume/stop), the segment merge and the waveform envelope are one unit of behaviour,
// so the class stays whole rather than splitting its 25 helpers across neighbours.
@Suppress("TooManyFunctions")
class AudioRecorderViewModel(
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    var state: RecorderState by mutableStateOf(RecorderState.Idle)
        private set

    var devices: List<AudioInputDevice> by mutableStateOf(emptyList())
        private set

    var selectedDeviceId: String by mutableStateOf("")
        private set

    /** Whether the recorder takes a physical input or the computer's own sound (loopback). */
    var source: AudioSource by mutableStateOf(AudioSource.INPUT)
        private set

    var format: AudioFormat by mutableStateOf(AudioFormat.MP3)
        private set

    var bitrateKbps: Int by mutableStateOf(128)
        private set

    /** Gain applied to the next recording, in dB; 0 = unchanged, positive boosts, negative tames. */
    var gainDb: Int by mutableStateOf(0)
        private set

    var outputDirectory: String by mutableStateOf(defaultRecordingsDir().absolutePath)
        private set

    /** Shared/network folder a finished recording is copied into; blank disables the upload. */
    var sharedFolder: String by mutableStateOf("")
        private set

    /** Where the last finished recording was copied, or why it was not; null before any recording. */
    var sharedUpload: SharedUpload? by mutableStateOf(null)
        internal set

    var speaker: String by mutableStateOf("")
        private set

    var title: String by mutableStateOf("")
        private set

    /** Rolling RMS level samples (0..1) for the green waveform; empty when not recording. */
    var recentLevels: List<Float> by mutableStateOf(emptyList())
        private set

    /** Peak-hold left-channel level (0..1) for the stereo meter, eased down between frames. */
    var leftLevel: Float by mutableStateOf(0f)
        private set

    /** Peak-hold right-channel level (0..1) for the stereo meter, eased down between frames. */
    var rightLevel: Float by mutableStateOf(0f)
        private set

    /** Recent peak-hold marker (0..1) for the left channel: stays at the loudest recent level for
     *  [PEAK_HOLD_MS], then falls to the live envelope, so a transient stays readable on the meter. */
    var leftPeakHold: Float by mutableStateOf(0f)
        private set

    /** Recent peak-hold marker (0..1) for the right channel, mirroring [leftPeakHold]. */
    var rightPeakHold: Float by mutableStateOf(0f)
        private set

    /** Which waveform the level strip draws; the operator picks one in the config dialog. */
    var waveformStyle: WaveformStyle by mutableStateOf(WaveformStyle.BARS)
        private set

    /** Automatic gain control on the next recording: normalize the recorded audio toward a good level. */
    var autoGain: Boolean by mutableStateOf(false)
        private set

    /** Keep the floating level indicator visible even when no recording is running. */
    var showLevelIndicatorAlways: Boolean by mutableStateOf(false)
        private set

    var lastSavedFile: String? by mutableStateOf(null)
        internal set

    /** Whether the resolved ffmpeg runs, loaded off the UI thread so opening the tab never blocks
     *  on the `ffmpeg -version` probe. */
    var ffmpegAvailable: Boolean by mutableStateOf(false)
        private set

    var elapsedNanos: Long by mutableStateOf(0L)
        private set

    private var process: RecordingProcess? = null
    private var tickerJob: Job? = null
    private var settingsSaver: (((AppSettings) -> AppSettings) -> Unit)? = null

    init {
        // Resolve ffmpeg once at startup on a background thread: the `ffmpeg -version` probe can take
        // a moment, and doing it now means opening the Recording tab is instant and the "no ffmpeg"
        // line is already right when it first appears (the tab reads [ffmpegAvailable] as state).
        scope.launch {
            val ok = withContext(Dispatchers.IO) { FfmpegBinary.isAvailable }
            withContext(Dispatchers.Main) { ffmpegAvailable = ok }
        }
    }

    /** When each channel's peak-hold marker was last touched, in nanos; drives [PEAK_HOLD_MS] expiry. */
    private var leftHoldAtNanos = 0L
    private var rightHoldAtNanos = 0L

    fun bind(settingsProvider: () -> AppSettings, saver: ((AppSettings) -> AppSettings) -> Unit) {
        settingsSaver = saver
        val s = settingsProvider().audioRecordingSettings
        selectedDeviceId = s.deviceId
        source = AudioSource.fromName(s.source)
        format = AudioFormat.fromName(s.format)
        bitrateKbps = s.bitrateKbps
        gainDb = s.gainDb.coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)
        outputDirectory = s.outputDirectory.ifBlank { defaultRecordingsDir().absolutePath }
        sharedFolder = s.sharedFolder
        speaker = s.speaker
        title = s.title
        waveformStyle = WaveformStyle.fromName(s.waveformStyle)
        autoGain = s.autoGain
        showLevelIndicatorAlways = s.showLevelIndicatorAlways
    }

    fun refreshDevices() {
        scope.launch {
            // Resolve ffmpeg and probe it off the UI thread: the first `ffmpeg -version` can take a
            // moment, and the tab reads the result as state instead of blocking the open.
            val ok = withContext(Dispatchers.IO) { FfmpegBinary.isAvailable }
            val ff = FfmpegBinary.path // already resolved by the probe above
            val list = withContext(Dispatchers.IO) {
                runCatching { AudioDeviceCatalog.listInputDevices(ff, run = ::readCommandOutput) }
                    .getOrElse { emptyList() }
            }
            withContext(Dispatchers.Main) {
                ffmpegAvailable = ok
                devices = list
                // Remember the first enumerated device (often the mixer/USB interface) as the default
                // choice until the operator picks one.
                if (selectedDeviceId.isBlank() && list.isNotEmpty()) selectedDeviceId = list.first().id
            }
        }
    }

    fun selectDevice(id: String) {
        if (id == AudioSource.SYSTEM_DEVICE_ID) {
            source = AudioSource.SYSTEM
            selectedDeviceId = AudioSource.SYSTEM_DEVICE_ID
        } else {
            source = AudioSource.INPUT
            selectedDeviceId = id
        }
        persist()
    }
    fun selectFormat(f: AudioFormat) { format = f; persist() }
    fun selectBitrate(kbps: Int) { bitrateKbps = kbps; persist() }
    fun selectGain(db: Int) { gainDb = db.coerceIn(MIN_GAIN_DB, MAX_GAIN_DB); persist() }
    fun updateSpeaker(value: String) { speaker = value; persist() }
    fun updateTitle(value: String) { title = value; persist() }
    fun updateOutputDirectory(path: String) { outputDirectory = path; persist() }
    fun updateSharedFolder(path: String) { sharedFolder = path; persist() }
    fun selectWaveformStyle(style: WaveformStyle) { waveformStyle = style; persist() }
    fun selectAutoGain(enabled: Boolean) { autoGain = enabled; persist() }
    fun selectShowLevelIndicatorAlways(enabled: Boolean) { showLevelIndicatorAlways = enabled; persist() }

    /**
     * Whether [renameLastRecording] would give the last recording a different name right now. Purely
     * a name comparison (no disk access), so the tab can enable the rename button while the operator
     * edits the speaker and title.
     */
    val renamePending: Boolean
        get() {
            val current = lastSavedFile ?: return false
            val old = File(current)
            val ext = old.extension.ifBlank { format.ext }
            val prefix = RecordingFileNamer.datePrefix(old.name)
                ?: RecordingFileNamer.defaultBaseName(LocalDateTime.now())
            val base = RecordingFileNamer.baseNameWith(prefix, speaker, title)
            return "$base.$ext" != old.name
        }

    /**
     * Renames [lastSavedFile] on disk to match the current [speaker] and [title], keeping the
     * date/weekday/period segment the file was recorded under (the name's leading segments), so a
     * recording renamed a day later does not take today's date. Returns the new path, or null when
     * there is no last file, the name is unchanged, or the move fails — usually because another
     * program holds the file open.
     */
    fun renameLastRecording(): String? {
        val current = lastSavedFile ?: return null
        val renamed = renameToCurrentNames(current)
        if (renamed != null) lastSavedFile = renamed
        return renamed
    }

    /**
     * Renames [path] on disk to match the current [speaker] and [title], keeping the
     * date/weekday/period segment the file was recorded under (the name's leading segments), so a
     * recording renamed later does not take today's date. Returns the new path, or null when the
     * file is missing, the name is unchanged, or the move fails — usually because another program
     * holds it open.
     */
    internal fun renameToCurrentNames(path: String): String? {
        val old = File(path)
        if (!old.exists()) return null
        val ext = old.extension.ifBlank { format.ext }
        val prefix = RecordingFileNamer.datePrefix(old.name)
            ?: RecordingFileNamer.defaultBaseName(LocalDateTime.now())
        val target = RecordingFileNamer.resolveRename(prefix, ext, speaker, title, old)
        if (target.absolutePath == old.absolutePath || !old.renameTo(target)) return null
        return target.absolutePath
    }

    fun start() {
        val current = state
        if (current is RecorderState.Recording || current is RecorderState.Stopping) return
        // A new recording invalidates the previous upload result, which belongs to the old file.
        sharedUpload = null
        val ff = FfmpegBinary.path ?: run { state = RecorderState.Error(RecorderError.FFMPEG_NOT_FOUND); return }
        val dir = File(outputDirectory.ifBlank { defaultRecordingsDir().absolutePath })
        if (!dir.exists()) dir.mkdirs()
        val finalFile = RecordingFileNamer.resolve(
            LocalDateTime.now(), dir, format.ext,
            speaker = speaker, title = title,
        )
        val segFile = RecordingFileNamer.segmentFile(finalFile, 1)
        val device = readyDevice()
        if (device.isBlank()) {
            state = noDeviceError()
            return
        }
        val req = AudioRecordingRequest(
            deviceId = device,
            format = format,
            bitrateKbps = bitrateKbps,
            outputFile = segFile.absolutePath,
            gainDb = gainDb,
            autoGain = autoGain,
        )
        val cmd = FfmpegRecordingCommand.build(ff, req)
        launchProcess(cmd, segFile, segmentIndex = 1, segments = emptyList(), accumulatedNanos = 0L)
    }

    fun pause() {
        val current = state as? RecorderState.Recording ?: return
        val proc = process ?: return
        stopTicker()
        state = RecorderState.Stopping(current.outputFile)
        scope.launch {
            val exit = stopProcessGracefully(proc)
            val segFile = File(current.outputFile)
            val ok = segFile.exists() && segFile.length() > 0
            withContext(Dispatchers.Main) {
                process = null
                if (ok) {
                    val segments = current.segments + current.outputFile
                    state = RecorderState.Paused(
                        accumulatedNanos = elapsedFor(current),
                        outputFile = finalFromSegment(current.outputFile, current.segmentIndex),
                        segmentIndex = current.segmentIndex,
                        segments = segments,
                    )
                } else {
                    state = RecorderState.Error(
                        RecorderError.SEGMENT_NOT_SAVED,
                        current.outputFile,
                        detail = "exit $exit",
                    )
                }
            }
        }
    }

    fun resume() {
        val current = state as? RecorderState.Paused ?: return
        val ff = FfmpegBinary.path ?: run {
            state = RecorderState.Error(RecorderError.FFMPEG_NOT_FOUND, current.segments.lastOrNull()); return
        }
        val nextIndex = current.segmentIndex + 1
        val finalTarget = File(current.outputFile)
        val segFile = RecordingFileNamer.segmentFile(finalTarget, nextIndex)
        val device = readyDevice()
        if (device.isBlank()) {
            state = noDeviceError(current.segments.lastOrNull())
            return
        }
        val req = AudioRecordingRequest(
            deviceId = device,
            format = format,
            bitrateKbps = bitrateKbps,
            outputFile = segFile.absolutePath,
            gainDb = gainDb,
            autoGain = autoGain,
        )
        val cmd = FfmpegRecordingCommand.build(ff, req)
        launchProcess(
            cmd, segFile, segmentIndex = nextIndex,
            segments = current.segments, accumulatedNanos = current.accumulatedNanos,
        )
    }

    fun stop() {
        when (val current = state) {
            is RecorderState.Recording -> {
                val proc = process ?: return
                stopTicker()
                val accumulated = elapsedFor(current)
                val segments = current.segments + current.outputFile
                val finalTarget = finalFromSegment(current.outputFile, current.segmentIndex)
                state = RecorderState.Stopping(current.outputFile)
                scope.launch {
                    stopProcessGracefully(proc)
                    finalizeRecording(segments, finalTarget, accumulated)
                }
            }
            is RecorderState.Paused -> {
                val segments = current.segments
                val finalTarget = current.outputFile
                state = RecorderState.Stopping(segments.lastOrNull() ?: current.outputFile)
                scope.launch { finalizeRecording(segments, finalTarget, current.accumulatedNanos) }
            }
            else -> return
        }
    }

    private fun launchProcess(
        command: List<String>,
        outputFile: File,
        segmentIndex: Int,
        segments: List<String>,
        accumulatedNanos: Long,
    ) {
        val startedAt = System.nanoTime()
        val proc = RecordingProcess(command) { exitCode, tail ->
            scope.launch {
                withContext(Dispatchers.Main) {
                    val cur = state
                    if (cur is RecorderState.Recording && process != null) {
                        stopTicker()
                        process = null
                        val all = cur.segments + cur.outputFile
                        val exists = all.any { File(it).exists() && File(it).length() > 0 }
                        if (exitCode == 0 && exists) {
                            val elapsed = elapsedFor(cur)
                            val finalPath = finalFromSegment(cur.outputFile, cur.segmentIndex)
                            scope.launch { finalizeRecording(all, finalPath, elapsed) }
                        } else {
                            state = RecorderState.Error(
                                RecorderError.RECORDING_FAILED,
                                all.lastOrNull(),
                                detail = tail.takeIf { it.isNotBlank() }?.take(MAX_ERROR_DETAIL),
                            )
                        }
                    }
                }
            }
        }
        process = proc
        proc.onLevel = { levels -> scope.launch { withContext(Dispatchers.Main) { pushLevel(levels) } } }
        try {
            proc.start()
        } catch (e: IOException) {
            // ffmpeg was found but refused to run (wrong path, missing DLL, permission). Report it as
            // a recording error instead of letting it escape the click handler and crash the app.
            process = null
            state = RecorderState.Error(
                RecorderError.RECORDING_FAILED,
                outputFile.absolutePath,
                detail = e.message?.take(MAX_ERROR_DETAIL),
            )
            return
        }
        state = RecorderState.Recording(
            startedAtNanos = startedAt,
            accumulatedNanos = accumulatedNanos,
            outputFile = outputFile.absolutePath,
            segmentIndex = segmentIndex,
            segments = segments,
        )
        elapsedNanos = accumulatedNanos
        if (segmentIndex == 1) clearLevels()
        startTicker(startedAt, accumulatedNanos)
        persist()
    }

    private suspend fun finalizeRecording(segments: List<String>, finalTarget: String, accumulatedNanos: Long) {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val path = concatIfNeeded(segments, File(finalTarget))
                // The operator may have edited the speaker or title while recording; give the file
                // the latest names now, keeping the day it was recorded under. The manual rename
                // button then covers a further edit after it has finished.
                val renamed = renameToCurrentNames(path) ?: path
                // Upload is best-effort and never fails the recording: a shared folder that is not
                // writable must not lose the local copy, which is the source of truth.
                renamed to uploadToSharedFolder(renamed)
            }
        }
        withContext(Dispatchers.Main) {
            process = null
            elapsedNanos = accumulatedNanos
            result.onSuccess { (finalPath, upload) ->
                lastSavedFile = finalPath
                sharedUpload = upload
                state = RecorderState.Idle
            }.onFailure { e ->
                state = RecorderState.Error(
                    RecorderError.MERGE_FAILED,
                    segments.lastOrNull(),
                    detail = e.message?.take(MAX_ERROR_DETAIL),
                )
            }
        }
    }

    /**
     * Copies [path] into [sharedFolder], creating the folder if needed, so the worship team can pick
     * the recording up from the shared location. Never throws: a failure is a [SharedUpload.Failed],
     * because it must not lose the local recording. Blank [sharedFolder] skips the copy.
     */
    internal fun uploadToSharedFolder(path: String): SharedUpload {
        val folder = sharedFolder.trim()
        if (folder.isBlank()) return SharedUpload.NotConfigured
        return runCatching {
            val dir = File(folder)
            if (!dir.exists() && !dir.mkdirs()) return SharedUpload.Failed
            val target = File(dir, File(path).name)
            File(path).copyTo(target, overwrite = true)
            SharedUpload.Uploaded(target.absolutePath)
        }.getOrElse { SharedUpload.Failed }
    }

    private fun concatIfNeeded(segments: List<String>, finalTarget: File): String {
        val existing = segments.map(::File).filter { it.exists() && it.length() > 0 }
        if (existing.isEmpty()) error("No recording data was saved")
        if (existing.size == 1) {
            val f = existing.first()
            val target = if (f.absolutePath == finalTarget.absolutePath) f else finalTarget
            if (f.absolutePath != target.absolutePath) {
                target.parentFile?.mkdirs()
                if (target.exists()) target.delete()
                if (!f.renameTo(target)) {
                    f.copyTo(target, overwrite = true)
                    f.delete()
                }
            }
            return target.absolutePath
        }
        val target = finalTarget
        target.parentFile?.mkdirs()
        val listFile = File(target.parentFile, target.nameWithoutExtension + ".concat.txt")
        val lines = existing.map { seg ->
            val p = seg.absolutePath.replace('\\', '/').replace("'", "'\\''")
            "file '$p'"
        }
        listFile.writeText(lines.joinToString("\n"))
        val ff = FfmpegBinary.path ?: error("ffmpeg not found for concat")
        val cmd = FfmpegRecordingCommand.buildConcat(ff, listFile, target.absolutePath)
        val pb = ProcessBuilder(cmd).redirectErrorStream(true).start()
        val out = pb.inputStream.bufferedReader().readText()
        val code = pb.waitFor()
        listFile.delete()
        if (code != 0 || !target.exists() || target.length() == 0L) {
            error("Failed to merge segments (exit $code). ${out.take(MERGE_ERROR_LEN)}")
        }
        existing.forEach { runCatching { it.delete() } }
        return target.absolutePath
    }

    private fun stopProcessGracefully(proc: RecordingProcess): Int {
        proc.requestStopGracefully()
        var code = proc.waitFor(8000)
        if (proc.isAlive()) {
            proc.forceKill()
            code = proc.waitFor(FORCE_KILL_WAIT_MS)
        }
        return code
    }

    /**
     * dBFS (-60..0) -> 0..1, every astats frame (~38/s) so the waveform moves with the voice. The
     * shown level is a peak-hold envelope: it jumps up with the loudest sample and eases back down
     * by [LEVEL_RELEASE] each frame, so the strip rises with the voice and settles instead of
     * flickering on every frame's own peak. The stereo meters hold the same envelope per channel
     * and carry an Audacity-style peak-hold marker that keeps a transient visible for [PEAK_HOLD_MS].
     */
    private fun pushLevel(levels: StereoLevel) {
        val now = System.nanoTime()
        val normalized = normDb(levels.overallDb)
        val released = recentLevels.lastOrNull()?.times(LEVEL_RELEASE) ?: 0f
        val level = if (normalized > released) normalized else released
        recentLevels = (recentLevels + level).takeLast(WAVEFORM_SAMPLES)
        leftLevel = envelope(levels.leftDb, leftLevel)
        rightLevel = envelope(levels.rightDb, rightLevel)
        val leftMarker = holdMarker(levels.leftDb, leftLevel, leftPeakHold, leftHoldAtNanos, now)
        leftPeakHold = leftMarker.first
        leftHoldAtNanos = leftMarker.second
        val rightMarker = holdMarker(levels.rightDb, rightLevel, rightPeakHold, rightHoldAtNanos, now)
        rightPeakHold = rightMarker.first
        rightHoldAtNanos = rightMarker.second
    }

    /** dBFS (-60..0) -> 0..1, held against the previous frame's level so the meter settles. */
    private fun envelope(db: Double, current: Float): Float {
        val released = current * LEVEL_RELEASE
        return if (normDb(db) > released) normDb(db) else released
    }

    /**
     * The recent peak-hold marker: it jumps to a loud transient and stays there for [PEAK_HOLD_MS],
     * then falls to the live envelope, so the meter shows the loudest moment long enough to read it
     * (the behaviour Audacity's meters use). Returns the new marker value and its touch time.
     */
    private fun holdMarker(
        db: Double,
        currentLevel: Float,
        currentHold: Float,
        holdAtNanos: Long,
        now: Long,
    ): Pair<Float, Long> {
        val normalized = normDb(db)
        return when {
            now - holdAtNanos > PEAK_HOLD_MS -> currentLevel to now
            normalized > currentHold -> normalized to now
            else -> currentHold to holdAtNanos
        }
    }

    private fun normDb(db: Double): Float =
        ((db + DB_RANGE) / DB_RANGE).coerceIn(0.0, 1.0).toFloat()

    private fun clearLevels() {
        recentLevels = emptyList()
        leftLevel = 0f
        rightLevel = 0f
        leftPeakHold = 0f
        rightPeakHold = 0f
        leftHoldAtNanos = 0L
        rightHoldAtNanos = 0L
    }

    private fun startTicker(startedAt: Long, accumulated: Long) {
        stopTicker()
        tickerJob = scope.launch {
            while (true) {
                elapsedNanos = accumulated + (System.nanoTime() - startedAt)
                delay(TICKER_INTERVAL_MS)
            }
        }
    }

    private fun stopTicker() { tickerJob?.cancel(); tickerJob = null }

    private fun elapsedFor(current: RecorderState.Recording): Long =
        current.accumulatedNanos + (System.nanoTime() - current.startedAtNanos)

    private fun finalFromSegment(segmentPath: String, @Suppress("UNUSED_PARAMETER") index: Int): String {
        val f = File(segmentPath)
        val clean = f.name.replace(Regex("\\.part\\d+\\."), ".")
        return File(f.parentFile, clean).absolutePath
    }

    private fun resolveDeviceId(): String {
        val sel = selectedDeviceId
        if (sel.isNotBlank()) return sel
        return devices.firstOrNull()?.id ?: ""
    }

    /** An empty [String] when no input device can be recorded from. */
    private fun readyDevice(): String {
        if (source == AudioSource.SYSTEM) {
            return AudioDeviceCatalog.findSystemSoundDevice(devices)?.id ?: ""
        }
        val id = resolveDeviceId()
        return if (id.isNotBlank()) id else ""
    }

    /** The error for [readyDevice] finding nothing recordable, told for the current source. */
    private fun noDeviceError(lastFile: String? = null): RecorderState.Error = RecorderState.Error(
        if (source == AudioSource.SYSTEM) RecorderError.NO_SYSTEM_SOUND_DEVICE else RecorderError.DEVICE_NOT_FOUND,
        lastFile,
    )

    private fun persist() {
        val saver = settingsSaver ?: return
        val s = AudioRecordingSettings(
            source = source.name,
            deviceId = selectedDeviceId,
            format = format.name,
            bitrateKbps = bitrateKbps,
            gainDb = gainDb,
            sampleRate = 48000,
            outputDirectory = outputDirectory,
            sharedFolder = sharedFolder,
            speaker = speaker,
            title = title,
            waveformStyle = waveformStyle.name,
            autoGain = autoGain,
            showLevelIndicatorAlways = showLevelIndicatorAlways,
        )
        saver { it.copy(audioRecordingSettings = s) }
    }

    fun dispose() {
        val proc = process
        if (proc != null && proc.isAlive()) {
            runCatching { proc.requestStopGracefully() }
            runCatching { proc.waitFor(DISPOSE_WAIT_MS) }
            if (proc.isAlive()) runCatching { proc.forceKill() }
        }
        stopTicker()
    }

    companion object {
        // ~40 samples/s -> the full strip holds about 5 seconds of history, so the waveform moves
        // across it slowly enough to read while it scrolls, and the solid style stays smooth.
        const val WAVEFORM_SAMPLES = 200

        // The gain slider's span, in dB: how much the tab can boost a quiet input or tame a loud one.
        const val MIN_GAIN_DB = -20
        const val MAX_GAIN_DB = 20

        // How much the peak-hold envelope falls per sample in a quiet gap (~10% in half a second).
        private const val LEVEL_RELEASE = 0.9f

        // The meter's and waveform's level scale: dBFS from -DB_RANGE to 0 maps to 0..1.
        private const val DB_RANGE = 60.0

        // How long the meter's recent peak-hold marker stays at a transient before it falls to the
        // live level; Audacity uses the same ~3s so a loud moment stays readable on the meter.
        private const val PEAK_HOLD_MS = 3000L

        // How much of ffmpeg's raw output to keep as the error's technical detail line.
        private const val MAX_ERROR_DETAIL = 200

        // How much of the merge process' output lands in the merge-failure message.
        private const val MERGE_ERROR_LEN = 300

        // Grace period after writing 'q' to stdin before ffmpeg is killed: first wait, then force.
        private const val FORCE_KILL_WAIT_MS = 2000L

        // Grace period [dispose] waits for a graceful exit before it kills a leftover process.
        private const val DISPOSE_WAIT_MS = 3000L

        // Timer resolution of the elapsed readout.
        private const val TICKER_INTERVAL_MS = 200L

        fun defaultRecordingsDir(): File {
            val home = System.getProperty("user.home") ?: "."
            return File(home, ".churchpresenter/Recordings")
        }
    }
}
