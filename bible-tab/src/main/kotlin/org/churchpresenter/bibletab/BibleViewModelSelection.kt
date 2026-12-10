package org.churchpresenter.bibletab

import kotlinx.coroutines.flow.first
import org.churchpresenter.bible.Bible
import org.churchpresenter.core.models.bible.SelectedVerse
import org.churchpresenter.core.models.bible.VerseNumberSpan

/**
 * What is currently selected, resolved into the verses that go on screen — including the
 * look-ahead list the stage monitor shows next.
 */

fun BibleViewModel.getSelectedVerses(): List<SelectedVerse> {
    return selectedVersesUnsplit().versePage(currentVersePage(), splitLongVersesEnabled, longVerseWordCount)
}

/** The selection as the modules hold it, before a long verse is broken into pages. */
internal fun BibleViewModel.selectedVersesUnsplit(): List<SelectedVerse> {
    if (_verses.value.isEmpty()) return emptyList()

    val bookId = _primaryBible.value?.getBookId(_selectedBookIndex.value) ?: (_selectedBookIndex.value + 1)
    return if (_multiVerseEnabled.value && _selectedVerseIndices.isNotEmpty()) {
        multiVerseSelection(bookId)
    } else {
        singleVerseSelection(bookId)
    }
}

/** Ctrl/Shift-selected verses, joined into one primary entry plus one per parallel translation. */
private fun BibleViewModel.multiVerseSelection(bookId: Int): List<SelectedVerse> {
    val verseList = mutableListOf<SelectedVerse>()
        val sortedIndices = _selectedVerseIndices.sorted()
        val primaryTexts = mutableListOf<String>()
        // The number each entry carries, so a passage's joins know where to colour it -- see
        // [labelledPassage]. Blank where the entry is an unnumbered single verse.
        val primaryLabels = mutableListOf<String>()
        val parallelTexts = _loadedBibles.value.drop(1).map { mutableListOf<String>() }
        val parallelLabels = _loadedBibles.value.drop(1).map { mutableListOf<String>() }
        val verseNumbers = mutableListOf<Int>()
        var bookName = ""
        val parallelBookNames = MutableList(parallelTexts.size) { "" }
        val parallelBookIds = MutableList(parallelTexts.size) { bookId }

        // A passage of several verses carries each verse's number before its text, so the operator
        // (and the congregation) can see where one verse ends and the next begins — the reference
        // line alone would say "1:2-4" without marking the boundaries. A single verse keeps the
        // clean text, since its reference already names the verse.
        val numbered = sortedIndices.size > 1

        for (idx in sortedIndices) {
            val verse = _verses.value.getOrNull(idx) ?: continue
            val vNum = verseNumberOf(verse) ?: continue
            // A row may cover several verse numbers at once (a module merges a missing verse into
            // the row before it, so `14-15. text` stands for 14 and 15). Expand it so the reference
            // reads `1-17`, not `1-14, 16-17`, and label the row with its full label (`14-15`) so
            // the projection shows the covered verse too.
            val label = verse.substringBefore(". ").trim()
            verseNumbers.addAll(verseNumbersOf(verse))

            val primaryText = verseTextOf(verse)
            if (primaryText.isNotEmpty()) {
                if (bookName.isEmpty()) bookName = _primaryBible.value?.getBookName(bookId) ?: ""
                primaryTexts.add(if (numbered) "$label $primaryText" else primaryText)
                primaryLabels.add(if (numbered) label else "")
            }

            val codeRef = _primaryBible.value?.getCodeReference(bookId, _selectedChapter.value, vNum)
            val sB = codeRef?.first ?: bookId
            val sCh = codeRef?.second ?: _selectedChapter.value
            val sV = codeRef?.third ?: vNum
            _loadedBibles.value.drop(1).forEachIndexed { bibleIndex, bible ->
                bible.takeIf { it.getVerseCount() > 0 }
                    ?.getVerseDetailsByCode(sB, sCh, sV)?.let { result ->
                if (parallelBookNames[bibleIndex].isEmpty()) {
                    parallelBookNames[bibleIndex] = result.bookName
                    parallelBookIds[bibleIndex] = sB
                }
                val parallelText = result.verseText
                parallelTexts[bibleIndex].add(if (numbered) "$label $parallelText" else parallelText)
                parallelLabels[bibleIndex].add(if (numbered) label else "")
                }
            }
        }

        val rangeStr = formatVerseRange(verseNumbers)

        if (primaryTexts.isNotEmpty()) {
            val (primaryText, primarySpans) = labelledPassage(primaryTexts, primaryLabels)
            verseList.add(
                SelectedVerse(
                    translationFileName = _loadedTranslations.value.firstOrNull()?.fileName.orEmpty(),
                    bibleAbbreviation = _primaryBible.value?.getBibleAbbreviation() ?: "",
                    bibleName = _primaryBible.value?.getBibleTitle() ?: "",
                    bookName = bookName,
                    chapter = _selectedChapter.value,
                    verseNumber = verseNumbers.first(),
                    verseText = primaryText,
                    verseRange = rangeStr,
                    bookId = bookId,
                    verseNumberSpans = primarySpans,
                )
            )
        }
        parallelTexts.forEachIndexed { index, texts ->
            if (texts.isNotEmpty()) {
                val (parallelText, parallelSpans) = labelledPassage(texts, parallelLabels[index])
                verseList.add(
                    SelectedVerse(
                        translationFileName = _loadedTranslations.value[index + 1].fileName,
                        bibleAbbreviation = _loadedBibles.value[index + 1].getBibleAbbreviation(),
                        bibleName = _loadedBibles.value[index + 1].getBibleTitle(),
                        bookName = parallelBookNames[index],
                        chapter = _selectedChapter.value,
                        verseNumber = verseNumbers.first(),
                        verseText = parallelText,
                        verseRange = rangeStr,
                        bookId = parallelBookIds[index],
                        verseNumberSpans = parallelSpans,
                    )
                )
            }
        }
    return verseList
}

/**
 * Joins a passage's verse entries -- each already labelled (`"14 In the beginning."`) or bare -- and
 * records where each leading number lands, so the projection can draw it in its own colour.
 *
 * The join is what keeps one verse's text readable against the next. Returning the runs rather than
 * having the presenter guess is what makes it exact: the presenter has only the finished string, in
 * which a verse's own text can itself contain a bare number that must not be coloured.
 */
private fun labelledPassage(
    elements: List<String>,
    labels: List<String>,
): Pair<String, List<VerseNumberSpan>> {
    val text = StringBuilder()
    val spans = mutableListOf<VerseNumberSpan>()
    elements.forEachIndexed { index, element ->
        if (index > 0) text.append(' ')
        val start = text.length
        val label = labels.getOrNull(index).orEmpty()
        if (label.isNotBlank()) spans += VerseNumberSpan(start, start + label.length - 1)
        text.append(element)
    }
    return text.toString() to spans
}

/**
 * A single stored verse entry that actually covers missing following verse numbers in this chapter
 * (e.g. verse 14 stored but 15 missing, next is 16) is shown as 14-15.
 */
private fun BibleViewModel.mergedVerseRange(verseIndex: Int, verseNumber: Int, chapterVerses: List<String> = _verses.value): String {
    val nextNumber = chapterVerses.getOrNull(verseIndex + 1)?.let(::verseNumberOf) ?: return ""
    val lastCovered = nextNumber - 1
    return if (lastCovered > verseNumber) formatVerseRange((verseNumber..lastCovered).toList()) else ""
}

/** Verse numbers covered by a chapter entry, expanding a merged entry over a numbering gap. */
private fun BibleViewModel.coveredVerseNumbers(verseIndex: Int, verseNumber: Int, chapterVerses: List<String> = _verses.value): List<Int> {
    val nextNumber = chapterVerses.getOrNull(verseIndex + 1)?.let(::verseNumberOf)
    val lastCovered = if (nextNumber != null && nextNumber > verseNumber + 1) nextNumber - 1 else verseNumber
    return (verseNumber..lastCovered).toList()
}

internal fun BibleViewModel.coveredVerseNumbersForCurrentSelection(): List<Int> {
    if (_verses.value.isEmpty()) return emptyList()
    val idx = _selectedVerseIndex.value.coerceIn(0, _verses.value.size - 1)
    val verse = _verses.value.getOrNull(idx) ?: return emptyList()
    val num = verseNumberOf(verse) ?: return emptyList()
    return coveredVerseNumbers(idx, num)
}

/** The single selected verse, with the same verse from every other loaded translation. */
private fun BibleViewModel.singleVerseSelection(bookId: Int): List<SelectedVerse> {
    val verseList = mutableListOf<SelectedVerse>()

    val safeIndex = _selectedVerseIndex.value.coerceIn(0, _verses.value.size - 1)

    if (safeIndex != _selectedVerseIndex.value) {
        _selectedVerseIndex.value = safeIndex
    }

    val verse = _verses.value[safeIndex]
    val verseNumber = verseNumberOf(verse) ?: 1
    val verseRange = mergedVerseRange(safeIndex, verseNumber)

    val primaryVerseText = verseTextOf(verse)
    val primaryBookName = _primaryBible.value?.getBookName(bookId) ?: ""
    if (primaryVerseText.isNotEmpty()) {
        verseList.add(
            SelectedVerse(
                translationFileName = _loadedTranslations.value.firstOrNull()?.fileName.orEmpty(),
                bibleAbbreviation = _primaryBible.value?.getBibleAbbreviation() ?: "",
                bibleName = _primaryBible.value?.getBibleTitle() ?: "",
                bookName = primaryBookName,
                chapter = _selectedChapter.value,
                verseNumber = verseNumber,
                verseText = primaryVerseText,
                verseRange = verseRange,
                bookId = bookId
            )
        )
    }

    val codeRef = _primaryBible.value?.getCodeReference(bookId, _selectedChapter.value, verseNumber)
    val secBook = codeRef?.first ?: bookId
    val secChapter = codeRef?.second ?: _selectedChapter.value
    val secVerse = codeRef?.third ?: verseNumber
    _loadedTranslations.value.drop(1).forEach { loadedTranslation ->
        val bible = loadedTranslation.bible
        bible.takeIf { it.getVerseCount() > 0 }
            ?.getVerseDetailsByCode(secBook, secChapter, secVerse)?.let { result ->
            verseList.add(SelectedVerse(
                translationFileName = loadedTranslation.fileName,
                bibleAbbreviation = bible.getBibleAbbreviation(),
                bibleName = bible.getBibleTitle(),
                bookName = result.bookName,
                chapter = result.displayChapter,
                verseNumber = result.displayVerse,
                verseText = result.verseText,
                verseRange = verseRange,
                bookId = secBook
            ))
        }
    }

    return verseList
}

internal fun BibleViewModel.getNextVerses(): List<SelectedVerse> {
    if (_verses.value.isEmpty()) return emptyList()

    // The second half of the live verse is what comes next, before the next verse does.
    secondHalfOfLiveVerse()?.let { return it }

    val referenceIndex = if (_multiVerseEnabled.value && _selectedVerseIndices.isNotEmpty()) {
        _selectedVerseIndices.max()
    } else {
        _selectedVerseIndex.value.coerceIn(0, _verses.value.size - 1)
    }

    val bookId = _primaryBible.value?.getBookId(_selectedBookIndex.value) ?: (_selectedBookIndex.value + 1)

    val next = if (referenceIndex < _verses.value.size - 1) {
        val verse = _verses.value[referenceIndex + 1]
        verseNumberOf(verse)?.let { verseNumber ->
            buildNextVerseList(bookId, _selectedChapter.value, verseNumber, verseTextOf(verse))
        }.orEmpty()
    } else {
        firstVersesOfNextChapter()
    }
    // The verse after this one is looked ahead to at its own first half, for the same reason.
    return next.versePage(VERSE_PAGE_FIRST, splitLongVersesEnabled, longVerseWordCount)
}

/** The other half of the verse on screen, when it is split and its first half is what is showing. */
private fun BibleViewModel.secondHalfOfLiveVerse(): List<SelectedVerse>? {
    if (!splitLongVersesEnabled) return null
    val current = selectedVersesUnsplit()
    val onFirstHalf = currentVersePage() == VERSE_PAGE_FIRST
    val splits = current.firstOrNull()?.let { isLongVerse(it.verseText, longVerseWordCount) } == true
    return if (onFirstHalf && splits) {
        current.versePage(VERSE_PAGE_SECOND, enabled = true, wordThreshold = longVerseWordCount)
    } else {
        null
    }
}

private fun BibleViewModel.firstVersesOfNextChapter(): List<SelectedVerse> {
    val bible = _primaryBible.value ?: return emptyList()
    val (nextBookIndex, nextChapter) = nextChapterPosition(bible) ?: return emptyList()
    val nextBookId = bible.getBookId(nextBookIndex)
    val firstVerse = bible.getChapter(nextBookId, nextChapter).verses.firstOrNull() ?: return emptyList()
    val verseNumber = verseNumberOf(firstVerse) ?: return emptyList()
    return buildNextVerseList(nextBookId, nextChapter, verseNumber, verseTextOf(firstVerse))
}

private fun BibleViewModel.nextChapterPosition(bible: Bible): Pair<Int, Int>? {
    val bookIndex = _selectedBookIndex.value
    val chapter = _selectedChapter.value + 1
    if (chapter <= bible.getChapterCount(bookIndex)) return bookIndex to chapter
    return (bookIndex + 1).takeIf { it < _books.value.size }?.let { it to 1 }
}

internal fun BibleViewModel.buildNextVerseList(
    bookId: Int,
    chapter: Int,
    verseNumber: Int,
    verseText: String
): List<SelectedVerse> {
    val verseList = mutableListOf<SelectedVerse>()
    if (verseText.isNotEmpty()) {
        verseList.add(
            SelectedVerse(
                translationFileName = _loadedTranslations.value.firstOrNull()?.fileName.orEmpty(),
                bibleAbbreviation = _primaryBible.value?.getBibleAbbreviation() ?: "",
                bibleName = _primaryBible.value?.getBibleTitle() ?: "",
                bookName = _primaryBible.value?.getBookName(bookId) ?: "",
                chapter = chapter,
                verseNumber = verseNumber,
                verseText = verseText
            )
        )
    }
    val codeRef = _primaryBible.value?.getCodeReference(bookId, chapter, verseNumber)
    val secBook = codeRef?.first ?: bookId
    val secChapter = codeRef?.second ?: chapter
    val secVerse = codeRef?.third ?: verseNumber
    _loadedTranslations.value.drop(1).forEach { loadedTranslation ->
        val bible = loadedTranslation.bible
        bible.takeIf { it.getVerseCount() > 0 }
            ?.getVerseDetailsByCode(secBook, secChapter, secVerse)?.let { result ->
        verseList.add(SelectedVerse(
                translationFileName = loadedTranslation.fileName,
                bibleAbbreviation = bible.getBibleAbbreviation(),
                bibleName = bible.getBibleTitle(),
                bookName = result.bookName,
                chapter = result.displayChapter,
                verseNumber = result.displayVerse,
                verseText = result.verseText
            ))
        }
    }
    return verseList
}
