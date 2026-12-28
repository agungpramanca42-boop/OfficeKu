// SPDX-License-Identifier: GPL-3.0-or-later
package dev.offlineoffice.app.doc

/**
 * OfficeKu guard for "Edit teks asli" (LibreOffice Draw) mode.
 *
 * Draw imports a PDF by turning EVERY page into editable drawing shapes. On a phone that
 * is far heavier than viewing/annotating the same PDF: a 24-page PDF of only 600 KB made
 * the Office engine process stop on Oryn's phone (OfficeKu 1.2.0, black screen + Reload
 * loop), so file size alone is NOT the cause — page count and the content/fonts/structure
 * Draw must import matter at least as much. This guard therefore limits pages per import
 * and always leaves a fallback (page range / annotation mode); it is not a claim that
 * every PDF under the limits imports cleanly.
 * So before a PDF is handed to Draw we count its pages and size with the light PDFium
 * engine, and heavy PDFs are only opened one page range at a time (the range is
 * extracted to a private copy first; the original is never touched).
 *
 * This file is pure logic (no Android types) so it can be unit-tested on the JVM.
 */
object PdfTextEditGuard {
    /**
     * Most pages Draw may import in one go on a phone. Was 10 in 1.2.1, but Oryn's phone
     * still stopped on a 10-page range of the dense-text Rapor PDF (24 pages, 604 kB), so
     * the safe range is now much smaller: edit 1-3 pages at a time.
     */
    const val MAX_PAGES = 3

    /** Above this many pages we warn that opening may be slow, even though it is allowed. */
    const val SLOW_PAGES = 2

    /**
     * Most extracted-text characters Draw may import at once. The Rapor PDF holds 15.989
     * characters in 2.256 text blocks over 24 pages (~94 blocks/page); its 10-page range
     * (~6.550 characters, ~940 text shapes) still stopped the engine, while 3 pages is
     * ~2.000 characters. Dense pages therefore count as heavy even when the page count
     * looks small.
     */
    const val MAX_CHARS = 6_000

    /** Whole-file size above which a PDF counts as heavy for Draw, whatever its page count. */
    const val MAX_BYTES = 15L * 1024 * 1024

    /** A single extracted range larger than this is refused: Draw would likely stop again. */
    const val MAX_RANGE_BYTES = 25L * 1024 * 1024

    /** How many times the crash screen may offer "Coba lagi" before only exits remain. */
    const val MAX_RELOADS = 2

    enum class Level {
        /** Small enough to open whole in Draw. */
        OK,

        /** Allowed whole, but opening may take a while. */
        SLOW,

        /** Too heavy whole: edit a page range, or use annotation mode. */
        TOO_HEAVY,
    }

    data class Assessment(
        val pageCount: Int,
        val sizeBytes: Long,
        val level: Level,
        /** Estimated extracted-text characters in the whole PDF, or -1 when unknown. */
        val totalChars: Int = -1,
    ) {
        val sizeMb: String get() = "%.1f".format(sizeBytes / (1024.0 * 1024.0)).replace('.', ',')
    }

    fun assess(pageCount: Int, sizeBytes: Long, totalChars: Int = -1): Assessment {
        val level = when {
            pageCount > MAX_PAGES || sizeBytes > MAX_BYTES ||
                (totalChars >= 0 && totalChars > MAX_CHARS) -> Level.TOO_HEAVY
            pageCount >= SLOW_PAGES -> Level.SLOW
            else -> Level.OK
        }
        return Assessment(pageCount, sizeBytes, level, totalChars)
    }

    /** True when an extracted range is still too dense for Draw, whatever its page count. */
    fun rangeTooDense(rangeChars: Int): Boolean = rangeChars > MAX_CHARS

    /** First suggested range for a heavy PDF: pages 1..MAX_PAGES (1-based, inclusive). */
    fun suggestedRange(pageCount: Int): IntRange = 1..minOf(MAX_PAGES, maxOf(pageCount, 1))

    /**
     * Parses user-typed 1-based page bounds into a valid range, or null when the input
     * cannot be used (not numbers, outside the document, or wider than [MAX_PAGES]).
     */
    fun parseRange(fromText: String, toText: String, pageCount: Int): IntRange? {
        val from = fromText.trim().toIntOrNull() ?: return null
        val to = toText.trim().toIntOrNull() ?: return null
        if (from < 1 || to < from || to > pageCount) return null
        if (to - from + 1 > MAX_PAGES) return null
        return from..to
    }

    /** Indonesian explanation shown before a heavy PDF is kept out of Draw whole. */
    fun tooHeavyMessage(assessment: Assessment): String =
        "PDF ini ${assessment.pageCount} halaman (${assessment.sizeMb} MB). " +
            "Mode edit teks asli mengubah semua halaman jadi gambar yang bisa diedit, " +
            "jadi PDF sebanyak ini bisa membuat mesinnya berhenti di HP " +
            "(layar hitam). Edit per bagian saja, maksimal $MAX_PAGES halaman sekali buka, " +
            "atau pakai mode anotasi (Fill/Add text) yang ringan. File asli tidak diubah."

    /** Indonesian refusal used when a heavy PDF somehow reaches the load path whole. */
    fun refusedMessage(assessment: Assessment): String =
        "PDF ini terlalu berat untuk mode edit teks asli (${assessment.pageCount} halaman, " +
            "${assessment.sizeMb} MB). Buka lagi lewat tombol \"Edit teks asli\" lalu pilih " +
            "rentang halaman (maksimal $MAX_PAGES halaman), atau pakai mode anotasi. " +
            "File asli tidak diubah."
}
