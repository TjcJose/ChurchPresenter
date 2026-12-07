package org.churchpresenter.bibletab

import org.churchpresenter.sharedui.testing.ComposeResourceEnvironmentTestSupport
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * [BibleBookAbbreviations] turns typed-in reference prefixes ("Gen", "1 Cor", "1cor.") into a
 * canonical book id so Planning Center plan text can be matched against the loaded Bible. The
 * resource-backed loading normally needs Compose's string-resource environment, which throws
 * `HeadlessException` in this suite — see [ComposeResourceEnvironmentTestSupport], which the
 * end-to-end tests below run under. The parsing and matching helpers underneath are pure and
 * don't need it; they carry the tricky rules: a trailing period is ignored, case and inner
 * whitespace don't matter, and "1cor" must match a "1 Cor" variant.
 */
class BibleBookAbbreviationsTest {

    @Test
    fun `normalize lowercases, trims and drops a trailing period`() {
        assertEquals("gen", BibleBookAbbreviations.normalize("  Gen.  "))
        assertEquals("revelation", BibleBookAbbreviations.normalize("Revelation"))
    }

    @Test
    fun `normalize collapses runs of internal whitespace to a single space`() {
        assertEquals("1 cor", BibleBookAbbreviations.normalize("1   Cor"))
        assertEquals("song of songs", BibleBookAbbreviations.normalize("Song  of\tSongs"))
    }

    @Test
    fun `normalize only strips the trailing period, not internal ones`() {
        assertEquals("ph.il", BibleBookAbbreviations.normalize("Ph.il."))
    }

    @Test
    fun `parseVariants splits on the pipe and trims each variant`() {
        assertEquals(listOf("Gen", "Ge", "Gn"), BibleBookAbbreviations.parseVariants("Gen | Ge | Gn"))
    }

    @Test
    fun `parseVariants drops blank entries from stray or trailing pipes`() {
        assertEquals(listOf("Gen", "Ge"), BibleBookAbbreviations.parseVariants("Gen || Ge |  | "))
    }

    @Test
    fun `parseVariants of an empty string is an empty list`() {
        assertEquals(emptyList(), BibleBookAbbreviations.parseVariants(""))
        assertEquals(emptyList(), BibleBookAbbreviations.parseVariants("   |  "))
    }

    private val sample = mapOf(
        1 to listOf("Gen", "Ge", "Gn"),
        46 to listOf("1 Cor", "1Co"),
        19 to listOf("Ps", "Psalm"),
    )

    private fun resolve(text: String): Int? {
        val normalized = BibleBookAbbreviations.normalize(text)
        return BibleBookAbbreviations.findBookId(sample, normalized, normalized.replace(" ", ""))
    }

    @Test
    fun `findBookId matches a variant exactly, ignoring case and a trailing period`() {
        assertEquals(1, resolve("Gen"))
        assertEquals(1, resolve("gen."))
        assertEquals(1, resolve("GN"))
        assertEquals(19, resolve("Psalm"))
    }

    @Test
    fun `findBookId matches a numbered book whether or not a space follows the numeral`() {
        assertEquals(46, resolve("1 Cor"))
        assertEquals(46, resolve("1cor"))
        assertEquals(46, resolve("1CO"))
    }

    @Test
    fun `findBookId returns null for an unknown abbreviation`() {
        assertNull(resolve("Xyz"))
        assertNull(resolve("2 Cor"), "a numbered book that is not in the table must not match its sibling")
    }

    @Test
    fun `findBookId returns null against an empty table`() {
        assertNull(BibleBookAbbreviations.findBookId(emptyMap(), "gen", "gen"))
    }

    // ── The operator's mapping file ───────────────────────────────────────────────

    @Test
    fun `parseBookAbbreviationFile reads a numbered book with several variants`() {
        val parsed = BibleBookAbbreviations.parseBookAbbreviationFile("1|Gen|Ge|Gn\n43|John|Jn")
        assertEquals(listOf("Gen", "Ge", "Gn"), parsed[1])
        assertEquals(listOf("John", "Jn"), parsed[43])
    }

    @Test
    fun `parseBookAbbreviationFile accepts a canonical English name for the book`() {
        val parsed = BibleBookAbbreviations.parseBookAbbreviationFile("genesis|Gen|Gn")
        assertEquals(listOf("Gen", "Gn"), parsed[1])
    }

    @Test
    fun `parseBookAbbreviationFile ignores comments, blanks and lines without a variant`() {
        val parsed = BibleBookAbbreviations.parseBookAbbreviationFile(
            "# my abbreviations\n\ngenesis|Gen\nrevelation\n  \nexodus|Exo\n"
        )
        assertEquals(listOf("Gen"), parsed[1])
        assertEquals(listOf("Exo"), parsed[2])
        assertNull(parsed[66], "a line naming a book with no variant is skipped")
    }

    @Test
    fun `parseBookAbbreviationFile skips a line naming an unknown book`() {
        val parsed = BibleBookAbbreviations.parseBookAbbreviationFile("apocrypha|Ap\n1|Gen")
        assertEquals(listOf("Gen"), parsed[1])
        assertEquals(1, parsed.size)
    }

    @Test
    fun `parseBookAbbreviationFile keeps the last line for a repeated book`() {
        val parsed = BibleBookAbbreviations.parseBookAbbreviationFile("1|Ge\n1|Gen")
        assertEquals(listOf("Gen"), parsed[1])
    }

    @Test
    fun `loadBookAbbreviationFile reads and parses a real file`() {
        val file = java.io.File.createTempFile("cp-bible-abbrev", ".txt")
        try {
            file.writeText("genesis|Gen|Gn\n43|Jn")
            val parsed = BibleBookAbbreviations.loadBookAbbreviationFile(file.absolutePath)
            assertEquals(listOf("Gen", "Gn"), parsed[1])
            assertEquals(listOf("Jn"), parsed[43])
        } finally {
            file.delete()
        }
    }

    @Test
    fun `loadBookAbbreviationFile of a blank or missing path is an empty map`() {
        assertEquals(emptyMap(), BibleBookAbbreviations.loadBookAbbreviationFile(""))
        assertEquals(emptyMap(), BibleBookAbbreviations.loadBookAbbreviationFile("Z:\\no\\such\\file.txt"))
    }

    // ── Resolving an abbreviation end to end, against the real strings.xml table ────

    private fun resolveEndToEnd(text: String) = ComposeResourceEnvironmentTestSupport.withFixedEnvironment {
        runBlocking { BibleBookAbbreviations.resolveBookId(text) }
    }

    @Test
    fun `a plain-text abbreviation resolves to its book's canonical id`() {
        assertEquals(1, resolveEndToEnd("Gen"), "book 1 is Genesis")
        assertEquals(43, resolveEndToEnd("Jn"), "book 43 is John")
    }

    @Test
    fun `the end-to-end lookup is case and punctuation insensitive too`() {
        assertEquals(43, resolveEndToEnd("john."))
        assertEquals(43, resolveEndToEnd("JHN"))
    }

    @Test
    fun `an abbreviation belonging to no book resolves to nothing`() {
        assertNull(resolveEndToEnd("Xyz"))
    }
}
