package org.churchpresenter.audiorecorder.engine

import org.churchpresenter.sharedui.utils.CommandRunner
import org.churchpresenter.sharedui.utils.readCommandOutput

/**
 * Enumerates audio input (capture) devices via ffmpeg. Pure parsing + an injectable [CommandRunner]
 * so tests feed fixture output (same pattern as canvas-engine CameraEnumeration).
 */
object AudioDeviceCatalog {

    fun listInputDevices(
        ffmpegPath: String,
        osName: String = System.getProperty("os.name") ?: "",
        run: CommandRunner = ::readCommandOutput,
    ): List<AudioInputDevice> {
        val os = osName.lowercase()
        return when {
            os.contains("win") -> listWindowsDshow(ffmpegPath, run)
            os.contains("mac") || os.contains("darwin") -> listMacAvFoundation(ffmpegPath, run)
            else -> listLinux(ffmpegPath, run)
        }
    }

    internal fun listWindowsDshow(ffmpegPath: String, run: CommandRunner): List<AudioInputDevice> {
        // ffmpeg -list_devices true -f dshow -i dummy  (prints to stderr, readCommandOutput merges)
        val res = run(listOf(ffmpegPath, "-hide_banner", "-list_devices", "true", "-f", "dshow", "-i", "dummy"), 10)
        return parseDshowAudioDevices(res.output)
    }

    /**
     * Parse ffmpeg dshow device listing. Two shapes are in the wild:
     *
     * - ffmpeg 9.x (this app's build): per-line "Device Name" (audio) / "Device Name" (video) tags,
     *   with no section header:
     *       [in#0 @ ...] "麦克风 (Jabra SPEAK 410 USB)" (audio)
     *       [in#0 @ ...]   Alternative name "@device_cm_{...}"
     * - older ffmpeg: a "DirectShow audio devices" section header, then quoted names with
     *   "Alternative name" lines below them.
     */
    internal fun parseDshowAudioDevices(output: String): List<AudioInputDevice> {
        val devices = mutableListOf<AudioInputDevice>()
        var inAudioSection = false
        val nameRegex = Regex("\"([^\"]+)\"")
        for (raw in output.lines()) {
            val line = raw.trim()
            val lower = line.lowercase()
            val name = nameRegex.find(line)?.groupValues?.getOrNull(1)
            when {
                // New format: a line tagged (audio) is an audio capture device.
                lower.contains("(audio)") ->
                    name?.let { devices.add(AudioInputDevice(id = it, label = it)) }
                lower.contains("(video)") -> inAudioSection = false
                lower.contains("directshow audio devices") -> inAudioSection = true
                lower.contains("directshow video devices") -> inAudioSection = false
                // Old format: inside the audio section, quoted names (not the Alternative name lines).
                inAudioSection && !lower.contains("alternative name") ->
                    name?.let { devices.add(AudioInputDevice(id = it, label = it)) }
            }
        }
        // de-dup by id preserving order
        val seen = LinkedHashSet<String>()
        return devices.filter { seen.add(it.id) }
    }

    internal fun listMacAvFoundation(ffmpegPath: String, run: CommandRunner): List<AudioInputDevice> {
        val res = run(listOf(ffmpegPath, "-hide_banner", "-f", "avfoundation", "-list_devices", "true", "-i", ""), 10)
        return parseAvFoundationAudioDevices(res.output)
    }

    /**
     * Parse avfoundation listing. Audio devices are under "AVFoundation audio devices:" as
     * [AVFoundation indev @ ...] [0] Built-in Microphone
     */
    internal fun parseAvFoundationAudioDevices(output: String): List<AudioInputDevice> {
        val devices = mutableListOf<AudioInputDevice>()
        var inAudio = false
        val lineRegex = Regex("\\[(\\d+)]\\s+(.+)")
        for (raw in output.lines()) {
            val line = raw.trim()
            val lower = line.lowercase()
            when {
                lower.contains("avfoundation audio devices") -> inAudio = true
                lower.contains("avfoundation video devices") -> {
                    // Video comes before audio on some builds; only stop once audio was seen.
                    if (inAudio) break
                    inAudio = false
                }
                inAudio -> parseAvFoundationDeviceLine(line, lineRegex, devices)
            }
        }
        return devices
    }

    private fun parseAvFoundationDeviceLine(line: String, regex: Regex, out: MutableList<AudioInputDevice>) {
        val m = regex.find(line) ?: return
        val idx = m.groupValues[1]
        val name = m.groupValues[2].trim()
        if (name.isNotEmpty()) out.add(AudioInputDevice(id = ":$idx", label = name))
    }

    internal fun listLinux(ffmpegPath: String, run: CommandRunner): List<AudioInputDevice> {
        // Try pactl first for friendly names
        val pactl = run(listOf("pactl", "list", "short", "sources"), 5)
        val fromPactl = parsePactlSources(pactl.output)
        if (fromPactl.isNotEmpty()) return fromPactl
        // Fallback: ffmpeg pulse sources
        val res = run(listOf(ffmpegPath, "-hide_banner", "-sources", "pulse"), 10)
        val fromFfmpeg = parseFfmpegPulseSources(res.output)
        if (fromFfmpeg.isNotEmpty()) return fromFfmpeg
        // Last resort: default
        return listOf(AudioInputDevice(id = "default", label = "Default"))
    }

    /**
     * The device that records what the computer itself is playing -- a loopback capture device such
     * as Windows' "Stereo Mix" (立体声混音) or "What U Hear", or a PulseAudio monitor source. Null
     * when none is enabled or installed; system sound then cannot be captured.
     */
    fun findSystemSoundDevice(devices: List<AudioInputDevice>): AudioInputDevice? =
        devices.firstOrNull { d ->
            val n = d.label.lowercase()
            SYSTEM_SOUND_MARKERS.any { n.contains(it) }
        }

    private val SYSTEM_SOUND_MARKERS = listOf(
        "stereo mix", "立体声混音", "what u hear", "wave out mix", "loopback", "monitor", "混合",
    )

    internal fun parsePactlSources(output: String): List<AudioInputDevice> {
        // lines: <index>\t<name>\t<driver>\t<spec>\t<state>
        return output.lines().mapNotNull { raw ->
            val parts = raw.trim().split(Regex("\\s+"), limit = 3)
            if (parts.size < 2) return@mapNotNull null
            val name = parts[1].trim()
            if (name.isEmpty()) return@mapNotNull null
            // skip monitor sources? keep them (useful for loopback later) but label them; for now include all
            AudioInputDevice(id = name, label = name)
        }
    }

    internal fun parseFfmpegPulseSources(output: String): List<AudioInputDevice> {
        // lines like: * default [Default Audio Device]
        val devices = mutableListOf<AudioInputDevice>()
        val regex = Regex("^\\s*[* ]?\\s*(\\S+)\\s+\\[(.+)]\\s*$")
        for (raw in output.lines()) {
            val m = regex.find(raw) ?: continue
            val id = m.groupValues[1]
            val label = m.groupValues[2].trim().ifEmpty { id }
            devices.add(AudioInputDevice(id = id, label = label))
        }
        return devices
    }
}
