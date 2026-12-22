package org.churchpresenter.audiorecorder.engine

import java.io.File

/**
 * Builds ffmpeg command lines for recording. Pure function (no process execution) so it's unit-testable.
 */
object FfmpegRecordingCommand {

    fun build(
        ffmpegPath: String,
        request: AudioRecordingRequest,
        osName: String = System.getProperty("os.name") ?: "",
    ): List<String> {
        val os = osName.lowercase()
        val input = when {
            os.contains("win") -> windowsDshowInput(request.deviceId)
            os.contains("mac") || os.contains("darwin") -> macAvFoundationInput(request.deviceId)
            else -> linuxInput(request.deviceId)
        }
        val cmd = mutableListOf(
            ffmpegPath,
            "-hide_banner",
            "-loglevel", "info",
            "-y",
        )
        cmd.addAll(input)
        // no video
        cmd.add("-vn")
        // The operator's gain/attenuation is folded in first, so the level meter (the astats chain
        // below) reads the level that will actually be recorded: turning the gain up moves the
        // green bar up, which is the feedback the operator is adjusting against. (With auto-gain on,
        // the meter still reads this pre-AGC input, so a quiet input stays visible on the bars.)
        val filters = mutableListOf<String>()
        if (request.gainDb != 0) filters.add("volume=${request.gainDb}dB")
        // Fold the sample-rate and channel conversion in before the meter, so the green level reads
        // exactly what the encoder will get. Left as output -ar/-ac, the conversion happens after the
        // meter: a multichannel mixer downmixed to stereo could show a level while the channel
        // carrying the signal was dropped from the recording.
        filters.add("aformat=sample_rates=${request.sampleRate}:channel_layouts=${channelLayout(request.channels)}")
        // Three pass-through filters drive the green level meter in the tab:
        //  - asetnsamples re-chunks the input into 1024-sample (~21ms) frames. Without this, ffmpeg's
        //    dshow capture delivers ~500ms buffers, so astats only reports twice a second. Measured
        //    on the real device: 1.8 samples/s without, 37.8/s with.
        //  - astats=metadata=1:reset=1 computes per-frame stats; reset=1 keeps them independent.
        //  - ametadata=mode=print dumps each frame's peak level (dBFS) to stderr ~38 times a second.
        // asetnsamples only pads the final partial frame with zeros on stop (~21ms), so the
        // recording itself is untouched.
        filters.add("asetnsamples=n=1024:p=1")
        filters.add("astats=metadata=1:reset=1")
        filters.add("ametadata=mode=print")
        // Automatic gain control: normalize the recorded audio toward a comfortable level, so a
        // quiet input still lands in a good range (the recording's own level is evened out). It sits
        // after the meter chain, so the green bars keep reading the raw input instead of always
        // looking full, and the level the operator sees is the level coming in.
        //
        // speechnorm is used, not dynaudnorm: the latter truncates the file to one buffer on the
        // app's stop path (it drops its buffered audio when ffmpeg quits on 'q', so a 4s take came
        // out as 0.5s). speechnorm flushes cleanly and also tames loud passages instead of just
        // boosting quiet ones. rms=0.12 targets a comfortable ~-18dB level; expansion caps the
        // boost a genuinely quiet input gets and compression caps how far a loud one is pulled
        // down, so neither extreme clips. link=1 keeps the stereo image (one gain for both
        // channels).
        if (request.autoGain) {
            filters.add("speechnorm=peak=0.89:rms=0.12:expansion=30:compression=5:raise=0.05:fall=0.05:link=1")
        }
        cmd.addAll(listOf("-af", filters.joinToString(",")))
        // audio encoding (the filter chain already fixed the sample rate and channel count)
        cmd.addAll(encodingArgs(request))
        // output
        cmd.add(request.outputFile)
        return cmd
    }

    internal fun windowsDshowInput(deviceId: String): List<String> {
        val name = deviceId.ifBlank { "default" }
        // dshow requires an actual device name. "default" should be resolved by the caller to the
        // first enumerated device; if it still arrives here, try the literal name and let ffmpeg error clearly.
        val deviceArg = "audio=$name"
        return listOf("-f", "dshow", "-i", deviceArg)
    }
    internal fun macAvFoundationInput(deviceId: String): List<String> {
        // avfoundation: ":<audioIndex>" (colon prefix means no video)
        val id = deviceId.ifBlank { ":default" }
        val av = if (id.startsWith(":")) id else ":$id"
        // ":default" is not valid; use ":0" as a common default, but caller should resolve.
        val resolved = if (av == ":default") ":0" else av
        return listOf("-f", "avfoundation", "-i", resolved)
    }

    internal fun linuxInput(deviceId: String): List<String> {
        val name = deviceId.ifBlank { "default" }
        return listOf("-f", "pulse", "-i", name)
    }

    internal fun encodingArgs(request: AudioRecordingRequest): List<String> {
        // No -ar/-ac here: the filter chain's aformat has already fixed the sample rate and channel
        // count before the meter, so the encoder sees exactly what the meter measured.
        val base = mutableListOf<String>()
        when (request.format) {
            AudioFormat.MP3 -> {
                val br = request.bitrateKbps.coerceIn(64, 320)
                base += listOf("-c:a", "libmp3lame", "-b:a", "${br}k")
            }
            AudioFormat.WAV -> {
                base += listOf("-c:a", "pcm_s16le")
            }
            AudioFormat.FLAC -> {
                base += listOf("-c:a", "flac")
            }
            AudioFormat.OGG -> {
                val br = request.bitrateKbps.coerceIn(64, 320)
                base += listOf("-c:a", "libvorbis", "-b:a", "${br}k")
            }
        }
        return base
    }

    /** The channel-layout name the [aformat] filter converts to, matching the request's channels. */
    internal fun channelLayout(channels: Int): String =
        if (channels.coerceIn(1, 2) == 1) "mono" else "stereo"

    /** Command to concat segments into [output] (same codec, stream copy). */
    fun buildConcat(
        ffmpegPath: String,
        listFile: File,
        output: String,
    ): List<String> = listOf(
        ffmpegPath, "-hide_banner", "-loglevel", "error", "-y",
        "-f", "concat", "-safe", "0",
        "-i", listFile.absolutePath,
        "-c", "copy",
        output,
    )
}
