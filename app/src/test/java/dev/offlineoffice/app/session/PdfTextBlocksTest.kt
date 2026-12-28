// SPDX-License-Identifier: GPL-3.0-or-later
package dev.offlineoffice.app.session

import dev.offlineoffice.pdf.PageRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfTextBlocksTest {
    private fun line(start: Int, text: String, left: Float, top: Float, width: Float = 200f, height: Float = 12f) =
        PdfTextLine(start, start + text.length, text, PageRect(left, top, left + width, top + height))

    @Test
    fun adjacentParagraphLinesGroupIntoOneBlock() {
        val blocks = PdfTextBlocks.group(
            0,
            listOf(
                line(0, "Baris pertama paragraf", 72f, 100f),
                line(23, "baris kedua paragraf", 72f, 114f),
                line(44, "baris ketiga", 72f, 128f),
            ),
        )
        assertEquals(1, blocks.size)
        assertEquals(3, blocks[0].lineCount)
        assertEquals("Baris pertama paragraf\nbaris kedua paragraf\nbaris ketiga", blocks[0].text)
    }

    @Test
    fun distantAndTableRowsStaySeparateBlocks() {
        val blocks = PdfTextBlocks.group(
            0,
            listOf(
                line(0, "Judul", 72f, 60f),
                line(6, "Nama: AFRIZAL", 72f, 120f),
                line(20, "Nilai: 90", 72f, 150f),
            ),
        )
        assertEquals(3, blocks.size)
        assertTrue(blocks.all { it.lineCount == 1 })
    }

    @Test
    fun blockCapStopsWholePageSelection() {
        val lines = (0 until 20).map { line(it * 10, "baris $it", 72f, 100f + it * 14f) }
        val blocks = PdfTextBlocks.group(0, lines)
        assertTrue(blocks.all { it.lineCount <= PdfTextBlocks.MAX_BLOCK_LINES })
        assertTrue(blocks.size >= 3)
    }

    @Test
    fun tapSelectsWholeBlockNotWord() {
        val blocks = PdfTextBlocks.group(0, listOf(line(0, "Nama: AFRIZAL", 72f, 100f)))
        assertEquals("Nama: AFRIZAL", PdfTextBlocks.blockAt(blocks, 150f, 106f, 6f)?.text)
        assertNull(PdfTextBlocks.blockAt(blocks, 500f, 500f, 6f))
    }

    @Test
    fun snapHitsGuidesWithinToleranceOnly() {
        assertEquals(72f to 72f, PdfTextBlocks.snap(74f, listOf(36f, 72f, 300f)))
        assertEquals(90f to null, PdfTextBlocks.snap(90f, listOf(36f, 72f, 300f)))
    }

    @Test
    fun capitalsArePreservedExactly() {
        // The WPS minus Oryn reported: capitals must save as capitals.
        assertEquals("AFRIZAL BARU", PdfTextBlocks.prepare("AFRIZAL BARU  "))
        assertEquals("Nama: BUDI\nKelas: IX A", PdfTextBlocks.prepare("\nNama: BUDI  \nKelas: IX A\n"))
        assertEquals("ABC xyz", PdfTextBlocks.prepare("ABC xyz"))
    }

    @Test
    fun lineRangesKeepCharacterIndices() {
        val text = "satu\ndua tiga\n\nempat"
        val ranges = PdfTextBlocks.lineRanges(text)
        assertEquals(listOf("satu", "dua tiga", "", "empat"), ranges.map { text.substring(it.first, it.last + 1) })
    }

    @Test
    fun signatureColumnsSplitIntoSeparateBlocks() {
        // Rapor signature row: far-apart columns on one extracted line (1.5.1).
        fun word(text: String, left: Float, width: Float) =
            PdfTextLine(0, text.length, text, PageRect(left, 263f, left + width, 275f))
        val segments = PdfTextBlocks.splitColumns(
            listOf(
                word("IDA", 211f, 15f), word("NURSANTI,", 229f, 47f), word("S.Pd.I", 279f, 23f),
                word("SRI", 417f, 15f), word("HARTATI,", 436f, 45f), word("S.Pd", 484f, 20f),
            ),
        )
        assertEquals(2, segments.size)
        assertEquals("IDA NURSANTI, S.Pd.I", segments[0].text)
        assertEquals("SRI HARTATI, S.Pd", segments[1].text)
        assertTrue(segments[0].rect.right < 320f)
        assertTrue(segments[1].rect.left > 400f)
        // Normal word gaps stay one segment.
        val one = PdfTextBlocks.splitColumns(
            listOf(word("Nama", 60f, 30f), word("Murid", 94f, 30f), word("AFRIZAL", 140f, 45f)),
        )
        assertEquals(1, one.size)
    }

    @Test
    fun selectionMatchToleratesExtractorDifferences() {
        // Column order / spacing differ between PDFium and PdfBox: still valid.
        assertTrue(PdfTextBlocks.selectionMatches("SRI HARTATI S Pd IDA NURSANTI", "IDA NURSANTI, S.Pd.I"))
        assertTrue(PdfTextBlocks.selectionMatches("NIP196903102023212002", "NIP 196903102023212002"))
        assertTrue(PdfTextBlocks.selectionMatches("AFRIZAL", "AFRIZAL"))
        // Genuinely different text under the rects: reject, never wrong-target.
        assertFalse(PdfTextBlocks.selectionMatches("Kelas 9A Semester 1", "IDA NURSANTI, S.Pd.I"))
        assertFalse(PdfTextBlocks.selectionMatches("Bengkalis Desember", "SRI HARTATI"))
    }
}

class PdfFontChoiceTest {
    private val raporFonts = listOf(
        "BAAAAA+LiberationMono-BoldItalic",
        "CAAAAA+GilliusADF-Regular",
        "DAAAAA+GilliusADF-Bold",
    )

    @Test
    fun weightAndFamilyFromFontNames() {
        assertTrue(PdfFontChoice.isBold("DAAAAA+GilliusADF-Bold"))
        assertFalse(PdfFontChoice.isBold("CAAAAA+GilliusADF-Regular"))
        assertTrue(PdfFontChoice.isItalic("BAAAAA+LiberationMono-BoldItalic"))
        assertEquals("gilliusadf", PdfFontChoice.family("DAAAAA+GilliusADF-Bold"))
        assertEquals("gilliusadf", PdfFontChoice.family("CAAAAA+GilliusADF-Regular"))
    }

    @Test
    fun siblingRegularBeatsHelveticaBoldWhenSubsetCannotEncode() {
        // Rapor teacher name: Bold subset cannot encode the new text,
        // Regular sibling can. No Format change -> Regular sibling (index
        // 1), matching the NIP line, not Helvetica-Bold.
        val chosen = PdfFontChoice.choose(
            names = raporFonts,
            originalName = "DAAAAA+GilliusADF-Bold",
            wantBold = true,
            wantItalic = false,
            forced = false,
            encodable = listOf(false, true, false),
        )
        assertEquals(1, chosen)
    }

    @Test
    fun originalFontKeptWhenItEncodesAndUnforced() {
        val chosen = PdfFontChoice.choose(
            raporFonts, "DAAAAA+GilliusADF-Bold",
            wantBold = true, wantItalic = false, forced = false,
            encodable = listOf(false, true, true),
        )
        assertEquals(2, chosen)
    }

    @Test
    fun boldToggleOffPicksRegularOnPicksBold() {
        // Toggle off (forced regular) from a bold block -> Regular sibling.
        assertEquals(
            1,
            PdfFontChoice.choose(
                raporFonts, "DAAAAA+GilliusADF-Bold",
                wantBold = false, wantItalic = false, forced = true,
                encodable = listOf(false, true, true),
            ),
        )
        // Toggle on (forced bold) from a regular block -> Bold sibling.
        assertEquals(
            2,
            PdfFontChoice.choose(
                raporFonts, "CAAAAA+GilliusADF-Regular",
                wantBold = true, wantItalic = false, forced = true,
                encodable = listOf(false, true, true),
            ),
        )
        // Nothing same-family encodes -> Helvetica (-1).
        assertEquals(
            -1,
            PdfFontChoice.choose(
                raporFonts, "DAAAAA+GilliusADF-Bold",
                wantBold = false, wantItalic = false, forced = true,
                encodable = listOf(true, false, false),
            ),
        )
    }
}
