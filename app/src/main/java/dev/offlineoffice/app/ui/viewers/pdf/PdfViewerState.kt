// SPDX-License-Identifier: GPL-3.0-or-later
package dev.offlineoffice.app.ui.viewers.pdf

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import dev.offlineoffice.app.session.MarkGeometry
import dev.offlineoffice.app.session.PdfMark
import dev.offlineoffice.app.session.PdfDirectTextEdit
import dev.offlineoffice.app.session.PdfSession
import dev.offlineoffice.app.session.PdfTextBlock
import dev.offlineoffice.app.session.PdfTextBlocks
import dev.offlineoffice.pdf.AnnotType
import dev.offlineoffice.pdf.FormField
import dev.offlineoffice.pdf.Highlight
import dev.offlineoffice.pdf.PageRect
import dev.offlineoffice.pdf.PdfLink
import dev.offlineoffice.pdf.SearchMatch
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Flat-form tools that place a mark with the next tap on a page. */
enum class PlaceTool(val hint: String) {
    TEXT("Tap the page where the text should go"),
    CHECK("Tap the page to place a check mark"),
    CROSS("Tap the page to place a cross mark"),
    NOTE("Tap the page where the note should go"),
}

/** Annotation tools that draw with a finger on a page. */
enum class DrawTool(val hint: String) {
    INK("Draw with your finger. Pinch to zoom."),
    RECT("Drag to draw a rectangle"),
    ELLIPSE("Drag to draw an ellipse"),
}

/** Strokes being drawn on one page, committed together as one drawing. */
class InkDraft(val page: Int) {
    val strokes = mutableStateListOf<FloatArray>()
    var current by mutableStateOf<FloatArray?>(null)
}

/** A rectangle or ellipse being dragged out on [page], in display points. */
data class ShapeDraft(val page: Int, val startX: Float, val startY: Float, val endX: Float, val endY: Float) {
    val rect: PageRect get() = PageRect(minOf(startX, endX), minOf(startY, endY), maxOf(startX, endX), maxOf(startY, endY))
}

/** Where a new note goes, while its text is typed. */
data class NoteDraft(val page: Int, val x: Float, val y: Float)

/** A text field being edited in the overlay. */
class FieldEdit(val field: FormField) {
    var text by mutableStateOf(field.value)
    var committed = false
}

/** Text selected on one page: characters [start, end), their rectangles and the text itself. */
data class PdfTextSelection(val page: Int, val start: Int, val end: Int, val rects: List<PageRect>, val text: String)

/** Where a picked signature goes: a signature form field, or the visible part of a page. */
data class SignatureTarget(val page: Int, val box: PageRect?)

/**
 * UI state of one PDF viewer: zoom, scroll, tools, form editing, marks and search.
 * Lives as long as the viewer's composition; persistent bits are mirrored into [session].
 */
class PdfViewerState(
    val session: PdfSession,
    val listState: LazyListState,
    val hScroll: ScrollState,
    private val scope: CoroutineScope,
    private val onMessage: (String) -> Unit,
) {
    var zoom by mutableFloatStateOf(session.initialZoom)
        private set

    /** Extra scale applied visually during a pinch, committed into [zoom] when it ends. */
    var gestureScale by mutableFloatStateOf(1f)
    var gestureFocal by mutableStateOf(Offset.Zero)

    var viewport by mutableStateOf(IntSize.Zero)
    var paddingPx = 0f

    var tool by mutableStateOf<PlaceTool?>(null)

    /** OfficeKu: "Edit teks asli" hint banner (direct select-a-word mode), no Draw dialog. */
    var editTextHint by mutableStateOf(false)

    // --- WPS-style block Edit mode (1.5.0) ---
    /** Dashed boxes over every text block/line; tap selects the whole block. */
    var editMode by mutableStateOf(false)
        private set
    var selectedBlock by mutableStateOf<PdfTextBlock?>(null)
        private set
    /** Inline editor open over the selected block (cursor/keyboard/Done). */
    var blockEditing by mutableStateOf(false)
    var blockText by mutableStateOf("")
    var blockDx by mutableFloatStateOf(0f)
    var blockDy by mutableFloatStateOf(0f)
    var blockSizeFactor by mutableFloatStateOf(1f)
    var blockBold by mutableStateOf<Boolean?>(null)
    var blockItalic by mutableStateOf<Boolean?>(null)
    var blockColor by mutableStateOf<Int?>(null)
    /** Guide lines (page points) shown while dragging a block, when snapped. */
    var blockGuideX by mutableStateOf<Float?>(null)
        private set
    var blockGuideY by mutableStateOf<Float?>(null)
        private set

    val blockDirty: Boolean
        get() = selectedBlock?.let { block ->
            PdfTextBlocks.prepare(blockText) != PdfTextBlocks.prepare(block.text) ||
                blockDx != 0f || blockDy != 0f || blockSizeFactor != 1f ||
                // Format starts at the block's original weight (1.5.2), so
                // only a real change from it counts as dirty.
                blockBold != block.bold || blockItalic != block.italic || blockColor != null
        } ?: false
    var selectedMark by mutableStateOf<Long?>(null)
    var editing by mutableStateOf<FieldEdit?>(null)
    var choosing by mutableStateOf<FormField?>(null)
    var signatureTarget by mutableStateOf<SignatureTarget?>(null)

    // drawing, shapes and notes
    var drawTool by mutableStateOf<DrawTool?>(null)
    /** The chosen pen's colour and thickness (see [PenStore]). */
    var inkColor by mutableIntStateOf(INK_COLORS[0])
    var inkWidth by mutableFloatStateOf(INK_WIDTH)
    var ink by mutableStateOf<InkDraft?>(null)
        private set
    var shape by mutableStateOf<ShapeDraft?>(null)
        private set
    var noteDraft by mutableStateOf<NoteDraft?>(null)

    /** The text of the selected note, once read. */
    var selectedNoteText by mutableStateOf<String?>(null)
        private set

    // text selection and highlights
    var selection by mutableStateOf<PdfTextSelection?>(null)
        private set
    var selectedHighlight by mutableStateOf<Highlight?>(null)
    private var anchor: IntRange? = null
    private var selectJob: Job? = null

    // search
    var searchOpen by mutableStateOf(false)
    var searchQuery by mutableStateOf("")
    val searchMatches = mutableStateListOf<SearchMatch>()
    var searchIndex by mutableIntStateOf(-1)
    var searching by mutableStateOf(false)
    private var searchJob: Job? = null

    private val maxPageWidth: Float get() = session.pageSizes.maxOfOrNull { it.width } ?: 612f
    private val maxPageHeight: Float get() = session.pageSizes.maxOfOrNull { it.height } ?: 792f

    /** Pixels per point at true size (100%: a point is 1/72 inch on screen). Set by the viewer. */
    var actualScale = 1f

    /** Pixels per point at zoom 1 (the widest page fits the screen width). */
    val fitScale: Float
        get() = PdfLayoutMath.fitScale(viewport.width, maxPageWidth, paddingPx)

    /** Pixels per point at the current zoom. */
    val scale: Float get() = fitScale * zoom

    /** The zoom as a percentage of the page's true size, as PDF viewers show it. */
    val percent: Int get() = (scale / actualScale * 100).roundToInt()

    /** Zoom that fits the tallest page on screen. */
    val fitPageZoom: Float
        get() = ((viewport.height - 2 * paddingPx) / (maxPageHeight * fitScale)).coerceAtMost(1f).coerceAtLeast(0.01f)

    val minZoom: Float get() = minOf(PdfSession.MIN_ZOOM, fitPageZoom)

    /** Up to [MAX_PERCENT] of true size, while a page stays within what can be laid out. */
    val maxZoom: Float
        get() {
            val fit = fitScale.coerceAtLeast(0.001f)
            val long = maxOf(maxPageWidth, maxPageHeight) * fit
            val short = minOf(maxPageWidth, maxPageHeight) * fit
            val bySize = minOf(MAX_PAGE_PX / long, MAX_PAGE_SHORT_PX / short)
            return minOf(MAX_PERCENT / 100f * actualScale / fit, bySize, PdfSession.MAX_ZOOM).coerceAtLeast(1f)
        }

    /** The zoom showing the page at [percent] of its true size. */
    fun zoomForPercent(percent: Int): Float = percent / 100f * actualScale / fitScale.coerceAtLeast(0.001f)

    /** Width of the list content in pixels (wider than the viewport when zoomed in). */
    val contentWidthPx: Int
        get() = maxOf(viewport.width, (maxPageWidth * scale + 2 * paddingPx).roundToInt())

    /** Base render width: sharp at zoom 1 (or the zoom, when smaller) on most screens, bounded for memory. */
    fun baseWidthPx(page: Int): Int =
        (session.pageSizes[page].width * fitScale * zoom.coerceAtMost(1f)).roundToInt().coerceIn(1, MAX_BASE_WIDTH_PX)

    fun pageHeightPx(page: Int, scale: Float): Float = session.pageSizes[page].height * scale

    // --- zoom ---

    fun zoomTo(target: Float) = zoomBy(target / zoom)

    fun zoomBy(factor: Float, focal: Offset = Offset(viewport.width / 2f, viewport.height / 2f)) {
        val target = (zoom * factor).coerceIn(minZoom, maxZoom)
        val oldScale = scale
        val newScale = fitScale * target
        val f = newScale / oldScale
        gestureScale = 1f
        if (f == 1f) return
        val anchor = PdfLayoutMath.anchorAfterZoom(
            itemCount = session.pageSizes.size,
            oldHeight = { pageHeightPx(it, oldScale) },
            newHeight = { pageHeightPx(it, newScale) },
            spacing = paddingPx,
            first = ListAnchor(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset),
            focalY = focal.y,
        )
        val newX = PdfLayoutMath.scrollXAfterZoom(hScroll.value, focal.x, f, paddingPx)
        zoom = target
        session.currentZoom = target
        scope.launch {
            listState.scrollToItem(anchor.index, anchor.offset)
            withFrameNanos { } // let the wider content measure before scrolling sideways
            hScroll.scrollTo(newX)
        }
    }

    fun endPinch() = zoomBy(gestureScale, gestureFocal)

    fun showMessage(text: String) = onMessage(text)

    fun jumpTo(page: Int, topPts: Float = 0f, leftPts: Float? = null) {
        scope.launch {
            val y = (topPts * scale - viewport.height / 3f).coerceAtLeast(0f).roundToInt()
            listState.scrollToItem(page, y)
            if (leftPts != null && contentWidthPx > viewport.width) {
                val pageLeft = (contentWidthPx - session.pageSizes[page].width * scale) / 2
                hScroll.scrollTo((pageLeft + leftPts * scale - viewport.width / 3f).coerceAtLeast(0f).roundToInt())
            }
        }
    }

    // --- taps, forms, marks ---

    /** A tap at (x, y) display points on [page], with that page's form [fields]. */
    fun tapPage(page: Int, x: Float, y: Float, fields: List<FormField>, highlights: List<Highlight> = emptyList()) {
        if (editMode) return // block taps are handled by tapBlock
        if (drawTool != null || eyedropper != null) return
        commitEdit()
        choosing = null
        if (selection != null || selectedHighlight != null) {
            clearSelection()
            selectAnnotation(null)
            return
        }
        tool?.let { t ->
            tool = null
            placeTool(t, page, x, y)
            return
        }
        if (selectedMark != null) {
            selectedMark = null
            return
        }
        val field = fields.lastOrNull { it.rect.contains(x, y) && !it.readOnly }
        if (field == null) {
            val annotation = highlights.lastOrNull { h -> h.rects.any { it.contains(x, y) } }
            selectAnnotation(annotation)
            if (annotation == null) scope.launch { openLink(session.linkAt(page, x, y)) }
            return
        }
        when (field.type) {
            FormField.Type.TEXT -> editing = FieldEdit(field)
            FormField.Type.CHECKBOX, FormField.Type.RADIO -> scope.launch { session.click(field) }
            FormField.Type.COMBO_BOX, FormField.Type.LIST_BOX -> choosing = field
            FormField.Type.SIGNATURE -> signatureTarget = SignatureTarget(page, field.rect)
            else -> Unit
        }
    }

    /** A web or e-mail link the user tapped, waiting for them to confirm opening it. */
    var pendingLink by mutableStateOf<String?>(null)

    private fun openLink(link: PdfLink?) {
        when (link) {
            is PdfLink.Web -> pendingLink = link.uri
            is PdfLink.Page -> if (link.page in session.pageSizes.indices) jumpTo(link.page, link.top ?: 0f)
            null -> Unit
        }
    }

    /** Writes [edit] (by default the open one) into the field, once. */
    fun commitEdit(edit: FieldEdit? = editing) {
        if (edit == null) return
        if (editing === edit) editing = null
        if (edit.committed) return
        edit.committed = true
        if (edit.text != edit.field.value) {
            session.launchEdit { if (!session.setText(edit.field, edit.text)) onMessage("Could not fill ${edit.field.name}") }
        }
    }

    fun typeInField(edit: FieldEdit, text: String) {
        edit.text = text
        session.noteOpenEdit()
    }

    /** Hands everything still open to the session: before a save, or when the viewer goes away. */
    fun finishOpenEdits() {
        commitEdit()
        finishDrawing()
        eyedropper = null
        selectedMark = null
    }

    fun choose(field: FormField, option: Int) {
        choosing = null
        scope.launch {
            val selected = if (field.multiSelect) !field.options[option].selected else true
            if (!session.selectOption(field, option, selected)) onMessage("Could not set ${field.name}")
        }
    }

    private fun placeTool(tool: PlaceTool, page: Int, x: Float, y: Float) {
        val size = session.pageSizes[page]
        val mark = when (tool) {
            PlaceTool.NOTE -> {
                noteDraft = NoteDraft(page, x, y)
                return
            }
            PlaceTool.TEXT -> {
                val h = DEFAULT_FONT_PT * MarkGeometry.TEXT_LINE_FACTOR
                PdfMark.Text(session.nextMarkId(), page, MarkGeometry.centredRect(x, y, textWidthPts("", DEFAULT_FONT_PT), h, size.width, size.height), "", TextBackground.inkOn(textBackground), textBackground)
            }
            PlaceTool.CHECK, PlaceTool.CROSS -> PdfMark.Symbol(
                session.nextMarkId(), page,
                MarkGeometry.centredRect(x, y, DEFAULT_SYMBOL_PT, DEFAULT_SYMBOL_PT, size.width, size.height),
                cross = tool == PlaceTool.CROSS, argb = INK,
            )
        }
        session.putMark(mark)
        selectedMark = mark.id
    }

    /** Places a picked signature image on [signatureTarget] (or the visible page). */
    fun placeSignature(image: Bitmap, initials: Boolean) {
        val target = signatureTarget ?: SignatureTarget(visiblePage(), null)
        signatureTarget = null
        val size = session.pageSizes[target.page]
        val aspect = image.width.toFloat() / image.height
        val rect = if (target.box != null) {
            PdfLayoutMath.fitInside(target.box, aspect)
        } else {
            val w = (if (initials) 60f else 150f).coerceAtMost(size.width * 0.6f)
            val (cx, cy) = visibleCentre(target.page)
            MarkGeometry.centredRect(cx, cy, w, w / aspect, size.width, size.height)
        }
        val mark = PdfMark.Signature(session.nextMarkId(), target.page, rect, image)
        session.putMark(mark)
        selectedMark = mark.id
    }

    fun updateMark(mark: PdfMark) = session.putMark(mark)

    /** The background the next added text starts with: the last one chosen. */
    private var textBackground: Int? = null

    /** Picking a colour off the pages, for the text mark it names; null when not. */
    var eyedropper by mutableStateOf<Eyedropper?>(null)

    /** Lets the user pick the background of [mark] from what the pages show. */
    fun startEyedropper(mark: PdfMark.Text) {
        eyedropper = Eyedropper(mark.id, this, scope)
    }

    /** Ends the eyedropper, with the [color] picked for its text. */
    fun pickedColor(dropper: Eyedropper, color: Int) {
        if (eyedropper !== dropper) return
        eyedropper = null
        val mark = session.marks.value.firstOrNull { it.id == dropper.markId } as? PdfMark.Text ?: return
        setTextBackground(mark, color)
        selectedMark = mark.id
    }

    /** Puts [background] behind an added text, or takes it away with null. The text stays readable on it. */
    fun setTextBackground(mark: PdfMark.Text, background: Int?) {
        textBackground = background
        val changed = mark.copy(
            background = background, argb = TextBackground.inkOn(background),
            minWidth = if (background == null) 0f else mark.minWidth,
        )
        val right = (mark.rect.left + textMarkWidth(changed, mark.text, mark.rect)).coerceAtMost(session.pageSizes[mark.page].width)
        updateMark(changed.moved(mark.rect.copy(right = right)))
    }

    fun deleteMark(mark: PdfMark) {
        session.removeMark(mark.id)
        if (selectedMark == mark.id) selectedMark = null
    }

    fun commitMark(mark: PdfMark) {
        selectedMark = null
        if (mark is PdfMark.Text && mark.text.isBlank()) {
            session.removeMark(mark.id)
            return
        }
        session.launchEdit { if (!session.commit(mark)) onMessage("Could not add that to the page") }
    }

    /**
     * Takes back the last change to the document. A field being typed in is dropped rather than
     * written; text, a mark or a signature that was accepted comes back selected, ready to edit.
     */
    fun undo() {
        editing?.committed = true
        editing = null
        choosing = null
        eyedropper = null
        selectedMark = null
        scope.launch {
            val undone = session.undo()
            if (undone == null) onMessage("Could not undo")
            else selectedMark = undone.restoredMark?.id
        }
    }

    /** The page occupying the middle of the viewport. */
    fun visiblePage(): Int {
        val middle = viewport.height / 2
        return listState.layoutInfo.visibleItemsInfo.firstOrNull { middle in it.offset..(it.offset + it.size) }?.index
            ?: listState.firstVisibleItemIndex
    }

    private fun visibleCentre(page: Int): Pair<Float, Float> {
        val size = session.pageSizes[page]
        val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == page }
        val cy = if (item == null) size.height / 2 else (viewport.height / 2f - item.offset) / scale
        val pageLeft = (contentWidthPx - size.width * scale) / 2
        val cx = (hScroll.value + viewport.width / 2f - pageLeft) / scale
        return cx.coerceIn(0f, size.width) to cy.coerceIn(0f, size.height)
    }

    // --- text selection and highlights ---

    /** Starts a selection at the word under (x, y) on [page] (a long press). */
    fun startSelection(page: Int, x: Float, y: Float) {
        if (drawTool != null || eyedropper != null) return
        commitEdit()
        selectAnnotation(null)
        selectJob?.cancel()
        selectJob = scope.launch {
            // Scale-aware tolerance: at small zoom a finger covers many PDF points,
            // so a fixed point radius missed words that are visibly there.
            val at = session.charIndexAt(page, x, y, PdfLayoutMath.selectTolerancePt(scale))
            if (at < 0) {
                onMessage("Tidak ada teks yang bisa dipilih di sini. Coba tekan lama tepat di kata-katanya, atau perbesar zoom sedikit.")
                return@launch
            }
            val word = PdfText.wordAround(session.pageText(page), at)
            anchor = word
            select(page, word.first, word.last + 1)
        }
    }

    /** Extends the selection to the word under (x, y) while the finger drags. */
    fun extendSelection(page: Int, x: Float, y: Float) {
        val from = anchor ?: return
        if (selection?.page != page) return
        selectJob?.cancel()
        selectJob = scope.launch {
            val at = session.charIndexAt(page, x, y, maxOf(DRAG_TOLERANCE_PT, PdfLayoutMath.selectTolerancePt(scale)))
            if (at < 0) return@launch
            val word = PdfText.wordAround(session.pageText(page), at)
            select(page, minOf(from.first, word.first), maxOf(from.last, word.last) + 1)
        }
    }

    private suspend fun select(page: Int, start: Int, end: Int) {
        val text = session.pageText(page)
        val rects = session.textRects(page, start, end)
        val s = PdfTextSelection(page, start, end, rects, text.substring(start.coerceIn(0, text.length), end.coerceIn(0, text.length)))
        selection = s
        editTextHint = false
        session.selectedText = s.text
    }

    fun clearSelection() {
        selectJob?.cancel()
        anchor = null
        selection = null
        session.selectedText = null
    }

    /**
     * OfficeKu direct replace of the selected original text (main path, no Draw engine):
     * glyphs are removed from the content stream and the replacement drawn at the
     * original size/position from PDF coordinates, whatever the screen zoom. Falls back
     * to the cover rewrite only when direct editing is not safe for that text.
     */
    fun replaceSelection(newText: String) {
        val s = selection ?: return
        clearSelection()
        scope.launch {
            val direct = runCatching {
                session.replaceTextDirect(s.page, s.rects, s.text, newText)
            }
            if (direct.isSuccess) {
                onMessage(
                    "Teks asli diganti, ukurannya mengikuti teks aslinya. " +
                        "Simpan sebagai file baru supaya file asli tidak berubah.",
                )
            } else if (session.replaceText(s.page, s.rects, newText)) {
                onMessage(
                    "Teks diganti dengan cara tutup-tulis (teks lama masih tertutup di file). " +
                        "Simpan sebagai file baru supaya file asli tidak berubah.",
                )
            } else {
                onMessage(direct.exceptionOrNull()?.message ?: "Gagal mengganti teks itu")
            }
        }
    }

    // --- WPS-style block Edit mode ---

    fun enterEditMode() {
        commitEdit()
        finishDrawing()
        tool = null
        clearSelection()
        selectAnnotation(null)
        editTextHint = false
        editMode = true
    }

    fun exitEditMode() {
        editMode = false
        clearBlock()
    }

    fun clearBlock() {
        selectedBlock = null
        blockEditing = false
        blockText = ""
        blockDx = 0f
        blockDy = 0f
        blockSizeFactor = 1f
        blockBold = null
        blockItalic = null
        blockColor = null
        blockGuideX = null
        blockGuideY = null
    }

    /** Tap in Edit mode: selects the whole line/block under the finger. */
    fun tapBlock(page: Int, x: Float, y: Float, blocks: List<PdfTextBlock>) {
        if (blockEditing) return
        val hit = PdfTextBlocks.blockAt(blocks, x, y, PdfLayoutMath.selectTolerancePt(scale))
        if (hit == null) {
            clearBlock()
            return
        }
        if (hit == selectedBlock) return
        clearBlock()
        selectedBlock = hit
        blockText = hit.text
        // Toggle starts at the original weight (1.5.2): first Tebal tap
        // turns bold OFF for a bold block, ON for a regular one.
        blockBold = hit.bold
        blockItalic = hit.italic
    }

    /**
     * Drags the selected block by (dxPt, dyPt) page points, snapping its left /
     * centre / top to page margins, page centre and other blocks' lefts/tops.
     * Guide lines show where it snapped. Position is page points only: zoom
     * never changes where the block lands in the saved PDF.
     */
    fun dragBlock(dxPt: Float, dyPt: Float, blocks: List<PdfTextBlock>) {
        val block = selectedBlock ?: return
        val size = session.pageSizes.getOrNull(block.page) ?: return
        var left = block.rect.left + blockDx + dxPt
        var top = block.rect.top + blockDy + dyPt
        val guidesX = mutableListOf(36f, size.width / 2f, size.width - 36f)
        val guidesY = mutableListOf(36f, size.height - 36f)
        for (other in blocks) {
            if (other == block) continue
            guidesX += other.rect.left
            guidesY += other.rect.top
        }
        val (snappedLeft, guideX) = PdfTextBlocks.snap(left, guidesX)
        left = snappedLeft
        val (snappedTop, guideY) = PdfTextBlocks.snap(top, guidesY)
        top = snappedTop
        left = left.coerceIn(0f, (size.width - block.rect.width).coerceAtLeast(0f))
        top = top.coerceIn(0f, (size.height - block.rect.height).coerceAtLeast(0f))
        blockDx = left - block.rect.left
        blockDy = top - block.rect.top
        blockGuideX = guideX
        blockGuideY = guideY
    }

    fun endBlockDrag() {
        blockGuideX = null
        blockGuideY = null
    }

    fun stepBlockSize(up: Boolean) {
        blockSizeFactor = (blockSizeFactor * if (up) 1.1f else 1f / 1.1f).coerceIn(0.5f, 2.5f)
    }

    /**
     * Applies the block draft (Edit text / Delete / Format / size / move) through
     * the direct glyph-removal engine and saves nothing yet: the document in the
     * tab changes, saving defaults to a new file in Download/OfficeKu, and the
     * original file is never touched. Capitals are written exactly as typed.
     */
    fun commitBlock(delete: Boolean = false) {
        val block = selectedBlock ?: return
        val newText = if (delete) "" else PdfTextBlocks.prepare(blockText)
        if (!delete && newText.isBlank()) {
            onMessage("Teksnya kosong. Pakai Hapus kalau bloknya mau dibuang.")
            return
        }
        val options = PdfDirectTextEdit.EditOptions(
            dx = blockDx,
            dy = blockDy,
            sizeFactor = blockSizeFactor,
            // Only a change from the original weight is forced; unchanged
            // keeps the original/sibling font choice in the engine.
            bold = if (blockBold == block.bold) null else blockBold,
            italic = if (blockItalic == block.italic) null else blockItalic,
            colorArgb = blockColor,
        )
        blockEditing = false
        scope.launch {
            val result = runCatching {
                session.replaceTextDirect(block.page, block.rects, block.text, newText, options)
            }
            if (result.isSuccess) {
                clearBlock()
                onMessage(
                    if (delete) {
                        "Blok teks dihapus. Simpan sebagai file baru supaya file asli tidak berubah."
                    } else {
                        "Blok teks diganti di tempatnya. Simpan sebagai file baru supaya file asli tidak berubah."
                    },
                )
            } else {
                onMessage(result.exceptionOrNull()?.message ?: "Gagal mengubah blok teks itu")
            }
        }
    }

    fun highlightSelection(argb: Int, type: AnnotType = AnnotType.HIGHLIGHT) {
        val s = selection ?: return
        clearSelection()
        scope.launch { if (!session.highlight(s.page, s.start, s.end, argb, type)) onMessage("Could not mark that text") }
    }

    /** Selects an annotation (or clears the selection with null); a note's text is read for display. */
    fun selectAnnotation(annotation: Highlight?) {
        selectedHighlight = annotation
        selectedNoteText = null
        if (annotation?.type == AnnotType.NOTE) {
            scope.launch {
                val text = session.annotationText(annotation)
                if (selectedHighlight == annotation) selectedNoteText = text
            }
        }
    }

    fun removeSelectedHighlight() {
        val h = selectedHighlight ?: return
        selectAnnotation(null)
        scope.launch { if (!session.removeHighlight(h)) onMessage("Could not remove that") }
    }

    // --- drawing, shapes and notes ---

    fun startDrawing(draw: DrawTool) {
        commitEdit()
        clearSelection()
        selectAnnotation(null)
        tool = null
        drawTool = draw
    }

    /** Ends the drawing tool, committing any strokes drawn. */
    fun finishDrawing() {
        commitInk()
        drawTool = null
        shape = null
    }

    fun drawStart(page: Int, x: Float, y: Float) {
        when (drawTool) {
            DrawTool.INK -> {
                // Strokes on another page start a new drawing there.
                if (ink?.page != page) commitInk()
                val draft = ink ?: InkDraft(page).also { ink = it }
                draft.current = floatArrayOf(x, y)
            }
            DrawTool.RECT, DrawTool.ELLIPSE -> shape = ShapeDraft(page, x, y, x, y)
            null -> Unit
        }
    }

    fun drawMove(page: Int, x: Float, y: Float) {
        when (drawTool) {
            DrawTool.INK -> ink?.takeIf { it.page == page }?.let { draft -> draft.current = draft.current?.plus(floatArrayOf(x, y)) }
            DrawTool.RECT, DrawTool.ELLIPSE -> shape = shape?.takeIf { it.page == page }?.copy(endX = x, endY = y)
            null -> Unit
        }
    }

    fun drawEnd() {
        when (drawTool) {
            DrawTool.INK -> ink?.let { draft ->
                draft.current?.takeIf { it.size >= 4 }?.let {
                    draft.strokes += it
                    session.noteOpenEdit()
                }
                draft.current = null
            }
            DrawTool.RECT, DrawTool.ELLIPSE -> {
                val s = shape ?: return
                shape = null
                val r = s.rect
                if (r.width < 4 || r.height < 4) return
                val ellipse = drawTool == DrawTool.ELLIPSE
                session.launchEdit { if (!session.addShape(s.page, r, ellipse, inkColor, inkWidth)) onMessage("Could not add the shape") }
            }
            null -> Unit
        }
    }

    private fun commitInk() {
        val draft = ink ?: return
        ink = null
        val strokes = draft.strokes.toList()
        if (strokes.isEmpty()) return
        session.launchEdit { if (!session.addInk(draft.page, strokes, inkColor, inkWidth)) onMessage("Could not add the drawing") }
    }

    /** Adds the note being placed, with [text]. */
    fun addNote(text: String) {
        val draft = noteDraft ?: return
        noteDraft = null
        if (text.isBlank()) return
        session.launchEdit { if (!session.addNote(draft.page, draft.x, draft.y, text.trim(), NOTE_COLOR)) onMessage("Could not add the note") }
    }

    // --- search ---

    fun runSearch() {
        searchJob?.cancel()
        searchMatches.clear()
        searchIndex = -1
        val query = searchQuery.trim()
        if (query.isEmpty()) return
        searching = true
        searchJob = scope.launch {
            try {
                session.search(query) { found ->
                    searchMatches.addAll(found)
                    if (searchIndex < 0) {
                        searchIndex = 0
                        showMatch()
                    }
                }
                if (searchMatches.isEmpty()) onMessage("No matches for \"$query\"")
            } finally {
                searching = false
            }
        }
    }

    fun stepMatch(delta: Int) {
        if (searchMatches.isEmpty()) return
        searchIndex = Math.floorMod(searchIndex + delta, searchMatches.size)
        showMatch()
    }

    fun closeSearch() {
        searchJob?.cancel()
        searchOpen = false
        searchMatches.clear()
        searchIndex = -1
    }

    private fun showMatch() {
        val match = searchMatches.getOrNull(searchIndex) ?: return
        val rect = match.rects.firstOrNull()
        jumpTo(match.page, rect?.top ?: 0f, rect?.left)
    }

    companion object {
        const val MAX_BASE_WIDTH_PX = 1280

        /** Highest zoom offered, in percent of true size. */
        const val MAX_PERCENT = 1600

        /**
         * Largest page size in pixels. A layout can be at most 65,535 pixels on its long side
         * and 32,767 on its short side; a page past that crashed the app when zoomed far in
         * (issue #30), so the zoom stops short of it.
         */
        const val MAX_PAGE_PX = 60_000f
        const val MAX_PAGE_SHORT_PX = 30_000f

        /** Zoom levels offered in the zoom menu, in percent of true size. */
        val ZOOM_PRESETS = listOf(50, 75, 100, 125, 150, 200, 400, 800, 1600)

        /** Colours for drawings, shapes, notes and underlines. */
        val INK_COLORS = listOf(0xFFE53935.toInt(), 0xFF1E88E5.toInt(), 0xFF43A047.toInt(), 0xFF000000.toInt())
        const val INK_WIDTH = 2f
        const val NOTE_COLOR = 0xFFFFC107.toInt()
        const val DEFAULT_FONT_PT = 12f
        const val DEFAULT_SYMBOL_PT = 14f
        const val INK = 0xFF000000.toInt()
        const val SELECT_TOLERANCE_PT = 6f
        const val DRAG_TOLERANCE_PT = 14f

        /** Highlight colours offered for selected text (PDFium blends them like a marker). */
        val HIGHLIGHT_COLORS = listOf(0xFFFFE135.toInt(), 0xFF8BE36B.toInt(), 0xFF6EC6FF.toInt(), 0xFFFF8FB8.toInt())

        private val measurePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.SANS_SERIF }

        /** Approximate width of [text] in Helvetica-like metrics, with room for the caret. */
        fun textWidthPts(text: String, fontSize: Float): Float {
            measurePaint.textSize = fontSize
            return maxOf(measurePaint.measureText(text) + fontSize * 0.5f, fontSize * 4)
        }

        /** Width of [mark] holding [text] at the height of [rect]; a stretched background keeps its width. */
        fun textMarkWidth(mark: PdfMark.Text, text: String, rect: PageRect): Float =
            maxOf(textWidthPts(text, MarkGeometry.fontSizeFor(rect)), if (mark.background != null) mark.minWidth else 0f)
    }
}
