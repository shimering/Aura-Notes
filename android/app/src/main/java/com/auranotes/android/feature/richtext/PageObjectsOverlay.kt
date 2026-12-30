package com.auranotes.android.feature.richtext

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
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
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.auranotes.android.core.model.ArrowKind
import com.auranotes.android.core.model.ArrowPoint
import com.auranotes.android.core.model.NoteArrow
import com.auranotes.android.core.model.PenTool
import com.auranotes.android.core.model.Stroke
import com.auranotes.android.core.ui.components.LiquidGlassSurface
import com.auranotes.android.core.ui.theme.INK_PALETTE
import com.auranotes.android.core.ui.theme.LocalAuraPalette
import com.auranotes.android.core.ui.theme.parseComposeColor
import com.auranotes.android.feature.ink.ArrowTarget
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
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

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

/**
 * Renders positioned rich-text boxes, pictures, M4 table previews, violet selection
 * frame + transform handles, draggable arrow handles, and the floating Object Action Bar
 * directly in page coordinates transformed by [PageCamera].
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
    imageStore: AuraImageStore,
    richTextController: ActiveRichTextController,
    onSelectObject: (String) -> Unit,
    onStartEditingTextBox: (String) -> Unit,
    onUpdateTextBoxHtml: (id: String, html: String) -> Unit,
    onFinishEditingTextBox: () -> Unit,
    onSelectTableCell: (tableId: String, row: Int, col: Int) -> Unit,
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
    val palette = LocalAuraPalette.current
    val ranks = remember(layerOrder) { SelectionAndArrowsMath.layerRanks(layerOrder) }
    val sortedObjects = remember(objects, ranks) {
        objects.sortedBy { obj ->
            val pLayer = (obj as? PictureObject)?.layer
            SelectionAndArrowsMath.objectRank(obj.id, pLayer, ranks)
        }
    }

    // Never intercept stylus/finger touches while actively drawing ink or creating an arrow
    val interactiveObjects = (!activeTool.isDrawingTool && arrowCreateKind == null) ||
        editingTextBoxId != null ||
        activeTableSelection != null
    val textInkColor = remember(isDark, isTablet, pageColor) {
        if (isDark && isTablet && pageColor.isNullOrBlank()) Color(0xFFF3F4F6) else Color(0xFF1E293B)
    }

    val liveTransform = selectionTransform?.takeIf { !it.isIdentity }

    // 1. Render all PageObjects in paper coordinates mapped to screen px via PageCamera.
    // Positioned HTML objects are stored relative to Web's `.editable-note-content`
    // (`editorOrigin`) and scaled/rotated around `transform-origin: top left` (0, 0).
    for (obj in sortedObjects) {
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
                    if (kotlin.math.abs(pageH - obj.height) > 3.0) {
                        onReportObjectSize(obj.id, pageH)
                    }
                }
            }
            .then(
                if (interactiveObjects && !isEditing) {
                    Modifier.pointerInput(obj.id, activeTool) {
                        detectTapGestures(
                            onTap = {
                                if (obj is TextBoxObject && activeTool == PenTool.TEXT) {
                                    onStartEditingTextBox(obj.id)
                                } else {
                                    onSelectObject(obj.id)
                                }
                            },
                            onDoubleTap = {
                                if (obj is TextBoxObject) {
                                    onStartEditingTextBox(obj.id)
                                }
                            }
                        )
                    }
                } else Modifier
            )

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
                    isSelected = isSelected || activeTableSelection?.tableId == obj.id,
                    activeSelection = activeTableSelection,
                    interactive = interactiveObjects,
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

    // 2. Compute unified selection bounds (in paper coordinates) for selected strokes + selected objects
    val selectionBounds: PageBounds? = remember(selectedStrokeIds, selectedObjectIds, strokes, objects, editorOrigin) {
        var acc: PageBounds? = null
        if (selectedStrokeIds.isNotEmpty()) {
            val sb = SelectionAndArrowsMath.getStrokesBounds(strokes.filter { it.id in selectedStrokeIds })
            if (sb != null) acc = sb
        }
        for (obj in objects) {
            if (obj.id !in selectedObjectIds) continue
            val ob = PageBounds(editorOrigin.x + obj.x, editorOrigin.y + obj.y, obj.width * obj.scale, obj.height * obj.scale)
            acc = if (acc == null) ob else SelectionAndArrowsMath.unionBounds(acc, ob)
        }
        acc
    }

    val neighborBounds: List<PageBounds> = remember(selectedObjectIds, objects, editorOrigin) {
        objects.filter { it.id !in selectedObjectIds }.map {
            PageBounds(editorOrigin.x + it.x, editorOrigin.y + it.y, it.width * it.scale, it.height * it.scale)
        }
    }

    // 3. Violet dashed Selection Frame + Move / Resize / Rotate / Reflow Handles (when not actively typing or editing a table cell)
    if (selectionBounds != null && editingTextBoxId == null && activeTableSelection == null) {
        SelectionTransformChrome(
            bounds = selectionBounds,
            neighbors = neighborBounds,
            camera = camera,
            liveTransform = liveTransform,
            singleSelectedTextBox = objects.singleOrNull { it.id in selectedObjectIds } as? TextBoxObject,
            onPreviewTransform = onPreviewSelectionTransform,
            onCommitTransform = onCommitSelectionTransform,
            onResizeTextBoxWidth = onResizeTextBoxWidth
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
        val aboveY = camera.panY + anchorPageY.toFloat() * camera.zoom - with(density) { 92.dp.toPx() }
        val belowY = camera.panY + anchorBottomPageY.toFloat() * camera.zoom + with(density) { 20.dp.toPx() }
        val barScreenX = (camera.panX + anchorPageX.toFloat() * camera.zoom - with(density) { 160.dp.toPx() })
            .roundToInt()
            .coerceAtLeast(with(density) { 16.dp.toPx() }.roundToInt())
        val barScreenY = (if (aboveY >= minTopY) aboveY else belowY).roundToInt()

        val singleObj = objects.singleOrNull { it.id in selectedObjectIds }
        val selectedStrokesList = remember(selectedStrokeIds, strokes) {
            strokes.filter { it.id in selectedStrokeIds }
        }
        val isGrouped = selectedStrokesList.size >= 2 &&
            selectedStrokesList.map { it.groupId }.distinct().size == 1 &&
            selectedStrokesList.first().groupId != null

        ObjectActionBar(
            modifier = Modifier.offset { IntOffset(barScreenX, barScreenY) },
            singleTextBox = singleObj as? TextBoxObject,
            singlePicture = singleObj as? PictureObject,
            selectedArrow = selectedArrow,
            hasSelectedStrokes = selectedStrokesList.isNotEmpty(),
            canGroupStrokes = selectedStrokesList.size >= 2,
            isGrouped = isGrouped,
            onEditTextBox = { id -> onStartEditingTextBox(id) },
            onRotatePicture90 = onRotatePicture90,
            onToggleGroupStrokes = onToggleGroupStrokes,
            onRecolorInk = onRecolorSelectedInk,
            onUpdateArrow = onUpdateArrow,
            onStepLayer = onStepLayer,
            onDelete = onDeleteSelection
        )
    }

    // 6. Done editing floating button when EditText is active
    if (editingTextBoxId != null) {
        val editingBox = objects.firstOrNull { it.id == editingTextBoxId } as? TextBoxObject
        if (editingBox != null) {
            val doneX = (camera.panX + (editingBox.x + editingBox.width).toFloat() * camera.zoom - with(density) { 74.dp.toPx() })
                .roundToInt()
                .coerceAtLeast(24)
            val doneY = (camera.panY + editingBox.y.toFloat() * camera.zoom - with(density) { 46.dp.toPx() })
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
        }
    }

    // 7. Contextual Table Tools Ribbon & Formula Bar (`fx`) when a table cell is active
    val activeTable = remember(activeTableSelection, objects) {
        activeTableSelection?.let { sel ->
            objects.firstOrNull { it.id == sel.tableId } as? NoteTableObject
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
                textAlign = align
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
    singleSelectedTextBox: TextBoxObject?,
    onPreviewTransform: (InkTransform?) -> Unit,
    onCommitTransform: (InkTransform) -> Unit,
    onResizeTextBoxWidth: (id: String, newWidth: Double) -> Unit
) {
    val density = LocalDensity.current
    val dx = liveTransform?.dx ?: 0.0
    val dy = liveTransform?.dy ?: 0.0
    val scale = liveTransform?.scale ?: 1.0
    val rotRad = liveTransform?.rotationRad ?: 0.0

    val dispW = bounds.width * scale
    val dispH = bounds.height * scale
    val dispLeft = bounds.centerX + dx - dispW * 0.5
    val dispTop = bounds.centerY + dy - dispH * 0.5

    val screenLeft = camera.panX + dispLeft.toFloat() * camera.zoom
    val screenTop = camera.panY + dispTop.toFloat() * camera.zoom
    val screenW = (dispW.toFloat() * camera.zoom).coerceAtLeast(24f)
    val screenH = (dispH.toFloat() * camera.zoom).coerceAtLeast(24f)

    var accumDx by remember(bounds) { mutableFloatStateOf(0f) }
    var accumDy by remember(bounds) { mutableFloatStateOf(0f) }

    // Draggable body box for moving selection with edge snapping
    Box(
        modifier = Modifier
            .offset { IntOffset(screenLeft.roundToInt(), screenTop.roundToInt()) }
            .width(with(density) { screenW.toDp() })
            .height(with(density) { screenH.toDp() })
            .pointerInput(bounds, camera, neighbors) {
                detectDragGestures(
                    onDragStart = {
                        accumDx = 0f
                        accumDy = 0f
                    },
                    onDragEnd = {
                        val rawDelta = PagePoint((accumDx / camera.zoom).toDouble(), (accumDy / camera.zoom).toDouble())
                        val snapped = SelectionAndArrowsMath.snapObjectMove(bounds, rawDelta, neighbors)
                        onCommitTransform(
                            InkTransform(
                                dx = snapped.x,
                                dy = snapped.y,
                                centerX = bounds.centerX,
                                centerY = bounds.centerY
                            )
                        )
                    },
                    onDragCancel = { onPreviewTransform(null) },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        accumDx += dragAmount.x
                        accumDy += dragAmount.y
                        val rawDelta = PagePoint((accumDx / camera.zoom).toDouble(), (accumDy / camera.zoom).toDouble())
                        val snapped = SelectionAndArrowsMath.snapObjectMove(bounds, rawDelta, neighbors)
                        onPreviewTransform(
                            InkTransform(
                                dx = snapped.x,
                                dy = snapped.y,
                                centerX = bounds.centerX,
                                centerY = bounds.centerY
                            )
                        )
                    }
                )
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

    val handleSize = 26.dp
    val handleHalfPx = with(density) { (handleSize / 2).toPx() }
    val centerScreenX = screenLeft + screenW * 0.5f
    val centerScreenY = screenTop + screenH * 0.5f

    // 4 Corner uniform scale handles
    val corners = listOf(
        Pair(screenLeft, screenTop),
        Pair(screenLeft + screenW, screenTop),
        Pair(screenLeft, screenTop + screenH),
        Pair(screenLeft + screenW, screenTop + screenH)
    )
    corners.forEachIndexed { idx, (cx, cy) ->
        var dragScale by remember(bounds, idx) { mutableFloatStateOf(1f) }
        var startDist by remember(bounds, idx) { mutableFloatStateOf(1f) }
        var curCornerX by remember(bounds, idx) { mutableFloatStateOf(cx) }
        var curCornerY by remember(bounds, idx) { mutableFloatStateOf(cy) }

        Box(
            modifier = Modifier
                .offset { IntOffset((cx - handleHalfPx).roundToInt(), (cy - handleHalfPx).roundToInt()) }
                .size(handleSize)
                .clip(CircleShape)
                .background(Color.White)
                .border(2.dp, Color(0xFF7C3AED), CircleShape)
                .semantics { contentDescription = "Resize selection corner ${idx + 1}" }
                .pointerInput(bounds, camera) {
                    detectDragGestures(
                        onDragStart = {
                            curCornerX = cx
                            curCornerY = cy
                            startDist = max(12f, hypot(cx - centerScreenX, cy - centerScreenY))
                            dragScale = 1f
                        },
                        onDragEnd = {
                            onCommitTransform(
                                InkTransform(
                                    scale = dragScale.toDouble().coerceIn(0.25, 6.0),
                                    centerX = bounds.centerX,
                                    centerY = bounds.centerY
                                )
                            )
                        },
                        onDragCancel = { onPreviewTransform(null) },
                        onDrag = { change, amount ->
                            change.consume()
                            curCornerX += amount.x
                            curCornerY += amount.y
                            val curDist = max(8f, hypot(curCornerX - centerScreenX, curCornerY - centerScreenY))
                            dragScale = (curDist / startDist).coerceIn(0.25f, 6f)
                            onPreviewTransform(
                                InkTransform(
                                    scale = dragScale.toDouble(),
                                    centerX = bounds.centerX,
                                    centerY = bounds.centerY
                                )
                            )
                        }
                    )
                }
        )
    }

    // Top Rotate Handle
    val rotHandleY = screenTop - with(density) { 28.dp.toPx() }
    var curRotX by remember(bounds) { mutableFloatStateOf(centerScreenX) }
    var curRotY by remember(bounds) { mutableFloatStateOf(rotHandleY) }
    var startAngle by remember(bounds) { mutableFloatStateOf(0f) }
    var activeRotRad by remember(bounds) { mutableFloatStateOf(0f) }

    Box(
        modifier = Modifier
            .offset { IntOffset((centerScreenX - handleHalfPx).roundToInt(), (rotHandleY - handleHalfPx).roundToInt()) }
            .size(handleSize)
            .clip(CircleShape)
            .background(Color(0xFF7C3AED))
            .border(2.dp, Color.White, CircleShape)
            .semantics { contentDescription = "Rotate selection" }
            .pointerInput(bounds, camera) {
                detectDragGestures(
                    onDragStart = {
                        curRotX = centerScreenX
                        curRotY = rotHandleY
                        startAngle = atan2(curRotY - centerScreenY, curRotX - centerScreenX)
                        activeRotRad = 0f
                    },
                    onDragEnd = {
                        onCommitTransform(
                            InkTransform(
                                rotationRad = activeRotRad.toDouble(),
                                centerX = bounds.centerX,
                                centerY = bounds.centerY
                            )
                        )
                    },
                    onDragCancel = { onPreviewTransform(null) },
                    onDrag = { change, amount ->
                        change.consume()
                        curRotX += amount.x
                        curRotY += amount.y
                        val angle = atan2(curRotY - centerScreenY, curRotX - centerScreenX)
                        activeRotRad = angle - startAngle
                        onPreviewTransform(
                            InkTransform(
                                rotationRad = activeRotRad.toDouble(),
                                centerX = bounds.centerX,
                                centerY = bounds.centerY
                            )
                        )
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.AutoMirrored.Rounded.RotateRight, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
    }

    // Right-edge width reflow handle for single selected TextBox
    if (singleSelectedTextBox != null) {
        var reflowW by remember(singleSelectedTextBox.id, singleSelectedTextBox.width) {
            mutableFloatStateOf(singleSelectedTextBox.width.toFloat())
        }
        Box(
            modifier = Modifier
                .offset {
                    IntOffset(
                        (screenLeft + screenW - with(density) { 8.dp.toPx() }).roundToInt(),
                        (centerScreenY - with(density) { 18.dp.toPx() }).roundToInt()
                    )
                }
                .width(16.dp)
                .height(36.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.White)
                .border(2.dp, Color(0xFF7C3AED), RoundedCornerShape(8.dp))
                .semantics { contentDescription = "Reflow text box width" }
                .pointerInput(singleSelectedTextBox.id, camera.zoom) {
                    detectDragGestures(
                        onDrag = { change, amount ->
                            change.consume()
                            reflowW = (reflowW + amount.x / camera.zoom).coerceIn(80f, 1600f)
                            onResizeTextBoxWidth(singleSelectedTextBox.id, reflowW.toDouble())
                        }
                    )
                }
        )
    }

    if (kotlin.math.abs(rotRad) > 0.01) {
        val deg = Math.toDegrees(rotRad).roundToInt()
        Box(
            modifier = Modifier
                .offset { IntOffset((centerScreenX + 20f).roundToInt(), (rotHandleY - 12f).roundToInt()) }
                .clip(RoundedCornerShape(9999.dp))
                .background(Color(0xFF7C3AED))
                .padding(horizontal = 8.dp, vertical = 2.dp)
        ) {
            Text("${deg}°", color = Color.White, style = MaterialTheme.typography.labelSmall)
        }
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
    selectedArrow: NoteArrow?,
    hasSelectedStrokes: Boolean,
    canGroupStrokes: Boolean,
    isGrouped: Boolean,
    onEditTextBox: (String) -> Unit,
    onRotatePicture90: (String) -> Unit,
    onToggleGroupStrokes: () -> Unit,
    onRecolorInk: (String) -> Unit,
    onUpdateArrow: (NoteArrow) -> Unit,
    onStepLayer: (String) -> Unit,
    onDelete: () -> Unit
) {
    val palette = LocalAuraPalette.current
    LiquidGlassSurface(
        modifier = modifier,
        shape = RoundedCornerShape(9999.dp),
        thick = true,
        elevation = 14.dp
    ) {
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (singleTextBox != null) {
                ActionBarPill("Edit", Icons.Rounded.Edit) { onEditTextBox(singleTextBox.id) }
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
