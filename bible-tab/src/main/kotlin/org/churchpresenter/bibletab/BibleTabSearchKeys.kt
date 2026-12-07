package org.churchpresenter.bibletab

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import org.churchpresenter.core.models.bible.SelectedVerse
import org.churchpresenter.sharedui.models.ShortcutAction

/*
 * The keyboard while the caret is in the Bible search box, and the key between search and what is
 * live.
 *
 * The search box is where the keyboard browses: typing and the arrow keys move the selection, and
 * nothing they do reaches the output until Go Live. Go Live on a book or a chapter typed alone opens
 * it one level down instead -- "John" becomes "John 1", "John 1" becomes "John 1:1" -- so the arrows
 * browse its chapters, then its verses, and only a verse goes live. While a verse is live in the ordinary browser,
 * the first search that moves the selection puts the output on hold (the same hold that navigating
 * to another chapter sets); Go Live releases it, and so does going back to live, which also restores
 * the selection. Split browse never sends a browse selection, so it needs no hold.
 */

/** A key pressed with the caret in the search box. False for one the field should have. */
internal fun BibleTabScope.handleSearchKey(viewModel: BibleViewModel, event: KeyEvent): Boolean = when {
    // An open quick-pick dropdown owns the keys: arrows move its highlight, Enter picks it, and a
    // digit picks that candidate -- so Go Live's Enter must not fall through to the output.
    viewModel.bookCandidates.value.isNotEmpty() -> handleBookCandidateKey(viewModel, event)
    shortcuts.matches(ShortcutAction.GO_LIVE, event) -> {
        goLiveFromSearch(viewModel)
        true
    }
    event.key == Key.DirectionUp -> stepSearch(viewModel, forward = false)
    event.key == Key.DirectionDown -> stepSearch(viewModel, forward = true)
    else -> false
}

/**
 * The keys while the book quick-pick dropdown is open: up/down or Tab move the highlight, Enter or
 * Space pick the highlighted book, a number 1-9 picks that candidate outright, and Escape dismisses.
 * A number is a pick only while the query is a bare book token (no space yet) -- once a space is
 * typed it is a chapter, and the digits belong to it.
 */
private fun BibleTabScope.handleBookCandidateKey(viewModel: BibleViewModel, event: KeyEvent): Boolean = when (event.key) {
    Key.DirectionDown -> {
        moveBookCandidateHighlight(viewModel, forward = true)
        true
    }
    Key.DirectionUp -> {
        moveBookCandidateHighlight(viewModel, forward = false)
        true
    }
    Key.Tab -> {
        moveBookCandidateHighlight(viewModel, forward = !event.isShiftPressed)
        true
    }
    Key.Enter, Key.Spacebar -> {
        pickHighlightedBookCandidate(viewModel)
        true
    }
    Key.Escape -> {
        viewModel.clearBookCandidates()
        true
    }
    else -> {
        val digit = event.key.digit()
        // A digit picks a candidate only while the query is a bare book token (no space yet);
        // once a space is typed it is a chapter and the digits belong to it.
        if (digit != null && !searchQuery.contains(' ')) {
            viewModel.bookCandidates.value.getOrNull(digit - 1)?.let { viewModel.pickBookCandidate(it) }
            true
        } else {
            false
        }
    }
}

private fun BibleTabScope.moveBookCandidateHighlight(viewModel: BibleViewModel, forward: Boolean) {
    val size = viewModel.bookCandidates.value.size
    if (size == 0) return
    val step = if (forward) 1 else -1
    val next = (ui.bookCandidateHighlight + step).mod(size)
    ui.bookCandidateHighlight = next
}

private fun BibleTabScope.pickHighlightedBookCandidate(viewModel: BibleViewModel) {
    val candidates = viewModel.bookCandidates.value
    val index = candidates.getOrNull(ui.bookCandidateHighlight) ?: candidates.firstOrNull() ?: return
    viewModel.pickBookCandidate(index)
    ui.bookCandidateHighlight = -1
}

/** The 1-9 a [Key] carries, for the quick-pick digits; null for any other key. */
private fun Key.digit(): Int? = when (this) {
    Key.One -> 1
    Key.Two -> 2
    Key.Three -> 3
    Key.Four -> 4
    Key.Five -> 5
    Key.Six -> 6
    Key.Seven -> 7
    Key.Eight -> 8
    Key.Nine -> 9
    Key.NumPad1 -> 1
    Key.NumPad2 -> 2
    Key.NumPad3 -> 3
    Key.NumPad4 -> 4
    Key.NumPad5 -> 5
    Key.NumPad6 -> 6
    Key.NumPad7 -> 7
    Key.NumPad8 -> 8
    Key.NumPad9 -> 9
    else -> null
}

/** Into the search box with the query selected; or out of it, back to what is live (or the list). */
internal fun BibleTabScope.switchSearchLive(viewModel: BibleViewModel) {
    if (!searchFieldFocused) {
        searchFocus.focusAndSelectAll()
        return
    }
    if (currentIsPresenting && !splitBrowseMode) returnToLive(viewModel)
    focusRequester.requestFocus()
}

/** The search text changed: hold the output first when it is about to move a live selection. */
internal fun BibleTabScope.searchQueryChanged(viewModel: BibleViewModel, query: String) {
    val current = viewModel.searchQuery.value
    val candidatesUp = viewModel.bookCandidates.value.isNotEmpty()
    // The field reports an IME composition commit whose text is unchanged: the Space that ends a
    // pinyin composition commits "lw" without a space and never reaches the key handler, so it
    // arrives here as the same query. With the candidates up, that commit is the quick-pick's Space.
    if (candidatesUp && query == current) {
        pickHighlightedBookCandidate(viewModel)
        return
    }
    // A trailing space committed as text is also the quick-pick's Space (match the Space key in
    // handleBookCandidateKey). A Chinese IME may (1) commit the composition and then (2) insert a
    // space; step 1 can pick and clear the dropdown, so step 2 may arrive as "lw " while the model
    // already holds "lwj". Treat "bare book token + trailing whitespace" as a pick whenever that
    // token names candidates. Accept any trailing Unicode whitespace (ASCII or full-width U+3000).
    if (viewModel.searchMode.value != BibleSearchMode.TEXT) {
        val trimmed = query.trimEnd()
        val trailing = query.substring(trimmed.length)
        val trailingIsSpace = trailing.isNotEmpty() && trailing.all { it.isWhitespace() || Character.isSpaceChar(it) }
        if (trailingIsSpace && !trimmed.contains(' ')) {
            val token = trimmed
            if (token.isNotEmpty() && viewModel.bookCandidatesFor(token).isNotEmpty()) {
                if (!candidatesUp && current.trim() != token) {
                    // The pick already happened (the model moved to the filled-in initials/name) and the
                    // IME is now inserting the stale trailing space for the old token. Ignore it.
                    return
                }
                if (!candidatesUp || current != token) {
                    // Re-arm the candidates for the token (the IME rewrote the field back to the
                    // token + space without a prior unchanged-text commit).
                    viewModel.onSmartQueryChanged(token)
                }
                // onSmartQueryChanged(token) refreshed candidates but did not navigate (ambiguous token).
                pickHighlightedBookCandidate(viewModel)
                return
            }
        }
    }
    holdForSearch(viewModel, query)
    viewModel.onSmartQueryChanged(query)
}

/** The selection is exactly what is on screen, so Go Live would change nothing. */
internal fun BibleTabScope.selectionIsLive(viewModel: BibleViewModel): Boolean {
    if (!liveAndShowing()) return false
    val selected = viewModel.getSelectedVerses()
    return selected.isNotEmpty() && selected.map { it.key() } == displayedVerses.map { it.key() }
}

private fun SelectedVerse.key() = Triple(bookName, chapter, verseNumber)

/** Something from this tab is on screen and not held behind a staged selection. */
private fun BibleTabScope.liveAndShowing(): Boolean =
    currentIsPresenting && bibleOutput?.bibleHold?.value != true && displayedVerses.isNotEmpty()

/** [ref] is the single verse on screen. */
private fun BibleTabScope.referenceIsLive(ref: SmartReference): Boolean {
    if (!liveAndShowing() || ref.verseEnd != null) return false
    val shown = displayedVerses.singleOrNull() ?: return false
    return shown.key() == Triple(books.getOrNull(ref.bookIndex), ref.chapter, ref.verseStart)
}

private fun BibleTabScope.holdForSearch(viewModel: BibleViewModel, query: String) {
    if (viewModel.referenceFor(query.trim()) == null) return
    holdOutputForBrowsing()
}

/**
 * Go Live from the search box: the highlighted text-search result (the first when none is), or the
 * typed verse -- loaded first, so a fast typist never puts the previous verse up. A book or chapter
 * typed alone is opened one level down instead, and the caret stays to browse it. A query that is
 * not a reference runs the text search instead, and the next Go Live takes a result.
 */
private fun BibleTabScope.goLiveFromSearch(viewModel: BibleViewModel) {
    if (isSearchMode && searchResults.isNotEmpty()) {
        val result = searchResults.getOrElse(ui.highlightedResult) { searchResults.first() }
        val bookIndex = books.indexOf(result.book)
        if (bookIndex < 0) return
        viewModel.clearSearch()
        val ref = SmartReference(bookIndex, result.chapter.toIntOrNull(), result.verse.toIntOrNull(), null)
        goLiveWith(viewModel, ref)
        return
    }
    val query = searchQuery.trim()
    if (query.isEmpty()) return
    val ref = viewModel.referenceFor(query)
    val deeper = ref?.let(::drilledReference)
    when {
        ref == null -> viewModel.submitSmartQuery()
        deeper != null -> searchQueryChanged(viewModel, referenceText(deeper))
        else -> goLiveWith(viewModel, ref)
    }
}

private fun BibleTabScope.goLiveWith(viewModel: BibleViewModel, ref: SmartReference) {
    if (!referenceIsLive(ref)) viewModel.navigateToReference(ref, goLive = true, goLiveSource = "manual")
    focusRequester.requestFocus()
}
