package org.churchpresenter.audiorecorder.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FfmpegRecordingCommandTest {

    @Test
    fun `windows dshow mp3 command uses device name and encoding`() {
        val req = AudioRecordingRequest(
            deviceId = "Digital Audio Interface (Qu-16)",
            format = AudioFormat.MP3,
            bitrateKbps = 128,
            outputFile = "C:/rec/2026.12.14.周一上午.mp3",
        )
        val cmd = FfmpegRecordingCommand.build("C:/ffmpeg.exe", req, osName = "Windows 11")
        assertEquals("C:/ffmpeg.exe", cmd.first())
        assertTrue(cmd.contains("-f"))
        assertTrue(cmd.contains("dshow"))
        val i = cmd.indexOf("-i")
        assertTrue(i >= 0)
        assertEquals("audio=Digital Audio Interface (Qu-16)", cmd[i + 1])
        assertTrue(cmd.contains("libmp3lame"))
        assertTrue(cmd.contains("128k"))
        assertTrue(cmd.contains("-vn"))
        assertEquals("C:/rec/2026.12.14.周一上午.mp3", cmd.last())
    }

    @Test
    fun `windows wav uses pcm codec and no bitrate`() {
        val req = AudioRecordingRequest(
            deviceId = "Mic (USB)",
            format = AudioFormat.WAV,
            outputFile = "C:/rec/out.wav",
        )
        val cmd = FfmpegRecordingCommand.build("ffmpeg", req, osName = "Windows 10")
        assertTrue(cmd.contains("pcm_s16le"))
        assertTrue(!cmd.contains("libmp3lame"))
        assertTrue(!cmd.contains("-b:a"))
    }

    @Test
    fun `mac avfoundation uses colon index`() {
        val req = AudioRecordingRequest(
            deviceId = ":1",
            format = AudioFormat.MP3,
            outputFile = "/tmp/out.mp3",
        )
        val cmd = FfmpegRecordingCommand.build("ffmpeg", req, osName = "Mac OS X")
        assertTrue(cmd.contains("avfoundation"))
        val i = cmd.indexOf("-i")
        assertEquals(":1", cmd[i + 1])
    }

    @Test
    fun `linux pulse uses device id`() {
        val req = AudioRecordingRequest(
            deviceId = "alsa_input.usb-Qu16.analog-stereo",
            format = AudioFormat.MP3,
            outputFile = "/tmp/out.mp3",
        )
        val cmd = FfmpegRecordingCommand.build("ffmpeg", req, osName = "Linux")
        assertTrue(cmd.contains("pulse"))
        val i = cmd.indexOf("-i")
        assertEquals("alsa_input.usb-Qu16.analog-stereo", cmd[i + 1])
    }

    @Test
    fun `positive gain folds a volume boost into the filter chain first`() {
        val req = AudioRecordingRequest(
            deviceId = "Mic (USB)",
            format = AudioFormat.MP3,
            outputFile = "C:/rec/out.mp3",
            gainDb = 6,
        )
        val cmd = FfmpegRecordingCommand.build("ffmpeg", req, osName = "Windows 10")
        val filter = cmd[cmd.indexOf("-af") + 1]
        assertTrue(filter.startsWith("volume=6dB,"), "expected volume boost first, got: $filter")
        // The meter (astats) still follows, so it reads the level that will actually be recorded.
        assertTrue(filter.contains("astats=metadata=1"), "level meter missing: $filter")
    }

    @Test
    fun `negative gain folds a volume attenuation into the filter chain first`() {
        val req = AudioRecordingRequest(
            deviceId = "Mic (USB)",
            format = AudioFormat.WAV,
            outputFile = "C:/rec/out.wav",
            gainDb = -12,
        )
        val cmd = FfmpegRecordingCommand.build("ffmpeg", req, osName = "Windows 10")
        val filter = cmd[cmd.indexOf("-af") + 1]
        assertTrue(filter.startsWith("volume=-12dB,"), "expected volume attenuation first, got: $filter")
    }

    @Test
    fun `default gain leaves the filter chain with no volume filter`() {
        val req = AudioRecordingRequest(
            deviceId = "Mic (USB)",
            format = AudioFormat.MP3,
            outputFile = "C:/rec/out.mp3",
        )
        val cmd = FfmpegRecordingCommand.build("ffmpeg", req, osName = "Windows 10")
        val filter = cmd[cmd.indexOf("-af") + 1]
        assertFalse(filter.contains("volume="), "no volume filter expected, got: $filter")
        // The conversion is folded in before the meter, so the green level reads the recorded signal.
        assertTrue(
            filter.startsWith("aformat=sample_rates=48000:channel_layouts=stereo,"),
            "expected the conversion before the meter, got: $filter",
        )
        assertTrue(filter.contains("asetnsamples=n=1024:p=1,"), "meter chain expected, got: $filter")
    }

    @Test
    fun `the meter reads the converted signal that the encoder will get`() {
        val req = AudioRecordingRequest(
            deviceId = "Digital Audio Interface (Qu-16)",
            format = AudioFormat.WAV,
            outputFile = "C:/rec/out.wav",
            sampleRate = 44100,
            channels = 1,
        )
        val cmd = FfmpegRecordingCommand.build("ffmpeg", req, osName = "Windows 10")
        val filter = cmd[cmd.indexOf("-af") + 1]
        // aformat comes before astats, so the level meter measures the mono/44.1k signal the encoder
        // receives -- not the device's original channels, which a stereo downmix may have dropped.
        val conversion = filter.indexOf("aformat=sample_rates=44100:channel_layouts=mono")
        val meter = filter.indexOf("astats=metadata=1")
        assertTrue(conversion in 0 until meter, "conversion must precede the meter, got: $filter")
        // The encoder relies on the chain's conversion; no separate -ar/-ac on the output.
        assertFalse(cmd.contains("-ar"), "no -ar on output, got: $cmd")
        assertFalse(cmd.contains("-ac"), "no -ac on output, got: $cmd")
    }

    @Test
    fun `auto gain appends the normalizer after the meter chain`() {
        val req = AudioRecordingRequest(
            deviceId = "Mic (USB)",
            format = AudioFormat.MP3,
            outputFile = "C:/rec/out.mp3",
            autoGain = true,
        )
        val cmd = FfmpegRecordingCommand.build("ffmpeg", req, osName = "Windows 10")
        val filter = cmd[cmd.indexOf("-af") + 1]
        // The meter (astats) reads the raw input; the normalizer sits after it, so a quiet input
        // still reads low on the bars while the saved audio is evened out to a comfortable level.
        val meter = filter.indexOf("astats=metadata=1")
        val gain = filter.indexOf("speechnorm=")
        assertTrue(meter in 0 until gain, "the normalizer must follow the meter, got: $filter")
        assertTrue(
            filter.contains("speechnorm=peak=0.89:rms=0.12:expansion=30:compression=5:raise=0.05:fall=0.05:link=1"),
            "unexpected auto-gain: $filter",
        )
    }

    @Test
    fun `auto gain off leaves no normalizer in the chain`() {
        val req = AudioRecordingRequest(
            deviceId = "Mic (USB)",
            format = AudioFormat.MP3,
            outputFile = "C:/rec/out.mp3",
        )
        val cmd = FfmpegRecordingCommand.build("ffmpeg", req, osName = "Windows 10")
        val filter = cmd[cmd.indexOf("-af") + 1]
        assertFalse(filter.contains("speechnorm"), "no normalizer expected, got: $filter")
    }

    @Test
    fun `concat command uses stream copy`() {
        val cmd = FfmpegRecordingCommand.buildConcat("ffmpeg", java.io.File("/tmp/list.txt"), "/tmp/out.mp3")
        assertTrue(cmd.contains("-f"))
        assertTrue(cmd.contains("concat"))
        assertTrue(cmd.contains("-c"))
        assertTrue(cmd.contains("copy"))
        assertEquals("/tmp/out.mp3", cmd.last())
    }
}
