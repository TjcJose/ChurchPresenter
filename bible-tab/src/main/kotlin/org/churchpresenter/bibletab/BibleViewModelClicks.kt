package org.churchpresenter.bibletab

import kotlinx.coroutines.cancel

fun BibleViewModel.ctrlClickVerse(verseIndex: Int) {
    if (verseIndex < 0 || verseIndex >= _verses.value.size) return
    if (_selectedVerseIndices.contains(verseIndex)) {
        _selectedVerseIndices.remove(verseIndex)
        if (_selectedVerseIndices.isEmpty()) {
            _selectedVerseIndex.value = verseIndex
        }
    } else {
        if (_selectedVerseIndices.isEmpty()) {
            val anchor = _selectedVerseIndex.value
            if (anchor >= 0 && anchor < _verses.value.size && anchor != verseIndex) {
                _selectedVerseIndices.add(anchor)
            }
        }
        _selectedVerseIndices.add(verseIndex)
        _selectedVerseIndex.value = verseIndex
    }
    _multiVerseEnabled.value = _selectedVerseIndices.isNotEmpty()
    _verseSelectionToken.value++
}

/**
 * Ticks a verse in or out of the multi-verse selection with the row's checkbox — the mouse-only
 * cousin of [ctrlClickVerse], which needs a keyboard modifier. The one difference: checking the
 * first box never drags the previously selected verse in with it, so a checkbox alone means "this
 * verse", not "this verse and the one before". Unchecking the last box drops back to a single
 * selection of that verse.
 */
fun BibleViewModel.toggleVerseChecked(verseIndex: Int) {
    if (verseIndex < 0 || verseIndex >= _verses.value.size) return
    if (_selectedVerseIndices.contains(verseIndex)) {
        _selectedVerseIndices.remove(verseIndex)
        if (_selectedVerseIndices.isEmpty()) {
            _selectedVerseIndex.value = verseIndex
        }
    } else {
        _selectedVerseIndices.add(verseIndex)
        _selectedVerseIndex.value = verseIndex
    }
    _multiVerseEnabled.value = _selectedVerseIndices.isNotEmpty()
    _verseSelectionToken.value++
}

fun BibleViewModel.shiftClickVerse(targetIndex: Int) {
    if (targetIndex < 0 || targetIndex >= _verses.value.size) return
    val anchor = _selectedVerseIndex.value.coerceIn(0, _verses.value.size - 1)
    val from = minOf(anchor, targetIndex)
    val to   = maxOf(anchor, targetIndex)
    _selectedVerseIndices.clear()
    for (index in from..to) _selectedVerseIndices.add(index)
    _multiVerseEnabled.value = _selectedVerseIndices.size > 1
    _verseSelectionToken.value++
}

fun BibleViewModel.getSelectedVerseNumbers(): List<Int> {
    // A row may cover several verse numbers at once (a module merges a missing verse into the row
    // before it, so `14-15. text` stands for 14 and 15). Expand each row to every number it covers
    // so a passage like 3:1-17 reads as `1-17`, not `1-14, 16-17`.
    return _selectedVerseIndices.sorted().flatMap { idx ->
        _verses.value.getOrNull(idx)?.let { verseNumbersOf(it) } ?: emptyList()
    }
}

fun BibleViewModel.clearSearch() {
    searchJob?.cancel()
    _searchQuery.value = ""
    _searchResults.value = emptyList()
    _isSearchMode.value = false
    clearBookCandidates()
}
