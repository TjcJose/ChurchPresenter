package org.churchpresenter.hymn

import org.churchpresenter.settings.HymnSettings
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HymnViewModelTest {

    private class FakePlayer : HymnMediaPlayer {
        val played = mutableListOf<String>()
        var stopped = 0
        var released = 0
        private var finishedListener: (() -> Unit)? = null
        override fun play(file: File) {
            played += file.name
        }

        override fun pause() = Unit

        override fun resume() = Unit

        override fun stop() {
            stopped++
        }

        override fun setTime(millis: Long) = Unit

        override fun time(): Long = 0L

        override fun length(): Long = 0L

        override fun isPlaying(): Boolean = false

        override fun setVolume(percent: Int) = Unit

        override fun setMute(mute: Boolean) = Unit

        override fun setAudioOutputDevice(id: String) = Unit

        override fun setOnFinished(listener: () -> Unit) {
            finishedListener = listener
        }

        /** Fires the finished event the way VLC does, on the Swing event thread. */
        fun fireFinished() {
            javax.swing.SwingUtilities.invokeLater(finishedListener ?: return)
        }

        override fun release() {
            released++
        }
    }

    private fun hymn(number: String, title: String = "", piano: String? = null, vocal: String? = null) =
        HymnItem(number, title, File(number), piano?.let { File(it) }, vocal?.let { File(it) })

    @Test
    fun configureScansAndRescansOnlyOnChange() {
        var scans = 0
        val viewModel = HymnViewModel(library = { scans++; listOf(hymn("001", "Alpha")) })

        viewModel.configure(HymnSettings(imagesDirectory = "a"))
        assertEquals(1, scans)
        viewModel.configure(HymnSettings(imagesDirectory = "a"))
        assertEquals(1, scans)
        viewModel.configure(HymnSettings(imagesDirectory = "b"))
        assertEquals(2, scans)
    }

    @Test
    fun searchFiltersByNumberOrTitleCaseInsensitively() {
        val hymns = listOf(hymn("001", "Alpha"), hymn("129", "Bravo"), hymn("051(甲)", "Charlie"))
        val viewModel = HymnViewModel(library = { hymns })
        viewModel.configure(HymnSettings(imagesDirectory = "x"))
        assertEquals(3, viewModel.hymns.size)

        viewModel.searchQuery = "12"
        assertEquals(listOf("129"), viewModel.hymns.map { it.number })
        viewModel.searchQuery = "bravo"
        assertEquals(listOf("129"), viewModel.hymns.map { it.number })
        viewModel.searchQuery = "char"
        assertEquals(listOf("051(甲)"), viewModel.hymns.map { it.number })
        viewModel.searchQuery = "   "
        assertEquals(3, viewModel.hymns.size)
    }

    @Test
    fun selectionStaysThroughASearch() {
        val hymns = listOf(hymn("001"), hymn("129"))
        val viewModel = HymnViewModel(library = { hymns })
        viewModel.configure(HymnSettings(imagesDirectory = "x"))

        viewModel.select(hymns[1])
        viewModel.searchQuery = "001"
        assertEquals("129", viewModel.selectedHymn?.number)
    }

    @Test
    fun searchEnterPicksTheFirstMatchThenSignalsGoLive() {
        val hymns = listOf(hymn("001", "Alpha"), hymn("129", "Bravo"), hymn("050", "Charlie"))
        val viewModel = HymnViewModel(library = { hymns })
        viewModel.configure(HymnSettings(imagesDirectory = "x"))
        viewModel.searchQuery = "1"

        // First Enter: nothing visible is selected, so the top match is picked and brought into view.
        assertEquals(HymnSearchEnterAction.SELECT_FIRST, viewModel.searchEnter())
        assertEquals("001", viewModel.selectedNumber)
        assertEquals("001", viewModel.listScrollTarget)
        viewModel.consumeListScrollTarget()

        // Second Enter: the picked match is now the visible selection, so it goes on screen.
        assertEquals(HymnSearchEnterAction.GO_LIVE, viewModel.searchEnter())
    }

    @Test
    fun searchEnterWithNoMatchDoesNothing() {
        val viewModel = HymnViewModel(library = { listOf(hymn("001")) })
        viewModel.configure(HymnSettings(imagesDirectory = "x"))
        viewModel.searchQuery = "nothing"

        assertEquals(HymnSearchEnterAction.NONE, viewModel.searchEnter())
        assertNull(viewModel.selectedNumber)
    }

    @Test
    fun revealSelectedInFullListClearsTheFiltersAndTargetsTheSelection() {
        val hymns = listOf(hymn("001", "Alpha"), hymn("129", "Bravo"))
        val viewModel = HymnViewModel(library = { hymns })
        viewModel.configure(HymnSettings(imagesDirectory = "x"))
        viewModel.select(hymns[1])
        viewModel.searchQuery = "1"
        viewModel.showFavoritesOnly = true

        viewModel.revealSelectedInFullList()

        assertEquals("", viewModel.searchQuery)
        assertFalse(viewModel.showFavoritesOnly)
        assertEquals("129", viewModel.listScrollTarget)
    }

    @Test
    fun revealSelectedInFullListWithNoSelectionDoesNotScroll() {
        val viewModel = HymnViewModel(library = { listOf(hymn("001")) })
        viewModel.configure(HymnSettings(imagesDirectory = "x"))

        viewModel.revealSelectedInFullList()

        assertNull(viewModel.listScrollTarget)
    }

    @Test
    fun selectionDropsWhenTheHymnDisappearsOnRescan() {
        val hymns = mutableListOf(hymn("001"))
        val viewModel = HymnViewModel(library = { hymns.toList() })
        viewModel.configure(HymnSettings(imagesDirectory = "x"))
        viewModel.select(hymns[0])

        hymns.clear()
        viewModel.rescan()
        assertNull(viewModel.selectedHymn)
    }

    @Test
    fun hasFolderReflectsTheImagesDirectory() {
        val viewModel = HymnViewModel(library = { emptyList() })
        assertFalse(viewModel.hasFolder)
        viewModel.configure(HymnSettings(imagesDirectory = "x"))
        assertTrue(viewModel.hasFolder)
    }

    @Test
    fun playingTracksMovesTheAudioStateAndStops() {
        val fake = FakePlayer()
        val viewModel = HymnViewModel(
            audio = HymnAudioPlayer { fake },
            library = { listOf(hymn("001", piano = "001 p.mp3", vocal = "001 v.mp3")) },
        )
        viewModel.configure(HymnSettings(imagesDirectory = "x"))
        val only = viewModel.hymns.single()

        viewModel.playPiano(only)
        assertEquals(HymnAudioKind.PIANO, viewModel.audioState?.kind)
        viewModel.playVocal(only)
        assertEquals(HymnAudioKind.VOCAL, viewModel.audioState?.kind)
        viewModel.stopAudio()
        assertNull(viewModel.audioState)
        assertEquals(listOf("001 p.mp3", "001 v.mp3"), fake.played)
    }

    @Test
    fun disposeReleasesTheAudioPlayer() {
        val fake = FakePlayer()
        val viewModel = HymnViewModel(
            audio = HymnAudioPlayer { fake },
            library = { listOf(hymn("001", piano = "p.mp3")) },
        )
        viewModel.configure(HymnSettings(imagesDirectory = "x"))
        viewModel.playPiano(viewModel.hymns.single())

        viewModel.dispose()
        assertEquals(1, fake.released)
    }

    // ── Favorites ──────────────────────────────────────────────────────────────────────────────

    @Test
    fun togglingAFavoriteAddsAndRemovesItAndNotifiesTheOwner() {
        val viewModel = HymnViewModel(library = { listOf(hymn("001"), hymn("129")) })
        viewModel.configure(HymnSettings(imagesDirectory = "x"))
        val reported = mutableListOf<List<String>>()
        viewModel.onFavoritesChange = { reported += it }

        viewModel.toggleFavorite(viewModel.hymns.first())
        assertEquals(setOf("001"), viewModel.favorites)
        assertEquals(listOf(listOf("001")), reported)

        viewModel.toggleFavorite(viewModel.hymns.first())
        assertEquals(emptySet(), viewModel.favorites)
        assertEquals(listOf(listOf("001"), emptyList()), reported)
    }

    @Test
    fun favoriteAllFavoritesTheCurrentListAndTogglesBack() {
        val viewModel = HymnViewModel(library = { listOf(hymn("001"), hymn("129"), hymn("050")) })
        viewModel.configure(HymnSettings(imagesDirectory = "x"))
        viewModel.searchQuery = "1"
        // The search narrows the list; 全选收藏 only favorites what is visible.
        viewModel.toggleFavoriteAllVisible()
        assertEquals(setOf("001", "129"), viewModel.favorites)
        assertTrue(viewModel.allVisibleAreFavorites)

        viewModel.toggleFavoriteAllVisible()
        assertEquals(emptySet(), viewModel.favorites)
    }

    @Test
    fun favoritesOnlyFilterCombinesWithTheSearch() {
        val viewModel = HymnViewModel(
            library = { listOf(hymn("001", "Alpha"), hymn("129", "Bravo"), hymn("050", "Charlie")) },
        )
        viewModel.configure(HymnSettings(imagesDirectory = "x"))
        viewModel.replaceFavorites(setOf("001", "129"))
        viewModel.showFavoritesOnly = true

        assertEquals(listOf("001", "129"), viewModel.hymns.map { it.number })
        viewModel.searchQuery = "bravo"
        assertEquals(listOf("129"), viewModel.hymns.map { it.number })
    }

    // ── Play modes ────────────────────────────────────────────────────────────────────────────

    @Test
    fun cyclePlayModeAdvancesThroughTheModesAndBackToOff() {
        val viewModel = HymnViewModel(library = { listOf(hymn("001")) })
        viewModel.configure(HymnSettings(imagesDirectory = "x"))
        // The default is to loop the list; cycling moves through the rest and back.
        assertEquals(HymnPlayMode.REPEAT_LIST, viewModel.playMode)
        viewModel.cyclePlayMode()
        assertEquals(HymnPlayMode.SHUFFLE, viewModel.playMode)
        viewModel.cyclePlayMode()
        assertEquals(HymnPlayMode.NONE, viewModel.playMode)
        viewModel.cyclePlayMode()
        assertEquals(HymnPlayMode.REPEAT_ONE, viewModel.playMode)
        viewModel.cyclePlayMode()
        assertEquals(HymnPlayMode.REPEAT_LIST, viewModel.playMode)
    }

    @Test
    fun aPlayModeDoesNotFilterTheListButFavoritesOnlyDoes() {
        val viewModel = HymnViewModel(library = { listOf(hymn("001"), hymn("129")) })
        viewModel.configure(HymnSettings(imagesDirectory = "x"))
        viewModel.replaceFavorites(setOf("001"))

        // A play mode plays the list as it is; only the favorites-only filter narrows it.
        viewModel.playMode = HymnPlayMode.REPEAT_LIST
        assertEquals(2, viewModel.hymns.size)

        viewModel.showFavoritesOnly = true
        assertEquals(listOf("001"), viewModel.hymns.map { it.number })

        viewModel.showFavoritesOnly = false
        assertEquals(2, viewModel.hymns.size)
    }

    @Test
    fun repeatOneReplaysTheSameTrackOnFinish() {
        val fake = FakePlayer()
        val viewModel = HymnViewModel(
            audio = HymnAudioPlayer { fake },
            library = { listOf(hymn("001", piano = "001 p.mp3"), hymn("129", piano = "129 p.mp3")) },
        )
        viewModel.configure(HymnSettings(imagesDirectory = "x"))
        viewModel.togglePlayMode(HymnPlayMode.REPEAT_ONE)
        viewModel.playPiano(viewModel.hymns.first { it.number == "001" })

        fake.fireFinished()
        waitForSwing()
        assertEquals(listOf("001 p.mp3", "001 p.mp3"), fake.played)
    }

    @Test
    fun repeatOneLoopsEvenWhenTheHymnIsUnfavorited() {
        val fake = FakePlayer()
        val viewModel = HymnViewModel(
            audio = HymnAudioPlayer { fake },
            library = { listOf(hymn("001", piano = "001 p.mp3")) },
        )
        viewModel.configure(HymnSettings(imagesDirectory = "x"))
        viewModel.togglePlayMode(HymnPlayMode.REPEAT_ONE)
        viewModel.playPiano(viewModel.hymns.single())

        fake.fireFinished()
        waitForSwing()
        assertEquals(listOf("001 p.mp3", "001 p.mp3"), fake.played)
    }

    @Test
    fun repeatListAdvancesThroughTheListInOrderAndWraps() {
        val fake = FakePlayer()
        val viewModel = HymnViewModel(
            audio = HymnAudioPlayer { fake },
            library = { listOf(hymn("001", piano = "001 p.mp3"), hymn("129", piano = "129 p.mp3")) },
        )
        viewModel.configure(HymnSettings(imagesDirectory = "x"))
        viewModel.playMode = HymnPlayMode.REPEAT_LIST
        viewModel.playPiano(viewModel.hymns.first { it.number == "001" })

        fake.fireFinished()
        waitForSwing()
        assertEquals(listOf("001 p.mp3", "129 p.mp3"), fake.played)

        fake.fireFinished()
        waitForSwing()
        assertEquals(listOf("001 p.mp3", "129 p.mp3", "001 p.mp3"), fake.played)
    }

    @Test
    fun repeatListSkipsHymnsWithoutTheTrackKind() {
        val fake = FakePlayer()
        val viewModel = HymnViewModel(
            audio = HymnAudioPlayer { fake },
            library = { listOf(hymn("001", piano = "001 p.mp3"), hymn("129"), hymn("050", piano = "050 p.mp3")) },
        )
        viewModel.configure(HymnSettings(imagesDirectory = "x"))
        viewModel.playMode = HymnPlayMode.REPEAT_LIST
        viewModel.playPiano(viewModel.hymns.first { it.number == "001" })

        // "129" has no piano track, so the next playable hymn is "050".
        fake.fireFinished()
        waitForSwing()
        assertEquals(listOf("001 p.mp3", "050 p.mp3"), fake.played)
    }

    @Test
    fun repeatListReportsTheFinishedHymnWhenItMovesToAnother() {
        val fake = FakePlayer()
        val viewModel = HymnViewModel(
            audio = HymnAudioPlayer { fake },
            library = { listOf(hymn("001", piano = "001 p.mp3"), hymn("129", piano = "129 p.mp3")) },
        )
        viewModel.configure(HymnSettings(imagesDirectory = "x"))
        viewModel.playMode = HymnPlayMode.REPEAT_LIST
        val advanced = mutableListOf<String>()
        viewModel.onTrackAdvanced = { advanced += it }
        viewModel.playPiano(viewModel.hymns.first { it.number == "001" })

        // Moving on to a different hymn reports the finished one, so its projection can be closed.
        fake.fireFinished()
        waitForSwing()
        assertEquals(listOf("001"), advanced)
        assertEquals(listOf("001 p.mp3", "129 p.mp3"), fake.played)
    }

    @Test
    fun repeatOneDoesNotReportATrackAdvance() {
        val fake = FakePlayer()
        val viewModel = HymnViewModel(
            audio = HymnAudioPlayer { fake },
            library = { listOf(hymn("001", piano = "001 p.mp3")) },
        )
        viewModel.configure(HymnSettings(imagesDirectory = "x"))
        viewModel.togglePlayMode(HymnPlayMode.REPEAT_ONE)
        val advanced = mutableListOf<String>()
        viewModel.onTrackAdvanced = { advanced += it }
        viewModel.playPiano(viewModel.hymns.single())

        // Looping the same hymn keeps what the operator is presenting; nothing is reported.
        fake.fireFinished()
        waitForSwing()
        assertTrue(advanced.isEmpty())
    }

    @Test
    fun repeatListFollowsTheFavoritesOnlyFilter() {
        val fake = FakePlayer()
        val viewModel = HymnViewModel(
            audio = HymnAudioPlayer { fake },
            library = {
                listOf(hymn("001", piano = "001 p.mp3"), hymn("129", piano = "129 p.mp3"), hymn("050", piano = "050 p.mp3"))
            },
        )
        viewModel.configure(HymnSettings(imagesDirectory = "x"))
        viewModel.replaceFavorites(setOf("001", "050"))
        viewModel.showFavoritesOnly = true
        viewModel.playMode = HymnPlayMode.REPEAT_LIST
        viewModel.playPiano(viewModel.hymns.first { it.number == "001" })

        // The favorites-only filter narrows what the player advances through.
        fake.fireFinished()
        waitForSwing()
        assertEquals(listOf("001 p.mp3", "050 p.mp3"), fake.played)
    }

    @Test
    fun shufflePlaysARandomHymnAndAvoidsAnImmediateRepeat() {
        val fake = FakePlayer()
        val viewModel = HymnViewModel(
            audio = HymnAudioPlayer { fake },
            library = { listOf(hymn("001", piano = "001 p.mp3"), hymn("129", piano = "129 p.mp3")) },
        )
        viewModel.configure(HymnSettings(imagesDirectory = "x"))
        viewModel.togglePlayMode(HymnPlayMode.SHUFFLE)
        viewModel.playPiano(viewModel.hymns.first { it.number == "001" })

        fake.fireFinished()
        waitForSwing()
        // With two candidates and the first just played, only the other can follow.
        assertEquals(listOf("001 p.mp3", "129 p.mp3"), fake.played)
    }

    @Test
    fun stoppingRestoresTheDefaultListLoop() {
        val fake = FakePlayer()
        val viewModel = HymnViewModel(
            audio = HymnAudioPlayer { fake },
            library = { listOf(hymn("001", piano = "001 p.mp3")) },
        )
        viewModel.configure(HymnSettings(imagesDirectory = "x"))
        viewModel.replaceFavorites(setOf("001"))
        // The default loops the list, and stopping leaves it that way for the next play.
        assertEquals(HymnPlayMode.REPEAT_LIST, viewModel.playMode)

        viewModel.stopAudio()
        assertEquals(HymnPlayMode.REPEAT_LIST, viewModel.playMode)
    }

    @Test
    fun withNoPlayModeATrackStopsOnFinish() {
        val fake = FakePlayer()
        val viewModel = HymnViewModel(
            audio = HymnAudioPlayer { fake },
            library = { listOf(hymn("001", piano = "001 p.mp3")) },
        )
        viewModel.configure(HymnSettings(imagesDirectory = "x"))
        viewModel.playMode = HymnPlayMode.NONE
        viewModel.playPiano(viewModel.hymns.single())

        fake.fireFinished()
        waitForSwing()
        assertEquals(listOf("001 p.mp3"), fake.played)
        assertNull(viewModel.audioState)
    }

    /** Drains the Swing event queue the finished callback hops twice: VLC's thread, then the state write. */
    private fun waitForSwing() {
        javax.swing.SwingUtilities.invokeAndWait { }
        javax.swing.SwingUtilities.invokeAndWait { }
    }
}
