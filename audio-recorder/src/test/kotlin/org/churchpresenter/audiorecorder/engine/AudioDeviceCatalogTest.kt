package org.churchpresenter.audiorecorder.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AudioDeviceCatalogTest {

    @Test
    fun `parses windows dshow audio devices`() {
        // ffmpeg 9.x per-line "(audio)" tag format -- the shape this app's bundled build prints.
        val output = """
            [in#0 @ 000002a355958640] Could not enumerate video devices (or none found).
            [in#0 @ 000002a355958640] "麦克风 (Jabra SPEAK 410 USB)" (audio)
            [in#0 @ 000002a355958640]   Alternative name "@device_cm_{33D9A762-90C8-11D0-BD43-00A0C911CE86}\wave_{2226E542-1C18-4B2D-AB6E-72F265D65372}"
            Error opening input file dummy.
        """.trimIndent()

        val devices = AudioDeviceCatalog.parseDshowAudioDevices(output)
        assertEquals(1, devices.size)
        assertEquals("麦克风 (Jabra SPEAK 410 USB)", devices[0].label)
        assertEquals("麦克风 (Jabra SPEAK 410 USB)", devices[0].id)
    }

    @Test
    fun `parses legacy dshow audio section format`() {
        // Older ffmpeg: a "DirectShow audio devices" header then quoted names.
        val output = """
            [dshow @ 000001] DirectShow video devices (some may be both video and audio devices)
            [dshow @ 000001]  "OBS Virtual Camera"
            [dshow @ 000001]     Alternative name "@device_pnp_\\?\usb#vid"
            [dshow @ 000001] DirectShow audio devices
            [dshow @ 000001]  "Digital Audio Interface (Qu-16)"
            [dshow @ 000001]     Alternative name "@device_cm_{33D9A762-90C8-11D0-BD43-00A0C911CE86}\wave_{123}"
            [dshow @ 000001]  "Microphone (Realtek Audio)"
            [dshow @ 000001]     Alternative name "@device_cm_{33D9A762-90C8-11D0-BD43-00A0C911CE86}\wave_{456}"
            dummy: Immediate exit requested
        """.trimIndent()

        val devices = AudioDeviceCatalog.parseDshowAudioDevices(output)
        assertEquals(2, devices.size)
        assertEquals("Digital Audio Interface (Qu-16)", devices[0].label)
        assertEquals("Microphone (Realtek Audio)", devices[1].label)
    }

    @Test
    fun `parses mac avfoundation audio devices`() {
        val output = """
            [AVFoundation indev @ 0x] AVFoundation video devices:
            [AVFoundation indev @ 0x] [0] FaceTime HD Camera
            [AVFoundation indev @ 0x] AVFoundation audio devices:
            [AVFoundation indev @ 0x] [0] Built-in Microphone
            [AVFoundation indev @ 0x] [1] Qu-16
        """.trimIndent()
        val devices = AudioDeviceCatalog.parseAvFoundationAudioDevices(output)
        assertEquals(2, devices.size)
        assertEquals(":0", devices[0].id)
        assertEquals("Built-in Microphone", devices[0].label)
        assertEquals("Qu-16", devices[1].label)
    }

    @Test
    fun `parses pactl sources`() {
        val output = """
            0	alsa_output.pci-0000_00_1f.3.analog-stereo.monitor	module-alsa-card.c	s16le 2ch 44100Hz	SUSPENDED
            1	alsa_input.usb-Allen_Heath_Qu-16-00.analog-stereo	module-alsa-card.c	s16le 2ch 48000Hz	IDLE
        """.trimIndent()
        val devices = AudioDeviceCatalog.parsePactlSources(output)
        assertEquals(2, devices.size)
        assertTrue(devices[1].id.contains("Qu-16"))
    }

    @Test
    fun `finds a stereo mix device for system sound capture`() {
        val devices = listOf(
            AudioInputDevice(id = "mic", label = "Microphone (USB)"),
            AudioInputDevice(id = "stereo-mix", label = "Stereo Mix (Realtek Audio)"),
            AudioInputDevice(id = "qu16", label = "Digital Audio Interface (Qu-16)"),
        )
        assertEquals("stereo-mix", AudioDeviceCatalog.findSystemSoundDevice(devices)?.id)
    }

    @Test
    fun `no loopback device means no system sound capture`() {
        val devices = listOf(
            AudioInputDevice(id = "mic", label = "Microphone"),
            AudioInputDevice(id = "qu16", label = "Digital Audio Interface (Qu-16)"),
        )
        assertEquals(null, AudioDeviceCatalog.findSystemSoundDevice(devices))
    }
}
