// SPDX-License-Identifier: GPL-3.0-or-later
package dev.offlineoffice.app.session

import dev.offlineoffice.pdf.PageRect
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Replacement size/position must come from PDF coordinates only: the same word
 * selected zoomed in, zoomed out, or panned produces the identical page rectangle,
 * font size and baseline. Regression test for Oryn's 1.3.0 report that Ganti teks
 * size followed the screen zoom.
 */
class PdfEditMetricsTest {

    // The word's rectangle in PDF display points (e.g. "AFRIZAL" on Rapor page 1).
    private val word = PageRect(left = 170.7f, top = 37.0f, right = 208.5f, bottom = 47.0f)
    private val pageHeight = 841.89f

    private fun atZoom(zoom: Float, panX: Float, panY: Float): PageRect =
        PdfEditMetrics.screenRectToPage(
            left = word.left * zoom + panX,
            top = word.top * zoom + panY,
            right = word.right * zoom + panX,
            bottom = word.bottom * zoom + panY,
            zoom = zoom,
            panX = panX,
            panY = panY,
        )

    @Test
    fun `same word at different zooms gives same page rectangle`() {
        for ((zoom, panX, panY) in listOf(
            Triple(0.5f, 0f, 0f),
            Triple(1f, 12f, 40f),
            Triple(2.5f, -300f, -120f),
            Triple(5f, 1000f, 2000f),
        )) {
            val rect = atZoom(zoom, panX, panY)
            assertEquals(word.left, rect.left, 0.01f)
            assertEquals(word.top, rect.top, 0.01f)
            assertEquals(word.right, rect.right, 0.01f)
            assertEquals(word.bottom, rect.bottom, 0.01f)
        }
    }

    @Test
    fun `font size and baseline are zoom invariant`() {
        val sizes = listOf(0.5f, 1f, 3f).map { PdfEditMetrics.fontSizePt(atZoom(it, 10f, 20f)) }
        val baselines = listOf(0.5f, 1f, 3f).map {
            PdfEditMetrics.baselinePdf(atZoom(it, 10f, 20f), pageHeight)
        }
        assertEquals(sizes[0], sizes[1], 0.001f)
        assertEquals(sizes[0], sizes[2], 0.001f)
        assertEquals(baselines[0], baselines[1], 0.001f)
        assertEquals(baselines[0], baselines[2], 0.001f)
        // And they are the values derived from the PDF rectangle itself.
        assertEquals(PdfEditMetrics.fontSizePt(word), sizes[0], 0.001f)
        assertEquals(PdfEditMetrics.baselinePdf(word, pageHeight), baselines[0], 0.001f)
    }
}
