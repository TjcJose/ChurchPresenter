package org.churchpresenter.audiorecorder.engine

import java.io.BufferedWriter
import java.io.OutputStreamWriter
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

// astats prints "-inf" for a silent frame; map that to a floor dB so the meter still reads 0.
private const val SILENCE_DB = -60.0

// The most recent stderr lines kept for the onExit tail (also caps memory on a very chatty ffmpeg).
private const val MAX_STDERR_LINES = 200

// How many of the kept lines the onExit tail is made of.
private const val STDERR_TAIL_LINES = 10

/**
 * Runs a single ffmpeg recording process. Not @Composable, no coroutines dependency in the core;
 * caller drives it from a ViewModel coroutine/IO thread.
 */
class RecordingProcess(
    private val command: List<String>,
    private val onExit: (exitCode: Int, stderrTail: String) -> Unit,
) {
    /** Called from the drain thread with the peak level in dBFS that astats printed. */
    var onLevel: ((Double) -> Unit)? = null

    @Volatile private var process: Process? = null
    private val stderrLines = ArrayDeque<String>(64)
    private val lock = Any()

    // astats=metadata=1:reset=1 + ametadata=mode=print emits one line per audio frame (~38/s):
    //   [Parsed_ametadata_1 @ ...] lavfi.astats.Overall.Peak_level=-18.063656
    // A silent frame prints "-inf"; that is mapped to SILENCE_DB so the meter falls back to 0
    // instead of freezing on the last level it heard.
    private val peakRegex = Regex("lavfi\\.astats\\.Overall\\.Peak_level=(-inf|-?\\d+\\.?\\d*)")

    fun start() {
        val pb = ProcessBuilder(command)
        pb.redirectErrorStream(true)
        val p = pb.start()
        process = p
        // drain output to avoid blocking
        thread(name = "audio-recorder-ffmpeg", isDaemon = true) {
            try {
                p.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        val isMeter = line.contains("Parsed_ametadata")
                        if (!isMeter) {
                            synchronized(lock) {
                                if (stderrLines.size >= MAX_STDERR_LINES) stderrLines.removeFirst()
                                stderrLines.addLast(line)
                            }
                        }
                        onLevel?.let { cb ->
                            val raw = peakRegex.find(line)?.groupValues?.getOrNull(1)
                            if (raw != null) {
                                val db = when (raw) {
                                    "-inf" -> SILENCE_DB
                                    else -> raw.toDoubleOrNull()
                                }
                                if (db != null) cb(db)
                            }
                        }
                    }
                }
            } catch (_: Throwable) {
            } finally {
                val code = try { p.waitFor() } catch (_: Throwable) { -1 }
                val tail = synchronized(lock) { stderrLines.toList().takeLast(STDERR_TAIL_LINES).joinToString(" | ") }
                onExit(code, tail)
            }
        }
    }

    /** Request graceful stop: ffmpeg quits when it reads 'q' on stdin. */
    fun requestStopGracefully() {
        val p = process ?: return
        try {
            val w = BufferedWriter(OutputStreamWriter(p.outputStream))
            w.write("q")
            w.newLine()
            w.flush()
        } catch (_: Throwable) {
            // process may already be gone
        }
    }

    fun waitFor(timeoutMs: Long): Int {
        val p = process ?: return -1
        val finished = try {
            p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: Throwable) {
            false
        }
        if (!finished) {
            try { p.destroyForcibly() } catch (_: Throwable) {}
        }
        return try { p.exitValue() } catch (_: Throwable) { -1 }
    }

    fun isAlive(): Boolean = process?.isAlive == true

    fun forceKill() {
        try { process?.destroyForcibly() } catch (_: Throwable) {}
    }
}
