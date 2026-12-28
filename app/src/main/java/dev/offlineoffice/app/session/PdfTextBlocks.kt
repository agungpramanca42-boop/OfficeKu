// SPDX-License-Identifier: GPL-3.0-or-later
package dev.offlineoffice.app.session

import dev.offlineoffice.pdf.PageRect
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** One extracted text line on a page: character range [start, end), text and its box. */
data class PdfTextLine(val start: Int, val end: Int, val text: String, val rect: PageRect)

/**
 * A tappable text block in Edit mode (WPS-style dashed boxes): one line, or a small
 * group of adjacent lines that look like one paragraph. [rects] holds one box per
 * line for the direct glyph-removal edit; [rect] is their union for display/drag.
 */
data class PdfTextBlock(
    val page: Int,
    val start: Int,
    val end: Int,
    val text: String,
    val rect: PageRect,
    val rects: List<PageRect>,
    val lineCount: Int,
    /** Original weight/style from the PDF font name (1.5.2); null when unknown. */
    val bold: Boolean? = null,
    val italic: Boolean? = null,
) {
    /** Approximate original font size in points, from the first line's height. */
    val fontPt: Float get() = (rects.firstOrNull()?.height ?: rect.height) * 0.85f
}

/**
 * Pure block grouping / snapping / text preparation for Edit mode. No Android or
 * screen-zoom input: everything is PDF page points, so behaviour is identical at
 * any zoom (the 1.3.0 zoom-size bug must not come back through this path).
 */
object PdfTextBlocks {
    const val MAX_BLOCK_LINES = 8
    const val SNAP_TOLERANCE_PT = 4f

    /**
     * Horizontal gap (page points) that separates two columns on one extracted
     * line. Word gaps are a few points; the Rapor signature columns sit 77-135 pt
     * apart, so 28 pt splits columns without splitting justified paragraphs.
     */
    const val COLUMN_GAP_PT = 28f

    /** Splits [pageText] into lines with character ranges (newline excluded). */
    fun lineRanges(pageText: String): List<IntRange> {
        val out = mutableListOf<IntRange>()
        var start = 0
        for (i in pageText.indices) {
            if (pageText[i] == '\n') {
                out += start until i
                start = i + 1
            }
        }
        if (start < pageText.length) out += start until pageText.length
        return out
    }

    /**
     * Groups adjacent lines into blocks. Lines merge only when they are close
     * vertically, similar in height, and horizontally overlapping/aligned — table
     * rows and distant headings stay their own block, like the dashed boxes in
     * WPS. Capped at [MAX_BLOCK_LINES] so one tap never selects a whole page.
     */
    fun group(page: Int, lines: List<PdfTextLine>): List<PdfTextBlock> {
        val usable = lines.filter { it.text.isNotBlank() && it.rect.width > 0f && it.rect.height > 0f }
            .sortedWith(compareBy({ it.rect.top }, { it.rect.left }))
        val blocks = mutableListOf<PdfTextBlock>()
        var current = mutableListOf<PdfTextLine>()
        fun flush() {
            if (current.isEmpty()) return
            val rect = current.map { it.rect }.reduce { a, b ->
                PageRect(min(a.left, b.left), min(a.top, b.top), max(a.right, b.right), max(a.bottom, b.bottom))
            }
            blocks += PdfTextBlock(
                page = page,
                start = current.first().start,
                end = current.last().end,
                text = current.joinToString("\n") { it.text.trim() },
                rect = rect,
                rects = current.map { it.rect },
                lineCount = current.size,
            )
            current = mutableListOf()
        }
        for (line in usable) {
            val prev = current.lastOrNull()
            if (prev == null || current.size >= MAX_BLOCK_LINES || !joins(prev, line)) flush()
            current += line
        }
        flush()
        return blocks
    }

    private fun joins(prev: PdfTextLine, next: PdfTextLine): Boolean {
        val a = prev.rect
        val b = next.rect
        val avgH = (a.height + b.height) / 2f
        if (avgH <= 0f) return false
        val gap = b.top - a.bottom
        if (gap < -avgH * 0.5f || gap > avgH * 0.7f) return false
        val ratio = b.height / a.height
        if (ratio < 0.7f || ratio > 1.4f) return false
        val overlap = min(a.right, b.right) - max(a.left, b.left)
        val aligned = abs(a.left - b.left) <= 12f
        return aligned || overlap > 0.3f * min(a.width, b.width)
    }

    /**
     * Splits one extracted line's words into column segments (1.5.1): a line
     * like the Rapor signature row holds two/three far-apart columns, and
     * unioning it made one wide block whose edit overwrote the next column.
     * [words] are word-sized lines in reading order; consecutive words stay
     * together until a gap over [COLUMN_GAP_PT] (scaled by line height).
     */
    fun splitColumns(words: List<PdfTextLine>): List<PdfTextLine> {
        val usable = words.filter { it.text.isNotBlank() && it.rect.width > 0f }
        if (usable.isEmpty()) return emptyList()
        val segments = mutableListOf<PdfTextLine>()
        var current = mutableListOf(usable.first())
        fun flush() {
            val rect = current.map { it.rect }.reduce { a, b ->
                PageRect(min(a.left, b.left), min(a.top, b.top), max(a.right, b.right), max(a.bottom, b.bottom))
            }
            segments += PdfTextLine(
                current.first().start, current.last().end,
                current.joinToString(" ") { it.text.trim() }, rect,
            )
            current = mutableListOf()
        }
        for (word in usable.drop(1)) {
            val prev = current.last()
            val gap = word.rect.left - prev.rect.right
            val limit = max(COLUMN_GAP_PT, prev.rect.height * 2.2f)
            if (gap > limit) flush()
            current += word
        }
        flush()
        return segments
    }

    /**
     * Stale-selection guard for direct edit (1.5.1): does the text the engine
     * found under the selection rects still match what the user selected?
     * PDFium (selection) and PdfBox (engine) disagree on spacing, column
     * order and punctuation, so exact containment rejected valid signature
     * edits twice on Oryn's phone. Accept when most wanted tokens are found
     * (order-free); reject genuinely different text so we never edit the
     * wrong target. Position is already pinned by the rects.
     */
    fun selectionMatches(found: String, wanted: String): Boolean {
        fun tokens(text: String) = text.lowercase()
            .split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        val want = tokens(wanted)
        val got = tokens(found)
        if (want.isEmpty() || got.isEmpty()) return true
        val gotCounts = got.groupingBy { it }.eachCount().toMutableMap()
        var matched = 0
        for (token in want) {
            val left = gotCounts[token] ?: 0
            if (left > 0) {
                matched++
                gotCounts[token] = left - 1
            }
        }
        if (matched.toFloat() / want.size >= 0.6f) return true
        // Single long token (e.g. a NIP) split differently by the extractors.
        val wantFlat = want.joinToString("")
        val gotFlat = got.joinToString("")
        return wantFlat.length >= 6 && (gotFlat.contains(wantFlat) || wantFlat.contains(gotFlat))
    }

    /** The block containing (x, y), else the nearest within [tolerancePt], else null. */
    fun blockAt(blocks: List<PdfTextBlock>, x: Float, y: Float, tolerancePt: Float): PdfTextBlock? {
        blocks.lastOrNull { it.rect.contains(x, y) }?.let { return it }
        return blocks.minByOrNull { block ->
            val dx = maxOf(block.rect.left - x, 0f, x - block.rect.right)
            val dy = maxOf(block.rect.top - y, 0f, y - block.rect.bottom)
            dx * dx + dy * dy
        }?.takeIf { block ->
            val dx = maxOf(block.rect.left - x, 0f, x - block.rect.right)
            val dy = maxOf(block.rect.top - y, 0f, y - block.rect.bottom)
            dx <= tolerancePt && dy <= tolerancePt
        }
    }

    /**
     * Snaps [value] to the nearest guide within [SNAP_TOLERANCE_PT]; returns the
     * snapped value and the guide hit (for drawing the guide line), or value to null.
     */
    fun snap(value: Float, guides: List<Float>): Pair<Float, Float?> {
        val hit = guides.minByOrNull { abs(it - value) }?.takeIf { abs(it - value) <= SNAP_TOLERANCE_PT }
        return if (hit != null) hit to hit else value to null
    }

    /**
     * Prepares edited block text for saving: trailing spaces per line and blank
     * edge lines go, line breaks stay, and letter case is NEVER touched — typing
     * capitals in OfficeKu must save capitals (the WPS minus Oryn reported).
     */
    fun prepare(text: String): String =
        text.split("\n").map { it.trimEnd() }.dropWhile { it.isBlank() }
            .dropLastWhile { it.isBlank() }.joinToString("\n")
}

/**
 * Replacement-font choice for direct text edit (1.5.2).
 *
 * Why: the Rapor signature name is GilliusADF-Bold, but that subset cannot
 * encode many new letters (no B/b/digits), so edits fell back to
 * Helvetica-Bold at 110% horizontal scaling — visibly much bolder and wider
 * than the original, and the Format toggle (starting from "unknown") first
 * tap turned bold ON when Oryn wanted it off. The page's own sibling font
 * (GilliusADF-Regular) encodes almost everything and matches the NIP line
 * below, so same-family fonts win over Helvetica, in the desired weight
 * first. Pure name logic: unit-tested without Android.
 */
object PdfFontChoice {
    /** "DAAAAA+GilliusADF-Bold" -> "GilliusADF-Bold" (subset tag stripped). */
    fun baseName(name: String): String = name.substringAfter('+').trim()

    fun isBold(name: String): Boolean {
        val n = baseName(name).lowercase()
        return listOf("bold", "black", "heavy", "semibold", "demibold", "extrabold")
            .any { n.contains(it) }
    }

    fun isItalic(name: String): Boolean {
        val n = baseName(name).lowercase()
        return n.contains("italic") || n.contains("oblique")
    }

    /** Family without weight/style suffix: "GilliusADF-Bold" -> "gilliusadf". */
    fun family(name: String): String {
        var n = baseName(name).lowercase()
        for (suffix in listOf(
            "-bolditalic", "-boldoblique", "-semibold", "-demibold", "-extrabold",
            "-bold", "-italic", "-oblique", "-regular", "-book", "-light",
            "-medium", "-roman", "-normal", "bolditalic", "bold", "italic",
            "oblique", "regular",
        )) {
            if (n.endsWith(suffix)) {
                n = n.removeSuffix(suffix)
                break
            }
        }
        return n.trim('-', ' ', ',')
    }

    /**
     * Index into [names] of the best replacement font, or -1 for Helvetica.
     * [encodable] parallels [names]: can that font encode the new text?
     * Preference: original font itself (only when weight/style unchanged),
     * same family in the desired weight/style, same family in any weight,
     * then Helvetica (-1). A forced weight change never reuses the original.
     */
    fun choose(
        names: List<String>,
        originalName: String,
        wantBold: Boolean,
        wantItalic: Boolean,
        forced: Boolean,
        encodable: List<Boolean>,
    ): Int {
        fun ok(i: Int) = encodable.getOrElse(i) { false }
        val original = names.indexOfFirst { baseName(it) == baseName(originalName) }
        if (!forced && original >= 0 && ok(original)) return original
        val fam = family(originalName)
        val sameFamily = names.indices.filter { ok(it) && family(names[it]) == fam }
        sameFamily.firstOrNull { isBold(names[it]) == wantBold && isItalic(names[it]) == wantItalic }
            ?.let { return it }
        sameFamily.firstOrNull { isBold(names[it]) == wantBold }?.let { return it }
        // Same family, other weight: still closer than Helvetica-Bold, and
        // for the Rapor name this is the Regular sibling that matches the
        // NIP line instead of an extra-bold fallback.
        sameFamily.firstOrNull()?.let { return it }
        return -1
    }
}
