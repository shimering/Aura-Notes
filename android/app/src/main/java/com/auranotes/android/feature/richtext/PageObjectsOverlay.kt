package com.auranotes.android.feature.richtext

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.os.SystemClock
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.automirrored.rounded.TrendingFlat
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.GroupWork
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke as ComposeStroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.auranotes.android.core.model.ArrowKind
import com.auranotes.android.core.model.ArrowPoint
import com.auranotes.android.core.model.NoteArrow
import com.auranotes.android.core.model.PageLayout
import com.auranotes.android.core.model.PenTool
import com.auranotes.android.core.model.Stroke
import com.auranotes.android.core.ui.components.LiquidGlassSurface
import com.auranotes.android.core.ui.theme.INK_PALETTE
import com.auranotes.android.core.ui.theme.LocalAuraPalette
import com.auranotes.android.core.ui.theme.parseComposeColor
import com.auranotes.android.feature.ink.ArrowTarget
import com.auranotes.android.feature.ink.AuraCanvasRenderer
import com.auranotes.android.feature.ink.AuraInkSurfaceView
import com.auranotes.android.feature.ink.AuraLiveInkOverlayView
import com.auranotes.android.feature.ink.InkTransform
import com.auranotes.android.feature.ink.PageBounds
import com.auranotes.android.feature.ink.PageCamera
import com.auranotes.android.feature.ink.PagePoint
import com.auranotes.android.feature.ink.SelectionAndArrowsMath
import com.auranotes.android.feature.table.NoteTableObject
import com.auranotes.android.feature.table.NoteTableView
import com.auranotes.android.feature.table.TableCellSelection
import com.auranotes.android.feature.table.TableToolsRibbonBar
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Controller handle bridging the Compose Type formatting ribbon to the currently active
 * native Android [EditText] inside a [TextBoxObject] (preserving IME + stylus-to-text).
 */
class ActiveRichTextController {
    internal var editText: EditText? = null
    internal var onHtmlMutated: ((String) -> Unit)? = null

    fun dismissKeyboard() {
        val et = editText ?: return
        et.clearFocus()
        val imm = et.context.getSystemService(InputMethodManager::class.java)
        imm?.hideSoftInputFromWindow(et.windowToken, 0)
        editText = null
    }

    fun applyCommand(cmd: RichFormatCommand) {
        val et = editText ?: return
        val editable = et.text ?: return
        val s = et.selectionStart.coerceAtLeast(0)
        val e = et.selectionEnd.coerceAtLeast(0)
        val effStart = if (s == e && cmd !in setOf(
                RichFormatCommand.HEADING_1,
                RichFormatCommand.HEADING_2,
                RichFormatCommand.QUOTE,
                RichFormatCommand.BODY,
                RichFormatCommand.BULLET_LIST,
                RichFormatCommand.NUMBERED_LIST,
                RichFormatCommand.CLEAR_FORMATTING
            )
        ) 0 else s
        val effEnd = if (s == e && effStart == 0) editable.length else e
        RichTextSpannableBridge.applyCommand(editable, effStart, effEnd, cmd)
        onHtmlMutated?.invoke(RichTextSpannableBridge.spannableToHtml(editable))
    }

    fun applyTextColor(colorInt: Int?) {
        val et = editText ?: return
        val editable = et.text ?: return
        val s = et.selectionStart.coerceAtLeast(0)
        val e = et.selectionEnd.coerceAtLeast(0)
        val start = if (s == e) 0 else minOf(s, e)
        val end = if (s == e) editable.length else maxOf(s, e)
        RichTextSpannableBridge.applyTextColor(editable, start, end, colorInt)
        onHtmlMutated?.invoke(RichTextSpannableBridge.spannableToHtml(editable))
    }

    fun applyHighlightColor(colorInt: Int?) {
        val et = editText ?: return
        val editable = et.text ?: return
        val s = et.selectionStart.coerceAtLeast(0)
        val e = et.selectionEnd.coerceAtLeast(0)
        val start = if (s == e) 0 else minOf(s, e)
        val end = if (s == e) editable.length else maxOf(s, e)
        RichTextSpannableBridge.applyHighlightColor(editable, start, end, colorInt)
        onHtmlMutated?.invoke(RichTextSpannableBridge.spannableToHtml(editable))
    }
}

private sealed interface InterleavedLayer {
    data class ObjectLayer(val obj: PageObject) : InterleavedLayer
    data class InkArrowBatch(val strokes: List<Stroke>, val arrows: List<NoteArrow>) : InterleavedLayer
}

/**
 * Renders positioned rich-text boxes, pictures, M4 tables, interleaved foreground ink/arrows
 * in true [layerOrder] z-order, live wet ink overlay, violet selection frame + transform handles
 * (opposite-corner scale, rotate, text-wrap width), draggable arrow handles, and the floating
 * Object Action Bar directly in page coordinates transformed by [PageCamera].
 */
@Composable
fun BoxScope.PageObjectsOverlay(
    objects: List<PageObject>,
    strokes: List<Stroke>,
    arrows: List<NoteArrow>,
    arrowTargets: List<ArrowTarget>,
    layerOrder: List<String>?,
    camera: PageCamera,
    editorOrigin: PagePoint,
    pageLayout: PageLayout,
    pageWidth: Float,
    pageHeight: Float,
    isDark: Boolean,
    isTablet: Boolean,
    pageColor: String?,
    activeTool: PenTool,
    arrowCreateKind: ArrowKind?,
    selectedObjectIds: Set<String>,
    selectedStrokeIds: Set<String>,
    selectedArrowId: String?,
    editingTextBoxId: String?,
    activeTableSelection: TableCellSelection?,
    tableRangeSelectMode: Boolean,
    selectionTransform: InkTransform?,
    liveInkHost: AuraInkSurfaceView?,
    imageStore: AuraImageStore,
    richTextController: ActiveRichTextController,
    onSelectObject: (String) -> Unit,
    onStartEditingTextBox: (String) -> Unit,
    onUpdateTextBoxHtml: (id: String, html: String) -> Unit,
    onFinishEditingTextBox: () -> Unit,
    onSelectTableCell: (tableId: String, row: Int, col: Int) -> Unit,
    onDoneTableEdit: () -> Unit,
    onToggleTableRangeSelect: () -> Unit,
    onCommitTableCellInput: (tableId: String, row: Int, col: Int, input: String) -> Unit,
    onAddTableRow: () -> Unit,
    onRemoveTableRow: () -> Unit,
    onAddTableCol: () -> Unit,
    onRemoveTableCol: () -> Unit,
    onMergeTableCells: () -> Unit,
    onUnmergeTableCell: () -> Unit,
    onToggleTableBold: () -> Unit,
    onSetTableFillColor: (String?) -> Unit,
    onMoveTableCells: (dy: Int, dx: Int) -> Unit,
    onPasteTsvTable: () -> Unit,
    onDeleteActiveTable: () -> Unit,
    onReportObjectSize: (id: String, pageHeight: Double) -> Unit,
    onPreviewSelectionTransform: (InkTransform?) -> Unit,
    onCommitSelectionTransform: (InkTransform) -> Unit,
    onResizeTextBoxWidth: (id: String, newWidth: Double) -> Unit,
    onRotatePicture90: (id: String) -> Unit,
    onUpdateArrow: (NoteArrow) -> Unit,
    onStepLayer: (direction: String) -> Unit,
    onToggleGroupStrokes: () -> Unit,
    onRecolorSelectedInk: (String) -> Unit,
    onDeleteSelection: () -> Unit
) {
    val density = LocalDensity.current
    val config = LocalConfiguration.current
    val viewportWidthPx = with(density) { config.screenWidthDp.dp.toPx() }
    val palette = LocalAuraPalette.current
    val ranks = remember(layerOrder) { SelectionAndArrowsMath.layerRanks(layerOrder) }
    val interleavedRenderer = remember { AuraCanvasRenderer() }

    // Live local text-box width override while dragging the right-edge Text Wrap handle (zero lag)
    var liveWidthOverride by remember { mutableStateOf<Pair<String, Double>?>(null) }

    val effectiveObjects = remember(objects, liveWidthOverride) {
        val ov = liveWidthOverride ?: return@remember objects
        objects.map { obj ->
            if (obj is TextBoxObject && obj.id == ov.first) obj.copy(width = ov.second) else obj
        }
    }

    val interleavedLayers = remember(effectiveObjects, strokes, arrows, ranks) {
        if (effectiveObjects.isEmpty()) {
            emptyList()
        } else {
            data class RankedItem(
                val rank: Int,
                val order: Int,
                val obj: PageObject? = null,
                val stroke: Stroke? = null,
                val arrow: NoteArrow? = null
            )

            val minObjRank = effectiveObjects.minOf { obj ->
                SelectionAndArrowsMath.objectRank(obj.id, (obj as? PictureObject)?.layer, ranks)
            }
            val combined = ArrayList<RankedItem>(effectiveObjects.size + strokes.size + arrows.size)
            var seq = 0
            for (obj in effectiveObjects) {
                val r = SelectionAndArrowsMath.objectRank(obj.id, (obj as? PictureObject)?.layer, ranks)
                combined += RankedItem(rank = r, order = seq++, obj = obj)
            }
            for (s in strokes) {
                val r = SelectionAndArrowsMath.inkRank(s, ranks)
                if (r >= minObjRank) {
                    combined += RankedItem(rank = r, order = seq++, stroke = s)
                }
            }
            for (a in arrows) {
                val r = SelectionAndArrowsMath.arrowRank(a.id, ranks)
                if (r >= minObjRank) {
                    combined += RankedItem(rank = r, order = seq++, arrow = a)
                }
            }
            combined.sortWith(compareBy<RankedItem> { it.rank }.thenBy { it.order })

            val result = ArrayList<InterleavedLayer>()
            var curStrokes = mutableListOf<Stroke>()
            var curArrows = mutableListOf<NoteArrow>()
            fun flushBatch() {
                if (curStrokes.isNotEmpty() || curArrows.isNotEmpty()) {
                    result += InterleavedLayer.InkArrowBatch(curStrokes, curArrows)
                    curStrokes = mutableListOf()
                    curArrows = mutableListOf()
                }
            }
            for (item in combined) {
                if (item.obj != null) {
                    flushBatch()
                    result += InterleavedLayer.ObjectLayer(item.obj)
                } else {
                    item.stroke?.let { curStrokes += it }
                    item.arrow?.let { curArrows += it }
                }
            }
            flushBatch()
            result
        }
    }

    val textInkColor = remember(isDark, isTablet, pageColor) {
        if (isDark && isTablet && pageColor.isNullOrBlank()) Color(0xFFF3F4F6) else Color(0xFF1E293B)
    }

    val liveTransform = selectionTransform?.takeIf { !it.isIdentity }

    // 1. Render interleaved PageObjects AND foreground/sandwiched Ink & Arrow layers in exact z-order!
    // Non-selected objects do NOT swallow touch/stylus events here so S-Pen can write right over
    // images/text/tables, finger drags pan smoothly, and single/double finger taps route cleanly
    // through AuraInkSurfaceView -> WorkspaceViewModel.onPageFingerTap.
    for (entry in interleavedLayers) {
        when (entry) {
            is InterleavedLayer.InkArrowBatch -> {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    interleavedRenderer.drawInterleavedInkAndArrows(
                        canvas = drawContext.canvas.nativeCanvas,
                        camera = camera,
                        pageLayout = pageLayout,
                        pageWidth = pageWidth,
                        pageHeight = pageHeight,
                        isDark = isDark,
                        isTablet = isTablet,
                        pageColor = pageColor,
                        strokes = entry.strokes,
                        arrows = entry.arrows,
                        arrowTargets = arrowTargets,
                        selectedStrokeIds = selectedStrokeIds,
                        selectedArrowId = selectedArrowId,
                        selectionTransform = selectionTransform
                    )
                }
            }
            is InterleavedLayer.ObjectLayer -> {
                val obj = entry.obj
                val isSelected = obj.id in selectedObjectIds
                val isEditing = obj.id == editingTextBoxId
                val basePaperX = editorOrigin.x + obj.x
                val basePaperY = editorOrigin.y + obj.y
                val effTopLeft = if (isSelected && liveTransform != null) {
                    SelectionAndArrowsMath.transformPoint(PagePoint(basePaperX, basePaperY), liveTransform)
                } else {
                    PagePoint(basePaperX, basePaperY)
                }
                val effScale = if (isSelected && liveTransform != null) obj.scale * liveTransform.scale else obj.scale
                val effRot = if (isSelected && liveTransform != null) {
                    obj.rotationDeg + Math.toDegrees(liveTransform.rotationRad)
                } else obj.rotationDeg

                val screenX = (camera.panX + effTopLeft.x.toFloat() * camera.zoom).roundToInt()
                val screenY = (camera.panY + effTopLeft.y.toFloat() * camera.zoom).roundToInt()
                val widthDp = with(density) { (obj.width.toFloat() * camera.zoom).coerceAtLeast(36f).toDp() }

                val objModifier = Modifier
                    .offset { IntOffset(screenX, screenY) }
                    .width(widthDp)
                    .graphicsLayer {
                        transformOrigin = TransformOrigin(0f, 0f)
                        scaleX = effScale.toFloat()
                        scaleY = effScale.toFloat()
                        rotationZ = effRot.toFloat()
                    }
                    .onSizeChanged { sz ->
                        if (sz.height > 0 && camera.zoom > 0.05f) {
                            val pageH = sz.height / camera.zoom.toDouble()
                            if (kotlin.math.abs(pageH - obj.height) > 2.0) {
                                onReportObjectSize(obj.id, pageH)
                            }
                        }
                    }

                when (obj) {
                    is TextBoxObject -> {
                        TextBoxItemView(
                            box = obj,
                            zoom = camera.zoom,
                            isTablet = isTablet,
                            textColor = textInkColor,
                            isSelected = isSelected,
                            isEditing = isEditing,
                            controller = richTextController,
                            onHtmlChange = { html -> onUpdateTextBoxHtml(obj.id, html) },
                            modifier = objModifier
                        )
                    }
                    is PictureObject -> {
                        PictureItemView(
                            picture = obj,
                            zoom = camera.zoom,
                            isSelected = isSelected,
                            imageStore = imageStore,
                            onAspectHeightKnown = { pageH -> onReportObjectSize(obj.id, pageH) },
                            modifier = objModifier
                        )
                    }
                    is NoteTableObject -> {
                        val isTableEditing = activeTableSelection?.tableId == obj.id
                        val tableBaseMod = Modifier
                            .offset { IntOffset(screenX, screenY) }
                            .graphicsLayer {
                                transformOrigin = TransformOrigin(0f, 0f)
                                scaleX = effScale.toFloat()
                                scaleY = effScale.toFloat()
                                rotationZ = effRot.toFloat()
                            }
                        NoteTableView(
                            table = obj,
                            zoom = camera.zoom,
                            isDark = isDark,
                            isSelected = isSelected || isTableEditing,
                            activeSelection = activeTableSelection,
                            interactive = isTableEditing,
                            onSelectCell = { r, c, _ -> onSelectTableCell(obj.id, r, c) },
                            onCommitCellInput = { r, c, v -> onCommitTableCellInput(obj.id, r, c, v) },
                            modifier = tableBaseMod
                        )
                    }
                    is RawPositionedHtmlObject -> {
                        TablePlaceholderView(
                            obj = obj,
                            isSelected = isSelected,
                            modifier = objModifier
                        )
                    }
                    else -> Unit
                }
            }
        }
    }

    // 1b. Non-touchable 120Hz live wet ink / marquee / draft arrow overlay ABOVE all page objects
    if (liveInkHost != null) {
        DisposableEffect(liveInkHost) {
            onDispose {
                liveInkHost.liveOverlayView = null
            }
        }
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                AuraLiveInkOverlayView(ctx).also { overlay ->
                    liveInkHost.liveOverlayView = overlay
                }
            },
            update = { overlay ->
                if (liveInkHost.liveOverlayView !== overlay) {
                    liveInkHost.liveOverlayView = overlay
                }
            }
        )
    }

    // 2. Compute unified selection bounds (in paper coordinates) for selected strokes + selected objects
    val selectionBounds: PageBounds? = remember(selectedStrokeIds, selectedObjectIds, strokes, effectiveObjects, editorOrigin) {
        var acc: PageBounds? = null
        if (selectedStrokeIds.isNotEmpty()) {
            val sb = SelectionAndArrowsMath.getStrokesBounds(strokes.filter { it.id in selectedStrokeIds })
            if (sb != null) acc = sb
        }
        for (obj in effectiveObjects) {
            if (obj.id !in selectedObjectIds) continue
            val ob = PageBounds(editorOrigin.x + obj.x, editorOrigin.y + obj.y, obj.width * obj.scale, obj.height * obj.scale)
            acc = if (acc == null) ob else SelectionAndArrowsMath.unionBounds(acc, ob)
        }
        acc
    }

    val neighborBounds: List<PageBounds> = remember(selectedObjectIds, effectiveObjects, editorOrigin) {
        effectiveObjects.filter { it.id !in selectedObjectIds }.map {
            PageBounds(editorOrigin.x + it.x, editorOrigin.y + it.y, it.width * it.scale, it.height * it.scale)
        }
    }

    val singleSelectedObj = remember(selectedObjectIds, selectedStrokeIds, selectedArrowId, effectiveObjects) {
        if (selectedStrokeIds.isEmpty() && selectedArrowId == null) {
            effectiveObjects.singleOrNull { it.id in selectedObjectIds }
        } else null
    }

    // 3. Violet dashed Selection Frame + Move / Opposite-Corner Scale / Rotate / Text Wrap Handles
    if (selectionBounds != null && editingTextBoxId == null && activeTableSelection == null) {
        SelectionTransformChrome(
            bounds = selectionBounds,
            neighbors = neighborBounds,
            camera = camera,
            liveTransform = liveTransform,
            singleSelectedObject = singleSelectedObj,
            onPreviewTransform = onPreviewSelectionTransform,
            onCommitTransform = onCommitSelectionTransform,
            onLiveTextBoxWidth = { id, w -> liveWidthOverride = if (w == null) null else id to w },
            onCommitTextBoxWidth = { id, w ->
                liveWidthOverride = null
                onResizeTextBoxWidth(id, w)
            },
            onDoubleTapObject = { obj ->
                when (obj) {
                    is TextBoxObject -> onStartEditingTextBox(obj.id)
                    is NoteTableObject -> onSelectTableCell(obj.id, 0, 0)
                    else -> Unit
                }
            }
        )
    }

    // 4. Draggable Arrow Handles (tail, head with 16px edge snapping, and curved bend control)
    val selectedArrow = remember(selectedArrowId, arrows) {
        selectedArrowId?.let { id -> arrows.firstOrNull { it.id == id } }
    }
    if (selectedArrow != null && editingTextBoxId == null) {
        ArrowHandlesOverlay(
            arrow = selectedArrow,
            targets = arrowTargets,
            camera = camera,
            onUpdateArrow = onUpdateArrow
        )
    }

    // 5. Floating Liquid Glass Object Action Bar
    val hasActionSelection = (selectionBounds != null || selectedArrow != null) &&
        editingTextBoxId == null &&
        activeTableSelection == null
    if (hasActionSelection) {
        val anchorPageX = selectionBounds?.centerX
            ?: selectedArrow?.let {
                val g = SelectionAndArrowsMath.arrowGeometry(it, arrowTargets)
                (g.start.x + g.end.x) * 0.5
            } ?: 300.0
        val anchorPageY = selectionBounds?.y
            ?: selectedArrow?.let {
                val g = SelectionAndArrowsMath.arrowGeometry(it, arrowTargets)
                minOf(g.start.y, g.end.y)
            } ?: 120.0
        val anchorBottomPageY = selectionBounds?.bottom
            ?: selectedArrow?.let {
                val g = SelectionAndArrowsMath.arrowGeometry(it, arrowTargets)
                maxOf(g.start.y, g.end.y)
            } ?: (anchorPageY + 80.0)

        val minTopY = with(density) { 142.dp.toPx() }
        val aboveY = camera.panY + anchorPageY.toFloat() * camera.zoom - with(density) { 96.dp.toPx() }
        val belowY = camera.panY + anchorBottomPageY.toFloat() * camera.zoom + with(density) { 24.dp.toPx() }
        val estBarW = with(density) { 320.dp.toPx() }
        val padEdge = with(density) { 16.dp.toPx() }
        val rawBarX = camera.panX + anchorPageX.toFloat() * camera.zoom - estBarW * 0.5f
        val barScreenX = rawBarX.coerceIn(padEdge, max(padEdge, viewportWidthPx - estBarW - padEdge)).roundToInt()
        val barScreenY = (if (aboveY >= minTopY) aboveY else belowY).roundToInt()

        val selectedStrokesList = remember(selectedStrokeIds, strokes) {
            strokes.filter { it.id in selectedStrokeIds }
        }
        val isGrouped = selectedStrokesList.size >= 2 &&
            selectedStrokesList.map { it.groupId }.distinct().size == 1 &&
            selectedStrokesList.first().groupId != null
        val selectedCount = selectedObjectIds.size +
            (if (selectedStrokesList.isNotEmpty()) 1 else 0) +
            (if (selectedArrow != null) 1 else 0)

        ObjectActionBar(
            modifier = Modifier.offset { IntOffset(barScreenX, barScreenY) },
            singleTextBox = singleSelectedObj as? TextBoxObject,
            singlePicture = singleSelectedObj as? PictureObject,
            singleTable = singleSelectedObj as? NoteTableObject,
            selectedArrow = selectedArrow,
            selectedCount = selectedCount,
            hasSelectedStrokes = selectedStrokesList.isNotEmpty(),
            canGroupStrokes = selectedStrokesList.size >= 2,
            isGrouped = isGrouped,
            onEditTextBox = { id -> onStartEditingTextBox(id) },
            onEditTable = { id -> onSelectTableCell(id, 0, 0) },
            onRotatePicture90 = onRotatePicture90,
            onToggleGroupStrokes = onToggleGroupStrokes,
            onRecolorInk = onRecolorSelectedInk,
            onUpdateArrow = onUpdateArrow,
            onStepLayer = onStepLayer,
            onDelete = onDeleteSelection
        )
    }

    // 6. Active Text Box Editing Chrome: Done pill + Right-edge Text Wrap Handle + Bottom-Right Scale Knob
    // (Matches Web App `controlledTextBox` so text wrap and scaling work even while typing!)
    if (editingTextBoxId != null) {
        val editingBox = effectiveObjects.firstOrNull { it.id == editingTextBoxId } as? TextBoxObject
        if (editingBox != null) {
            val editBounds = PageBounds(
                editorOrigin.x + editingBox.x,
                editorOrigin.y + editingBox.y,
                editingBox.width * editingBox.scale,
                editingBox.height * editingBox.scale
            )
            val effTL = if (liveTransform != null) {
                SelectionAndArrowsMath.transformPoint(PagePoint(editBounds.x, editBounds.y), liveTransform)
            } else PagePoint(editBounds.x, editBounds.y)
            val effScale = liveTransform?.scale ?: 1.0
            val boxLeft = camera.panX + effTL.x.toFloat() * camera.zoom
            val boxTop = camera.panY + effTL.y.toFloat() * camera.zoom
            val boxW = (editBounds.width * effScale).toFloat() * camera.zoom
            val boxH = (editBounds.height * effScale).toFloat() * camera.zoom

            val doneX = (boxLeft + boxW - with(density) { 78.dp.toPx() })
                .roundToInt()
                .coerceIn(24, (viewportWidthPx - with(density) { 96.dp.toPx() }).roundToInt().coerceAtLeast(24))
            val doneY = (boxTop - with(density) { 46.dp.toPx() })
                .roundToInt()
                .coerceAtLeast(with(density) { 126.dp.toPx() }.roundToInt())
            LiquidGlassSurface(
                modifier = Modifier
                    .offset { IntOffset(doneX, doneY) }
                    .clickable(onClick = onFinishEditingTextBox),
                shape = RoundedCornerShape(9999.dp),
                solid = true,
                elevation = 10.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Rounded.Check, contentDescription = "Done editing", tint = palette.uiAccent, modifier = Modifier.size(16.dp))
                    Text("Done", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = palette.uiAccent)
                }
            }

            TextWrapWidthHandle(
                box = editingBox,
                screenX = boxLeft + boxW,
                screenY = boxTop + boxH * 0.5f,
                camera = camera,
                onLiveWidth = { w -> liveWidthOverride = if (w == null) null else editingBox.id to w },
                onCommitWidth = { w ->
                    liveWidthOverride = null
                    onResizeTextBoxWidth(editingBox.id, w)
                }
            )

            CornerScaleHandle(
                cornerIndex = 3, // SE
                screenX = boxLeft + boxW,
                screenY = boxTop + boxH,
                bounds = editBounds,
                camera = camera,
                useScaleIcon = true,
                onPreviewTransform = onPreviewSelectionTransform,
                onCommitTransform = onCommitSelectionTransform
            )
        }
    }

    // 7. Contextual Table Tools Ribbon & Formula Bar (`fx`) when a table cell is active
    val activeTable = remember(activeTableSelection, effectiveObjects) {
        activeTableSelection?.let { sel ->
            effectiveObjects.firstOrNull { it.id == sel.tableId } as? NoteTableObject
        }
    }
    if (activeTable != null && activeTableSelection != null) {
        val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        TableToolsRibbonBar(
            table = activeTable,
            selection = activeTableSelection,
            rangeSelectMode = tableRangeSelectMode,
            onToggleRangeSelectMode = onToggleTableRangeSelect,
            onCommitCellInput = { r, c, input -> onCommitTableCellInput(activeTable.id, r, c, input) },
            onAddRow = onAddTableRow,
            onRemoveRow = onRemoveTableRow,
            onAddCol = onAddTableCol,
            onRemoveCol = onRemoveTableCol,
            onMerge = onMergeTableCells,
            onUnmerge = onUnmergeTableCell,
            onToggleBold = onToggleTableBold,
            onSetFillColor = onSetTableFillColor,
            onMoveCells = onMoveTableCells,
            onPasteTsv = onPasteTsvTable,
            onDeleteTable = onDeleteActiveTable,
            onDoneTableEdit = onDoneTableEdit,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = statusTop + 68.dp, start = 16.dp, end = 16.dp)
        )
    }
}

@Composable
private fun TextBoxItemView(
    box: TextBoxObject,
    zoom: Float,
    isTablet: Boolean,
    textColor: Color,
    isSelected: Boolean,
    isEditing: Boolean,
    controller: ActiveRichTextController,
    onHtmlChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalAuraPalette.current
    val density = LocalDensity.current
    val shape = RoundedCornerShape(with(density) { (3f * zoom).coerceIn(2f, 8f).toDp() })
    // Match Web `.editable-note-content` (`text-base md:text-lg leading-relaxed`) and
    // `[data-note-positioned="true"]` (`padding: 4px 8px`) in physical page pixels.
    val baseFontPx = if (isTablet) 18f else 16f
    val lineHeightPx = baseFontPx * 1.625f
    val padHDp = if (box.isFlowBox) 0.dp else with(density) { (8f * zoom).coerceAtLeast(2f).toDp() }
    val padVDp = if (box.isFlowBox) 0.dp else with(density) { (4f * zoom).coerceAtLeast(1f).toDp() }

    Box(
        modifier = modifier
            .clip(shape)
            .background(
                when {
                    isEditing -> palette.surfaceSolid.copy(alpha = 0.85f)
                    isSelected -> palette.uiAccent.copy(alpha = 0.05f)
                    else -> Color.Transparent
                }
            )
            .border(
                width = when {
                    isEditing -> 1.5.dp
                    isSelected -> 1.dp
                    else -> 0.dp
                },
                color = when {
                    isEditing -> palette.uiAccent
                    isSelected -> palette.uiAccent.copy(alpha = 0.65f)
                    else -> Color.Transparent
                },
                shape = shape
            )
            .padding(horizontal = padHDp, vertical = padVDp)
    ) {
        if (isEditing) {
            val textColorInt = remember(textColor) {
                AndroidColor.argb(
                    (textColor.alpha * 255).roundToInt(),
                    (textColor.red * 255).roundToInt(),
                    (textColor.green * 255).roundToInt(),
                    (textColor.blue * 255).roundToInt()
                )
            }
            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .wrapContentHeight()
                    .heightIn(min = with(density) { (28f * zoom).coerceAtLeast(18f).toDp() }),
                factory = { ctx ->
                    EditText(ctx).apply {
                        background = null
                        setPadding(0, 0, 0, 0)
                        setTextColor(textColorInt)
                        setHintTextColor(AndroidColor.argb(120, 100, 116, 139))
                        hint = "Type or write with S-Pen…"
                        setTextSize(TypedValue.COMPLEX_UNIT_PX, (baseFontPx * zoom).coerceIn(10f, 120f))
                        setLineSpacing(0f, 1.35f)
                        gravity = when (box.textAlign) {
                            "center" -> Gravity.CENTER_HORIZONTAL or Gravity.TOP
                            "right" -> Gravity.END or Gravity.TOP
                            else -> Gravity.START or Gravity.TOP
                        }
                        setText(RichTextSpannableBridge.htmlToSpannable(box.innerHtml))
                        setSelection(text?.length ?: 0)
                        addTextChangedListener(object : TextWatcher {
                            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                            override fun afterTextChanged(s: Editable?) {
                                if (s != null) {
                                    onHtmlChange(RichTextSpannableBridge.spannableToHtml(s))
                                }
                            }
                        })
                        controller.editText = this
                        controller.onHtmlMutated = onHtmlChange
                        post {
                            requestFocus()
                            val imm = ctx.getSystemService(InputMethodManager::class.java)
                            imm?.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
                        }
                    }
                },
                update = { et ->
                    et.setTextColor(textColorInt)
                    et.setTextSize(TypedValue.COMPLEX_UNIT_PX, (baseFontPx * zoom).coerceIn(10f, 120f))
                    et.gravity = when (box.textAlign) {
                        "center" -> Gravity.CENTER_HORIZONTAL or Gravity.TOP
                        "right" -> Gravity.END or Gravity.TOP
                        else -> Gravity.START or Gravity.TOP
                    }
                    controller.editText = et
                    controller.onHtmlMutated = onHtmlChange
                }
            )
        } else {
            val annotated = remember(box.innerHtml) {
                RichTextSpannableBridge.htmlToAnnotatedString(box.innerHtml)
            }
            val align = when (box.textAlign) {
                "center" -> TextAlign.Center
                "right" -> TextAlign.End
                "justify" -> TextAlign.Justify
                else -> TextAlign.Start
            }
            Text(
                text = if (annotated.text.isBlank()) AnnotatedString("Text box") else annotated,
                color = if (annotated.text.isBlank()) palette.uiMuted.copy(alpha = 0.65f) else textColor,
                fontSize = with(density) { (baseFontPx * zoom).coerceAtLeast(6f).toSp() },
                lineHeight = with(density) { (lineHeightPx * zoom).coerceAtLeast(9f).toSp() },
                textAlign = align,
                softWrap = true,
                overflow = TextOverflow.Visible
            )
        }
    }
}

@Composable
private fun PictureItemView(
    picture: PictureObject,
    zoom: Float,
    isSelected: Boolean,
    imageStore: AuraImageStore,
    onAspectHeightKnown: (Double) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalAuraPalette.current
    var bitmap by remember(picture.src) { mutableStateOf<Bitmap?>(imageStore.getCached(picture.src)) }

    LaunchedEffect(picture.src) {
        if (bitmap == null) {
            bitmap = imageStore.loadBitmap(picture.src)
        }
    }

    LaunchedEffect(bitmap, picture.width) {
        val b = bitmap ?: return@LaunchedEffect
        if (b.width > 0 && b.height > 0) {
            val aspectH = picture.width * (b.height.toDouble() / b.width.toDouble())
            onAspectHeightKnown(aspectH)
        }
    }

    val shape = RoundedCornerShape(6.dp)
    val density = LocalDensity.current
    val heightDp = with(density) { (picture.height.toFloat() * zoom).coerceAtLeast(24f).toDp() }

    Box(
        modifier = modifier
            .height(heightDp)
            .clip(shape)
            .border(
                width = if (isSelected) 1.5.dp else 0.dp,
                color = if (isSelected) palette.uiAccent else Color.Transparent,
                shape = shape
            )
            .background(palette.surfaceSolid.copy(alpha = 0.25f)),
        contentAlignment = Alignment.Center
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = picture.alt.ifBlank { "Note picture" },
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text("Loading image…", style = MaterialTheme.typography.labelSmall, color = palette.uiMuted)
        }
    }
}

@Composable
private fun TablePlaceholderView(
    obj: RawPositionedHtmlObject,
    isSelected: Boolean,
    modifier: Modifier = Modifier
) {
    val palette = LocalAuraPalette.current
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(palette.surfaceSolid.copy(alpha = 0.86f))
            .border(
                width = if (isSelected) 1.5.dp else 1.dp,
                color = if (isSelected) palette.uiAccent else palette.uiLine,
                shape = shape
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(Icons.Rounded.GridOn, contentDescription = null, tint = palette.uiAccent, modifier = Modifier.size(18.dp))
        Column {
            Text(obj.previewSummary.ifBlank { "Spreadsheet Table" }, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = palette.uiText)
            Text("Preserved losslessly (native editing in M4)", style = MaterialTheme.typography.labelSmall, color = palette.uiMuted)
        }
    }
}

@Composable
private fun SelectionTransformChrome(
    bounds: PageBounds,
    neighbors: List<PageBounds>,
    camera: PageCamera,
    liveTransform: InkTransform?,
    singleSelectedObject: PageObject?,
    onPreviewTransform: (InkTransform?) -> Unit,
    onCommitTransform: (InkTransform) -> Unit,
    onLiveTextBoxWidth: (id: String, width: Double?) -> Unit,
    onCommitTextBoxWidth: (id: String, width: Double) -> Unit,
    onDoubleTapObject: (PageObject) -> Unit
) {
    val density = LocalDensity.current
    val scale = liveTransform?.scale ?: 1.0
    val rotRad = liveTransform?.rotationRad ?: 0.0

    val effTopLeft = if (liveTransform != null) {
        SelectionAndArrowsMath.transformPoint(PagePoint(bounds.x, bounds.y), liveTransform)
    } else {
        PagePoint(bounds.x, bounds.y)
    }
    val dispW = bounds.width * scale
    val dispH = bounds.height * scale

    val screenLeft = camera.panX + effTopLeft.x.toFloat() * camera.zoom
    val screenTop = camera.panY + effTopLeft.y.toFloat() * camera.zoom
    val screenW = (dispW.toFloat() * camera.zoom).coerceAtLeast(24f)
    val screenH = (dispH.toFloat() * camera.zoom).coerceAtLeast(24f)

    // Track time of initial selection so a quick 2nd tap right after selecting triggers double-tap edit
    val selectedAtMs = remember(singleSelectedObject?.id) { SystemClock.uptimeMillis() }
    var lastBodyTapMs by remember(singleSelectedObject?.id) { mutableLongStateOf(selectedAtMs) }

    val latestBounds = rememberUpdatedState(bounds)
    val latestCamera = rememberUpdatedState(camera)
    val latestNeighbors = rememberUpdatedState(neighbors)
    val latestSingleObj = rememberUpdatedState(singleSelectedObject)
    val latestPreview = rememberUpdatedState(onPreviewTransform)
    val latestCommit = rememberUpdatedState(onCommitTransform)
    val latestDoubleTap = rememberUpdatedState(onDoubleTapObject)

    var bodyCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

    // Draggable body box for moving selection (root-space tracking = zero jitter!) + double-tap to edit
    Box(
        modifier = Modifier
            .offset { IntOffset(screenLeft.roundToInt(), screenTop.roundToInt()) }
            .width(with(density) { screenW.toDp() })
            .height(with(density) { screenH.toDp() })
            .onGloballyPositioned { bodyCoords = it }
            .pointerInput(singleSelectedObject?.id) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val startRoot = bodyCoords?.localToRoot(down.position) ?: return@awaitEachGesture
                    val startBounds = latestBounds.value
                    var dragged = false
                    var lastSnapped = PagePoint(0.0, 0.0)
                    val touchSlop = 12f
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            change.consume()
                            break
                        }
                        val curRoot = bodyCoords?.localToRoot(change.position) ?: continue
                        val dxScreen = curRoot.x - startRoot.x
                        val dyScreen = curRoot.y - startRoot.y
                        if (!dragged && hypot(dxScreen, dyScreen) >= touchSlop) {
                            dragged = true
                        }
                        if (dragged) {
                            change.consume()
                            val zoom = latestCamera.value.zoom.coerceAtLeast(0.1f)
                            val rawDelta = PagePoint((dxScreen / zoom).toDouble(), (dyScreen / zoom).toDouble())
                            lastSnapped = SelectionAndArrowsMath.snapObjectMove(
                                startBounds,
                                rawDelta,
                                latestNeighbors.value
                            )
                            latestPreview.value(
                                InkTransform(
                                    dx = lastSnapped.x,
                                    dy = lastSnapped.y,
                                    centerX = startBounds.centerX,
                                    centerY = startBounds.centerY
                                )
                            )
                        }
                    }
                    if (dragged) {
                        latestCommit.value(
                            InkTransform(
                                dx = lastSnapped.x,
                                dy = lastSnapped.y,
                                centerX = startBounds.centerX,
                                centerY = startBounds.centerY
                            )
                        )
                    } else {
                        val now = SystemClock.uptimeMillis()
                        val obj = latestSingleObj.value
                        if (obj != null && (now - lastBodyTapMs) <= 450L) {
                            lastBodyTapMs = 0L
                            latestDoubleTap.value(obj)
                        } else {
                            lastBodyTapMs = now
                        }
                    }
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(
                color = Color(0xFF7C3AED),
                topLeft = Offset.Zero,
                size = Size(size.width, size.height),
                style = ComposeStroke(
                    width = 2.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
                )
            )
        }
    }

    val centerScreenX = screenLeft + screenW * 0.5f
    val centerScreenY = screenTop + screenH * 0.5f

    // 4 Opposite-Corner Anchored Uniform Scale Handles (48dp touch hit box)
    val corners = listOf(
        Pair(screenLeft, screenTop),
        Pair(screenLeft + screenW, screenTop),
        Pair(screenLeft, screenTop + screenH),
        Pair(screenLeft + screenW, screenTop + screenH)
    )
    corners.forEachIndexed { idx, (cx, cy) ->
        CornerScaleHandle(
            cornerIndex = idx,
            screenX = cx,
            screenY = cy,
            bounds = bounds,
            camera = camera,
            useScaleIcon = false,
            onPreviewTransform = onPreviewTransform,
            onCommitTransform = onCommitTransform
        )
    }

    // Top Rotate Handle (48dp touch hit box + root-space angle tracking)
    val rotHitSize = 48.dp
    val rotHitHalfPx = with(density) { (rotHitSize / 2).toPx() }
    val rotHandleY = screenTop - with(density) { 32.dp.toPx() }
    var rotCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

    Box(
        modifier = Modifier
            .offset { IntOffset((centerScreenX - rotHitHalfPx).roundToInt(), (rotHandleY - rotHitHalfPx).roundToInt()) }
            .size(rotHitSize)
            .onGloballyPositioned { rotCoords = it }
            .semantics { contentDescription = "Rotate selection" }
            .pointerInput(bounds.x, bounds.y, bounds.width, bounds.height) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val startRoot = rotCoords?.localToRoot(down.position) ?: return@awaitEachGesture
                    val startBounds = latestBounds.value
                    val cam = latestCamera.value
                    // Compute selection center in root coordinates using the handle's known screen offset
                    val centerRootX = startRoot.x + (centerScreenX - (centerScreenX - rotHitHalfPx + down.position.x))
                    val centerRootY = startRoot.y + (centerScreenY - (rotHandleY - rotHitHalfPx + down.position.y))
                    val startAngle = atan2(startRoot.y - centerRootY, startRoot.x - centerRootX)
                    var activeRot = 0.0
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            change.consume()
                            break
                        }
                        change.consume()
                        val curRoot = rotCoords?.localToRoot(change.position) ?: continue
                        val curAngle = atan2(curRoot.y - centerRootY, curRoot.x - centerRootX)
                        activeRot = (curAngle - startAngle).toDouble()
                        latestPreview.value(
                            InkTransform(
                                rotationRad = activeRot,
                                centerX = startBounds.centerX,
                                centerY = startBounds.centerY
                            )
                        )
                    }
                    latestCommit.value(
                        InkTransform(
                            rotationRad = activeRot,
                            centerX = startBounds.centerX,
                            centerY = startBounds.centerY
                        )
                    )
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(Color(0xFF7C3AED))
                .border(2.dp, Color.White, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.AutoMirrored.Rounded.RotateRight, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
        }
    }

    // Right-edge Text Wrap (width reflow) handle for single selected TextBox
    val singleTextBox = singleSelectedObject as? TextBoxObject
    if (singleTextBox != null) {
        TextWrapWidthHandle(
            box = singleTextBox,
            screenX = screenLeft + screenW,
            screenY = centerScreenY,
            camera = camera,
            onLiveWidth = { w -> onLiveTextBoxWidth(singleTextBox.id, w) },
            onCommitWidth = { w -> onCommitTextBoxWidth(singleTextBox.id, w) }
        )
    }

    if (kotlin.math.abs(rotRad) > 0.01) {
        val deg = Math.toDegrees(rotRad).roundToInt()
        Box(
            modifier = Modifier
                .offset { IntOffset((centerScreenX + 24f).roundToInt(), (rotHandleY - 12f).roundToInt()) }
                .clip(RoundedCornerShape(9999.dp))
                .background(Color(0xFF7C3AED))
                .padding(horizontal = 8.dp, vertical = 2.dp)
        ) {
            Text("${deg}°", color = Color.White, style = MaterialTheme.typography.labelSmall)
        }
    }
}

/**
 * Opposite-corner anchored scale handle matching Web App `InkCanvas.tsx` (`beginTransform('resize', corner)`).
 * Uses root-space pointer tracking so moving the handle on screen never causes feedback jitter.
 */
@Composable
private fun CornerScaleHandle(
    cornerIndex: Int, // 0=NW, 1=NE, 2=SW, 3=SE
    screenX: Float,
    screenY: Float,
    bounds: PageBounds,
    camera: PageCamera,
    useScaleIcon: Boolean,
    onPreviewTransform: (InkTransform?) -> Unit,
    onCommitTransform: (InkTransform) -> Unit
) {
    val density = LocalDensity.current
    val hitSize = 48.dp
    val hitHalfPx = with(density) { (hitSize / 2).toPx() }
    val latestBounds = rememberUpdatedState(bounds)
    val latestCamera = rememberUpdatedState(camera)
    val latestPreview = rememberUpdatedState(onPreviewTransform)
    val latestCommit = rememberUpdatedState(onCommitTransform)
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }

    Box(
        modifier = Modifier
            .offset { IntOffset((screenX - hitHalfPx).roundToInt(), (screenY - hitHalfPx).roundToInt()) }
            .size(hitSize)
            .onGloballyPositioned { coords = it }
            .semantics { contentDescription = "Resize selection corner ${cornerIndex + 1}" }
            .pointerInput(cornerIndex) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val startRoot = coords?.localToRoot(down.position) ?: return@awaitEachGesture
                    val b = latestBounds.value
                    val startZoom = latestCamera.value.zoom.coerceAtLeast(0.1f)
                    val anchorX = if (cornerIndex == 0 || cornerIndex == 2) b.right else b.x
                    val anchorY = if (cornerIndex == 0 || cornerIndex == 1) b.bottom else b.y
                    val startCornerX = if (cornerIndex == 0 || cornerIndex == 2) b.x else b.right
                    val startCornerY = if (cornerIndex == 0 || cornerIndex == 1) b.y else b.bottom
                    val axisX = startCornerX - anchorX
                    val axisY = startCornerY - anchorY
                    val axisLenSq = axisX * axisX + axisY * axisY
                    var activeScale = 1.0

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            change.consume()
                            break
                        }
                        change.consume()
                        val curRoot = coords?.localToRoot(change.position) ?: continue
                        val dxPage = (curRoot.x - startRoot.x) / startZoom.toDouble()
                        val dyPage = (curRoot.y - startRoot.y) / startZoom.toDouble()
                        val curCornerX = startCornerX + dxPage
                        val curCornerY = startCornerY + dyPage
                        val projected = (curCornerX - anchorX) * axisX + (curCornerY - anchorY) * axisY
                        activeScale = if (axisLenSq < 1.0) {
                            1.0
                        } else {
                            (projected / axisLenSq).coerceIn(0.25, 6.0)
                        }
                        latestPreview.value(
                            InkTransform(
                                scale = activeScale,
                                centerX = anchorX,
                                centerY = anchorY
                            )
                        )
                    }
                    latestCommit.value(
                        InkTransform(
                            scale = activeScale,
                            centerX = anchorX,
                            centerY = anchorY
                        )
                    )
                }
            },
        contentAlignment = Alignment.Center
    ) {
        if (useScaleIcon) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF7C3AED))
                    .border(2.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.OpenInFull, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
            }
        } else {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.White)
                    .border(2.dp, Color(0xFF7C3AED), RoundedCornerShape(6.dp)),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(RoundedCornerShape(1.5.dp))
                        .background(Color(0xB37C3AED))
                )
            }
        }
    }
}

/**
 * Right-edge violet pill handle (`TextWidthHandle` in Web App) that resizes a [TextBoxObject]'s
 * width so its text rewraps cleanly without changing font scale. Accounts for box scale & rotation
 * and uses root-space tracking for jitter-free 120Hz reflow.
 */
@Composable
private fun TextWrapWidthHandle(
    box: TextBoxObject,
    screenX: Float,
    screenY: Float,
    camera: PageCamera,
    onLiveWidth: (Double?) -> Unit,
    onCommitWidth: (Double) -> Unit
) {
    val density = LocalDensity.current
    val hitSize = 48.dp
    val hitHalfPx = with(density) { (hitSize / 2).toPx() }
    val latestBox = rememberUpdatedState(box)
    val latestCamera = rememberUpdatedState(camera)
    val latestLive = rememberUpdatedState(onLiveWidth)
    val latestCommit = rememberUpdatedState(onCommitWidth)
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }

    Box(
        modifier = Modifier
            .offset { IntOffset((screenX - hitHalfPx).roundToInt(), (screenY - hitHalfPx).roundToInt()) }
            .size(hitSize)
            .onGloballyPositioned { coords = it }
            .semantics { contentDescription = "Resize text box width" }
            .pointerInput(box.id) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val startRoot = coords?.localToRoot(down.position) ?: return@awaitEachGesture
                    val startBox = latestBox.value
                    val startW = startBox.width
                    val scale = startBox.scale.coerceAtLeast(0.1)
                    val zoom = latestCamera.value.zoom.coerceAtLeast(0.1f).toDouble()
                    val rad = Math.toRadians(startBox.rotationDeg)
                    val cosA = cos(rad)
                    val sinA = sin(rad)
                    var curW = startW

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            change.consume()
                            break
                        }
                        change.consume()
                        val curRoot = coords?.localToRoot(change.position) ?: continue
                        val dxPage = (curRoot.x - startRoot.x) / zoom
                        val dyPage = (curRoot.y - startRoot.y) / zoom
                        // Project drag onto the text box's local horizontal axis
                        val localDx = (dxPage * cosA + dyPage * sinA) / scale
                        curW = (startW + localDx).coerceIn(64.0, 2400.0)
                        latestLive.value(curW)
                    }
                    latestCommit.value(curW)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(10.dp)
                .height(30.dp)
                .clip(RoundedCornerShape(9999.dp))
                .background(Color(0xFF7C3AED))
                .border(2.dp, Color.White, RoundedCornerShape(9999.dp))
        )
    }
}

@Composable
private fun ArrowHandlesOverlay(
    arrow: NoteArrow,
    targets: List<ArrowTarget>,
    camera: PageCamera,
    onUpdateArrow: (NoteArrow) -> Unit
) {
    val density = LocalDensity.current
    val geom = remember(arrow, targets) { SelectionAndArrowsMath.arrowGeometry(arrow, targets) }
    val handleSize = 28.dp
    val halfPx = with(density) { (handleSize / 2).toPx() }

    // Tail handle (snaps to object edges within 16px)
    ArrowControlDot(
        screenX = camera.panX + geom.start.x.toFloat() * camera.zoom,
        screenY = camera.panY + geom.start.y.toFloat() * camera.zoom,
        halfPx = halfPx,
        handleSize = handleSize,
        fill = Color.White,
        border = Color(0xFF7C3AED),
        label = "Move arrow start",
        camera = camera,
        onPageDragged = { pagePt ->
            val snap = SelectionAndArrowsMath.snapArrowPoint(pagePt, targets)
            onUpdateArrow(
                arrow.copy(
                    start = ArrowPoint(snap.point.x, snap.point.y),
                    startAnchor = snap.anchor
                )
            )
        }
    )

    // Head handle (snaps to object edges within 16px)
    ArrowControlDot(
        screenX = camera.panX + geom.end.x.toFloat() * camera.zoom,
        screenY = camera.panY + geom.end.y.toFloat() * camera.zoom,
        halfPx = halfPx,
        handleSize = handleSize,
        fill = Color(0xFF7C3AED),
        border = Color.White,
        label = "Move arrow end",
        camera = camera,
        onPageDragged = { pagePt ->
            val snap = SelectionAndArrowsMath.snapArrowPoint(pagePt, targets)
            onUpdateArrow(
                arrow.copy(
                    end = ArrowPoint(snap.point.x, snap.point.y),
                    endAnchor = snap.anchor
                )
            )
        }
    )

    // Bend handle for curved arrows
    if (arrow.kind == ArrowKind.CURVED) {
        ArrowControlDot(
            screenX = camera.panX + geom.control.x.toFloat() * camera.zoom,
            screenY = camera.panY + geom.control.y.toFloat() * camera.zoom,
            halfPx = halfPx,
            handleSize = handleSize,
            fill = Color(0xFFF59E0B),
            border = Color.White,
            label = "Bend curved arrow",
            camera = camera,
            onPageDragged = { pagePt ->
                onUpdateArrow(arrow.copy(bend = ArrowPoint(pagePt.x, pagePt.y)))
            }
        )
    }
}

@Composable
private fun ArrowControlDot(
    screenX: Float,
    screenY: Float,
    halfPx: Float,
    handleSize: androidx.compose.ui.unit.Dp,
    fill: Color,
    border: Color,
    label: String,
    camera: PageCamera,
    onPageDragged: (PagePoint) -> Unit
) {
    var curX by remember(screenX) { mutableFloatStateOf(screenX) }
    var curY by remember(screenY) { mutableFloatStateOf(screenY) }
    Box(
        modifier = Modifier
            .offset { IntOffset((screenX - halfPx).roundToInt(), (screenY - halfPx).roundToInt()) }
            .size(handleSize)
            .clip(CircleShape)
            .background(fill)
            .border(2.5.dp, border, CircleShape)
            .semantics { contentDescription = label }
            .pointerInput(camera, label) {
                detectDragGestures(
                    onDragStart = {
                        curX = screenX
                        curY = screenY
                    },
                    onDrag = { change, amount ->
                        change.consume()
                        curX += amount.x
                        curY += amount.y
                        onPageDragged(
                            PagePoint(
                                camera.screenToPageX(curX).toDouble(),
                                camera.screenToPageY(curY).toDouble()
                            )
                        )
                    }
                )
            }
    )
}

@Composable
private fun ObjectActionBar(
    modifier: Modifier = Modifier,
    singleTextBox: TextBoxObject?,
    singlePicture: PictureObject?,
    singleTable: NoteTableObject?,
    selectedArrow: NoteArrow?,
    selectedCount: Int,
    hasSelectedStrokes: Boolean,
    canGroupStrokes: Boolean,
    isGrouped: Boolean,
    onEditTextBox: (String) -> Unit,
    onEditTable: (String) -> Unit,
    onRotatePicture90: (String) -> Unit,
    onToggleGroupStrokes: () -> Unit,
    onRecolorInk: (String) -> Unit,
    onUpdateArrow: (NoteArrow) -> Unit,
    onStepLayer: (String) -> Unit,
    onDelete: () -> Unit
) {
    val palette = LocalAuraPalette.current
    val typeLabel = when {
        selectedCount > 1 -> "$selectedCount items"
        singleTable != null -> "Table"
        singleTextBox != null -> "Text"
        singlePicture != null -> "Image"
        selectedArrow != null -> "Arrow"
        hasSelectedStrokes -> "Ink"
        else -> "Object"
    }
    LiquidGlassSurface(
        modifier = modifier,
        shape = RoundedCornerShape(9999.dp),
        thick = true,
        elevation = 14.dp
    ) {
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = typeLabel,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = palette.uiMuted,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            if (singleTextBox != null) {
                ActionBarPill("Edit", Icons.Rounded.Edit) { onEditTextBox(singleTextBox.id) }
            }
            if (singleTable != null) {
                ActionBarPill("Edit table", Icons.Rounded.Edit) { onEditTable(singleTable.id) }
            }
            if (singlePicture != null) {
                ActionBarPill("Rotate 90°", Icons.AutoMirrored.Rounded.RotateRight) { onRotatePicture90(singlePicture.id) }
            }
            if (canGroupStrokes) {
                ActionBarPill(
                    if (isGrouped) "Ungroup" else "Group",
                    Icons.Rounded.GroupWork
                ) { onToggleGroupStrokes() }
            }
            if (selectedArrow != null) {
                ActionBarPill(
                    if (selectedArrow.kind == ArrowKind.CURVED) "Straight" else "Curved",
                    if (selectedArrow.kind == ArrowKind.CURVED) Icons.AutoMirrored.Rounded.TrendingFlat else Icons.Rounded.Timeline
                ) {
                    val nextKind = if (selectedArrow.kind == ArrowKind.CURVED) ArrowKind.STRAIGHT else ArrowKind.CURVED
                    onUpdateArrow(SelectionAndArrowsMath.withArrowKind(selectedArrow, nextKind))
                }
                INK_PALETTE.take(5).forEach { sw ->
                    val hex = sw.hex ?: return@forEach
                    val active = selectedArrow.color.equals(hex, true)
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .clickable { onUpdateArrow(selectedArrow.copy(color = hex)) },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(parseComposeColor(hex))
                                .border(if (active) 2.dp else 1.dp, if (active) palette.uiAccent else palette.uiLine, CircleShape)
                        )
                    }
                }
            }
            if (hasSelectedStrokes) {
                INK_PALETTE.take(5).forEach { sw ->
                    val hex = sw.hex ?: return@forEach
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .clickable { onRecolorInk(hex) },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(parseComposeColor(hex))
                                .border(1.dp, palette.uiLine, CircleShape)
                        )
                    }
                }
            }
            VerticalDivider(modifier = Modifier.height(22.dp), color = palette.uiLine)
            ActionBarPill("Front", Icons.Rounded.ArrowUpward) { onStepLayer("front") }
            ActionBarPill("Back", Icons.Rounded.ArrowDownward) { onStepLayer("back") }
            VerticalDivider(modifier = Modifier.height(22.dp), color = palette.uiLine)
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .semantics { contentDescription = "Delete selection" }
                    .clickable(onClick = onDelete),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = palette.danger, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun ActionBarPill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    val palette = LocalAuraPalette.current
    Row(
        modifier = Modifier
            .height(44.dp)
            .clip(RoundedCornerShape(9999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, contentDescription = null, tint = palette.uiText, modifier = Modifier.size(16.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = palette.uiText)
    }
}
