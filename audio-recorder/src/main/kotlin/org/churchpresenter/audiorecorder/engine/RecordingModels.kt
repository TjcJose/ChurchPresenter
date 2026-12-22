package org.churchpresenter.audiorecorder.engine

enum class AudioFormat(val ext: String, val label: String) {
    MP3("mp3", "MP3"),
    WAV("wav", "WAV"),
    FLAC("flac", "FLAC"),
    OGG("ogg", "OGG");

    companion object {
        fun fromName(name: String?): AudioFormat =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: MP3
    }
}

enum class AudioSource(val wire: String) {
    INPUT("INPUT"), // system input device (mixer / USB interface / mic)
    SYSTEM("SYSTEM"); // the computer's own sound, looped back

    companion object {
        /**
         * The [AudioInputDevice.id] a "System sound" choice stands in for: a sentinel, not a real
         * device name, so the recorder knows to resolve a loopback device instead of recording a
         * physical input.
         */
        const val SYSTEM_DEVICE_ID = "@system-sound@"

        fun fromName(name: String?): AudioSource =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: INPUT
    }
}

data class AudioInputDevice(
    val id: String,   // device name used by ffmpeg (dshow) or index/name for other backends
    val label: String,
)

data class AudioRecordingRequest(
    val deviceId: String,          // empty = default device
    val format: AudioFormat = AudioFormat.MP3,
    val bitrateKbps: Int = 128,
    val sampleRate: Int = 48000,
    val channels: Int = 2,
    val outputFile: String,
    /** Gain applied to the recording, in dB: 0 = unchanged, positive boosts, negative attenuates. */
    val gainDb: Int = 0,
    /** Automatic gain control: normalize the recorded audio toward a comfortable level. */
    val autoGain: Boolean = false,
)

/**
 * One astats frame's peak levels, in dBFS. The recording is converted to stereo before the meter,
 * so [leftDb] and [rightDb] are the two channels and [overallDb] is their maximum (what the waveform
 * shows). A silent frame prints "-inf", mapped to the silence floor before this is built.
 */
data class StereoLevel(
    val leftDb: Double,
    val rightDb: Double,
    val overallDb: Double,
)

/** How the level strip's waveform is drawn; the operator picks one in the config dialog. */
enum class WaveformStyle {
    /** Discrete rounded bars, mirrored around the centre line (the original look). */
    BARS,

    /** A filled, symmetric waveform — an audio editor's solid view. */
    SOLID,

    /** A single thin outline following the waveform, no fill. */
    THIN;

    companion object {
        fun fromName(name: String?): WaveformStyle =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: BARS
    }
}

sealed class RecorderState {
    data object Idle : RecorderState()
    data class Recording(
        val startedAtNanos: Long,
        val accumulatedNanos: Long = 0L,
        val outputFile: String,
        val segmentIndex: Int = 1,
        val segments: List<String> = emptyList(),
    ) : RecorderState()
    data class Paused(
        val accumulatedNanos: Long,
        val outputFile: String,
        val segmentIndex: Int,
        val segments: List<String>,
    ) : RecorderState()
    data class Stopping(val outputFile: String) : RecorderState()

    /**
     * Why a recording ended in an error. The tab maps each [reason] to a short, user-facing,
     * localized sentence; the raw ffmpeg output is kept out of that sentence and offered only as a
     * small technical [detail] line.
     */
    data class Error(
        val reason: RecorderError,
        val lastFile: String? = null,
        val detail: String? = null,
    ) : RecorderState()
}

enum class RecorderError {
    FFMPEG_NOT_FOUND,
    DEVICE_NOT_FOUND,
    NO_SYSTEM_SOUND_DEVICE,
    SEGMENT_NOT_SAVED,
    RECORDING_FAILED,
    MERGE_FAILED,
}
