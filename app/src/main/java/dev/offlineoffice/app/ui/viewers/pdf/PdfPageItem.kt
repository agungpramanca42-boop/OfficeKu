// SPDX-License-Identifier: GPL-3.0-or-later
package dev.offlineoffice.app.ui.viewers.pdf

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.offlineoffice.pdf.FormField
import dev.offlineoffice.pdf.FormType
import dev.offlineoffice.app.session.PdfTextBlock
import dev.offlineoffice.pdf.Highlight
import kotlin.math.roundToInt
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce

/** A sharp re-render of part of a page at a given scale, positioned in page-box pixels. */
private class Detail(
    val image: ImageBitmap,
    val left: Int,
    val top: Int,
    val scale: Float,
    val pageWidthPx: Int,
    val revision: Int,
)

/** A base render tagged with the width/revision it was rendered for. */
private class BaseRender(val image: Bitmap, val widthPx: Int, val revision: Int)

/**
 * One page: a bounded-resolution base render, a sharp "detail" render of the visible part
 * when zoomed beyond it, search highlights, form editing overlays and pending marks.
 */
@OptIn(FlowPreview::class)
@Composable
fun PdfPageItem(state: PdfViewerState, index: Int) {
    val session = state.session
    val size = session.pageSizes[index]
    val scale = state.scale
    val widthPx = (size.width * scale).roundToInt().coerceAtLeast(1)
    val heightPx = (size.height * scale).roundToInt().coerceAtLeast(1)
    val revision by session.revision.collectAsState()
    val baseWidth = state.baseWidthPx(index)

    // Tagged with its render width/revision: while a re-render for a new zoom/edit is
    // still running, produceState keeps the previous bitmap. Drawing that stale bitmap
    // stretched to the new page size under the sharp detail layer showed brief
    // double/ghost text while scrolling and zooming, so stale renders are not drawn.
    val base by produceState<BaseRender?>(null, index, baseWidth, revision) {
        value = runCatching { session.renderPage(index, baseWidth) }.getOrNull()
            ?.let { BaseRender(it, baseWidth, revision) }
    }
    val fields by produceState(emptyList<FormField>(), index, revision) {
        if (session.formType != FormType.NONE) value = runCatching { session.fields(index) }.getOrDefault(emptyList())
    }
    val highlights by produceState(emptyList<Highlight>(), index, revision) {
        value = runCatching { session.highlights(index) }.getOrDefault(emptyList())
    }
    // WPS-style Edit mode: dashed boxes over every text block/line on this page.
    val blocks by produceState(emptyList<PdfTextBlock>(), index, revision, state.editMode) {
        value = if (state.editMode) {
            runCatching { session.textBlocks(index) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
    }

    // Visible part of this page in page-box pixels, tracked for the detail render.
    var visible by remember { mutableStateOf<IntArray?>(null) }
    var detail by remember { mutableStateOf<Detail?>(null) }
    LaunchedEffect(index, widthPx, revision) {
        detail = null
        if (widthPx <= baseWidth * 1.05f) return@LaunchedEffect
        snapshotFlow { visible }.debounce(150).collectLatest { region ->
            if (region == null || state.gestureScale != 1f) return@collectLatest
            val bmp = runCatching {
                session.renderRegion(index, widthPx, heightPx, region[0], region[1], region[2] - region[0], region[3] - region[1])
            }.getOrNull() ?: return@collectLatest
            detail = Detail(bmp.asImageBitmap(), region[0], region[1], scale, widthPx, revision)
        }
    }

    val tap by rememberUpdatedState { offset: Offset ->
        if (state.editMode) {
            state.tapBlock(index, offset.x / scale, offset.y / scale, blocks)
        } else {
            state.tapPage(index, offset.x / scale, offset.y / scale, fields, highlights)
        }
    }
    val marks by session.marks.collectAsState()
    val matches = state.searchMatches.filter { it.page == index }
    val current = state.searchMatches.getOrNull(state.searchIndex)
    val selection = state.selection?.takeIf { it.page == index }
    val selectedHighlight = state.selectedHighlight?.takeIf { it.page == index }
    val ink = state.ink?.takeIf { it.page == index }
    val shape = state.shape?.takeIf { it.page == index }
    val selectionColor = MaterialTheme.colorScheme.primary

    Box(
        Modifier
            .pixelSize(widthPx, heightPx)
            .background(Color.White)
            .semantics { contentDescription = "Page ${index + 1}" }
            .onGloballyPositioned { c ->
                val pos = c.positionInRoot()
                val b = c.boundsInRoot()
                visible = PdfLayoutMath.detailRegion(b.left - pos.x, b.top - pos.y, b.right - pos.x, b.bottom - pos.y, widthPx, heightPx)
            }
            // Drawing tools take one-finger drags (pinching still zooms).
            .then(
                if (state.drawTool == null) {
                    Modifier
                } else {
                    Modifier.pointerInput(index, scale, state.drawTool) {
                        detectDragGestures(
                            onDragStart = { state.drawStart(index, it.x / scale, it.y / scale) },
                            onDrag = { change, _ ->
                                change.consume()
                                state.drawMove(index, change.position.x / scale, change.position.y / scale)
                            },
                            onDragEnd = state::drawEnd,
                            onDragCancel = state::drawEnd,
                        )
                    }
                },
            )
            .pointerInput(index) { detectTapGestures(onTap = { tap(it) }) }
            // Long press selects a word; dragging on extends the selection.
            // In Edit mode the same gesture drags the selected block to move it.
            .pointerInput(index, scale, state.editMode, blocks) {
                detectDragGesturesAfterLongPress(
                    onDragStart = {
                        if (state.editMode) {
                            state.tapBlock(index, it.x / scale, it.y / scale, blocks)
                        } else {
                            state.startSelection(index, it.x / scale, it.y / scale)
                        }
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        if (state.editMode) {
                            state.dragBlock(dragAmount.x / scale, dragAmount.y / scale, blocks)
                        } else {
                            state.extendSelection(index, change.position.x / scale, change.position.y / scale)
                        }
                    },
                    onDragEnd = { if (state.editMode) state.endBlockDrag() },
                    onDragCancel = { if (state.editMode) state.endBlockDrag() },
                )
            }
            .drawWithContent {
                base?.takeIf { it.widthPx == baseWidth && it.revision == revision }?.let {
                    drawImage(it.image.asImageBitmap(), dstSize = IntSize(widthPx, heightPx), filterQuality = FilterQuality.Low)
                }
                // Only a detail render for exactly this zoom/revision, and never while a
                // pinch gesture is visually scaling the viewport: a stale detail patch
                // over the base render is the other half of the ghosting.
                detail?.takeIf {
                    it.scale == scale && it.pageWidthPx == widthPx && it.revision == revision &&
                        state.gestureScale == 1f
                }?.let {
                    drawImage(it.image, dstOffset = IntOffset(it.left, it.top), filterQuality = FilterQuality.None)
                }
                for (m in matches) {
                    val color = if (m === current) Color(0x99FF8F00) else Color(0x66FFEB3B)
                    for (r in m.rects) {
                        drawRect(color, Offset(r.left * scale, r.top * scale), Size(r.width * scale, r.height * scale))
                    }
                }
                selection?.rects?.forEach { r ->
                    drawRect(selectionColor.copy(alpha = 0.3f), Offset(r.left * scale, r.top * scale), Size(r.width * scale, r.height * scale))
                }
                if (state.editMode) {
                    val dash = Stroke(
                        width = 1.5.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)),
                    )
                    for (block in blocks) {
                        val selected = block == state.selectedBlock
                        val dx = if (selected) state.blockDx else 0f
                        val dy = if (selected) state.blockDy else 0f
                        val r = block.rect
                        if (selected) {
                            // Solid blue outline + drag handles, persistent
                            // while selected/editing (1.5.2). In 1.5.1 the
                            // dashed box vanished and a white cover hid the
                            // text, so the selection was invisible. Cover
                            // the original only while previewing a change.
                            if (state.blockDirty || state.blockEditing) {
                                drawRect(
                                    Color.White,
                                    Offset(r.left * scale, r.top * scale),
                                    Size(r.width * scale, r.height * scale),
                                )
                            }
                            val selLeft = (r.left + dx) * scale
                            val selTop = (r.top + dy) * scale
                            val selW = r.width * scale
                            val selH = r.height * scale
                            drawRect(
                                Color(0xFF1E88E5).copy(alpha = 0.12f),
                                Offset(selLeft, selTop),
                                Size(selW, selH),
                            )
                            drawRect(
                                Color(0xFF1E88E5),
                                Offset(selLeft, selTop),
                                Size(selW, selH),
                                style = Stroke(2.5.dp.toPx()),
                            )
                            val handleR = 5.dp.toPx()
                            for ((hx, hy) in listOf(
                                selLeft to selTop,
                                selLeft + selW / 2f to selTop,
                                selLeft + selW to selTop,
                                selLeft to selTop + selH / 2f,
                                selLeft + selW to selTop + selH / 2f,
                                selLeft to selTop + selH,
                                selLeft + selW / 2f to selTop + selH,
                                selLeft + selW to selTop + selH,
                            )) {
                                drawCircle(Color.White, handleR, Offset(hx, hy))
                                drawCircle(
                                    Color(0xFF1E88E5), handleR, Offset(hx, hy),
                                    style = Stroke(2.dp.toPx()),
                                )
                            }
                        } else {
                            drawRect(
                                Color(0xFF1E88E5),
                                Offset(r.left * scale, r.top * scale),
                                Size(r.width * scale, r.height * scale),
                                style = dash,
                            )
                        }
                    }
                    // Alignment guides while dragging a block.
                    state.blockGuideX?.let { gx ->
                        drawLine(Color(0xFFE53935), Offset(gx * scale, 0f), Offset(gx * scale, heightPx.toFloat()), strokeWidth = 1.5.dp.toPx())
                    }
                    state.blockGuideY?.let { gy ->
                        drawLine(Color(0xFFE53935), Offset(0f, gy * scale), Offset(widthPx.toFloat(), gy * scale), strokeWidth = 1.5.dp.toPx())
                    }
                }
                selectedHighlight?.rects?.forEach { r ->
                    drawRect(selectionColor, Offset(r.left * scale, r.top * scale), Size(r.width * scale, r.height * scale), style = Stroke(2.dp.toPx()))
                }
                // Drawing in progress, in the colour it will be saved in.
                val inkColor = Color(state.inkColor)
                val inkStroke = Stroke(state.inkWidth * scale, cap = StrokeCap.Round, join = StrokeJoin.Round)
                ink?.let { draft ->
                    (draft.strokes + listOfNotNull(draft.current)).forEach { points ->
                        val path = Path()
                        for (i in points.indices step 2) {
                            if (i == 0) path.moveTo(points[0] * scale, points[1] * scale) else path.lineTo(points[i] * scale, points[i + 1] * scale)
                        }
                        drawPath(path, inkColor, style = inkStroke)
                    }
                }
                shape?.rect?.let { r ->
                    val topLeft = Offset(r.left * scale, r.top * scale)
                    val box = Size(r.width * scale, r.height * scale)
                    if (state.drawTool == DrawTool.ELLIPSE) drawOval(inkColor, topLeft, box, style = inkStroke)
                    else drawRect(inkColor, topLeft, box, style = inkStroke)
                }
                drawContent()
            },
    ) {
        state.editing?.takeIf { it.field.page == index }?.let { FieldEditor(state, it, scale) }
        if (state.editMode) {
            state.selectedBlock?.takeIf { it.page == index }?.let { block ->
                if (!state.blockEditing) {
                    // Direct drag on the selected block (1.5.2): immediate
                    // drag, no long-press, consuming before page scroll —
                    // long-press-only dragging lost to LazyColumn scroll
                    // on Oryn's phone and the block could not be moved.
                    // Minimum touch size so small lines stay grabbable.
                    val density = LocalDensity.current
                    val minPx = with(density) { 36.dp.toPx() }
                    val wPx = maxOf(block.rect.width * scale, minPx)
                    val hPx = maxOf(block.rect.height * scale, minPx)
                    Box(
                        Modifier
                            .offset {
                                IntOffset(
                                    // Fixed at the original rect: moving the
                                    // hit box with the drag would eat the
                                    // drag deltas. Outline/preview move.
                                    (block.rect.left * scale -
                                        (wPx - block.rect.width * scale) / 2f).roundToInt(),
                                    (block.rect.top * scale -
                                        (hPx - block.rect.height * scale) / 2f).roundToInt(),
                                )
                            }
                            .pixelSize(wPx.roundToInt().coerceAtLeast(1), hPx.roundToInt().coerceAtLeast(1))
                            .pointerInput(index, scale, block) {
                                detectDragGestures(
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        state.dragBlock(
                                            dragAmount.x / scale,
                                            dragAmount.y / scale,
                                            blocks,
                                        )
                                    },
                                    onDragEnd = { state.endBlockDrag() },
                                    onDragCancel = { state.endBlockDrag() },
                                )
                            }
                            .semantics {
                                contentDescription =
                                    "Blok terpilih: seret untuk memindahkan"
                            },
                    )
                }
                if (state.blockEditing) BlockEditor(state, block, scale)
                else if (state.blockDirty) BlockPreview(state, block, scale)
            }
        }
        state.choosing?.takeIf { it.page == index }?.let { ChoiceMenu(state, it, scale) }
        // Out of the way while picking a colour, so the page under them can be picked from.
        if (state.eyedropper == null) for (mark in marks) {
            if (mark.page == index) MarkBox(state, mark, scale, selected = mark.id == state.selectedMark)
        }
    }
}

/** A text field overlay positioned over the PDF field; commits on Done or focus loss. */
@Composable
private fun FieldEditor(state: PdfViewerState, edit: FieldEdit, scale: Float) {
    val field = edit.field
    val r = PdfLayoutMath.pageToView(field.rect, scale)
    val density = LocalDensity.current
    val heightPx = maxOf(r.height, with(density) { 28.dp.toPx() })
    val fontPx = if (field.multiline) minOf(heightPx * 0.6f, with(density) { 16.dp.toPx() }) else heightPx * 0.55f
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(field) { focus.requestFocus() }
    DisposableEffect(edit) { onDispose { state.commitEdit(edit) } }
    BasicTextField(
        value = edit.text,
        onValueChange = { state.typeInField(edit, it) },
        singleLine = !field.multiline,
        textStyle = TextStyle(fontSize = with(density) { fontPx.toSp() }, color = Color.Black),
        visualTransformation = if (field.password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(imeAction = if (field.multiline) ImeAction.Default else ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { state.commitEdit(edit) }),
        modifier = Modifier
            .offset { IntOffset(r.left.roundToInt(), r.top.roundToInt()) }
            .pixelSize(r.width.roundToInt().coerceAtLeast(1), heightPx.roundToInt())
            .background(Color(0xFFFFFDE7))
            .border(2.dp, MaterialTheme.colorScheme.primary)
            .focusRequester(focus)
            .onFocusChanged {
                if (focused && !it.isFocused) state.commitEdit(edit)
                focused = it.isFocused
            },
    )
}

/** Options of a combo or list box, shown as a dropdown anchored at the field. */
@Composable
private fun ChoiceMenu(state: PdfViewerState, field: FormField, scale: Float) {
    val r = PdfLayoutMath.pageToView(field.rect, scale)
    Box(Modifier.offset { IntOffset(r.left.roundToInt(), r.bottom.roundToInt()) }) {
        DropdownMenu(expanded = true, onDismissRequest = { state.choosing = null }) {
            if (field.options.isEmpty()) {
                DropdownMenuItem(text = { Text("No options") }, onClick = { state.choosing = null })
            }
            field.options.forEachIndexed { i, option ->
                DropdownMenuItem(
                    text = { Text((if (option.selected) "✓ " else "") + option.label) },
                    onClick = { state.choose(field, i) },
                    modifier = Modifier.semantics {
                        role = if (field.multiSelect) Role.Checkbox else Role.RadioButton
                        stateDescription = if (option.selected) "Selected" else "Not selected"
                    },
                )
            }
            if (field.editableChoice) {
                DropdownMenuItem(
                    text = { Text("Type a value…") },
                    onClick = { state.choosing = null; state.editing = FieldEdit(field) },
                )
            }
        }
    }
}

/**
 * In-place block editor (WPS-style): text field over the block with cursor and
 * keyboard; Done (keyboard or the block menu) commits through the direct
 * glyph-removal engine. Capitalization is off so capitals typed stay capitals
 * and nothing is auto-changed.
 */
@Composable
private fun BlockEditor(state: PdfViewerState, block: PdfTextBlock, scale: Float) {
    val density = LocalDensity.current
    val r = block.rect
    val leftPx = (r.left + state.blockDx) * scale
    val topPx = (r.top + state.blockDy) * scale
    val widthPx = maxOf(r.width * scale, with(density) { 180.dp.toPx() })
    val heightPx = maxOf(r.height * scale, with(density) { 36.dp.toPx() })
    val fontPx = block.fontPt * state.blockSizeFactor * scale
    val focus = remember(block) { FocusRequester() }
    LaunchedEffect(block) { focus.requestFocus() }
    BasicTextField(
        value = state.blockText,
        onValueChange = { state.blockText = it.take(2000) },
        singleLine = block.lineCount <= 1 && !state.blockText.contains("\n"),
        textStyle = TextStyle(
            fontSize = with(density) { fontPx.coerceAtLeast(10f).toSp() },
            color = state.blockColor?.let { Color(it) } ?: Color.Black,
            fontWeight = if (state.blockBold == true) androidx.compose.ui.text.font.FontWeight.Bold else null,
            fontStyle = if (state.blockItalic == true) androidx.compose.ui.text.font.FontStyle.Italic else null,
        ),
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            imeAction = if (block.lineCount > 1) ImeAction.Default else ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { state.commitBlock() }),
        modifier = Modifier
            .offset { IntOffset(leftPx.roundToInt(), topPx.roundToInt()) }
            .pixelSize(widthPx.roundToInt().coerceAtLeast(1), heightPx.roundToInt())
            .background(Color.White)
            .border(2.dp, MaterialTheme.colorScheme.primary)
            .focusRequester(focus),
    )
}

/** Preview of pending move/format/size changes over the covered original. */
@Composable
private fun BlockPreview(state: PdfViewerState, block: PdfTextBlock, scale: Float) {
    val density = LocalDensity.current
    val r = block.rect
    val fontPx = block.fontPt * state.blockSizeFactor * scale
    Text(
        text = state.blockText,
        style = TextStyle(
            fontSize = with(density) { fontPx.coerceAtLeast(8f).toSp() },
            color = state.blockColor?.let { Color(it) } ?: Color.Black,
            fontWeight = if (state.blockBold == true) androidx.compose.ui.text.font.FontWeight.Bold else null,
            fontStyle = if (state.blockItalic == true) androidx.compose.ui.text.font.FontStyle.Italic else null,
        ),
        modifier = Modifier
            .offset {
                IntOffset(
                    ((r.left + state.blockDx) * scale).roundToInt(),
                    ((r.top + state.blockDy) * scale).roundToInt(),
                )
            }
            .background(Color.White),
    )
}

/** Lays out content at an exact pixel size, independent of density rounding. */
fun Modifier.pixelSize(width: Int, height: Int): Modifier = layout { measurable, _ ->
    val placeable = measurable.measure(Constraints.fixed(width, height))
    layout(width, height) { placeable.place(0, 0) }
}
