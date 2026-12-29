package org.churchpresenter.settings

import kotlinx.serialization.Serializable

/**
 * Persisted defaults for the Audio Recorder tab. All fields have defaults so older settings files
 * (missing this block) deserialize cleanly without a migration.
 */
@Serializable
data class AudioRecordingSettings(
    /** "INPUT" = a system input device (mixer/USB interface/mic); "SYSTEM" = the computer's own sound. */
    val source: String = SOURCE_INPUT,
    /** Device id/name as returned by enumeration; empty means "default device". */
    val deviceId: String = "",
    /** MP3, WAV, FLAC, OGG. */
    val format: String = FORMAT_MP3,
    /** Bitrate for lossy formats (kbps). */
    val bitrateKbps: Int = 128,
    /**
     * Gain applied to recordings, in dB: 0 leaves the level unchanged, positive boosts a quiet
     * input and negative tames a loud one. Set in the tab; folded into ffmpeg's `volume` filter.
     */
    val gainDb: Int = 0,
    val sampleRate: Int = 48000,
    /** Directory to save recordings into; empty means the default app recordings folder. */
    val outputDirectory: String = "",
    /**
     * Shared/network folder a finished recording is copied into when the recording ends, so the
     * worship team can pick it up without touching the machine. Empty disables the upload.
     */
    val sharedFolder: String = "",
    /** Speaker name to append to the recording file name; empty omits it. */
    val speaker: String = "",
    /** Sermon/topic title to append to the recording file name; empty omits it. */
    val title: String = "",
    /** How the level strip's waveform is drawn ([WAVEFORM_STYLE] names); the classic bars by default. */
    val waveformStyle: String = WAVEFORM_BARS,
    /**
     * Keep the floating level indicator in the main window's corner visible even when no recording
     * is running, so the operator always knows at a glance where the recorder is. Off by default:
     * the indicator appears only while a recording is in progress or paused.
     */
    val showLevelIndicatorAlways: Boolean = false,
    /**
     * Automatic gain control: normalizes the recorded audio toward a comfortable level, so a quiet
     * input still lands in a good range. Off by default; the meter keeps reading the raw input.
     */
    val autoGain: Boolean = false,
) {
    companion object {
        const val SOURCE_INPUT = "INPUT"
        const val SOURCE_SYSTEM = "SYSTEM"
        const val FORMAT_MP3 = "MP3"
        const val FORMAT_WAV = "WAV"
        const val FORMAT_FLAC = "FLAC"
        const val FORMAT_OGG = "OGG"
        const val WAVEFORM_BARS = "BARS"
    }
}
