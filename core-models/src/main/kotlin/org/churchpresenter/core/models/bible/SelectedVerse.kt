package org.churchpresenter.core.models.bible

import kotlinx.serialization.Serializable

/** Serializable so an app the output guard relaunches can put the live verse back. */
@Serializable
data class SelectedVerse(
    /** Persisted Bible module file name; keeps verse content tied to its own style profile. */
    val translationFileName: String = "",
    val bibleAbbreviation: String = "",
    val bibleName: String = "",
    val bookName: String = "",
    val chapter: Int = 0,
    val verseNumber: Int = 0,
    val verseText: String = "",
    val verseRange: String = "",
    /** Canonical (bible-agnostic) book id for [bookName] within the bible it was resolved from. */
    val bookId: Int = 0,
    /**
     * Where each verse's leading number sits in [verseText], for a passage of several verses.
     *
     * A passage carries every verse's number before its text — `1 In the beginning. 2 And the word
     * was.` — so the congregation can see where one verse ends and the next begins, but that is the
     * one run the operator may want in its own colour. A single verse keeps its text clean, since its
     * reference already names the verse, and carries none.
     */
    val verseNumberSpans: List<VerseNumberSpan> = emptyList()
)

/**
 * A run of [SelectedVerse.verseText], by character offset -- [first] and [last] both inclusive, as an
 * `IntRange`.
 */
@Serializable
data class VerseNumberSpan(
    val first: Int,
    val last: Int,
) {
    val range: IntRange get() = first..last
}
