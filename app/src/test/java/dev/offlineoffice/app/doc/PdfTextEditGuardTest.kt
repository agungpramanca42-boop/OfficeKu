// SPDX-License-Identifier: GPL-3.0-or-later
package dev.offlineoffice.app.doc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PdfTextEditGuardTest {
    @Test
    fun `24 page 600 KB PDF is too heavy whole despite small size`() {
        // Oryn's crashing file: 24 pages, only 600 KB. Size must not clear it.
        val assessment = PdfTextEditGuard.assess(pageCount = 24, sizeBytes = 600L * 1024)
        assertEquals(PdfTextEditGuard.Level.TOO_HEAVY, assessment.level)
    }

    @Test
    fun `single page poster is allowed`() {
        val assessment = PdfTextEditGuard.assess(pageCount = 1, sizeBytes = 5_458_230)
        assertEquals(PdfTextEditGuard.Level.OK, assessment.level)
    }

    @Test
    fun `many pages warn slow before the limit`() {
        assertEquals(
            PdfTextEditGuard.Level.SLOW,
            PdfTextEditGuard.assess(pageCount = 8, sizeBytes = 1024).level,
        )
        assertEquals(
            PdfTextEditGuard.Level.TOO_HEAVY,
            PdfTextEditGuard.assess(pageCount = 11, sizeBytes = 1024).level,
        )
    }

    @Test
    fun `suggested and parsed ranges stay within the page cap`() {
        assertEquals(1..10, PdfTextEditGuard.suggestedRange(24))
        assertEquals(11..20, PdfTextEditGuard.parseRange("11", "20", pageCount = 24))
        assertEquals(24..24, PdfTextEditGuard.parseRange("24", "24", pageCount = 24))
        assertNull(PdfTextEditGuard.parseRange("1", "24", pageCount = 24))
        assertNull(PdfTextEditGuard.parseRange("0", "5", pageCount = 24))
        assertNull(PdfTextEditGuard.parseRange("20", "25", pageCount = 24))
        assertNull(PdfTextEditGuard.parseRange("abc", "5", pageCount = 24))
    }
}
