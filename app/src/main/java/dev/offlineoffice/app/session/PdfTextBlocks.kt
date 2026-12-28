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
