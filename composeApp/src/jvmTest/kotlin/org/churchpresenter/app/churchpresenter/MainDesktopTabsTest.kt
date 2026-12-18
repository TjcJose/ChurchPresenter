package org.churchpresenter.app.churchpresenter

import org.churchpresenter.sharedui.models.Tabs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The tab bar's visibility, ordering, index safety and selection logic — extracted out of
 * [MainDesktop] as [computeVisibleTabs], [clampedTabIndex] and [resolveTabSelection] so they can
 * be driven directly instead of through the whole 2000-line composable.
 *
 * These three decide what a user actually sees across the top of the app and what every tab
 * shortcut — F6 through F12, the Developer menu, a remote "project this" request, a Companion
 * Surface connect/disconnect — actually lands on. Getting any of them wrong either hides a tab the
 * settings say should be visible, points the UI at an index that no longer exists (crash), or
 * leaves a keyboard shortcut silently doing nothing.
 */
class MainDesktopTabsTest {

    // ── computeVisibleTabs ───────────────────────────────────────────────────────

    @Test
    fun `every tab is visible with nothing hidden and no extras enabled`() {
        val tabs = computeVisibleTabs(
            hiddenTabs = emptySet(),
            showCrosswordTab = false,
            hasCompanionTabConnections = false,
        )

        assertEquals(Tabs.entries.filter { it !in setOf(Tabs.CROSSWORD, Tabs.COMPANION_SURFACE) }, tabs)
    }

    @Test
    fun `a hidden tab from settings is excluded`() {
        val tabs = computeVisibleTabs(
            hiddenTabs = setOf(Tabs.MEDIA.name),
            showCrosswordTab = false,
            hasCompanionTabConnections = false,
        )

        assertFalse(tabs.contains(Tabs.MEDIA))
    }

    @Test
    fun `several hidden tabs are all excluded at once`() {
        val hidden = setOf(Tabs.MEDIA.name, Tabs.QA.name, Tabs.STT.name)
        val tabs = computeVisibleTabs(hiddenTabs = hidden, showCrosswordTab = false, hasCompanionTabConnections = false)

        assertFalse(tabs.contains(Tabs.MEDIA))
        assertFalse(tabs.contains(Tabs.QA))
        assertFalse(tabs.contains(Tabs.STT))
        assertTrue(tabs.contains(Tabs.BIBLE), "unrelated tabs must survive")
    }

    @Test
    fun `crossword never appears through the hidden-tabs list, only through its own flag`() {
        // CROSSWORD is filtered out unconditionally in the base list, then appended separately —
        // trying to hide it via settings must be a no-op either way.
        val hiddenAttempt = computeVisibleTabs(
            hiddenTabs = setOf(Tabs.CROSSWORD.name),
            showCrosswordTab = false,
            hasCompanionTabConnections = false,
        )
        assertFalse(hiddenAttempt.contains(Tabs.CROSSWORD))

        val unlocked = computeVisibleTabs(
            hiddenTabs = setOf(Tabs.CROSSWORD.name),
            showCrosswordTab = true,
            hasCompanionTabConnections = false,
        )
        assertTrue(unlocked.contains(Tabs.CROSSWORD), "the Easter egg flag must win regardless of the hidden-tabs list")
    }

    @Test
    fun `crossword appears last once its Easter egg is unlocked`() {
        val tabs = computeVisibleTabs(
            hiddenTabs = emptySet(),
            showCrosswordTab = true,
            hasCompanionTabConnections = false,
        )

        assertEquals(Tabs.CROSSWORD, tabs.last(), "the unlocked tab must not jump ahead of the regular tabs")
    }

    @Test
    fun `companion surface is hidden with no connections configured to show in the tab`() {
        val tabs = computeVisibleTabs(
            hiddenTabs = emptySet(),
            showCrosswordTab = false,
            hasCompanionTabConnections = false,
        )

        assertFalse(tabs.contains(Tabs.COMPANION_SURFACE))
    }

    @Test
    fun `companion surface appears once a connection asks to show in the tab`() {
        val tabs = computeVisibleTabs(
            hiddenTabs = emptySet(),
            showCrosswordTab = false,
            hasCompanionTabConnections = true,
        )

        assertTrue(tabs.contains(Tabs.COMPANION_SURFACE))
    }

    @Test
    fun `hiding companion surface in settings still wins even with a live connection`() {
        val tabs = computeVisibleTabs(
            hiddenTabs = setOf(Tabs.COMPANION_SURFACE.name),
            showCrosswordTab = false,
            hasCompanionTabConnections = true,
        )

        assertFalse(tabs.contains(Tabs.COMPANION_SURFACE), "an explicit hide must not be overridden by a connection")
    }

    @Test
    fun `hiding every tab falls back to Bible rather than leaving nothing to click`() {
        val allTabNames = Tabs.entries.map { it.name }.toSet()
        val tabs = computeVisibleTabs(
            hiddenTabs = allTabNames,
            showCrosswordTab = false,
            hasCompanionTabConnections = false,
        )

        assertEquals(listOf(Tabs.BIBLE), tabs)
    }

    // ── orderTabs / tabOrderFromVisible / tabOrder ────────────────────────────────

    @Test
    fun `an empty tab order keeps the enum order`() {
        assertEquals(Tabs.entries, orderTabs(Tabs.entries, emptyList()))
    }

    @Test
    fun `a tab order reorders the strip by name`() {
        val ordered = listOf(Tabs.MEDIA.name, Tabs.BIBLE.name, Tabs.SONGS.name)
        assertEquals(
            listOf(Tabs.MEDIA, Tabs.BIBLE, Tabs.SONGS),
            orderTabs(listOf(Tabs.BIBLE, Tabs.SONGS, Tabs.MEDIA), ordered),
        )
    }

    @Test
    fun `an order naming only some tabs leaves the rest after them in their own order`() {
        val ordered = listOf(Tabs.MEDIA.name)
        val tabs = orderTabs(listOf(Tabs.BIBLE, Tabs.SONGS, Tabs.MEDIA), ordered)
        assertEquals(Tabs.MEDIA, tabs.first(), "the named tab comes first")
        assertEquals(listOf(Tabs.BIBLE, Tabs.SONGS), tabs.drop(1), "the rest keep their order behind it")
    }

    @Test
    fun `a tab order naming a tab that does not exist is ignored`() {
        // A tab added by a newer build names itself in its saved order; this build must not crash,
        // and the unknown name must not displace a real one.
        assertEquals(
            listOf(Tabs.BIBLE, Tabs.SONGS, Tabs.MEDIA),
            orderTabs(listOf(Tabs.BIBLE, Tabs.SONGS, Tabs.MEDIA), listOf("NOT_A_TAB")),
        )
    }

    @Test
    fun `tabOrder is applied before hidden tabs are filtered`() {
        // A hidden tab is still listed in the order, so un-hiding it returns it to the place the
        // operator left it rather than to the end of the strip.
        val tabs = computeVisibleTabs(
            hiddenTabs = setOf(Tabs.MEDIA.name),
            showCrosswordTab = false,
            hasCompanionTabConnections = false,
            tabOrder = listOf(Tabs.MEDIA.name, Tabs.BIBLE.name, Tabs.SONGS.name),
        )
        assertFalse(tabs.contains(Tabs.MEDIA), "the hidden tab must stay hidden")
        assertEquals(
            listOf(Tabs.BIBLE, Tabs.SONGS),
            tabs.take(2),
            "the named order leads the visible strip",
        )
    }

    @Test
    fun `tabOrderFromVisible puts the dragged tabs first in their new order`() {
        val result = tabOrderFromVisible(
            reordered = listOf(Tabs.SONGS, Tabs.BIBLE, Tabs.MEDIA),
            currentOrder = emptyList(),
        )
        assertEquals(listOf(Tabs.SONGS.name, Tabs.BIBLE.name, Tabs.MEDIA.name), result.take(3))
        assertEquals(
            Tabs.entries.map { it.name }.filter { it !in setOf(Tabs.SONGS.name, Tabs.BIBLE.name, Tabs.MEDIA.name) },
            result.drop(3),
            "the tabs that were not dragged keep their enum order behind them",
        )
    }

    @Test
    fun `tabOrderFromVisible keeps a previous order for tabs that were not dragged`() {
        // MEDIA had been moved to the front before it was hidden; a drag of the visible strip must
        // leave the hidden MEDIA in front of the not-yet-ordered tabs, ready to come back where the
        // operator left it.
        val result = tabOrderFromVisible(
            reordered = listOf(Tabs.SONGS, Tabs.BIBLE),
            currentOrder = listOf(Tabs.MEDIA.name),
        )
        assertEquals(listOf(Tabs.SONGS.name, Tabs.BIBLE.name), result.take(2), "the dragged order leads")
        assertEquals(Tabs.MEDIA.name, result[2], "the hidden MEDIA was ordered before, and stays first of the rest")
    }

    @Test
    fun `tabOrderFromVisible with every tab reordered is exactly that order`() {
        val all = Tabs.entries.toList()
        val reversed = all.reversed()
        assertEquals(reversed.map { it.name }, tabOrderFromVisible(reordered = reversed, currentOrder = emptyList()))
    }

    // ── dropIndexFor / tileShift / moved (the drag's gap math) ───────────────────

    @Test
    fun `dropIndexFor stays put with no drag or offset`() {
        assertEquals(2, dropIndexFor(2, 0f, 100f, 5))
        assertEquals(2, dropIndexFor(2, 50f, 0f, 5), "no stride means no drag is in flight")
    }

    @Test
    fun `dropIndexFor moves one slot per stride, clamped to the strip`() {
        assertEquals(3, dropIndexFor(2, 100f, 100f, 5))
        assertEquals(1, dropIndexFor(2, -100f, 100f, 5))
        assertEquals(0, dropIndexFor(2, -500f, 100f, 5), "cannot drop before the first tab")
        assertEquals(5, dropIndexFor(2, 500f, 100f, 5), "cannot drop past the last tab")
    }

    @Test
    fun `tileShift leaves everything alone when nothing is dragged`() {
        assertEquals(0f, tileShift(0, -1, 0, 50f, 100f))
    }

    @Test
    fun `tileShift follows the pointer with the dragged tab`() {
        assertEquals(50f, tileShift(1, 1, 3, 50f, 100f))
    }

    @Test
    fun `tileShift slides the tabs between the dragged tab and the drop point aside`() {
        // Dragging tab 1 toward 3: tabs 2 and 3 open a gap by one stride to the left.
        assertEquals(-100f, tileShift(2, 1, 3, 50f, 100f))
        assertEquals(-100f, tileShift(3, 1, 3, 50f, 100f))
        // Dragging tab 3 toward 1: tabs 1 and 2 shift right.
        assertEquals(100f, tileShift(1, 3, 1, -50f, 100f))
        assertEquals(100f, tileShift(2, 3, 1, -50f, 100f))
    }

    @Test
    fun `moved relocates the item and leaves a no-op alone`() {
        assertEquals(listOf("b", "a", "c"), listOf("a", "b", "c").moved(0, 1))
        assertEquals(listOf("a", "b", "c"), listOf("a", "b", "c").moved(0, 0))
        assertEquals(listOf("a", "b", "c"), listOf("a", "b", "c").moved(0, 5))
        assertEquals(listOf("a", "b", "c"), listOf("a", "b", "c").moved(-1, 0))
    }

    // ── clampedTabIndex ──────────────────────────────────────────────────────────

    @Test
    fun `an index already inside range is left untouched`() {
        val tabs = listOf(Tabs.BIBLE, Tabs.SONGS, Tabs.MEDIA)
        assertEquals(1, clampedTabIndex(1, tabs))
    }

    @Test
    fun `an index past the end of a shrunk tab list clamps to the last tab`() {
        val tabs = listOf(Tabs.BIBLE, Tabs.SONGS)
        assertEquals(1, clampedTabIndex(5, tabs), "a stale index must land on a real tab, not point past the list")
    }

    @Test
    fun `a negative index clamps to the first tab`() {
        val tabs = listOf(Tabs.BIBLE, Tabs.SONGS)
        assertEquals(0, clampedTabIndex(-1, tabs))
    }

    @Test
    fun `a single remaining tab clamps every index to zero`() {
        val tabs = listOf(Tabs.BIBLE)
        assertEquals(0, clampedTabIndex(4, tabs))
        assertEquals(0, clampedTabIndex(0, tabs))
    }

    // ── resolveTabSelection ──────────────────────────────────────────────────────

    @Test
    fun `selecting a visible tab moves the index to it`() {
        val tabs = listOf(Tabs.BIBLE, Tabs.SONGS, Tabs.MEDIA)
        assertEquals(2, resolveTabSelection(Tabs.MEDIA, tabs, currentIndex = 0))
    }

    @Test
    fun `selecting a tab that is currently hidden leaves the index unchanged`() {
        // Every F-key shortcut and menu item routes through this — a hidden tab's shortcut must do
        // nothing instead of throwing or landing on the wrong tab.
        val tabs = listOf(Tabs.BIBLE, Tabs.SONGS)
        assertEquals(1, resolveTabSelection(Tabs.QA, tabs, currentIndex = 1))
    }

    @Test
    fun `re-selecting the already-active tab is idempotent`() {
        val tabs = listOf(Tabs.BIBLE, Tabs.SONGS, Tabs.MEDIA)
        assertEquals(1, resolveTabSelection(Tabs.SONGS, tabs, currentIndex = 1))
    }

    @Test
    fun `every keyboard-shortcut tab resolves to its own distinct index`() {
        // Mirrors the F6-F12 dispatch in MainDesktop: each key must land on its own tab, not
        // silently fall through to whatever was previously selected.
        val tabs = computeVisibleTabs(
            hiddenTabs = emptySet(),
            showCrosswordTab = false,
            hasCompanionTabConnections = false,
        )
        val shortcutTabs = listOf(
            Tabs.BIBLE, Tabs.SONGS, Tabs.PICTURES, Tabs.PRESENTATION,
            Tabs.MEDIA, Tabs.LOWER_THIRD, Tabs.ANNOUNCEMENTS,
        )

        shortcutTabs.forEach { tab ->
            assertEquals(
                tabs.indexOf(tab),
                resolveTabSelection(tab, tabs, currentIndex = 0),
                "$tab must resolve to its own position",
            )
        }
    }
}
