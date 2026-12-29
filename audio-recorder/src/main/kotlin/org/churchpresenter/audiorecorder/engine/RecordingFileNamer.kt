package org.churchpresenter.audiorecorder.engine

import java.io.File
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Default recording file name: yyyy.MM.dd.<weekday><period>[.<speaker>][.<title>], e.g.
 * 2026.12.14.周一上午.张三.讲道.mp3
 *
 * Period (local time):
 * - 上午: 08:00 <= t < 12:00
 * - 下午: 12:00 <= t < 18:00
 * - 晚上: 18:00 <= t < next day 08:00 (covers the late night / early morning gap)
 *
 * If the target exists, append a number before the extension: ...周一上午2.mp3, ...周一上午3.mp3, ...
 */
object RecordingFileNamer {
    private val DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy.MM.dd")

    // The leading date/weekday/period segment every recorded file name starts with, e.g. the
    // "2026.12.14.周一上午" in "2026.12.14.周一上午.张三.讲道.mp3". Anchored so a name that merely
    // contains one somewhere later is not mistaken for it.
    private val DATE_PREFIX: Regex =
        Regex("""^\d{4}\.\d{2}\.\d{2}\.(周一|周二|周三|周四|周五|周六|周日)(上午|下午|晚上)""")

    fun defaultBaseName(now: LocalDateTime): String {
        val date = DATE_FMT.format(now)
        val weekday = weekdayZh(now.dayOfWeek)
        val period = periodZh(now.hour)
        return "$date.$weekday$period"
    }

    /** [defaultBaseName] plus the optional speaker and title segments, each sanitised for a file name. */
    fun baseName(now: LocalDateTime, speaker: String, title: String): String =
        baseNameWith(defaultBaseName(now), speaker, title)

    /**
     * [prefix] plus the optional speaker and title segments, each sanitised for a file name — the
     * tail of [baseName] with a caller-supplied prefix, so renaming a recording keeps the day it was
     * recorded under instead of taking today's.
     */
    fun baseNameWith(prefix: String, speaker: String, title: String): String {
        val base = StringBuilder(prefix)
        val sp = sanitize(speaker)
        val ti = sanitize(title)
        if (sp.isNotEmpty()) base.append('.').append(sp)
        if (ti.isNotEmpty()) base.append('.').append(ti)
        return base.toString()
    }

    /**
     * The leading date/weekday/period segment of a recording file name (e.g. "2026.12.14.周一上午"),
     * or null when the name does not start with one — a file the operator renamed by hand — so the
     * caller can fall back to today's segment.
     */
    fun datePrefix(fileName: String): String? = DATE_PREFIX.find(fileName)?.value

    /**
     * The file a rename of [renaming] lands on: [prefix] plus the speaker/title, then a collision
     * number before the extension, in [renaming]'s own directory. [renaming] itself is the only
     * existing file the target may be — the same name means there is nothing to do, and it is
     * returned as-is rather than skipped.
     */
    fun resolveRename(
        prefix: String,
        extension: String,
        speaker: String,
        title: String,
        renaming: File,
    ): File {
        val dir = renaming.parentFile ?: return renaming
        val ext = extension.trim().trimStart('.').ifEmpty { "mp3" }
        val base = baseNameWith(prefix, speaker, title)
        val first = File(dir, "$base.$ext")
        if (!first.exists() || first.absolutePath == renaming.absolutePath) return first
        var n = 2
        while (true) {
            val candidate = File(dir, "$base$n.$ext")
            if (!candidate.exists() || candidate.absolutePath == renaming.absolutePath) return candidate
            n++
        }
    }

    /**
     * A value the operator typed that is also part of a file name: characters Windows forbids
     * (`\ / : * ? " < > |`) and any control/whitespace are dropped, and leading/trailing dots and
     * spaces are trimmed so a segment can't be empty or end the base with a dot.
     */
    fun sanitize(value: String): String =
        value
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "")
            .trim()
            .trim('.')

    fun periodZh(hour: Int): String = when (hour) {
        in 8..11 -> "上午"
        in 12..17 -> "下午"
        else -> "晚上" // 18-23 and 00-07
    }

    fun weekdayZh(day: DayOfWeek): String = when (day) {
        DayOfWeek.MONDAY -> "周一"
        DayOfWeek.TUESDAY -> "周二"
        DayOfWeek.WEDNESDAY -> "周三"
        DayOfWeek.THURSDAY -> "周四"
        DayOfWeek.FRIDAY -> "周五"
        DayOfWeek.SATURDAY -> "周六"
        DayOfWeek.SUNDAY -> "周日"
    }

    /** Resolve a non-colliding file in [outputDir] for [now] and [extension] (no dot). */
    fun resolve(
        now: LocalDateTime,
        outputDir: File,
        extension: String,
        speaker: String = "",
        title: String = "",
        exists: (File) -> Boolean = { it.exists() },
    ): File {
        val ext = extension.trim().trimStart('.').ifEmpty { "mp3" }
        val base = baseName(now, speaker, title)
        val first = File(outputDir, "$base.$ext")
        if (!exists(first)) return first
        var n = 2
        while (true) {
            val candidate = File(outputDir, "$base$n.$ext")
            if (!exists(candidate)) return candidate
            n++
        }
    }

    /** Name for a segment file belonging to a final recording [finalFile]. */
    fun segmentFile(finalFile: File, index: Int): File {
        val name = finalFile.nameWithoutExtension
        val ext = finalFile.extension
        val suffix = index.toString().padStart(3, '0')
        return finalFile.parentFile.resolve("$name.part$suffix.$ext")
    }
}
