// SPDX-License-Identifier: GPL-3.0-or-later
package dev.offlineoffice.app.session

import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSNumber
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.cos.COSString
import com.tom_roush.pdfbox.pdfparser.PDFStreamParser
import com.tom_roush.pdfbox.pdfwriter.ContentStreamWriter
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDStream
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import com.tom_roush.pdfbox.util.Matrix
import com.tom_roush.pdfbox.util.Vector
import android.content.Context
import dev.offlineoffice.pdf.PageRect
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.IdentityHashMap
import kotlin.math.abs
import kotlin.math.max

/**
 * Size/position maths for replacing PDF text, in PDF page points only.
 *
 * Nothing here knows about screen pixels or zoom: a selection made zoomed in and the
 * same selection made zoomed out convert to the same page rectangle and therefore the
 * same replacement size and baseline. (1.3.0's cover-and-rewrite looked zoom-dependent
 * on Oryn's phone; this is the invariant the unit test pins down.)
 */
object PdfEditMetrics {
    /** Screen rectangle -> page rectangle (display points, top-left origin). */
    fun screenRectToPage(
        left: Float, top: Float, right: Float, bottom: Float,
        zoom: Float, panX: Float, panY: Float,
    ): PageRect {
        val z = if (zoom <= 0f) 1f else zoom
        return PageRect((left - panX) / z, (top - panY) / z, (right - panX) / z, (bottom - panY) / z)
    }

    /** Replacement font size in PDF points, from the selected text's own height. */
    fun fontSizePt(rect: PageRect): Float = (rect.height * 0.85f).coerceIn(6f, 72f)

    /** Baseline in PDF user space (bottom-left origin) for a display-point rectangle. */
    fun baselinePdf(rect: PageRect, pageHeightPt: Float): Float =
        pageHeightPt - rect.bottom + rect.height * 0.15f
}

/**
 * Direct per-page original-text editing without the LibreOffice Draw engine.
 *
 * Why: Draw import stops the `:office` engine process on Oryn's phone for the Rapor
 * class of PDF (24 pages, 604 kB, dense tagged text, Type 1 subset fonts) even for a
 * 1-3 page range, while desktop LibreOffice imports the same file fine. So the main
 * path edits the PDF itself: the selected glyphs are removed from the page content
 * stream (true removal, not a cover — the old text no longer extracts), and the
 * replacement is drawn at the same position with the original font when it can encode
 * the new text, else a Helvetica variant matched for weight/style, at the original
 * size, horizontal scaling and fill colour. Other pages are not touched; saving still
 * defaults to a new copy in Download/OfficeKu and the original file is never written.
 *
 * Engine: PdfBox-Android 2.0.27.0 (Apache-2.0, AAR 3,254,019 bytes), a port of Apache
 * PDFBox 2.0.27. No paywall, no login, works offline. The same algorithm was proven
 * off-phone with desktop PDFBox 2.0.27 (identical API) on the Rapor and PGRI samples.
 */
object PdfDirectTextEdit {

    /** WPS-style block edit options on top of plain replace (1.5.0). */
    data class EditOptions(
        /** Move the replacement by this many page points (dx right, dy down). */
        val dx: Float = 0f,
        val dy: Float = 0f,
        /** Font size multiplier vs the original (A-/A+ in the block menu). */
        val sizeFactor: Float = 1f,
        /** Null keeps the original weight/style; set values force a Helvetica variant. */
        val bold: Boolean? = null,
        val italic: Boolean? = null,
        /** Replacement fill colour as ARGB, or null to keep the original colour. */
        val colorArgb: Int? = null,
    )

    class Result(
        val removedChars: Int,
        val removedOps: Int,
        val trimmedOps: Int,
        val fontSizePt: Float,
        val usedOriginalFont: Boolean,
        /** Font the replacement was actually drawn in (QC/diagnosis). */
        val fontName: String = "",
    )

    /** One character's style on a page, for block weight detection (1.5.2). */
    class CharStyle(
        val x: Float,
        val baselineTop: Float,
        val width: Float,
        val fontPt: Float,
        val bold: Boolean,
        val italic: Boolean,
    )

    /**
     * Weight/style of every character on [pageIndex] of [input], from the
     * PDF font names. Edit mode uses this so the Format toggle starts at the
     * block's real weight: in 1.5.1 it started unknown, so the first tap on
     * Tebal turned bold on when Oryn wanted it off. [input] is not modified.
     */
    fun pageCharStyles(input: File, pageIndex: Int): List<CharStyle> {
        val out = mutableListOf<CharStyle>()
        PDDocument.load(input).use { doc ->
            if (doc.isEncrypted || pageIndex !in 0 until doc.numberOfPages) return out
            val stripper = object : PDFTextStripper() {
                override fun writeString(text: String, textPositions: List<TextPosition>) {
                    for (p in textPositions) {
                        if (p.unicode.isBlank()) continue
                        val name = p.font?.name.orEmpty()
                        out += CharStyle(
                            p.xDirAdj, p.yDirAdj, p.widthDirAdj, p.fontSizeInPt,
                            PdfFontChoice.isBold(name), PdfFontChoice.isItalic(name),
                        )
                    }
                }
            }
            stripper.sortByPosition = true
            stripper.startPage = pageIndex + 1
            stripper.endPage = pageIndex + 1
            stripper.getText(doc)
        }
        return out
    }

    private class Ch(
        val unicode: String,
        val x: Float,
        val baselineTop: Float,
        val width: Float,
        val fontPt: Float,
    )

    @Volatile
    private var initialised = false

    fun init(context: Context) {
        if (!initialised) {
            PDFBoxResourceLoader.init(context.applicationContext)
            initialised = true
        }
    }

    /**
     * Replaces the text selected by [rects] (display points) on page [pageIndex] of
     * [input] with [newText], writing the whole document to [output]. [oldText] is the
     * selected text, used to sanity-check the characters found under [rects].
     * Throws [IOException] with an Indonesian message when it cannot edit safely;
     * [input] is never modified.
     */
    fun edit(
        input: File,
        output: File,
        pageIndex: Int,
        rects: List<PageRect>,
        oldText: String,
        newText: String,
        options: EditOptions = EditOptions(),
    ): Result {
        // Empty newText is the block menu's Delete: glyphs removed, nothing drawn.
        if (rects.isEmpty()) throw IOException("Tidak ada blok teks yang dipilih.")
        PDDocument.load(input).use { doc ->
            if (doc.isEncrypted) {
                throw IOException(
                    "PDF ini terkunci password, jadi teksnya tidak bisa diganti langsung. " +
                        "File asli tidak diubah.",
                )
            }
            if (pageIndex !in 0 until doc.numberOfPages) throw IOException("Halaman tidak ditemukan.")
            val page = doc.getPage(pageIndex)
            if (page.rotation != 0) {
                throw IOException(
                    "Halaman ini miring/berputar, ganti teks langsung belum aman di sini. " +
                        "File asli tidak diubah.",
                )
            }
            val pageHeight = page.mediaBox.height

            // 1) Characters under the selection, from the PDF's own text positions.
            val chars = mutableListOf<Ch>()
            val stripper = object : PDFTextStripper() {
                override fun writeString(text: String, textPositions: List<TextPosition>) {
                    for (p in textPositions) {
                        chars += Ch(p.unicode, p.xDirAdj, p.yDirAdj, p.widthDirAdj, p.fontSizeInPt)
                    }
                }
            }
            stripper.sortByPosition = true
            stripper.startPage = pageIndex + 1
            stripper.endPage = pageIndex + 1
            stripper.getText(doc)
            val target = chars.filter { c ->
                rects.any { r ->
                    val cx = c.x + c.width / 2f
                    cx in (r.left - 1f)..(r.right + 1f) &&
                        c.baselineTop in (r.top - c.fontPt * 0.4f)..(r.bottom + c.fontPt * 0.4f)
                }
            }
            if (target.isEmpty()) {
                throw IOException(
                    "Teks yang dipilih tidak ketemu di isi PDF (mungkin hasil scan/gambar). " +
                        "File asli tidak diubah.",
                )
            }
            val found = target.joinToString("") { it.unicode }
            // Tolerant, order-free match (1.5.1): PDFium and PdfBox disagree
            // on spacing/column order, and exact containment rejected valid
            // signature-line edits. Rects already pin the position.
            if (!PdfTextBlocks.selectionMatches(found, oldText)) {
                throw IOException(
                    "Teks di posisi itu berubah dari yang dipilih, jadi tidak diganti " +
                        "supaya tidak salah sasaran. Pilih lagi kata-katanya.",
                )
            }
            // Replacement origin = first visible glyph's own origin (1.5.2).
            // The selection rect / leading-space origin shifted the left edge
            // off the NIP line below on Oryn's phone; the glyph origin is the
            // exact spot the original text started, baseline included.
            val first = target.firstOrNull { it.unicode.isNotBlank() } ?: target.first()
            val drawX = first.x
            val drawBaseline = pageHeight - first.baselineTop

            // 2) Rewrite content streams, dropping the selected glyphs.
            val state = State(target, pageHeight)
            val parser = PDFStreamParser(page)
            parser.parse()
            val rewritten = state.process(parser.tokens, page.resources, Matrix(), doc)
            if (state.removedChars == 0) {
                throw IOException(
                    "Teks itu tidak bisa dihapus dari isi PDF ini. File asli tidak diubah.",
                )
            }
            if (rewritten != null) {
                val stream = PDStream(doc)
                stream.createOutputStream(COSName.FLATE_DECODE).use { out ->
                    ContentStreamWriter(out).writeTokens(rewritten)
                }
                page.setContents(stream)
            }
            for ((formStream, tokens) in state.replacements) {
                val stream = PDStream(doc)
                stream.createOutputStream(COSName.FLATE_DECODE).use { out ->
                    ContentStreamWriter(out).writeTokens(tokens)
                }
                stream.createInputStream().use { inputStream ->
                    formStream.createOutputStream(COSName.FLATE_DECODE).use { out ->
                        inputStream.copyTo(out)
                    }
                }
            }

            // 3) Draw the replacement where the original stood (skipped for Delete).
            // Letter case is written exactly as typed: capitals stay capitals, even
            // when the subset font cannot encode them and Helvetica takes over.
            val lines = newText.split("\n").map { it.trimEnd() }
                .dropWhile { it.isBlank() }.dropLastWhile { it.isBlank() }
            var usedOriginal = true
            var drawFontName = state.matchedFont?.name.orEmpty()
            var horizScaling = state.matchedHoriz
            val fontSize = (if (state.matchedSize > 0f) state.matchedSize
                else PdfEditMetrics.fontSizePt(rects.first())) *
                options.sizeFactor.coerceIn(0.5f, 2.5f)
            if (lines.isNotEmpty()) {
                val originalName = state.matchedFont?.name.orEmpty()
                val wantBold = options.bold ?: PdfFontChoice.isBold(originalName)
                val wantItalic = options.italic ?: PdfFontChoice.isItalic(originalName)
                // Same-family sibling fonts on this page beat Helvetica
                // (1.5.2): the Rapor name's GilliusADF-Bold subset cannot
                // encode many new letters, and Helvetica-Bold at the
                // original 110% horizontal scaling looked auto-bold and
                // shifted. GilliusADF-Regular encodes the text and matches
                // the regular NIP line below. Forced weight picks that
                // weight's sibling first, so the toggle truly takes effect.
                val pageFonts = mutableListOf<PDFont>()
                runCatching {
                    for (name in page.resources.fontNames) {
                        runCatching { page.resources.getFont(name) }.getOrNull()
                            ?.let { pageFonts += it }
                    }
                }
                if (state.matchedFont != null &&
                    pageFonts.none { it.name == state.matchedFont!!.name }
                ) {
                    pageFonts += state.matchedFont!!
                }
                val joined = lines.joinToString("")
                val encodable = pageFonts.map { font ->
                    runCatching { font.encode(joined) }.isSuccess
                }
                val chosen = PdfFontChoice.choose(
                    names = pageFonts.map { it.name.orEmpty() },
                    originalName = originalName,
                    wantBold = wantBold,
                    wantItalic = wantItalic,
                    forced = options.bold != null || options.italic != null,
                    encodable = encodable,
                )
                val drawFont: PDFont = if (chosen >= 0) {
                    pageFonts[chosen]
                } else {
                    // No same-family font can encode it: Helvetica in the
                    // desired weight, without the original's horizontal
                    // stretch (110% made the fallback look extra bold).
                    horizScaling = 100f
                    when {
                        wantBold && wantItalic -> PDType1Font.HELVETICA_BOLD_OBLIQUE
                        wantBold -> PDType1Font.HELVETICA_BOLD
                        wantItalic -> PDType1Font.HELVETICA_OBLIQUE
                        else -> PDType1Font.HELVETICA
                    }
                }
                drawFontName = drawFont.name.orEmpty()
                usedOriginal = chosen >= 0 &&
                    PdfFontChoice.baseName(drawFontName) == PdfFontChoice.baseName(originalName)
                val fill = options.colorArgb?.let { argb ->
                    floatArrayOf(
                        ((argb shr 16) and 0xFF) / 255f,
                        ((argb shr 8) and 0xFF) / 255f,
                        (argb and 0xFF) / 255f,
                    )
                } ?: state.matchedFill
                // Line spacing from the selected line boxes when multi-line.
                val lineStep = if (rects.size > 1) {
                    (rects[1].top - rects[0].top).takeIf { it > fontSize * 0.5f }
                        ?: fontSize * 1.2f
                } else {
                    fontSize * 1.2f
                }
                PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                    cs.setNonStrokingColor(fill[0], fill[1], fill[2])
                    cs.beginText()
                    cs.setFont(drawFont, fontSize)
                    cs.setHorizontalScaling(horizScaling)
                    // dy is display-down, PDF user space is bottom-up: subtract.
                    cs.newLineAtOffset(drawX + options.dx, drawBaseline - options.dy)
                    lines.forEachIndexed { i, line ->
                        if (i > 0) cs.newLineAtOffset(0f, -lineStep)
                        if (line.isNotEmpty()) cs.showText(line)
                    }
                    cs.endText()
                }
            }

            // Tagged structure would point at removed marked content; drop it in the copy.
            val catalog = doc.documentCatalog.cosObject
            catalog.removeItem(COSName.STRUCT_TREE_ROOT)
            catalog.removeItem(COSName.MARK_INFO)
            doc.save(output)
            return Result(
                removedChars = state.removedChars,
                removedOps = state.removedOps,
                trimmedOps = state.trimmedOps,
                fontSizePt = fontSize,
                usedOriginalFont = usedOriginal,
                fontName = drawFontName,
            )
        }
    }

    private class State(
        private val target: List<Ch>,
        private val pageHeight: Float,
    ) {
        var matchedFont: PDFont? = null
        var matchedSize: Float = 0f
        var matchedHoriz: Float = 100f
        var matchedFill: FloatArray = floatArrayOf(0f, 0f, 0f)
        var removedOps = 0
        var trimmedOps = 0
        var removedChars = 0
        val replacements = IdentityHashMap<COSStream, List<Any>>()
        private val visiting: MutableSet<COSStream> =
            java.util.Collections.newSetFromMap(IdentityHashMap())

        /** Returns rewritten tokens, or null when nothing changed in this stream. */
        fun process(
            tokens: List<Any>,
            resources: PDResources?,
            initialCtm: Matrix,
            doc: PDDocument,
        ): List<Any>? {
            val out = mutableListOf<Any>()
            val operands = mutableListOf<Any>()
            val ctmStack = ArrayDeque<Matrix>()
            var ctm = initialCtm.clone() as Matrix
            var tm = Matrix()
            var tlm = Matrix()
            var font: PDFont? = null
            var fontSize = 0f
            var fill = floatArrayOf(0f, 0f, 0f)
            var changed = false

            fun num(o: Any) = (o as COSNumber).floatValue()
            fun matrixOf(ops: List<Any>) = Matrix(
                num(ops[0]), num(ops[1]), num(ops[2]), num(ops[3]), num(ops[4]), num(ops[5]),
            )

            for (tok in tokens) {
                if (tok !is Operator) {
                    operands += tok
                    continue
                }
                var drop = false
                when (tok.name) {
                    "q" -> ctmStack.addLast(ctm.clone() as Matrix)
                    "Q" -> if (ctmStack.isNotEmpty()) ctm = ctmStack.removeLast()
                    "cm" -> ctm = matrixOf(operands).multiply(ctm)
                    "BT" -> {
                        tm = Matrix(); tlm = Matrix()
                    }
                    "Tf" -> {
                        font = resources?.getFont(operands[0] as COSName)
                        fontSize = num(operands[1])
                    }
                    "Tm" -> {
                        tm = matrixOf(operands); tlm = tm.clone() as Matrix
                    }
                    "Td", "TD" -> {
                        val tr = Matrix.getTranslateInstance(num(operands[0]), num(operands[1]))
                        tlm = tr.multiply(tlm); tm = tlm.clone() as Matrix
                    }
                    "rg" -> fill = floatArrayOf(num(operands[0]), num(operands[1]), num(operands[2]))
                    "g" -> num(operands[0]).let { fill = floatArrayOf(it, it, it) }
                    "k" -> {
                        val c = num(operands[0]); val m = num(operands[1])
                        val y = num(operands[2]); val k = num(operands[3])
                        fill = floatArrayOf((1 - c) * (1 - k), (1 - m) * (1 - k), (1 - y) * (1 - k))
                    }
                    "Do" -> {
                        val name = operands.firstOrNull() as? COSName
                        val xo = if (resources != null && name != null) {
                            runCatching { resources.getXObject(name) }.getOrNull()
                        } else {
                            null
                        }
                        if (xo is PDFormXObject) {
                            val stream = xo.cosObject
                            if (stream !in visiting && stream !in replacements) {
                                visiting += stream
                                val formCtm = (xo.matrix ?: Matrix()).multiply(ctm)
                                val formParser = PDFStreamParser(xo)
                                formParser.parse()
                                val formResources = xo.resources ?: resources
                                val rewritten = process(formParser.tokens, formResources, formCtm, doc)
                                if (rewritten != null) replacements[stream] = rewritten
                                visiting -= stream
                            }
                        }
                    }
                    "Tj", "TJ", "'", "\"" -> {
                        val currentFont = font
                        if (currentFont != null) {
                            val m = tm.multiply(ctm)
                            val scaleX = abs(m.scaleX)
                            val scaleY = abs(m.scaleY)
                            val parts = mutableListOf<ByteArray?>()
                            if (tok.name == "TJ") {
                                for (e in operands[0] as COSArray) {
                                    when (e) {
                                        is COSString -> parts += e.bytes
                                        is COSNumber -> parts += null
                                    }
                                }
                            } else {
                                (operands.lastOrNull() as? COSString)?.let { parts += it.bytes }
                            }
                            // (part index, byte start, byte length) per glyph, plus widths.
                            val glyphs = mutableListOf<IntArray>()
                            val widths = mutableListOf<Float>()
                            for ((partIndex, bytes) in parts.withIndex()) {
                                if (bytes == null) continue
                                val input = ByteArrayInputStream(bytes)
                                while (input.available() > 0) {
                                    val start = bytes.size - input.available()
                                    val code = currentFont.readCode(input)
                                    val length = (bytes.size - input.available()) - start
                                    glyphs += intArrayOf(partIndex, start, length)
                                    widths += runCatching {
                                        currentFont.getWidth(code) / 1000f * fontSize * scaleX
                                    }.getOrDefault(0f)
                                }
                            }
                            val render = Matrix(fontSize, 0f, 0f, fontSize, 0f, 0f)
                                .multiply(tm).multiply(ctm)
                            var advance = 0f
                            var anyOverlap = false
                            val kill = BooleanArray(glyphs.size)
                            for (i in glyphs.indices) {
                                val widthText = if (fontSize == 0f) {
                                    0f
                                } else {
                                    widths[i] / (fontSize * max(scaleX, 0.01f))
                                }
                                val centre = render.transform(Vector(advance + widthText / 2f, 0.35f))
                                for (tc in target) {
                                    val base = pageHeight - tc.baselineTop
                                    if (centre.x > tc.x - 1f && centre.x < tc.x + tc.width + 1f &&
                                        centre.y > base - tc.fontPt * 0.35f &&
                                        centre.y < base + tc.fontPt * 0.85f
                                    ) {
                                        kill[i] = true
                                        anyOverlap = true
                                    }
                                }
                                advance += widthText
                            }
                            if (anyOverlap) {
                                // First overlapping op sets the style (1.5.2):
                                // later ops (neighbouring column/line grazed
                                // by the rect) must not overwrite weight/size.
                                if (matchedFont == null) {
                                    matchedFont = currentFont
                                    matchedSize = fontSize * scaleY
                                    matchedFill = fill.clone()
                                    matchedHoriz = if (scaleY == 0f) 100f else scaleX / scaleY * 100f
                                }
                                val killed = kill.count { it }
                                removedChars += killed
                                changed = true
                                if (killed == glyphs.size) {
                                    drop = true
                                    removedOps++
                                } else {
                                    val kept = ByteArrayOutputStream()
                                    for (i in glyphs.indices) {
                                        if (!kill[i]) {
                                            val g = glyphs[i]
                                            kept.write(parts[g[0]]!!, g[1], g[2])
                                        }
                                    }
                                    out += COSString(kept.toByteArray())
                                    out += Operator.getOperator("Tj")
                                    drop = true
                                    trimmedOps++
                                }
                            }
                            val total = widths.sum()
                            tm = Matrix.getTranslateInstance(total / max(scaleX, 0.01f), 0f).multiply(tm)
                        }
                    }
                }
                if (!drop) {
                    out.addAll(operands)
                    out += tok
                }
                operands.clear()
            }
            return if (changed) out else null
        }
    }
}
