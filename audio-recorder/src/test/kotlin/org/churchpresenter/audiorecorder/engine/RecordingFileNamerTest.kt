package org.churchpresenter.audiorecorder.engine

import java.io.File
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RecordingFileNamerTest {

    @Test
    fun `morning boundary`() {
        val base = RecordingFileNamer.defaultBaseName(LocalDateTime.of(2026, 12, 14, 8, 0))
        assertEquals("2026.12.14.周一上午", base)
        val base759 = RecordingFileNamer.defaultBaseName(LocalDateTime.of(2026, 12, 14, 7, 59))
        assertEquals("2026.12.14.周一晚上", base759)
    }

    @Test
    fun `afternoon boundary`() {
        assertEquals("2026.12.14.周一上午", RecordingFileNamer.defaultBaseName(LocalDateTime.of(2026, 12, 14, 11, 59)))
        assertEquals("2026.12.14.周一下午", RecordingFileNamer.defaultBaseName(LocalDateTime.of(2026, 12, 14, 12, 0)))
        assertEquals("2026.12.14.周一下午", RecordingFileNamer.defaultBaseName(LocalDateTime.of(2026, 12, 14, 17, 59)))
    }

    @Test
    fun `evening boundary and early morning`() {
        assertEquals("2026.12.14.周一晚上", RecordingFileNamer.defaultBaseName(LocalDateTime.of(2026, 12, 14, 18, 0)))
        assertEquals("2026.12.14.周一晚上", RecordingFileNamer.defaultBaseName(LocalDateTime.of(2026, 12, 14, 23, 30)))
        assertEquals("2026.12.14.周一晚上", RecordingFileNamer.defaultBaseName(LocalDateTime.of(2026, 12, 14, 6, 45)))
        assertEquals("2026.12.14.周一晚上", RecordingFileNamer.defaultBaseName(LocalDateTime.of(2026, 12, 14, 0, 5)))
    }

    @Test
    fun `weekday names`() {
        // 2026-12-14 is a Monday
        assertEquals("2026.12.14.周一上午", RecordingFileNamer.defaultBaseName(LocalDateTime.of(2026, 12, 14, 9, 0)))
        assertEquals("2026.12.13.周日下午", RecordingFileNamer.defaultBaseName(LocalDateTime.of(2026, 12, 13, 13, 0)))
    }

    @Test
    fun `resolve avoids collisions by appending number after period`() {
        val dir = File("build/tmp/namer-test")
        dir.mkdirs()
        val now = LocalDateTime.of(2026, 12, 14, 9, 30) // Monday morning
        val existing = mutableSetOf<File>()
        fun fakeExists(f: File): Boolean = f in existing

        val first = RecordingFileNamer.resolve(now, dir, "mp3", exists = ::fakeExists)
        assertEquals("2026.12.14.周一上午.mp3", first.name)
        existing.add(first)

        val second = RecordingFileNamer.resolve(now, dir, "mp3", exists = ::fakeExists)
        assertEquals("2026.12.14.周一上午2.mp3", second.name)
        existing.add(second)

        val third = RecordingFileNamer.resolve(now, dir, "mp3", exists = ::fakeExists)
        assertEquals("2026.12.14.周一上午3.mp3", third.name)
        assertTrue(third.extension == "mp3")
    }

    @Test
    fun `segment file naming`() {
        val finalFile = File("/tmp/2026.12.14.周一上午.mp3")
        val seg1 = RecordingFileNamer.segmentFile(finalFile, 1)
        val seg2 = RecordingFileNamer.segmentFile(finalFile, 2)
        assertEquals("2026.12.14.周一上午.part001.mp3", seg1.name)
        assertEquals("2026.12.14.周一上午.part002.mp3", seg2.name)
    }

    @Test
    fun `speaker and title are appended after the period`() {
        val now = LocalDateTime.of(2026, 12, 14, 9, 30) // Monday morning
        assertEquals("2026.12.14.周一上午.张三.主日讲道", RecordingFileNamer.baseName(now, "张三", "主日讲道"))
    }

    @Test
    fun `empty speaker or title is simply omitted`() {
        val now = LocalDateTime.of(2026, 12, 14, 9, 30)
        assertEquals("2026.12.14.周一上午", RecordingFileNamer.baseName(now, "", ""))
        assertEquals("2026.12.14.周一上午.张三", RecordingFileNamer.baseName(now, "张三", ""))
        assertEquals("2026.12.14.周一上午.主日讲道", RecordingFileNamer.baseName(now, "", "主日讲道"))
    }

    @Test
    fun `illegal file name characters are dropped from speaker and title`() {
        val now = LocalDateTime.of(2026, 12, 14, 9, 30)
        assertEquals("2026.12.14.周一上午.张三.主日讲道第二部分",
            RecordingFileNamer.baseName(now, "张三", "主日讲道:第二部分"))
        assertEquals("2026.12.14.周一上午.abcdefghij",
            RecordingFileNamer.baseName(now, "a/b\\c:d*e?f\"g<h>i|j", ""))
    }

    @Test
    fun `resolve names a collision after speaker and title`() {
        val dir = File("build/tmp/namer-spk")
        dir.mkdirs()
        val now = LocalDateTime.of(2026, 12, 14, 9, 30)
        val existing = mutableSetOf<File>()
        val first = RecordingFileNamer.resolve(
            now, dir, "mp3", speaker = "张三", title = "主日讲道", exists = { it in existing },
        )
        assertEquals("2026.12.14.周一上午.张三.主日讲道.mp3", first.name)
        existing.add(first)
        val second = RecordingFileNamer.resolve(
            now, dir, "mp3", speaker = "张三", title = "主日讲道", exists = { it in existing },
        )
        assertEquals("2026.12.14.周一上午.张三.主日讲道2.mp3", second.name)
    }

    @Test
    fun `datePrefix matches only the leading date weekday period segment`() {
        assertEquals("2026.12.14.周一上午", RecordingFileNamer.datePrefix("2026.12.14.周一上午.张三.讲道.mp3"))
        // A name that merely contains a date-like run later is not mistaken for the prefix.
        assertEquals(null, RecordingFileNamer.datePrefix("张三.2026.12.14.周一上午.mp3"))
        assertEquals(null, RecordingFileNamer.datePrefix("讲道.mp3"))
        assertEquals("2026.12.13.周日下午", RecordingFileNamer.datePrefix("2026.12.13.周日下午.mp3"))
    }

    @Test
    fun `baseNameWith appends speaker and title to a caller supplied prefix`() {
        assertEquals("2026.12.14.周一上午.张三.讲道", RecordingFileNamer.baseNameWith("2026.12.14.周一上午", "张三", "讲道"))
        assertEquals("2026.12.14.周一上午.张三", RecordingFileNamer.baseNameWith("2026.12.14.周一上午", "张三", ""))
        assertEquals("2026.12.14.周一上午", RecordingFileNamer.baseNameWith("2026.12.14.周一上午", "", ""))
    }

    @Test
    fun `resolveRename keeps the recorded date prefix and appends speaker and title`() {
        val dir = File("build/tmp/namer-rename")
        dir.mkdirs()
        val old = File(dir, "2026.12.14.周一上午.张三.旧题目.mp3")
        old.writeText("data")
        val target = RecordingFileNamer.resolveRename(
            "2026.12.14.周一上午", "mp3", "张三", "新题目", old,
        )
        assertEquals("2026.12.14.周一上午.张三.新题目.mp3", target.name)
    }

    @Test
    fun `resolveRename returns the file itself when the name is unchanged`() {
        val dir = File("build/tmp/namer-rename-same")
        dir.mkdirs()
        val old = File(dir, "2026.12.14.周一上午.张三.讲道.mp3")
        old.writeText("data")
        val target = RecordingFileNamer.resolveRename(
            "2026.12.14.周一上午", "mp3", "张三", "讲道", old,
        )
        assertEquals(old.absolutePath, target.absolutePath)
    }

    @Test
    fun `resolveRename avoids an existing target by adding a collision number`() {
        val dir = File("build/tmp/namer-rename-collide")
        dir.mkdirs()
        val old = File(dir, "2026.12.14.周一上午.张三.旧题目.mp3")
        old.writeText("data")
        val existing = File(dir, "2026.12.14.周一上午.张三.新题目.mp3")
        existing.writeText("occupied")
        val target = RecordingFileNamer.resolveRename(
            "2026.12.14.周一上午", "mp3", "张三", "新题目", old,
        )
        assertEquals("2026.12.14.周一上午.张三.新题目2.mp3", target.name)
    }

    @Test
    fun `resolveRename normalises a dotted extension and defaults to mp3`() {
        val dir = File("build/tmp/namer-rename-ext")
        dir.mkdirs()
        val old = File(dir, "2026.12.14.周一上午.张三.旧题目.wav")
        old.writeText("data")
        val target = RecordingFileNamer.resolveRename(
            "2026.12.14.周一上午", ".wav", "张三", "新题目", old,
        )
        assertEquals("2026.12.14.周一上午.张三.新题目.wav", target.name)
    }
}
