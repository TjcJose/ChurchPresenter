package org.churchpresenter.bibletab

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.churchpresenter.bible.SpbFixture
import org.churchpresenter.settings.AppSettings
import org.churchpresenter.settings.BibleSettings
import org.churchpresenter.sharedui.utils.ShortcutMap
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The quick-pick's Space when a Chinese IME commits the composition. The IME swallows the Space key
 * (it never reaches the key handler), so the app sees the commit as an unchanged text with the
 * composition range ended. `searchQueryChanged` must treat that commit as the pick the Space was
 * meant to be.
 */
class BibleTabSearchCommitTest {

    private lateinit var dir: File
    private lateinit var vm: BibleViewModel
    private lateinit var scope: BibleTabScope

    @BeforeTest
    fun loadChineseBible() {
        dir = Files.createTempDirectory("cp-bible-commit-test").toFile()
        SpbFixture.spbFile(dir, name = "zh.spb", content = SpbFixture.buildContent(
            title = "Chinese Bible",
            books = listOf(
                SpbFixture.Book(1, "创世记", 2),
                SpbFixture.Book(3, "利未记", 2),
                SpbFixture.Book(11, "列王记上", 2),
                SpbFixture.Book(12, "列王记下", 2),
            ),
            verses = listOf(
                SpbFixture.Verse(1, 1, 1, "起初神创造天地"),
                SpbFixture.Verse(3, 1, 1, "利未记一节"),
                SpbFixture.Verse(11, 1, 1, "列王记上一节"),
                SpbFixture.Verse(12, 1, 1, "列王记下一节"),
            ),
        ))
        vm = BibleViewModel(
            AppSettings(bibleSettings = BibleSettings(storageDirectory = dir.absolutePath, primaryBible = "zh.spb")),
            dispatcher = Dispatchers.Unconfined,
            ioDispatcher = Dispatchers.Unconfined,
        )
        awaitUntil("the bible to load") { vm.books.value.size >= 4 && vm.isFullyLoaded }
        scope = BibleTabScope(
            states = vm.tabStates(),
            appSettings = AppSettings(bibleSettings = BibleSettings(storageDirectory = dir.absolutePath, primaryBible = "zh.spb")),
            onSettingsChange = {},
            onOpenBibleSettings = {},
            onAddToSchedule = null,
            onVerseSelected = {},
            onInstanceLinkSendVerse = null,
            onInstanceLinkSendBibleHold = null,
            onPresenting = {},
            bibleOutput = null,
            verseStatistics = null,
            onVerseWentLive = {},
            verseSequenceLog = null,
            sttManager = null,
            engineStatus = null,
            focusRequester = FocusRequester(),
            crossRefs = BibleCrossReferenceState(),
            live = BibleLiveNavState(),
            ui = BibleTabUiState(),
            widths = BibleColumnWidths(
                mutableStateOf(100f), mutableStateOf(100f), mutableStateOf(100f), mutableStateOf(100f),
                Density(1f), true, mutableStateOf({}),
            ),
            displayedVersesState = mutableStateOf(emptyList()),
            currentIsPresentingState = mutableStateOf(false),
            scope = CoroutineScope(Dispatchers.Unconfined),
            shortcuts = ShortcutMap.DEFAULT,
        )
    }

    @AfterTest
    fun cleanUp() {
        runCatching { vm.dispose() }
        dir.deleteRecursively()
    }

    private fun awaitUntil(label: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!condition()) {
            if (System.currentTimeMillis() > deadline) error("Timed out waiting for $label")
            Thread.sleep(10)
        }
    }

    @Test
    fun `a composition commit with unchanged text picks the quick-pick candidate`() {
        vm.onSmartQueryChanged("lw")
        assertTrue(vm.bookCandidates.value.isNotEmpty(), "the lw candidates are up")

        // The IME committed its composition with the Space: the text is still "lw" and the
        // composition range just ended. The pick must act on that commit.
        scope.searchQueryChanged(vm, "lw")

        assertEquals("lwj", vm.searchQuery.value, "the commit picked 利未记 and filled its initials")
        assertTrue(vm.bookCandidates.value.isEmpty(), "the dropdown closes after the pick")
    }

    @Test
    fun `an unchanged commit without candidates does not pick anything`() {
        vm.onSmartQueryChanged("csj")   // 创世记 is a unique token, so no candidates
        assertTrue(vm.bookCandidates.value.isEmpty(), "a unique token shows no candidates")

        // A commit that changes nothing should leave the query as it is, not pick or re-parse.
        scope.searchQueryChanged(vm, "csj")
        assertEquals("csj", vm.searchQuery.value)
    }

    @Test
    fun `a full-width space committed by a Chinese IME picks the quick-pick candidate`() {
        vm.onSmartQueryChanged("lw")
        assertTrue(vm.bookCandidates.value.isNotEmpty(), "the lw candidates are up")

        // A Chinese IME in Chinese mode often emits a full-width space (U+3000) instead of ASCII.
        scope.searchQueryChanged(vm, "lw\u3000")

        assertEquals("lwj", vm.searchQuery.value, "the full-width space picked 利未记")
        assertTrue(vm.bookCandidates.value.isEmpty(), "the dropdown closes after the pick")
    }

    @Test
    fun `a trailing ascii space committed as text picks the quick-pick candidate`() {
        vm.onSmartQueryChanged("lw")
        assertTrue(vm.bookCandidates.value.isNotEmpty(), "the lw candidates are up")

        // The IME inserted a literal space (no key event reached the handler).
        scope.searchQueryChanged(vm, "lw ")

        assertEquals("lwj", vm.searchQuery.value, "the trailing space picked 利未记")
        assertTrue(vm.bookCandidates.value.isEmpty(), "the dropdown closes after the pick")
    }

    @Test
    fun `a space inserted after the commit already picked still completes the token`() {
        vm.onSmartQueryChanged("lw")
        assertTrue(vm.bookCandidates.value.isNotEmpty(), "the lw candidates are up")

        // Step 1: the IME commits the composition (unchanged text) -> the pick runs.
        scope.searchQueryChanged(vm, "lw")
        assertEquals("lwj", vm.searchQuery.value, "the commit picked the candidate")

        // Step 2: the IME then inserts a space. The candidates are already gone, but the trailing
        // space on the bare token must still be treated as the pick, not left as "lw ".
        scope.searchQueryChanged(vm, "lw ")

        assertEquals("lwj", vm.searchQuery.value, "the trailing space must not undo the pick")
        assertTrue(vm.bookCandidates.value.isEmpty(), "the dropdown stays closed")
    }
}
