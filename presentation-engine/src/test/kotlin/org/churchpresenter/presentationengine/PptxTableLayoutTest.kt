package org.churchpresenter.presentationengine

import org.apache.poi.sl.draw.DrawFactory
import org.apache.poi.sl.draw.Drawable
import org.apache.poi.sl.usermodel.TableShape
import org.apache.poi.xslf.usermodel.XMLSlideShow
import org.churchpresenter.presentationengine.pptx.SlideDrawFactory
import java.awt.Graphics2D
import java.awt.geom.Rectangle2D
import java.awt.image.BufferedImage
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Tables lay out the way PowerPoint lays them out.
 *
 * POI sizes each row from the font's own metrics, measured with its *default* draw factory (see
 * `XSLFTable.updateCellAnchor`) — a row of 28pt text can come out 48pt tall for 微软雅黑, where
 * PowerPoint draws single spacing as 1.2× the size plus the cell's insets (40.8pt). The table then
 * grows past its frame and its last row overlaps the text below it. The engine lays rows out at
 * 1.2× plus insets, so a row keeps the height its text needs.
 */
class PptxTableLayoutTest {

    private val fontSize = 28.0
    private val insets = 3.6
    private val rows = 5

    /** PowerPoint's height for one row of [fontSize] text: 1.2× the size plus the vertical insets. */
    private val rowHeight = 1.2 * fontSize + 2 * insets

    private fun graphics(): Graphics2D =
        BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics().also {
            it.setRenderingHint(Drawable.DRAW_FACTORY, SlideDrawFactory)
        }

    @Test
    fun `table rows fit their text at PowerPoint line height plus insets`() {
        val declared = 29.2
        XMLSlideShow().use { ppt ->
            val table = ppt.createSlide().createTable(rows, 1)
            table.anchor = Rectangle2D.Double(0.0, 0.0, 400.0, rows * rowHeight)
            table.setColumnWidth(0, 400.0)
            for (r in 0 until rows) {
                table.setRowHeight(r, declared)
                val cell = table.getCell(r, 0)
                val run = cell.addNewTextParagraph().addNewTextRun()
                run.setText("Friday")
                run.fontSize = fontSize
                run.fontFamily = "Arial"
            }

            val graphics = graphics()
            try {
                // Drawing is what lays the cells out; it must not run POI's own anchor sizing.
                DrawFactory.getInstance(graphics).getDrawable(table as TableShape<*, *>).draw(graphics)
            } finally {
                graphics.dispose()
            }

            for (r in 0 until rows) {
                val cell = table.getCell(r, 0)
                assertEquals(rowHeight, cell.anchor.height, 0.5, "row $r is 1.2x the font plus insets")
                assertEquals(r * rowHeight, cell.anchor.y, 0.5, "row $r starts below the previous one")
            }
            // The rows exactly fill the frame, so the last row's bottom is the frame's bottom.
            val lastRow = table.getCell(rows - 1, 0)
            assertEquals(rows * rowHeight, lastRow.anchor.maxY, 0.5, "last row ends at the frame bottom")
        }
    }
}
