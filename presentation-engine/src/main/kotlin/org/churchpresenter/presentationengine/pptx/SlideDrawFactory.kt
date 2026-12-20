package org.churchpresenter.presentationengine.pptx

import org.apache.poi.common.usermodel.fonts.FontInfo
import org.apache.poi.sl.draw.DrawFactory
import org.apache.poi.sl.draw.DrawShape
import org.apache.poi.sl.draw.DrawFreeformShape
import org.apache.poi.sl.draw.DrawPaint
import org.apache.poi.sl.draw.DrawPictureShape
import org.apache.poi.sl.draw.DrawTableShape
import org.apache.poi.sl.draw.DrawTextBox
import org.apache.poi.sl.draw.DrawTextFragment
import org.apache.poi.sl.draw.DrawTextShape
import org.apache.poi.sl.draw.geom.Outline
import org.apache.poi.sl.usermodel.FreeformShape
import org.apache.poi.sl.usermodel.PictureShape
import org.apache.poi.sl.usermodel.PlaceableShape
import org.apache.poi.sl.usermodel.Shape
import org.apache.poi.sl.usermodel.ShapeType
import org.apache.poi.sl.usermodel.TableCell
import org.apache.poi.sl.usermodel.TableShape
import org.apache.poi.sl.usermodel.TextBox
import org.apache.poi.sl.usermodel.TextShape
import org.apache.poi.xslf.usermodel.XSLFShape
import org.apache.poi.xslf.usermodel.XSLFTable
import org.churchpresenter.presentationengine.fonts.SlideFontRegistry
import org.openxmlformats.schemas.presentationml.x2006.main.CTShape
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.Paint
import java.awt.RenderingHints
import java.awt.font.LineMetrics
import java.awt.font.TextAttribute
import java.awt.font.TextLayout
import java.awt.geom.Line2D
import java.awt.geom.Path2D
import java.awt.geom.Rectangle2D
import java.text.AttributedString
import java.text.CharacterIterator

/**
 * POI's draw factory with the slide-drawing corrections this engine needs.
 *
 * - A picture cropped to a shape is drawn inside that shape. PowerPoint lets a picture carry any
 *   geometry (`<a:custGeom>`, or a preset other than `rect` — "Crop to Shape", and what Designer
 *   writes for its angled photo layouts), and draws the image only inside it. POI's
 *   `DrawPictureShape.drawContent` draws the image over its whole anchor and ignores the geometry,
 *   so the photo covers whatever the shape was cut away to show.
 * - Paragraphs stack one line height apart. POI starts each paragraph after the first from the
 *   bottom of the previous line's descender rather than its baseline, so every paragraph break adds
 *   an extra descent — a fifth of the font size for Arial. Lyrics and verse slides put every line in
 *   a paragraph of its own, so the text grows a fifth taller than PowerPoint's, spills out of its
 *   box, and a bottom-anchored box pushes it up into the title above.
 * - A justified line is drawn justified (see [PowerPointLine.draw]).
 * - A run's outline, glow and shadow are drawn (see [TextEffects]); POI draws none of them.
 * - A line is 1.2 times its largest font size tall, as PowerPoint draws single spacing whatever the
 *   font. POI takes the height from the font's own metrics, which for Arial and Times New Roman is
 *   1.15 — so a verse slide's lines sit closer together than on the screen it was made on.
 * - A shape with `useBgFill` is filled with the slide's background. POI ignores the attribute and
 *   uses the shape's style, so a full-slide rectangle PowerPoint's Designer laid over a navy
 *   background covered it in the theme's accent color.
 * - A gradient on a vertical line is drawn as PowerPoint draws it (see [SlidePaint]).
 *
 * Installed per graphics as the [org.apache.poi.sl.draw.Drawable.DRAW_FACTORY] hint, which
 * `DrawFactory.getInstance` reads before anything else.
 */
internal object SlideDrawFactory : DrawFactory() {
    override fun getDrawable(shape: PictureShape<*, *>): DrawPictureShape = ShapedPictureShape(shape)

    override fun getDrawable(shape: TextBox<*, *>): DrawTextBox = StackedTextBox(shape)

    override fun getDrawable(shape: FreeformShape<*, *>): DrawFreeformShape = StackedFreeformShape(shape)

    override fun getDrawable(shape: TextShape<*, *>): DrawTextShape = StackedTextShape(shape)

    override fun getDrawable(shape: TableShape<*, *>): DrawTableShape = StackedTableShape(shape)

    override fun getTextFragment(layout: TextLayout, str: AttributedString): DrawTextFragment =
        PowerPointLine(layout, str)

    override fun getPaint(shape: PlaceableShape<*, *>): DrawPaint = SlidePaint(shape)
}

private fun usesSlideBackground(shape: Shape<*, *>): Boolean =
    ((shape as? XSLFShape)?.xmlObject as? CTShape)?.useBgFill == true

/** The filled parts of a shape's geometry, in the graphics' user space; null when it has none. */
private fun filledArea(outlines: Collection<Outline>?): Path2D? {
    val filled = outlines?.filter { it.path.isFilled }.orEmpty()
    if (filled.isEmpty()) return null
    val area = Path2D.Double()
    filled.forEach { area.append(it.outline, false) }
    return area
}

/** Font size (pt) a STACKED text run falls back to when the deck sets none. */
private const val DEFAULT_STACKED_FONT_SIZE = 18.0

/** How much of a stacked glyph's ascent a column width reserves; keeps narrow glyphs centred. */
private const val STACKED_GLYPH_WIDTH_FACTOR = 0.6

/**
 * PowerPoint stacks `wordArtVert` glyphs on a taller line than the JVM's `metrics.height` reports
 * (28pt for an 18pt KaiTi run here, vs 20.53pt), which is what gives the block its airy spacing.
 */
private const val STACKED_LINE_HEIGHT_FACTOR = 1.364

/** Grey value of the default table-style grid PowerPoint draws for styled tables. */
private const val TABLE_STYLE_BORDER_GREY = 127

/** Width (pt) of the default table-style grid. */
private const val TABLE_STYLE_BORDER_WIDTH = 1.0f

/** A single glyph run of STACKED text, laid out one glyph per line. */
private data class StackedRun(val text: String, val font: Font, val color: Color)

/** One stacked glyph with its measured advance, ready to draw. */
private data class StackedGlyph(
    val font: Font,
    val color: Color,
    val text: String,
    val bounds: Rectangle2D,
    val metrics: LineMetrics,
)

private fun stackedRuns(graphics: Graphics2D, shape: TextShape<*, *>): List<StackedRun> {
    val manager = DrawFactory.getInstance(graphics).getFontManager(graphics)
    return shape.textParagraphs.flatMap { paragraph ->
        paragraph.textRuns.mapNotNull { run ->
            val raw = run.rawText?.replace("\n", "")?.takeIf { it.isNotEmpty() }
                ?: return@mapNotNull null
            val info: FontInfo = run.getFontInfo(null) ?: object : FontInfo {
                override fun getTypeface(): String =
                    SlideFontRegistry.resolveFamily(run.fontFamily ?: Font.SANS_SERIF)
            }
            val family = manager.getMappedFont(graphics, info)?.typeface
                ?: SlideFontRegistry.resolveFamily(run.fontFamily ?: Font.SANS_SERIF)
            val size = run.fontSize ?: DEFAULT_STACKED_FONT_SIZE
            val style = when {
                run.isBold && run.isItalic -> Font.BOLD or Font.ITALIC
                run.isBold -> Font.BOLD
                run.isItalic -> Font.ITALIC
                else -> Font.PLAIN
            }
            val font = Font(family, style, size.toInt()).deriveFont(size.toFloat())
            val paint = DrawPaint(shape).getPaint(graphics, run.fontColor)
            StackedRun(raw, font, (paint as? Color) ?: Color.BLACK)
        }
    }
}

/** Measures each glyph of every [runs] run, in reading order. */
private fun stackedGlyphs(graphics: Graphics2D, runs: List<StackedRun>): List<StackedGlyph> {
    val frc = graphics.fontRenderContext
    return runs.flatMap { run ->
        run.text.map { ch ->
            val s = ch.toString()
            StackedGlyph(
                font = run.font,
                color = run.color,
                text = s,
                bounds = run.font.getStringBounds(s, frc),
                metrics = run.font.getLineMetrics(s, frc),
            )
        }
    }
}

/**
 * Draws `wordArtVert` / STACKED text as vertical glyph columns. POI has no built-in STACKED
 * direction, so without this the text is laid out horizontally and overflows the narrow box.
 * The block is centred both ways, matching PowerPoint's anchorless `wordArtVert` boxes.
 */
private fun drawStackedText(graphics: Graphics2D, shape: TextShape<*, *>) {
    val anchor = DrawShape.getAnchor(graphics, shape) ?: return
    val insets = shape.insets
    val left = anchor.x + insets.left
    val top = anchor.y + insets.top
    val boxWidth = (anchor.width - insets.left - insets.right).coerceAtLeast(1.0)
    val boxHeight = (anchor.height - insets.top - insets.bottom).coerceAtLeast(1.0)

    val glyphs = stackedGlyphs(graphics, stackedRuns(graphics, shape))
    if (glyphs.isEmpty()) return

    val columnWidth = glyphs
        .maxOf { maxOf(it.bounds.width, it.metrics.ascent * STACKED_GLYPH_WIDTH_FACTOR) }
        .coerceAtLeast(1.0)
    val lineHeight = { glyph: StackedGlyph -> glyph.metrics.height * STACKED_LINE_HEIGHT_FACTOR }
    val totalHeight = glyphs.sumOf { lineHeight(it).toDouble() }

    var x = left + (boxWidth - columnWidth) / 2.0
    var y = (top + (boxHeight - totalHeight) / 2.0).coerceAtLeast(top)
    for (glyph in glyphs) {
        val advance = lineHeight(glyph)
        if (y + advance > top + boxHeight + 1.0 && y > top) {
            y = top
            x += columnWidth
        }
        graphics.font = glyph.font
        graphics.color = glyph.color
        graphics.drawString(
            glyph.text,
            (x + (columnWidth - glyph.bounds.width) / 2.0 - glyph.bounds.x).toFloat(),
            (y + glyph.metrics.ascent).toFloat(),
        )
        y += advance
    }
}

private fun drawSlideBackgroundInside(graphics: Graphics2D, shape: Shape<*, *>, area: Path2D?) {
    val background = shape.sheet.background
    if (area == null || background == null) return
    val oldClip = graphics.clip
    graphics.clip(area)
    try {
        runCatching { DrawFactory.getInstance(graphics).getDrawable(background).draw(graphics) }
    } finally {
        graphics.clip = oldClip
    }
}

private class ShapedPictureShape(private val picture: PictureShape<*, *>) : DrawPictureShape(picture) {

    override fun drawContent(graphics: Graphics2D) {
        // A plain rectangle is the anchor itself: clipping to it would change nothing but the
        // edge pixels, so those pictures keep POI's own path exactly.
        val outline = if (picture.shapeType == ShapeType.RECT) {
            null
        } else {
            filledArea(runCatching { computeOutlines(graphics) }.getOrNull())
        }
        if (outline == null) {
            super.drawContent(graphics)
            return
        }
        val oldClip = graphics.clip
        graphics.clip(outline)
        try {
            super.drawContent(graphics)
        } finally {
            graphics.clip = oldClip
        }
    }
}

/** POI reports a percentage spacing as its percent value, 120.0 for 120%. */
private const val PERCENT = 100.0

/** PowerPoint's single line height, as a multiple of the line's largest font size. */
private const val SINGLE_LINE_HEIGHT = 1.2

/**
 * A line whose height is [SINGLE_LINE_HEIGHT] times its largest font size.
 *
 * POI's line height is ascent + descent + [getLeading], so the leading is what absorbs the
 * difference. PowerPoint puts that space above the glyphs, with the descent at the foot of the line,
 * so the line draws its glyphs one leading below the position it is given — which is also why
 * [stackParagraphs] adds no leading of its own above the first line. A line that carries no size
 * (an empty one) keeps POI's leading.
 */
private class PowerPointLine(
    layout: TextLayout,
    private val text: AttributedString,
) : DrawTextFragment(layout, text) {
    private val leading: Float? = largestFontSize(text)?.let { size ->
        (size * SINGLE_LINE_HEIGHT - layout.ascent - layout.descent).toFloat()
    }

    private var drawX = 0.0
    private var drawY = 0.0

    override fun getLeading(): Float = leading ?: super.getLeading()

    override fun setPosition(x: Double, y: Double) {
        drawX = x
        drawY = y + getLeading()
        super.setPosition(drawX, drawY)
    }

    /**
     * Draws the laid-out line itself. POI draws the line's attributed text with `drawString`,
     * which lays it out afresh and so drops the justification `getJustifiedLayout` gave it — a
     * justified paragraph came out ragged. Drawing the layout draws exactly what was measured,
     * with any outline, glow or shadow its runs carry — see [drawWithEffects].
     */
    override fun draw(graphics: Graphics2D) {
        drawWithEffects(graphics, layout, text, drawX.toFloat(), (drawY + layout.ascent).toFloat())
    }
}

internal fun largestFontSize(str: AttributedString): Double? {
    val text = str.iterator
    var largest: Double? = null
    var c = text.first()
    while (c != CharacterIterator.DONE) {
        val size = (text.getAttribute(TextAttribute.SIZE) as? Number)?.toDouble()
        if (size != null && size > (largest ?: 0.0)) largest = size
        text.index = text.runLimit
        c = text.current()
    }
    return largest
}

private class StackedTextShape(private val text: TextShape<*, *>) : DrawTextShape(text) {
    private val slideBackgroundFill = usesSlideBackground(text)

    override fun draw(graphics: Graphics2D) {
        if (slideBackgroundFill) drawSlideBackgroundInside(graphics, text, filledArea(computeOutlines(graphics)))
        super.draw(graphics)
    }

    override fun getFillPaint(graphics: Graphics2D): Paint? =
        if (slideBackgroundFill) null else super.getFillPaint(graphics)

    override fun drawParagraphs(graphics: Graphics2D, x: Double, y: Double): Double =
        stackParagraphs(text, graphics, x, y)
}

private class StackedTextBox(private val text: TextBox<*, *>) : DrawTextBox(text) {
    private val slideBackgroundFill = usesSlideBackground(text)

    override fun draw(graphics: Graphics2D) {
        if (slideBackgroundFill) drawSlideBackgroundInside(graphics, text, filledArea(computeOutlines(graphics)))
        super.draw(graphics)
    }

    override fun getFillPaint(graphics: Graphics2D): Paint? =
        if (slideBackgroundFill) null else super.getFillPaint(graphics)

    override fun drawContent(graphics: Graphics2D) {
        if (text.textDirection == TextShape.TextDirection.STACKED) {
            drawStackedText(graphics, text)
        } else {
            super.drawContent(graphics)
        }
    }

    override fun drawParagraphs(graphics: Graphics2D, x: Double, y: Double): Double =
        stackParagraphs(text, graphics, x, y)
}

private class StackedFreeformShape(private val text: FreeformShape<*, *>) : DrawFreeformShape(text) {
    private val slideBackgroundFill = usesSlideBackground(text)

    override fun draw(graphics: Graphics2D) {
        if (slideBackgroundFill) drawSlideBackgroundInside(graphics, text, filledArea(computeOutlines(graphics)))
        super.draw(graphics)
    }

    override fun getFillPaint(graphics: Graphics2D): Paint? =
        if (slideBackgroundFill) null else super.getFillPaint(graphics)

    override fun drawParagraphs(graphics: Graphics2D, x: Double, y: Double): Double =
        stackParagraphs(text, graphics, x, y)
}

/**
 * A table laid out the way PowerPoint lays it out, not the way POI does.
 *
 * POI sizes each row from the font's own metrics (via the *default* draw factory, see
 * [org.apache.poi.xslf.usermodel.XSLFTable.updateCellAnchor]) — for 28pt 微软雅黑 that is 48pt a
 * row, while PowerPoint draws single spacing as 1.2× the font plus the cell's top and bottom
 * insets (33.6 + 3.6 + 3.6 = 40.8pt). A row PowerPoint fits grows past its box here, the table
 * overruns its frame, and its last row overlaps the text below it. Laying the rows out at
 * [SINGLE_LINE_HEIGHT]× with the insets keeps the table the designer's size.
 *
 * POI also leaves a two-point gap between cells (see [DrawTableShape.borderSize]); PowerPoint's
 * cells are flush and share a single border line. Laying them flush draws that shared line instead
 * of a doubled one.
 *
 * The cells are anchored in memory only (POI's cells carry a volatile anchor for rendering), so a
 * deck renders correctly without mutating the file's row heights.
 */
private class StackedTableShape(private val table: TableShape<*, *>) : DrawTableShape(table) {

    override fun draw(graphics: Graphics2D) {
        layCellsOut(graphics)
        super.draw(graphics)
        drawStyleBorders(graphics)
    }

    /**
     * A table whose borders come from its table style (the common case: cells carry only a fill,
     * no `lnL`/`lnR`/`lnT`/`lnB`) gets no grid from POI, which reads only the explicit cell
     * borders. PowerPoint lays such a table out with the style's grid, so draw the default
     * 1pt grey line on every edge the deck didn't set explicitly.
     */
    private fun drawStyleBorders(graphics: Graphics2D) {
        if (tableStyleId() == null) return
        val oldColor = graphics.color
        val oldStroke = graphics.stroke
        val oldAntialias = graphics.getRenderingHint(RenderingHints.KEY_ANTIALIASING)
        graphics.color = Color(TABLE_STYLE_BORDER_GREY, TABLE_STYLE_BORDER_GREY, TABLE_STYLE_BORDER_GREY)
        graphics.stroke = BasicStroke(TABLE_STYLE_BORDER_WIDTH)
        // A 1pt line at 1920px is ~2.7px; antialiased, one on a fractional row spreads over two
        // pixels each a shade lighter than the deck's grey, and the app's downscale to a window
        // washes it out until a row of grid looks unbroken. PowerPoint draws its grid crisply, so
        // drop antialiasing here: the line snaps to whole pixels and keeps a solid grey core.
        graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF)
        for (row in 0 until table.numberOfRows) {
            for (col in 0 until table.numberOfColumns) {
                val cell = table.getCell(row, col)
                if (cell != null && !cell.isMerged) drawCellBorders(graphics, cell)
            }
        }
        graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, oldAntialias)
        graphics.color = oldColor
        graphics.stroke = oldStroke
    }

    /** Strokes the [cell]'s edges the deck didn't give an explicit border. */
    private fun drawCellBorders(graphics: Graphics2D, cell: TableCell<*, *>) {
        val a = cell.anchor
        TableCell.BorderEdge.values()
            .filter { cell.getBorderStyle(it) == null }
            .forEach { edge ->
                val line = when (edge) {
                    TableCell.BorderEdge.top ->
                        Line2D.Double(a.x, a.y, a.x + a.width, a.y)
                    TableCell.BorderEdge.bottom ->
                        Line2D.Double(a.x, a.y + a.height, a.x + a.width, a.y + a.height)
                    TableCell.BorderEdge.left ->
                        Line2D.Double(a.x, a.y, a.x, a.y + a.height)
                    TableCell.BorderEdge.right ->
                        Line2D.Double(a.x + a.width, a.y, a.x + a.width, a.y + a.height)
                }
                graphics.draw(line)
            }
    }

    /** The deck's table style GUID, or null when the table doesn't reference one. */
    private fun tableStyleId(): String? = (table as? XSLFTable)
        ?.getCTTable()?.tblPr?.tableStyleId
        ?.takeIf { it.isNotEmpty() }

    /**
     * Pre-sets every cell's anchor before POI draws it, so `getAnchor()` finds one and never runs
     * `updateCellAnchor` (which would re-size the rows from the default factory's metrics and grow
     * the table past its frame).
     */
    private fun layCellsOut(graphics: Graphics2D) {
        val colWidths = DoubleArray(table.numberOfColumns) { table.getColumnWidth(it) }
        val rowHeights = rowHeights(graphics, colWidths)
        placeCells(colWidths, rowHeights)
        expandMergedCells()
    }

    /**
     * Row heights: at least the declared height, grown to fit the row's tallest cell. PowerPoint
     * lays a row out at `1.2×font + insets` when that exceeds the declared height, so a row whose
     * font is large (24pt here) grows past a too-small declared height to match it.
     */
    private fun rowHeights(graphics: Graphics2D, colWidths: DoubleArray): DoubleArray =
        DoubleArray(table.numberOfRows) { row ->
            maxOf(table.getRowHeight(row), tallestCell(row, graphics, colWidths))
        }

    /** The height of the row's tallest non-merged cell: 1.2× its text plus the vertical insets. */
    private fun tallestCell(row: Int, graphics: Graphics2D, colWidths: DoubleArray): Double {
        var tallest = 0.0
        for (col in 0 until colWidths.size) {
            val cell = table.getCell(row, col)
            if (cell == null || cell.gridSpan != 1 || cell.rowSpan != 1) continue
            cell.setAnchor(Rectangle2D.Double(0.0, 0.0, colWidths[col], 0.0))
            val insets = cell.insets
            tallest = maxOf(tallest, textHeight(graphics, cell) + insets.top + insets.bottom)
        }
        return tallest
    }

    /** Lays every cell out flush from the table's top-left corner, as PowerPoint draws them. */
    private fun placeCells(colWidths: DoubleArray, rowHeights: DoubleArray) {
        val origin = table.anchor
        var y = origin.y
        for (row in 0 until rowHeights.size) {
            var x = origin.x
            for (col in 0 until colWidths.size) {
                table.getCell(row, col)?.setAnchor(Rectangle2D.Double(x, y, colWidths[col], rowHeights[row]))
                x += colWidths[col]
            }
            y += rowHeights[row]
        }
    }

    /** Expands each merged region's top-left cell over the cells it spans. */
    private fun expandMergedCells() {
        for (row in 0 until table.numberOfRows) {
            for (col in 0 until table.numberOfColumns) expandMergedCell(row, col)
        }
    }

    private fun expandMergedCell(row: Int, col: Int) {
        val cell = table.getCell(row, col) ?: return
        val merged = cell.anchor
        for (col2 in col + 1 until (col + cell.gridSpan).coerceAtMost(table.numberOfColumns)) {
            table.getCell(row, col2)?.let { merged.add(it.anchor) }
        }
        for (row2 in row + 1 until (row + cell.rowSpan).coerceAtMost(table.numberOfRows)) {
            table.getCell(row2, col)?.let { merged.add(it.anchor) }
        }
        cell.setAnchor(merged)
    }

    /** The cell's laid-out text height under this factory's [SINGLE_LINE_HEIGHT] rule. */
    private fun textHeight(graphics: Graphics2D, cell: TableCell<*, *>): Double =
        SlideDrawFactory.getDrawable(cell).getTextHeight(graphics)
}

/**
 * POI's `DrawTextShape.drawParagraphs` (Apache POI 5.5.1, Apache License 2.0) with one change:
 * before each paragraph after the first, step back by the previous paragraph's last descent.
 *
 * `DrawTextParagraph.draw` walks from one line's baseline to the next by subtracting the previous
 * line's descent, but for a paragraph's first line there is no previous line in that paragraph, so
 * it subtracts nothing — while the pen it was handed already sits below the previous paragraph's
 * descender. Moving the paragraph up by that descent puts its first baseline one line height
 * (times the line spacing) below the previous one, as it is inside a paragraph.
 */
private fun stackParagraphs(shape: TextShape<*, *>, graphics: Graphics2D, x: Double, y0: Double): Double {
    var y = y0
    var previousDescent: Double? = null
    var autoNumberIndex = 0
    val paragraphs = shape.iterator()
    while (paragraphs.hasNext()) {
        val paragraph = paragraphs.next()
        val drawable = KernedParagraph(paragraph)
        val bullets = bulletStyleOf(paragraph)
        if (bullets?.autoNumberingScheme == null) {
            autoNumberIndex = -1
        } else {
            val startAt = bullets.autoNumberingStartAt ?: 1
            if (startAt > autoNumberIndex) autoNumberIndex = startAt
        }
        drawable.setAutoNumberingIdx(autoNumberIndex)
        drawable.layOut(graphics)

        if (previousDescent != null) {
            y += spacingPoints(paragraph.spaceBefore, drawable.firstLineHeight.toDouble())
            y -= previousDescent
        }

        drawable.setPosition(x, y)
        drawable.markFirst(previousDescent == null)
        drawable.draw(graphics)
        y += drawable.y
        previousDescent = drawable.lastLineDescent

        if (paragraphs.hasNext()) {
            y += spacingPoints(paragraph.spaceAfter, drawable.lastLineHeight.toDouble())
        }
        autoNumberIndex++
    }
    return y - y0
}

/** OOXML paragraph spacing: positive is a percentage of [lineHeight], negative is absolute points. */
private fun spacingPoints(spacing: Double?, lineHeight: Double): Double {
    val value = spacing ?: 0.0
    return if (value > 0) value / PERCENT * lineHeight else -value
}
