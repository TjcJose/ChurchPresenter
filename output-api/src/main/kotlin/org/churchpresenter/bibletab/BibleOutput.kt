package org.churchpresenter.bibletab

import androidx.compose.runtime.State
import org.churchpresenter.core.models.bible.BibleScrollOverride
import org.churchpresenter.core.models.bible.BibleScrollPhase
import org.churchpresenter.core.models.bible.SelectedVerse

/** What the tab needs of the live output: the verses on screen, and hold mode. The app's BibleOutput. */
interface BibleOutput {
    /** What the outputs draw -- driven by a single animation so all windows stay in sync. */
    val displayedVerses: State<List<SelectedVerse>>

    /** Hold mode: while on, a verse chosen is staged and not sent to the outputs. */
    val bibleHold: State<Boolean>

    /** Auto-scroll override for the currently displayed Bible range. */
    val bibleScrollOverride: State<BibleScrollOverride>

    /** What the range auto-scroll is doing right now, reported by the renderer. */
    val bibleScrollPhase: State<BibleScrollPhase>

    fun setBibleHold(hold: Boolean)
    fun setBibleScrollOverride(override: BibleScrollOverride)
    fun setBibleScrollPhase(phase: BibleScrollPhase)
}