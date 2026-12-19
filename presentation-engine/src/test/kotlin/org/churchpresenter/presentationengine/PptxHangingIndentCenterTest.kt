package org.churchpresenter.presentationengine

import org.apache.poi.sl.draw.DrawFactory
import org.apache.poi.sl.draw.Drawable
import org.apache.poi.sl.usermodel.TextParagraph
import org.apache.poi.xslf.usermodel.XMLSlideShow
import org.churchpresenter.presentationengine.fonts.SlideFontRegistry
import org.churchpresenter.presentationengine.pptx.SlideDrawFactory
import java.awt.geom.Rectangle2D
import java.awt.image.BufferedImage
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * A centered paragraph Designer writes with a large `marL` and an equal negative `indent` (its way
 * of centering one line in a wide box) is pushed right by `-indent/2` under POI's own `draw`: POI
 * starts every line at `x + marL`, ignoring the first line's `indent`, and centers it within
 * `anchor - marL`. The line a slide PowerPoint fits is slid past its box and off the slide — the
 * Lord's Prayer deck this fix was written for ran off the right edge. The first line must start at
 * `x + marL + indent` and be centered within its own wrapping width.
 */
class PptxHangingIndentCenterTest {

    private fun render(width: Int, hanging: Double, text: String, center: Boolean): BufferedImage {
        var image: BufferedImage? = null
        XMLSlideShow().use { ppt ->
            val box = ppt.createSlide().createTextBox()
            box.anchor = Rectangle2D.Double(0.0, 0.0, width.toDouble(), 120.0)
            box.clearText()
            val paragraph = box.addNewTextParagraph()
            paragraph.leftMargin = hanging
            paragraph.indent = -hanging
            paragraph.textAlign = if (center) TextParagraph.TextAlign.CENTER else TextParagraph.TextAlign.LEFT
            val run = paragraph.addNewTextRun()
            run.setText(text)
            run.fontSize = 40.0
            run.fontFamily = "Carlito"
            val canvas = BufferedImage(width, 120, BufferedImage.TYPE_INT_ARGB)
            val graphics = canvas.createGraphics()
            try {
                graphics.setRenderingHint(Drawable.DRAW_FACTORY, SlideDrawFactory)
                graphics.setRenderingHint(Drawable.FONT_HANDLER, SlideFontRegistry.drawFontManager)
                DrawFactory.getInstance(graphics).getDrawable(box).draw(graphics)
            } finally {
                graphics.dispose()
            }
            image = canvas
        }
        return image!!
    }

    private fun inkCenter(image: BufferedImage): Double {
        var minX = image.width
        var maxX = -1
        for (y in 0 until image.height) {
            for (x in 0 until image.width) {
                if (image.getRGB(x, y) ushr 24 != 0) {
                    minX = minOf(minX, x)
                    maxX = maxOf(maxX, x)
                }
            }
        }
        return (minX + maxX) / 2.0
    }

    @Test
    fun `a centered hanging-indent line stays centered in its box, not pushed right`() {
        SlideFontRegistry::class.java.getResourceAsStream("/slide-fonts/Carlito-Bold.ttf")
            ?.let { SlideFontRegistry.registerFontStream(it) }
        val width = 600
        val hanging = 200.0
        val centered = inkCenter(render(width, hanging, "CenterMe", center = true))
        // Under POI the line is pushed right by indent/2 = 100px; a centered line keeps its box's
        // center. Allow a couple of pixels of glyph bearing.
        assertTrue(
            kotlin.math.abs(centered - width / 2.0) < 8.0,
            "a centered hanging-indent line must sit at the box's center, got $centered for a $width-wide box",
        )
    }

    @Test
    fun `a left hanging-indent line is not moved by the fix`() {
        SlideFontRegistry::class.java.getResourceAsStream("/slide-fonts/Carlito-Bold.ttf")
            ?.let { SlideFontRegistry.registerFontStream(it) }
        // The fix only touches centered/right lines; a left line keeps POI's position (marL, the
        // indent not applied), so its ink is at the left margin, not pulled back to the box edge.
        val left = inkCenter(render(600, 200.0, "LeftMe", center = false))
        assertTrue(left > 150.0, "a left line stays at the margin, got ink center $left")
    }
}
