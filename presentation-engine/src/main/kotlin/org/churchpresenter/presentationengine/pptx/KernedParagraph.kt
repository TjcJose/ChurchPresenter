/*
 * The line breaking below is a port of Apache POI 5.5.1's DrawTextParagraph.breakText,
 * getAttributedString, processGlyphs and nextPart, licensed under the Apache License, Version 2.0
 * (http://www.apache.org/licenses/LICENSE-2.0). Changed: each run's font has kerning turned on, and a
 * line's trailing spaces may hang past the wrapping width, and each run's font is built from the
 * substituted family rather than the deck's own.
 */
package org.churchpresenter.presentationengine.pptx

import org.apache.poi.common.usermodel.fonts.FontGroup
import org.apache.poi.common.usermodel.fonts.FontInfo
import org.apache.poi.sl.draw.DrawFactory
import org.apache.poi.sl.draw.DrawFontManager
import org.apache.poi.sl.draw.DrawPaint
import org.apache.poi.sl.draw.DrawTextFragment
import org.apache.poi.sl.draw.DrawTextParagraph
import org.apache.poi.sl.usermodel.HighlightColorSupport
import org.apache.poi.sl.usermodel.TextParagraph
import org.apache.poi.sl.usermodel.TextParagraph.TextAlign
import org.apache.poi.sl.usermodel.TextRun
import java.awt.Font
import java.awt.Graphics2D
import java.awt.font.LineBreakMeasurer
import java.awt.font.TextAttribute
import java.awt.font.TextLayout
import java.text.AttributedCharacterIterator
import java.text.AttributedCharacterIterator.Attribute
import java.text.AttributedString

/** A laid-out line and the index in the paragraph's text where it ends. */
private class Line(val layout: TextLayout, val end: Int)

/** One attribute over a range of the paragraph's text — POI's private `AttributedStringData`. */
private class RangeAttribute(val attribute: Attribute, val value: Any, val begin: Int, val end: Int)

/**
 * A paragraph drawable that lays its lines out with kerning, reports the descent of its last
 * line, and opens the two steps [stackParagraphs] calls from outside POI's package.
 *
 * PowerPoint kerns text at the sizes slides use (every stock template sets `kern="1200"`, kerning
 * from 12pt up); Java kerns only when the font asks for it, and POI never does. Unkerned, a line
 * runs a little wider than PowerPoint's — enough that a line PowerPoint fits in its box wraps its
 * last word here, the paragraph grows a line, and the slide no longer matches. Kerning is applied
 * at every size: below 12pt the difference it makes is a fraction of a point.
 *
 * Lines also break on their visible width, letting the spaces that end them hang past the edge as
 * PowerPoint does; see [nextHangingLayout].
 */
internal class KernedParagraph(paragraph: TextParagraph<*, *, *>) : DrawTextParagraph(paragraph) {
    val lastLineDescent: Double
        get() = lines.lastOrNull()?.layout?.descent?.toDouble() ?: 0.0

    fun layOut(graphics: Graphics2D) = breakText(graphics)

    fun markFirst(first: Boolean) = setFirstParagraph(first)

    // POI keeps `x`/`y` package-private; capture them here so [draw] can lay the lines out the
    // way it needs to (the paragraph's own [getY] is read as its height after drawing).
    private var startX = 0.0
    private var startY = 0.0
    private var drawnHeight = 0.0

    override fun setPosition(x: Double, y: Double) {
        startX = x
        startY = y
        super.setPosition(x, y)
    }

    override fun getY(): Double = drawnHeight

    /**
     * POI's `DrawTextParagraph.draw` (Apache POI 5.5.1) with the first line's horizontal position
     * corrected. POI starts every line at `x + marL`, ignoring the paragraph's `indent`, and
     * centers a line within `anchor - marL` — but the first line's text area is `anchor - marL -
     * indent` wide (see [getWrappingWidth]). A paragraph Designer writes with a large `marL` and an
     * equal negative `indent` (how it centers a single line in a wide box) is pushed right by
     * `-indent/2` under POI, which slides a line PowerPoint fits out past its box and off the slide
     * — the deck this fix was written for had its Lord's Prayer run off the right edge. The first
     * line starts at `x + marL + indent` and every line is aligned within its own wrapping width.
     * A paragraph with no `indent` (the common case) draws exactly as POI draws it.
     */
    override fun draw(graphics: Graphics2D) {
        if (lines.isEmpty()) return
        val isHSLF = isHSLF()
        var penY = startY
        val indentLevel = paragraph.indentLevel
        val leftMargin = paragraph.leftMargin ?: 347663.0 * indentLevel / 12700.0
        val spacing = paragraph.lineSpacing ?: LINE_SPACING_PERCENT
        val align = paragraph.textAlign ?: TextAlign.LEFT
        var lastLine: DrawTextFragment? = null
        for (line in lines) {
            val firstLine = lastLine == null
            val boxFirstLine = isFirstParagraph() && firstLine
            penY = nextLineTop(penY, line, lastLine, boxFirstLine, spacing)
            // The first line of the box carries the paragraph's line spacing as leading above it
            // (PowerPoint draws the space the spacing adds above the glyphs), but [PowerPointLine]
            // reports only single-spacing leading, so a paragraph at 200% starts its first line at
            // a single-spaced top and the whole block rides up under the box's top. Give the box's
            // very first line the extra leading the spacing adds: one (ratio - 1) line height.
            if (boxFirstLine) penY += firstLineSpacingOffset(spacing, line)
            var penX = startX + leftMargin
            if (firstLine) {
                penX = firstLineX(line, penY, isHSLF, align, graphics)
            }
            val wrappingWidth = getWrappingWidth(firstLine, graphics)
            when (align) {
                TextAlign.CENTER -> penX += (wrappingWidth - line.width) / 2
                TextAlign.RIGHT -> penX += wrappingWidth - line.width
                else -> {}
            }
            line.setPosition(penX, penY)
            line.draw(graphics)
            penY += line.height
            lastLine = line
        }
        drawnHeight = penY - startY
    }

    /** The leading PowerPoint puts above the box's first line under [spacing], beyond the line's own. */
    private fun firstLineSpacingOffset(spacing: Double, line: DrawTextFragment): Double {
        if (spacing <= 0) return 0.0
        val size = largestFontSize(line.attributedString) ?: return 0.0
        return size * (spacing / LINE_SPACING_PERCENT - 1.0)
    }

    /** The baseline-to-baseline position of [line] under the paragraph's [spacing], as POI walks it. */
    private fun nextLineTop(
        penY: Double,
        line: DrawTextFragment,
        lastLine: DrawTextFragment?,
        firstLine: Boolean,
        spacing: Double,
    ): Double {
        if (firstLine) return penY
        var top = penY - line.leading - (lastLine?.layout?.descent ?: 0f)
        top += if (spacing > 0) spacing * LINE_SPACING_RATIO * line.height else -spacing
        return top - line.layout.ascent
    }

    /** The first line's [penX], placing the bullet (when it has one) and its own indent. */
    private fun firstLineX(
        line: DrawTextFragment,
        penY: Double,
        isHSLF: Boolean,
        align: TextAlign,
        graphics: Graphics2D,
    ): Double {
        val indentLevel = paragraph.indentLevel
        val leftMargin = paragraph.leftMargin ?: 347663.0 * indentLevel / 12700.0
        val indent = paragraph.indent ?: 347663.0 * indentLevel / 12700.0
        var penX = startX + leftMargin
        if (!isEmptyParagraph()) {
            bullet = getBullet(graphics, line.attributedString.iterator)
        }
        if (bullet != null) {
            bullet.setPosition(if (isHSLF) startX + indent else startX + leftMargin + indent, penY)
            bullet.draw(graphics)
            val bulletWidth = bullet.layout.advance + 1
            penX = startX + (if (isHSLF) leftMargin else maxOf(leftMargin, leftMargin + indent + bulletWidth))
        } else if (align == TextAlign.CENTER || align == TextAlign.RIGHT) {
            // A centered or right-aligned first line carries the paragraph's indent; a left- or
            // justified line is left where POI puts it (see the class doc).
            penX = startX + leftMargin + indent
        }
        return penX
    }

    /**
     * POI widens the first line by `-indent` when `bullet == null`, but during [breakText] the
     * bullet has not been laid out yet, so `bullet` is always null and a hanging-bullet paragraph's
     * first line wraps at `box - marL - indent` — wider than the box. PowerPoint wraps every line
     * at `box - marL`; the bullet hangs in the indent zone and does not widen the text. Undo the
     * widening when the paragraph carries a hanging bullet (a negative indent).
     */
    override fun getWrappingWidth(firstLine: Boolean, graphics: Graphics2D): Double {
        val width = super.getWrappingWidth(firstLine, graphics)
        val indent = paragraph.indent ?: 0.0
        return if (firstLine && indent < 0 && bulletStyleOf(paragraph) != null) width + indent else width
    }

    override fun breakText(graphics: Graphics2D) {
        lines.clear()
        val factory = DrawFactory.getInstance(graphics)
        val text = StringBuilder()
        val attributes = attributedRuns(graphics, text)
        val plain = text.toString()
        val withBreaks = AttributedString(plain)
        val withoutBreaks = AttributedString(plain.replace(LINE_BREAKS, " "))
        for (range in attributes) {
            withBreaks.addAttribute(range.attribute, range.value, range.begin, range.end)
            withoutBreaks.addAttribute(range.attribute, range.value, range.begin, range.end)
        }
        val iterator = withBreaks.iterator
        val iteratorNoBreaks = withoutBreaks.iterator
        val measurer = LineBreakMeasurer(iterator, graphics.fontRenderContext)
        val largestSize = attributes.filter { it.attribute == TextAttribute.SIZE }
            .maxOfOrNull { (it.value as Number).toFloat() } ?: 0f
        var done = false
        while (!done) {
            val start = measurer.position
            // POI adds a point to absorb rounding; a box narrower than its insets still gets one.
            // The extra 3% tolerance absorbs small metric differences between the real font and the
            // installed substitute (e.g. Noto Serif SC vs the deck's Source Han Serif) so a line
            // PowerPoint fits does not wrap one char early.
            val baseWidth = getWrappingWidth(lines.isEmpty(), graphics)
            val wrappingWidth = (baseWidth + 1.0 + baseWidth * 0.03).coerceAtLeast(1.0).toFloat()
            val line = nextLine(measurer, plain, wrappingWidth, largestSize)
            if (line != null) {
                lines.add(factory.getTextFragment(line.layout, AttributedString(iteratorNoBreaks, start, line.end)))
            }
            done = line == null || line.end == iterator.endIndex
        }
        rawText = plain
    }

    /** The next line from [measurer]'s position, or null when not even part of a word fits. */
    private fun nextLine(measurer: LineBreakMeasurer, text: String, width: Float, largestSize: Float): Line? {
        // A paragraph opening with a line break gets an empty first line.
        if (measurer.position == 0 && text.startsWith("\n")) {
            return measurer.nextLayout(width, 1, false)?.let { Line(it, 1) }
        }
        val start = measurer.position
        val nextBreak = text.indexOf("\n", start + 1).takeIf { it != -1 } ?: text.length
        val layout = measurer.nextHangingLayout(text, width, nextBreak, largestSize)
            // A word wider than the whole line comes back null; break inside it instead.
            ?: measurer.nextLayout(width, nextBreak, false)
            ?: return null
        val end = measurer.position
        // The break character itself is drawn on neither line.
        if (end < text.length && text[end] == '\n') measurer.position = end + 1
        val align = paragraph.textAlign
        // PowerPoint's two full-justification styles. JUSTIFY stretches every line but the last;
        // DIST (distributed) spreads the last line to the edge too, which is why it reads "分散对齐".
        // Java's justified layout widens only the word spaces, so a line holding a single word
        // cannot be spread either way — PowerPoint's distributed alignment is per-character, which
        // Java does not do.
        val stretch = when (align) {
            TextAlign.JUSTIFY, TextAlign.JUSTIFY_LOW -> end < text.length
            TextAlign.DIST, TextAlign.THAI_DIST -> true
            else -> false
        }
        return Line(if (stretch) layout.getJustifiedLayout(width) else layout, end)
    }

    private fun attributedRuns(graphics: Graphics2D, text: StringBuilder): List<RangeAttribute> {
        val paint = DrawPaint(paragraph.parentShape)
        val fonts = DrawFactory.getInstance(graphics).getFontManager(graphics)
        val ranges = mutableListOf<RangeAttribute>()
        for (run in paragraph) {
            var runText = getRenderableText(graphics, run)
            if (runText.isEmpty()) continue
            val fontInfo = run.getFontInfo(null)
            runText = fonts.mapFontCharset(graphics, fontInfo, runText)
            val begin = text.length
            text.append(runText)
            val att = runAttributes(graphics, paint, run)
            // The font Java draws is the FONT attribute, built here from the *substituted* family:
            // POI built it from the deck's own name, which for a font this machine lacks is Java's
            // Dialog — the substitute it then added as FAMILY is ignored beside a FONT.
            val runFont = fontInfo ?: PlainFontInfo(paragraph.defaultFontFamily)
            att[TextAttribute.FAMILY] = mappedFamily(graphics, fonts, runFont)
            att[TextAttribute.KERNING] = TextAttribute.KERNING_ON
            att[TextAttribute.FONT] = Font(att)
            att.forEach { (key, value) -> ranges += RangeAttribute(key, value, begin, text.length) }
            textEffectsOf(run)?.let { ranges += RangeAttribute(TextEffectsKey, it, begin, text.length) }
            ranges += partFonts(graphics, fonts, PlacedRun(run, runText, begin), att)
        }
        // A paragraph needs at least one character to be measured at all.
        if (text.isEmpty()) {
            text.append(" ")
            val att = mutableMapOf<Attribute, Any>(
                TextAttribute.SIZE to emptyParagraphSize(paragraph).toFloat(),
                TextAttribute.FAMILY to mappedFamily(graphics, fonts, PlainFontInfo(paragraph.defaultFontFamily)),
                TextAttribute.KERNING to TextAttribute.KERNING_ON,
            )
            att[TextAttribute.FONT] = Font(att)
            att.forEach { (key, value) -> ranges += RangeAttribute(key, value, 0, 1) }
        }
        return ranges
    }

    /**
     * POI's `getBullet`, with two changes: the style comes from [bulletStyleOf], so a numbered
     * paragraph gets its number, and the bullet carries the outline, glow and shadow of the text it
     * leads, as PowerPoint draws it.
     */
    override fun getBullet(graphics: Graphics2D, firstLineAttr: AttributedCharacterIterator): DrawTextFragment? {
        val style = bulletStyleOf(paragraph) ?: return null
        val numbering = style.autoNumberingScheme
        val character = (if (numbering != null) numbering.format(autoNbrIdx) else style.bulletCharacter)
            ?: return null
        val fonts = DrawFactory.getInstance(graphics).getFontManager(graphics)
        val named = PlainFontInfo(style.bulletFont ?: paragraph.defaultFontFamily)
        val font = PlainFontInfo(mappedFamily(graphics, fonts, named))
        val textSize = (firstLineAttr.getAttribute(TextAttribute.SIZE) as Number).toDouble()
        // OOXML bullet size: positive is a percentage of the text's, negative is absolute points.
        val relative = style.bulletFontSize ?: PERCENT
        val size = if (relative > 0) textSize * relative / PERCENT else -relative
        val att = mutableMapOf<Attribute, Any>(
            TextAttribute.FAMILY to font.typeface,
            TextAttribute.SIZE to size.toFloat(),
        )
        val color = style.bulletFontColor
            ?.let { DrawPaint(paragraph.parentShape).getPaint(graphics, it) }
            ?: firstLineAttr.getAttribute(TextAttribute.FOREGROUND)
        color?.let { att[TextAttribute.FOREGROUND] = it }
        att[TextAttribute.FONT] = Font(att)
        firstLineAttr.getAttribute(TextEffectsKey)?.let { att[TextEffectsKey] = it }

        val text = AttributedString(fonts.mapFontCharset(graphics, font, character))
        att.forEach { (key, value) -> text.addAttribute(key, value) }
        val layout = TextLayout(text.iterator, graphics.fontRenderContext)
        return DrawFactory.getInstance(graphics).getTextFragment(layout, text)
    }

    private fun mappedFamily(graphics: Graphics2D, fonts: DrawFontManager, font: FontInfo): String =
        fonts.getMappedFont(graphics, font)?.typeface ?: paragraph.defaultFontFamily

    private fun runAttributes(graphics: Graphics2D, paint: DrawPaint, run: TextRun): MutableMap<Attribute, Any> {
        val att = mutableMapOf<Attribute, Any>()
        paint.getPaint(graphics, run.fontColor)?.let { att[TextAttribute.FOREGROUND] = it }
        if (run is HighlightColorSupport) {
            run.highlightColor
                ?.let { style -> paint.getPaint(graphics, style) }
                ?.let { att[TextAttribute.BACKGROUND] = it }
        }
        att[TextAttribute.SIZE] = (run.fontSize ?: paragraph.defaultFontSize).toFloat()
        if (run.isBold) att[TextAttribute.WEIGHT] = TextAttribute.WEIGHT_BOLD
        if (run.isItalic) att[TextAttribute.POSTURE] = TextAttribute.POSTURE_OBLIQUE
        if (run.isUnderlined) {
            att[TextAttribute.UNDERLINE] = TextAttribute.UNDERLINE_ON
            att[TextAttribute.INPUT_METHOD_UNDERLINE] = TextAttribute.UNDERLINE_LOW_TWO_PIXEL
        }
        if (run.isStrikethrough) att[TextAttribute.STRIKETHROUGH] = TextAttribute.STRIKETHROUGH_ON
        if (run.isSubscript) att[TextAttribute.SUPERSCRIPT] = TextAttribute.SUPERSCRIPT_SUB
        if (run.isSuperscript) att[TextAttribute.SUPERSCRIPT] = TextAttribute.SUPERSCRIPT_SUPER
        run.hyperlink?.let { link ->
            link.address?.let { att[HYPERLINK_HREF] = it }
            link.label?.let { att[HYPERLINK_LABEL] = it }
        }
        return att
    }

    /**
     * POI's `processGlyphs`: per font group of the run (Latin, East Asian, symbol, …), the font for
     * the characters its mapped font can show and the fallback font for those it cannot — each as
     * the FONT of its own stretch, built on the run's [base] attributes, since a FONT is the only
     * font attribute Java honours beside one.
     */
    private fun partFonts(
        graphics: Graphics2D,
        fonts: DrawFontManager,
        placed: PlacedRun,
        base: Map<Attribute, Any>,
    ): List<RangeAttribute> {
        val run = placed.run
        val ranges = mutableListOf<RangeAttribute>()
        fun font(family: String?, from: Int, to: Int) {
            val font = Font(base + (TextAttribute.FAMILY to (family ?: paragraph.defaultFontFamily)))
            ranges += RangeAttribute(TextAttribute.FONT, font, placed.begin + from, placed.begin + to)
        }
        var groupBegin = 0
        for (group in FontGroup.getFontGroupRanges(placed.text)) {
            val runFont = run.getFontInfo(group.fontGroup) ?: run.getFontInfo(FontGroup.LATIN)
            val fallbackInfo = fonts.getFallbackFont(graphics, runFont)
            val mappedInfo = fonts.getMappedFont(graphics, runFont)
                ?: fonts.getMappedFont(graphics, PlainFontInfo(paragraph.defaultFontFamily))
                ?: fallbackInfo
            val mapped = fonts.createAWTFont(graphics, mappedInfo, FONT_PROBE_SIZE, run.isBold, run.isItalic)
            val groupEnd = groupBegin + group.length
            var partEnd = groupBegin
            while (partEnd < groupEnd) {
                var partBegin = partEnd
                partEnd = nextPart(mapped, placed.text, partBegin, groupEnd, displayed = true)
                if (partBegin < partEnd) font(mappedInfo.typeface, partBegin, partEnd)
                partBegin = partEnd
                partEnd = nextPart(mapped, placed.text, partBegin, groupEnd, displayed = false)
                if (partBegin < partEnd) font(fallbackInfo.typeface, partBegin, partEnd)
            }
            groupBegin = groupEnd
        }
        return ranges
    }
}

/** A run's text and where it starts in its paragraph's. */
private class PlacedRun(val run: TextRun, val text: String, val begin: Int)

/**
 * The size (pt) a paragraph with no runs renders at. POI's `defaultFontSize` falls back to its
 * 18pt default when the paragraph carries no size of its own (no `endParaRPr` and the shape's
 * default text style sets none), but PowerPoint gives an empty paragraph the size of the text
 * around it — a blank line between 40pt lyric lines is a 40pt line. Without this the blank line
 * shrinks to 18pt and the gap it makes all but disappears. Use the nearest run's size (the
 * previous paragraph's last run, as a break inherits from it; otherwise the next paragraph's
 * first), and only then POI's own default.
 */
private fun emptyParagraphSize(paragraph: TextParagraph<*, *, *>): Double {
    val paragraphs = paragraph.parentShape?.textParagraphs.orEmpty()
    val index = paragraphs.indexOf(paragraph)
    if (index < 0) return paragraph.defaultFontSize
    val previous = paragraphs.getOrNull(index - 1)?.textRuns?.asReversed()?.firstNotNullOfOrNull { it.fontSize }
    val next = paragraphs.getOrNull(index + 1)?.textRuns?.firstNotNullOfOrNull { it.fontSize }
    return previous ?: next ?: paragraph.defaultFontSize
}

/**
 * The next line, wrapped on its visible width: the spaces that end it may run past [width], by up
 * to [slack] (one em of the paragraph's largest size), as they do in PowerPoint.
 *
 * Java's `LineBreakMeasurer` counts trailing spaces into the width, so a line whose words fit
 * exactly lost its last word to the next line. Here the line is measured with the slack added
 * and, while its visible part is still too wide, re-measured with the limit pulled back to the start
 * of its last word — one word at a time, ending at worst on the line POI's own call would give.
 */
private fun LineBreakMeasurer.nextHangingLayout(
    text: String,
    width: Float,
    limit: Int,
    slack: Float,
): TextLayout? {
    val start = position
    var cap = limit
    while (true) {
        val layout = nextLayout(width + slack, cap, true) ?: return null
        if (layout.visibleAdvance <= width) return layout
        val end = position
        position = start
        // A limit inside a word cuts it there, so pull it back to the start of the line's last word.
        val lastWordStart = text.substring(start, end).trimEnd().indexOfLast { it.isWhitespace() } + 1
        // A CJK "word" — a run with no spaces — may break between any two of its characters, so it
        // can be broken further to fill the line, as PowerPoint does. Java's hanging layout treats
        // it as one unbreakable word and stops at the whitespace that starts it, leaving the line
        // short. Break within the run at the width instead of pulling back.
        val cjk = hasCjk(text, start + lastWordStart, end)
        if (lastWordStart <= 0 || cjk) return nextLayout(width, limit, cjk)
        cap = start + lastWordStart
    }
}

/** Whether [text] from [from] to [to] holds a CJK run — a stretch that may break anywhere. */
private fun hasCjk(text: String, from: Int, to: Int): Boolean {
    var i = from
    while (i < to) {
        val codePoint = text.codePointAt(i)
        if (Character.UnicodeScript.of(codePoint) in CJK_SCRIPTS) return true
        i += Character.charCount(codePoint)
    }
    return false
}

private val CJK_SCRIPTS = setOf(
    Character.UnicodeScript.HAN,
    Character.UnicodeScript.HIRAGANA,
    Character.UnicodeScript.KATAKANA,
    Character.UnicodeScript.HANGUL,
    Character.UnicodeScript.BOPOMOFO,
)

/** The size POI probes a font at to ask which characters it can show; any size answers the same. */
private const val FONT_PROBE_SIZE = 10.0

/** A bullet with no size of its own is as large as its text: 100%. */
private const val PERCENT = 100.0

/** A line spacing stored as a percentage (100 = single) as the factor Java multiplies by. */
private const val LINE_SPACING_PERCENT = 100.0

/** Converts a line-spacing percentage to the ratio Java multiplies a line's height by. */
private const val LINE_SPACING_RATIO = 0.01

private val LINE_BREAKS = Regex("[\\r\\n]")

/** The end of the run of characters from [begin] that [font] can ([displayed]) or cannot show. */
private fun nextPart(font: Font, text: String, begin: Int, end: Int, displayed: Boolean): Int {
    var index = begin
    while (index < end) {
        val codePoint = text.codePointAt(index)
        if (font.canDisplay(codePoint) != displayed) break
        index += Character.charCount(codePoint)
    }
    return index
}

/** A font known only by its typeface — POI's `DrawFontInfo`, which is internal to its package. */
private class PlainFontInfo(private val name: String) : FontInfo {
    override fun getTypeface(): String = name
}
