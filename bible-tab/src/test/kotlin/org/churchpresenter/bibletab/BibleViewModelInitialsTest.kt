package org.churchpresenter.bibletab

import org.churchpresenter.bible.SpbFixture
import org.churchpresenter.settings.AppSettings
import org.churchpresenter.settings.BibleSettings
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The initials quick-locate end to end: typing a book's algorithmic initials (and a chapter) in the
 * search box lands on that book. A Chinese-named module resolves 创世记 from "csj", because the
 * initials are derived from the loaded module's own names — no config file, nothing to set up.
 */
class BibleViewModelInitialsTest {

    private lateinit var dir: File
    private lateinit var vm: BibleViewModel

    @BeforeTest
    fun loadChineseBible() {
        dir = Files.createTempDirectory("cp-bible-initials-test").toFile()
        SpbFixture.spbFile(dir, name = "zh.spb", content = SpbFixture.buildContent(
            title = "Chinese Bible",
            books = listOf(
                SpbFixture.Book(1, "创世记", 2),
                SpbFixture.Book(2, "出埃及记", 2),
                SpbFixture.Book(3, "利未记", 2),
                SpbFixture.Book(11, "列王记上", 2),
                SpbFixture.Book(12, "列王记下", 2),
            ),
            verses = listOf(
                SpbFixture.Verse(1, 1, 1, "起初神创造天地"),
                SpbFixture.Verse(1, 2, 1, "第二章第一节"),
                SpbFixture.Verse(2, 1, 1, "以色列人出埃及"),
                SpbFixture.Verse(2, 2, 1, "第二章第一节"),
                SpbFixture.Verse(3, 1, 1, "利未记一节"),
                SpbFixture.Verse(3, 2, 1, "利未记二节"),
                SpbFixture.Verse(11, 1, 1, "列王记上一节"),
                SpbFixture.Verse(11, 2, 1, "列王记上二节"),
                SpbFixture.Verse(12, 1, 1, "列王记下一节"),
                SpbFixture.Verse(12, 2, 1, "列王记下二节"),
            ),
        ))
        vm = BibleViewModel(
            AppSettings(bibleSettings = BibleSettings(storageDirectory = dir.absolutePath, primaryBible = "zh.spb")),
        )
        awaitUntil("the bible to load") { vm.books.value.size >= 5 && vm.isFullyLoaded }
    }

    @AfterTest
    fun cleanUp() {
        runCatching { vm.dispose() }
        dir.deleteRecursively()
    }

    private fun awaitUntil(what: String, timeoutMs: Long = 5_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(20)
        }
        throw AssertionError("timed out after ${timeoutMs}ms waiting for $what")
    }

    @Test
    fun `the book filter box matches a book by its initials`() {
        vm.updateBookSearchQuery("csj")
        assertEquals(listOf("创世记"), vm.getFilteredBooks())

        vm.updateBookSearchQuery("cajj")
        assertEquals(listOf("出埃及记"), vm.getFilteredBooks())
    }

    @Test
    fun `the book filter box does not match a name by its initials partials`() {
        vm.updateBookSearchQuery("zzz")
        assertTrue(vm.getFilteredBooks().isEmpty())
    }

    @Test
    fun `live navigation resolves a unique book from its initials`() {
        assertEquals(0, vm.resolveBookForLiveNav("csj"), "创世记 is the only csj book")
    }

    @Test
    fun `a reference with initials and a chapter locates the chapter`() {
        val ref = vm.parseReference("csj 2")
        assertEquals(SmartReference(0, 2, null, null), ref)
    }

    @Test
    fun `a reference with initials and a verse locates the verse`() {
        val ref = vm.parseReference("caj 1:1")
        assertEquals(SmartReference(1, 1, 1, null), ref)
    }

    @Test
    fun `a prefix of several books' initials does not navigate alone`() {
        // "c" prefixes both 创世记 (csj) and 出埃及记 (caj); live nav must not pick one and flicker.
        assertEquals(-1, vm.resolveBookForLiveNav("c"))
    }

    @Test
    fun `a reference with unknown initials does not resolve`() {
        assertEquals(null, vm.parseReference("q 1"))
    }

    // ── The quick-pick candidate list ───────────────────────────────────────────

    @Test
    fun `a token naming several books lists them as candidates`() {
        // "lw" prefixes 利未记 (lwj), 列王记上 (lwjs) and 列王记下 (lwjx).
        assertEquals(listOf(2, 3, 4), vm.bookCandidatesFor("lw"))
    }

    @Test
    fun `a unique token shows no candidates`() {
        assertTrue(vm.bookCandidatesFor("csj").isEmpty(), "创世记 is the only csj book")
        assertTrue(vm.bookCandidatesFor("zzz").isEmpty(), "nothing matches")
    }

    @Test
    fun `an ambiguous token in auto mode lists candidates instead of navigating`() {
        val before = vm.selectedBookIndex.value
        vm.onSmartQueryChanged("lw")
        assertEquals(listOf(2, 3, 4), vm.bookCandidates.value, "the three lw books are offered")
        assertEquals(before, vm.selectedBookIndex.value, "auto does not jump to one of them")
    }

    @Test
    fun `a unique token in auto mode navigates and offers no candidates`() {
        vm.onSmartQueryChanged("cajj")
        assertTrue(vm.bookCandidates.value.isEmpty())
        assertEquals(1, vm.selectedBookIndex.value, "出埃及记 is the only cajj book")
    }

    @Test
    fun `picking a candidate navigates to that book at chapter 1`() {
        vm.onSmartQueryChanged("lw")
        vm.pickBookCandidate(3)
        assertEquals(3, vm.selectedBookIndex.value, "列王记上 is chosen")
        assertEquals(1, vm.selectedChapter.value)
        assertTrue(vm.bookCandidates.value.isEmpty(), "the dropdown closes")
    }

    @Test
    fun `picking a candidate keeps the chapter typed after the token`() {
        vm.onSmartQueryChanged("lw 3")
        vm.pickBookCandidate(2)
        assertEquals(2, vm.selectedBookIndex.value, "利未记 is chosen")
        assertEquals(3, vm.selectedChapter.value, "the typed chapter survives the pick")
    }

    @Test
    fun `picking a candidate fills the box with the book's full initials`() {
        vm.onSmartQueryChanged("lw")
        vm.pickBookCandidate(2)
        assertEquals("lwj", vm.searchQuery.value, "利未记's full initials, so a chapter typed next resolves")
    }

    @Test
    fun `picking a candidate keeps a typed chapter after the full initials`() {
        vm.onSmartQueryChanged("lw 3")
        vm.pickBookCandidate(2)
        assertEquals("lwj 3", vm.searchQuery.value)
        assertEquals(3, vm.selectedChapter.value)
    }

    // ── The verse range separator while it is being typed ──────────────────────────────────────

    @Test
    fun `a verse range separator with its end not typed yet resolves to the start verse`() {
        // Typing "lwj2:2-" (the hyphen first) must read as "利未记 2, verse 2", not as a text search.
        assertEquals(SmartReference(2, 2, 2, null), vm.parseReference("lwj2:2-"))
    }

    @Test
    fun `a colon with no verse yet resolves to the chapter`() {
        // Typing "lwj3:" (the colon first) must locate chapter 3, not fall into a text search.
        assertEquals(SmartReference(2, 3, null, null), vm.parseReference("lwj3:"))
    }

    @Test
    fun `space refills the picked book even when three books share the token`() {
        // "lw" names 利未记 (lwj), 列王记上 (lwjs) and 列王记下 (lwjx) — the real Bible's set.
        val candidates = vm.bookCandidatesFor("lw")
        assertEquals(listOf(2, 3, 4), candidates, "利未记, 列王记上, 列王记下")

        vm.pickBookCandidate(candidates.first())
        assertEquals("lwj", vm.searchQuery.value, "利未记's own initials still fill the box")

        // The initials alone resolve straight back to the book, so a chapter typed next lands.
        vm.onSmartQueryChanged("lwj3")
        assertEquals(2, vm.selectedBookIndex.value, "利未记 again")
        assertEquals(3, vm.selectedChapter.value)
        assertTrue(vm.bookCandidates.value.isEmpty(), "no candidate dropdown for a unique initials + chapter")
    }

    @Test
    fun `a complete verse range still resolves to both ends`() {
        assertEquals(SmartReference(2, 2, 2, 3), vm.parseReference("lwj2:2-3"))
    }

    @Test
    fun `a space-separated verse range resolves like its colon form`() {
        assertEquals(SmartReference(2, 3, 1, 17), vm.parseReference("lwj3 1 17"))
    }

    @Test
    fun `a space-separated single verse resolves to that verse`() {
        assertEquals(SmartReference(2, 3, 1, null), vm.parseReference("lwj3 1"))
    }

    @Test
    fun `a space-separated full-name reference resolves to its range`() {
        assertEquals(SmartReference(2, 3, 1, 17), vm.parseReference("利未记3 1 17"))
    }

    @Test
    fun `the full-name and initials space-separated forms parse identically`() {
        assertEquals(vm.parseReference("利未记3 1 17"), vm.parseReference("lwj3 1 17"))
    }

    @Test
    fun `typing a verse range separator locates the start verse instead of searching`() {
        vm.onSmartQueryChanged("lwj2:2-")
        assertEquals(2, vm.selectedBookIndex.value, "利未记")
        assertEquals(2, vm.selectedChapter.value)
        assertTrue(vm.searchResults.value.isEmpty(), "no text search was run for the lone separator")
        assertTrue(vm.bookCandidates.value.isEmpty())
    }

    @Test
    fun `the full initials resolve straight back to the picked book`() {
        vm.onSmartQueryChanged("lw")
        vm.pickBookCandidate(2)
        vm.onSmartQueryChanged(vm.searchQuery.value + " 3")
        assertEquals(2, vm.selectedBookIndex.value, "利未记 again, no candidate dropdown in between")
        assertTrue(vm.bookCandidates.value.isEmpty())
        assertEquals(3, vm.selectedChapter.value)
    }
}
