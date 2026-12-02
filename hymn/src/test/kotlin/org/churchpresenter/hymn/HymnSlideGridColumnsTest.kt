package org.churchpresenter.hymn

import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The hymn slide grid must lay its thumbnails out at the width the Presentation tab's grid does, or
 * a 4:3 hymn shows black down each side of every thumbnail while the same deck shows edge to edge in
 * Presentation. These pin the column maths that holds [HYMN_CELL_WIDTH].
 */
class HymnSlideGridColumnsTest {

    private fun cellWidth(columns: Int, availableWidth: Float): Float =
        (availableWidth - (columns - 1) * HYMN_GRID_GAP.value) / columns

    /** `GridCells.Adaptive(HYMN_CELL_WIDTH)`'s own count, the behaviour this replaces. */
    private fun adaptiveColumns(availableWidth: Float): Int =
        ((availableWidth + HYMN_GRID_GAP.value) / (HYMN_CELL_WIDTH + HYMN_GRID_GAP.value))
            .toInt()
            .coerceAtLeast(1)

    @Test
    fun `a pane narrower than one cell still gets one column`() {
        assertEquals(1, hymnGridColumns(120.dp))
        assertEquals(1, hymnGridColumns(0.dp))
        // A negative width is what an unmeasured constraint can look like; still one column.
        assertEquals(1, hymnGridColumns((-5).dp))
    }

    @Test
    fun `an exact fit keeps the target width`() {
        assertEquals(1, hymnGridColumns(HYMN_CELL_WIDTH.dp))
        val twoCells = HYMN_CELL_WIDTH * 2 + HYMN_GRID_GAP.value
        assertEquals(2, hymnGridColumns(twoCells.dp))
        assertEquals(200f, cellWidth(2, twoCells))
    }

    @Test
    fun `the target cell is no wider than the presentation tab's`() {
        // `SlideThumbnail` draws a slide in a cell 148dp tall. A 4:3 deck is 1.333 wide, so it is
        // fully drawn only while the cell stays under 148 * 4/3 = 197.3dp; the Presentation tab's
        // own `Adaptive(200.dp)` floor sits just over that and shows a hairline of black, which is
        // what the user sees there and not here. "Consistent with Presentation" is therefore the
        // target being at most the same width, not wider.
        val fourThree = 148f * (4f / 3f)
        assertTrue(
            HYMN_CELL_WIDTH <= fourThree + 4f,
            "the target cell $HYMN_CELL_WIDTH must not be meaningfully wider than a 4:3 slide ($fourThree)",
        )
    }

    @Test
    fun `cells stay near the target where Adaptive surged past it`() {
        // The pane is ~2/3 of the tab, so at the window sizes the app is used at it has roughly
        // 600dp (a small window) to 1200dp (a maximised one). `Adaptive`'s floor handed a 640dp pane
        // two cells of 313dp and a 960dp pane four of 229.5dp -- both wider than the 197.3dp a 4:3
        // slide needs, hence the bars the user saw.
        for (width in listOf(600f, 640f, 760f, 900f, 960f, 1000f, 1200f)) {
            val cell = cellWidth(hymnGridColumns(width.dp), width)
            assertTrue(
                cell < 148f * (4f / 3f) + 30f,
                "cell $cell at $width dp must not surge past the target",
            )
            val adaptiveCell = cellWidth(adaptiveColumns(width), width)
            assertTrue(
                cell <= adaptiveCell + 0.5f,
                "cell $cell at $width dp must not be wider than Adaptive's $adaptiveCell",
            )
        }
    }

    @Test
    fun `the count is the whole number of target-width cells nearest the pane`() {
        // 960dp: four cells of 229.5dp or five of 180.8dp -- five is the nearer width.
        assertEquals(5, hymnGridColumns(960.dp))
        // 700dp: (700 + 14) / 214 = 3.34, so three cells of 224dp beat four of 164.5dp.
        assertEquals(3, hymnGridColumns(700.dp))
    }

    @Test
    fun `the count only grows with the pane`() {
        val widths = listOf(200f, 414f, 600f, 900f, 1200f, 1600f, 2000f)
        val counts = widths.map { hymnGridColumns(it.dp) }
        assertEquals(counts.sorted(), counts, "a wider pane must never get fewer columns")
    }
}
