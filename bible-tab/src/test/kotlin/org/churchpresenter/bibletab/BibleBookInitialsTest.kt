package org.churchpresenter.bibletab

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The algorithmic book initials behind the search box's quick locate — no config file. The operator
 * types the initials of a book (and a chapter) to jump to it: "csj 1" lands on 创世记 chapter 1.
 */
class BibleBookInitialsTest {

    @Test
    fun `a Chinese name yields the pinyin initial of each character`() {
        assertEquals("csj", BibleBookInitials.of("创世记"))
        assertEquals("cajj", BibleBookInitials.of("出埃及记"))
        assertEquals("yhfy", BibleBookInitials.of("约翰福音"))
    }

    @Test
    fun `a multi-word English name yields one letter per word`() {
        assertEquals("sos", BibleBookInitials.of("Song of Solomon"))
    }

    @Test
    fun `a numbered book keeps the leading number`() {
        assertEquals("1s", BibleBookInitials.of("1 Samuel"))
        assertEquals("1c", BibleBookInitials.of("1 Corinthians"))
        assertEquals("2k", BibleBookInitials.of("2 Kings"))
    }

    @Test
    fun `a single-word English name yields a single letter that callers ignore`() {
        assertEquals("g", BibleBookInitials.of("Genesis"))
        assertEquals("r", BibleBookInitials.of("Revelation"))
        assertEquals("j", BibleBookInitials.of("John"))
    }

    @Test
    fun `apostrophes and hyphens separate initials without contributing letters`() {
        assertEquals("sos", BibleBookInitials.of("Song-of-Solomon"))
        assertEquals("sos", BibleBookInitials.of("Song of Solomon"))
    }
}
