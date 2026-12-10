package org.churchpresenter.bibletab

import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.churchpresenter.bible.BibleSearch

private const val SCORE_EXACT = 100

private const val SCORE_PREFIX = 80

private const val SCORE_CONTAINS = 60

/**
 * The unified search box: turning what was typed into a book, a reference or a text query, and
 * acting on it.
 */

internal fun BibleViewModel.scoreNameMatch(name: String, norm: String, normNoSpace: String): Int {
    val nameNoSpace = name.replace(" ", "")
    return when {
        name == norm || nameNoSpace == normNoSpace -> SCORE_EXACT
        name.startsWith(norm) || nameNoSpace.startsWith(normNoSpace) -> SCORE_PREFIX
        name.contains(norm) || nameNoSpace.contains(normNoSpace) -> SCORE_CONTAINS
        else -> 0
    }
}

internal fun BibleViewModel.rankedBookMatches(token: String): List<Pair<Int, Int>> {
    val norm = token.trim().lowercase().replace(Regex("\\s+"), " ")
    if (norm.isEmpty()) return emptyList()
    val normNoSpace = norm.replace(" ", "")
    val books = _books.value
    if (books.isEmpty()) return emptyList()

    val scored = linkedMapOf<Int, Int>()
    fun consider(index: Int?, score: Int) {
        if (index == null || index < 0 || score <= 0) return
        val prev = scored[index]
        if (prev == null || score > prev) scored[index] = score
    }

    books.forEachIndexed { i, name ->
        consider(i, scoreNameMatch(name.lowercase(), norm, normNoSpace))
        BibleBookInitials.of(name).takeIf { it.length >= 2 }?.let { initials ->
            consider(i, scoreNameMatch(initials, norm, normNoSpace))
        }
    }

    BibleViewModel.STANDARD_ENGLISH_BOOKS.forEachIndexed { i, english ->
        val canonicalIndex = canonicalBookIdToIndex(i + 1)
        consider(canonicalIndex, scoreNameMatch(english, norm, normNoSpace))
        BibleBookInitials.of(english).takeIf { it.length >= 2 }?.let { initials ->
            consider(canonicalIndex, scoreNameMatch(initials, norm, normNoSpace))
        }
    }

    return scored.entries
        .sortedWith(
            compareByDescending<Map.Entry<Int, Int>> { it.value }
                .thenBy { books.getOrNull(it.key)?.length ?: Int.MAX_VALUE }
                .thenBy { it.key }
        )
        .map { it.key to it.value }
}

internal fun BibleViewModel.resolveBook(token: String): Int = rankedBookMatches(token).firstOrNull()?.first ?: -1

internal fun BibleViewModel.resolveBookForLiveNav(token: String): Int {
    val norm = token.trim().lowercase()
    if (norm.isEmpty()) return -1
    val exact = _books.value.indexOfFirst { it.lowercase() == norm }
    if (exact >= 0) return exact
    val ranked = rankedBookMatches(token)
    val top = ranked.firstOrNull()
    val topCount = ranked.count { it.second == top?.second }
    return if (top != null && topCount == 1) top.first else -1
}

/**
 * The book indices the search box lists as quick-pick candidates when [query] names several books
 * equally well (e.g. "lw" -> 利未记 and 列王记上). The top-scoring group is the candidates, so a
 * unique best match (or no match) is empty and the box keeps its plain navigate behavior.
 */
internal fun BibleViewModel.bookCandidatesFor(query: String): List<Int> {
    val trimmed = query.trim()
    if (trimmed.isEmpty()) return emptyList()
    val match = matchChapterVerse(trimmed)
    val token = match?.bookToken?.takeIf { it.isNotEmpty() } ?: trimmed
    if (token.isEmpty()) return emptyList()
    val ranked = rankedBookMatches(token)
    val top = ranked.firstOrNull()?.second ?: return emptyList()
    val topGroup = ranked.filter { it.second == top }.map { it.first }
    return if (topGroup.size > 1) topGroup else emptyList()
}

/** Recomputes the candidate dropdown for [query]; true when it should be shown. */
internal fun BibleViewModel.refreshBookCandidates(query: String): Boolean {
    val candidates = bookCandidatesFor(query)
    _bookCandidates.value = candidates
    return candidates.isNotEmpty()
}

internal fun BibleViewModel.clearBookCandidates() {
    _bookCandidates.value = emptyList()
}

/**
 * Navigates to candidate [bookIndex], keeping any chapter/verse typed after the token, and rewrites
 * the box to the picked book's full initials so the chapter typed next resolves straight to it (an
 * ambiguous token like "lw" would just re-open the dropdown).
 */
internal fun BibleViewModel.pickBookCandidate(bookIndex: Int) {
    val query = _searchQuery.value.trim()
    val match = matchChapterVerse(query)
    val token = match?.bookToken?.takeIf { it.isNotEmpty() } ?: query
    val ref = SmartReference(bookIndex, match?.chapter, match?.verseStart, match?.verseEnd)
    val suffix = query.removePrefix(token).trim()
    // The box shows the book's initials when they alone name it; initials shared by several books
    // (English one-word names) would re-open the dropdown, so the book's name stands in instead.
    val replacement = uniqueInitialsFor(bookIndex) ?: _books.value.getOrNull(bookIndex).orEmpty()
    _searchQuery.value = when {
        replacement.isEmpty() -> query
        suffix.isEmpty() -> replacement
        else -> "$replacement $suffix"
    }
    _bookCandidates.value = emptyList()
    navigateToReference(ref)
}

/** [bookIndex]'s initials, when they name only that book; null when shared or absent. */
private fun BibleViewModel.uniqueInitialsFor(bookIndex: Int): String? {
    val initials = _books.value.getOrNull(bookIndex)?.let(BibleBookInitials::of).orEmpty()
    if (initials.isEmpty()) return null
    val ranked = rankedBookMatches(initials)
    val top = ranked.firstOrNull()
    val topCount = ranked.count { it.second == top?.second }
    return if (top?.first == bookIndex && topCount == 1) initials else null
}

internal fun BibleViewModel.isReferenceQuery(query: String): Boolean = parseReference(query.trim()) != null

internal fun BibleViewModel.navigateToReference(
    ref: SmartReference,
    goLive: Boolean = false,
    goLiveSource: String = "auto",
    matchType: String? = null,
) {
    val bible = _primaryBible.value ?: return
    val bookCount = minOf(bible.getBookCount(), BibleViewModel.CANONICAL_BOOK_COUNT)
    if (bookCount == 0) return
    val idx = ref.bookIndex.coerceIn(0, bookCount - 1)
    val targetChapter = (ref.chapter ?: 1).coerceAtLeast(1)

    searchJob?.cancel()
    _isSearchMode.value = false
    _searchResults.value = emptyList()
    _selectedBookIndex.value = idx
    _selectedChapter.value = targetChapter
    _selectedVerseIndex.value = 0
    _selectedVerseIndices.clear()
    _multiVerseEnabled.value = false

    loadChapterJob?.cancel()
    loadChapterJob = viewModelScope.launch {
        if (!_isFullyLoadedFlow.value) _isFullyLoadedFlow.first { it }
        val bookId = bible.getBookId(idx)
        val chapterVerses = withContext(ioDispatcher) {
            bible.getChapter(bookId, targetChapter).verses
        }
        _verses.value = chapterVerses

        val verseStart = ref.verseStart
        if (verseStart != null) {
            val startIdx = chapterVerses.indexOfFirst { verseNumbersOf(it).contains(verseStart) }
            _selectedVerseIndex.value = if (startIdx >= 0) startIdx else 0
            val verseEnd = ref.verseEnd
            if (verseEnd != null && verseEnd > verseStart) {
                _selectedVerseIndices.clear()
                // A stored line may cover several numbers at once (a module merges a missing verse
                // into the row before it, so `14-15. text` stands for 14 and 15). Match each line by
                // its covered numbers rather than by a single leading `N. ` so nothing is skipped.
                chapterVerses.forEachIndexed { vIdx, line ->
                    if (verseNumbersOf(line).any { it in verseStart..verseEnd }) {
                        _selectedVerseIndices.add(vIdx)
                    }
                }
                _multiVerseEnabled.value = _selectedVerseIndices.size > 1
            }
        }
        _verseSelectionToken.value++

        if (goLive) {
            _autoFollowLiveSource.value = goLiveSource
            _autoFollowLiveMatchType.value = matchType
            _autoFollowLiveToken.value++
        }
        refreshFilteredLists()
    }
}

internal fun BibleViewModel.onSmartQueryChanged(query: String) {
    _searchQuery.value = query
    val trimmed = query.trim()
    if (trimmed.isEmpty()) {
        searchJob?.cancel()
        _isSearchMode.value = false
        _searchResults.value = emptyList()
        clearBookCandidates()
        return
    }
    when (_searchMode.value) {
        BibleSearchMode.TEXT -> scheduleLiveSearch()
        BibleSearchMode.REFERENCE -> {
            searchJob?.cancel()
            _isSearchMode.value = false
            _searchResults.value = emptyList()
            if (!refreshBookCandidates(trimmed)) {
                parseReference(trimmed)?.let { navigateToReference(it) }
            }
        }
        BibleSearchMode.AUTO -> {
            val ref = referenceFor(trimmed)
            val candidatesShown = refreshBookCandidates(trimmed)
            when {
                candidatesShown -> Unit // the dropdown is up; no navigate, no text search
                ref != null -> navigateToReference(ref)
                else -> scheduleLiveSearch()
            }
        }
    }
}

internal fun BibleViewModel.submitSmartQuery() {
    val trimmed = _searchQuery.value.trim()
    if (trimmed.isEmpty()) {
        clearSearch()
        return
    }
    when (_searchMode.value) {
        BibleSearchMode.TEXT -> performSearch()
        BibleSearchMode.REFERENCE -> parseReference(trimmed)?.let { navigateToReference(it) }
        BibleSearchMode.AUTO -> {
            val ref = referenceFor(trimmed)
            if (ref != null) navigateToReference(ref) else performSearch()
        }
    }
}

internal fun BibleViewModel.selectSearchResult(result: BibleSearch) {
    val bookIndex = _books.value.indexOf(result.book)
    if (bookIndex < 0) return
    val chapter = result.chapter.toIntOrNull() ?: 1
    val verse = result.verse.toIntOrNull() ?: 1

    val bible = _primaryBible.value ?: return
    val bookCount = minOf(bible.getBookCount(), BibleViewModel.CANONICAL_BOOK_COUNT)
    if (bookCount == 0) return

    val clampedIndex = bookIndex.coerceIn(0, bookCount - 1)
    val bookId = bible.getBookId(clampedIndex)

    _selectedBookIndex.value = clampedIndex
    _selectedChapter.value = chapter
    _selectedVerseIndex.value = 0

    viewModelScope.launch {
        val chapterResult = withContext(ioDispatcher) {
            bible.getChapter(bookId, chapter)
        }
        val chapterVerses = chapterResult.verses
        _verses.value = chapterVerses

        val verseIndex = chapterVerses.indexOfFirst { verseNumbersOf(it).contains(verse) }
        _selectedVerseIndex.value = if (verseIndex >= 0) verseIndex else 0
        _verseSelectionToken.value++

        refreshFilteredLists()
    }
}
