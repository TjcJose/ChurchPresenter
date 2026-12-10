package org.churchpresenter.bibletab

import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import org.churchpresenter.core.models.bible.BibleScrollOverride
import org.churchpresenter.core.models.bible.BibleScrollPhase
import org.churchpresenter.core.models.bible.SelectedVerse

/** A [BibleOutput] that only holds state: the verses on screen and hold mode, set directly. */
class FakeBibleOutput : BibleOutput {
    private val displayed = mutableStateOf<List<SelectedVerse>>(emptyList())
    private val hold = mutableStateOf(false)
    private val scrollOverride = mutableStateOf(BibleScrollOverride.AUTO)
    private val scrollPhase = mutableStateOf(BibleScrollPhase.IDLE)

    override val displayedVerses: State<List<SelectedVerse>> = displayed
    override val bibleHold: State<Boolean> = hold
    override val bibleScrollOverride: State<BibleScrollOverride> = scrollOverride
    override val bibleScrollPhase: State<BibleScrollPhase> = scrollPhase

    override fun setBibleHold(hold: Boolean) {
        this.hold.value = hold
    }

    override fun setBibleScrollOverride(override: BibleScrollOverride) {
        scrollOverride.value = override
    }

    override fun setBibleScrollPhase(phase: BibleScrollPhase) {
        scrollPhase.value = phase
    }

    fun setDisplayedVerses(verses: List<SelectedVerse>) {
        displayed.value = verses
    }
}
