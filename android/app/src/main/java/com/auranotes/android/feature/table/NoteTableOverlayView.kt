package com.auranotes.android.feature.table

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.CallMerge
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FormatBold
import androidx.compose.material.icons.rounded.Functions
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auranotes.android.core.ui.components.LiquidGlassSurface
import com.auranotes.android.core.ui.theme.LocalAuraPalette
import com.auranotes.android.core.ui.theme.parseComposeColor

private val TABLE_FILL_SWATCHES = listOf(
    null to "Clear",
    "#ede9fe" to "Lavender",
    "#dbeafe" to "Sky",
    "#dcfce7" to "Mint",
    "#fef9c3" to "Butter",
    "#fee2e2" to "Rose"
)

/**
 * Native Jetpack Compose spreadsheet grid renderer for [NoteTableObject].
 * Displays Excel-style column (`A`, `B`, `C`) and row (`1`, `2`, `3`) headers when active,
 * supports merged `rowSpan`/`colSpan` cells, formula badges, multi-cell range selection,
 * and direct inline editing.
 */
@Composable
fun NoteTableView(
    table: NoteTableObject,
    zoom: Float,
    isDark: Boolean,
    isSelected: Boolean,
    activeSelection: TableCellSelection?,
    interactive: Boolean,
    onSelectCell: (row: Int, col: Int, extendRange: Boolean) -> Unit,
    onCommitCellInput: (row: Int, col: Int, value: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val palette = LocalAuraPalette.current
    val isEditingCells = activeSelection?.tableId == table.id
    val showAxes = isEditingCells
    val axisColW = if (showAxes) 24.0 else 0.0
    val axisRowH = if (showAxes) 22.0 else 0.0

    val borderColor = if (isDark) Color(0xFF475569) else Color(0xFFCBD5E1)
    val headerBg = if (isDark) Color(0xFF282436) else Color(0xFFF3F0FA)
    val cellBgDefault = if (isDark) Color(0xFF1D1B26) else Color(0xFFFFFFFF)
    val textColorDefault = if (isDark) Color(0xFFF1F5F9) else Color(0xFF1E293B)

    val totalPageW = table.colWidths.sum() + axisColW
    val totalPageH = table.rowHeights.sum() + axisRowH
    val widthDp = with(density) { (totalPageW.toFloat() * zoom).toDp() }
    val heightDp = with(density) { (totalPageH.toFloat() * zoom).toDp() }

    val colLefts = remember(table.colWidths) {
        val acc = DoubleArray(table.colCount + 1)
        for (i in table.colWidths.indices) acc[i + 1] = acc[i] + table.colWidths[i]
        acc
    }
    val rowTops = remember(table.rowHeights) {
        val acc = DoubleArray(table.rowCount + 1)
        for (i in table.rowHeights.indices) acc[i + 1] = acc[i] + table.rowHeights[i]
        acc
    }

    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier = modifier
            .width(widthDp)
            .height(heightDp)
            .clip(shape)
            .background(cellBgDefault)
            .border(
                width = if (isSelected) 1.5.dp else 1.dp,
                color = if (isSelected) palette.uiAccent else borderColor,
                shape = shape
            )
    ) {
        // Optional Excel-style A/B/C and 1/2/3 axis headers when active
        if (showAxes) {
            val cornerW = with(density) { (axisColW.toFloat() * zoom).toDp() }
            val cornerH = with(density) { (axisRowH.toFloat() * zoom).toDp() }
            Box(
                modifier = Modifier
                    .width(cornerW)
                    .height(cornerH)
                    .background(headerBg)
                    .border(0.5.dp, borderColor)
            )
            // Column headers A, B, C...
            for (c in 0 until table.colCount) {
                val xDp = with(density) { ((axisColW + colLefts[c]).toFloat() * zoom).toDp() }
                val wDp = with(density) { (table.colWidths[c].toFloat() * zoom).toDp() }
                val colActive = activeSelection?.tableId == table.id && c in activeSelection.left..activeSelection.right
                Box(
                    modifier = Modifier
                        .padding(start = xDp)
                        .width(wDp)
                        .height(cornerH)
                        .background(if (colActive) palette.uiActive else headerBg)
                        .border(0.5.dp, borderColor)
                        .then(if (interactive) Modifier.clickable { onSelectCell(0, c, false) } else Modifier),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = NoteTableEngine.columnName(c),
                        fontSize = with(density) { (11f * zoom).coerceAtLeast(8f).toSp() },
                        fontWeight = FontWeight.SemiBold,
                        color = if (colActive) palette.uiAccent else palette.uiMuted
                    )
                }
            }
            // Row headers 1, 2, 3...
            for (r in 0 until table.rowCount) {
                val yDp = with(density) { ((axisRowH + rowTops[r]).toFloat() * zoom).toDp() }
                val hDp = with(density) { (table.rowHeights[r].toFloat() * zoom).toDp() }
                val rowActive = activeSelection?.tableId == table.id && r in activeSelection.top..activeSelection.bottom
                Box(
                    modifier = Modifier
                        .padding(top = yDp)
                        .width(cornerW)
                        .height(hDp)
                        .background(if (rowActive) palette.uiActive else headerBg)
                        .border(0.5.dp, borderColor)
                        .then(if (interactive) Modifier.clickable { onSelectCell(r, 0, false) } else Modifier),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "${r + 1}",
                        fontSize = with(density) { (11f * zoom).coerceAtLeast(8f).toSp() },
                        fontWeight = FontWeight.SemiBold,
                        color = if (rowActive) palette.uiAccent else palette.uiMuted
                    )
                }
            }
        }

        // Render each unique cell once at its exact spanned bounding rect
        val rendered = HashSet<String>()
        for (r in 0 until table.rowCount) {
            for (c in 0 until table.colCount) {
                val cell = table.grid[r][c]
                if (!rendered.add(cell.id)) continue

                val cEnd = (c + cell.colSpan).coerceAtMost(table.colCount)
                val rEnd = (r + cell.rowSpan).coerceAtMost(table.rowCount)
                val cellX = axisColW + colLefts[c]
                val cellY = axisRowH + rowTops[r]
                val cellW = colLefts[cEnd] - colLefts[c]
                val cellH = rowTops[rEnd] - rowTops[r]

                val xDp = with(density) { (cellX.toFloat() * zoom).toDp() }
                val yDp = with(density) { (cellY.toFloat() * zoom).toDp() }
                val wDp = with(density) { (cellW.toFloat() * zoom).toDp() }
                val hDp = with(density) { (cellH.toFloat() * zoom).toDp() }

                val inSel = activeSelection?.tableId == table.id &&
                    r <= activeSelection.bottom && (rEnd - 1) >= activeSelection.top &&
                    c <= activeSelection.right && (cEnd - 1) >= activeSelection.left
                val isAnchor = activeSelection?.tableId == table.id &&
                    activeSelection.anchor.row == r && activeSelection.anchor.col == c

                val bg = when {
                    inSel -> palette.uiActive.copy(alpha = 0.45f)
                    !cell.style.bgColor.isNullOrBlank() -> parseComposeColor(cell.style.bgColor)
                    else -> cellBgDefault
                }
                val fg = if (!cell.style.textColor.isNullOrBlank()) {
                    parseComposeColor(cell.style.textColor)
                } else textColorDefault

                val align = when (cell.style.textAlign) {
                    "center" -> TextAlign.Center
                    "right" -> TextAlign.End
                    else -> TextAlign.Start
                }

                Box(
                    modifier = Modifier
                        .padding(start = xDp, top = yDp)
                        .width(wDp)
                        .height(hDp)
                        .background(bg)
                        .border(
                            width = if (isAnchor) 2.dp else 0.75.dp,
                            color = if (isAnchor) palette.uiAccent else borderColor
                        )
                        .then(
                            if (interactive) {
                                Modifier.clickable {
                                    onSelectCell(r, c, false)
                                }
                            } else Modifier
                        )
                        .padding(
                            horizontal = with(density) { (6f * zoom).coerceAtLeast(2f).toDp() },
                            vertical = with(density) { (4f * zoom).coerceAtLeast(1f).toDp() }
                        ),
                    contentAlignment = when (cell.style.textAlign) {
                        "center" -> Alignment.Center
                        "right" -> Alignment.CenterEnd
                        else -> Alignment.CenterStart
                    }
                ) {
                    val isError = cell.text == "#ERROR" || cell.text == "#REF!"
                    Text(
                        text = cell.text,
                        color = if (isError) palette.danger else fg,
                        fontSize = with(density) { (14f * zoom).coerceAtLeast(7f).toSp() },
                        fontWeight = if (cell.style.bold) FontWeight.Bold else FontWeight.Normal,
                        fontStyle = if (cell.style.italic) FontStyle.Italic else FontStyle.Normal,
                        textAlign = align,
                        maxLines = maxOf(1, cell.rowSpan * 2),
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

/**
 * Contextual Liquid Glass Table Ribbon + Formula Bar (`fx`) displayed whenever
 * a cell inside a [NoteTableObject] is selected.
 */
@Composable
fun TableToolsRibbonBar(
    table: NoteTableObject,
    selection: TableCellSelection,
    rangeSelectMode: Boolean,
    onToggleRangeSelectMode: () -> Unit,
    onCommitCellInput: (row: Int, col: Int, input: String) -> Unit,
    onAddRow: () -> Unit,
    onRemoveRow: () -> Unit,
    onAddCol: () -> Unit,
    onRemoveCol: () -> Unit,
    onMerge: () -> Unit,
    onUnmerge: () -> Unit,
    onToggleBold: () -> Unit,
    onSetFillColor: (String?) -> Unit,
    onMoveCells: (dy: Int, dx: Int) -> Unit,
    onPasteTsv: () -> Unit,
    onDeleteTable: () -> Unit,
    onDoneTableEdit: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val palette = LocalAuraPalette.current
    val anchorCell = table.grid.getOrNull(selection.anchor.row)?.getOrNull(selection.anchor.col)
    val rangeLabel = if (selection.isMultiCell) {
        "${NoteTableEngine.cellName(selection.top, selection.left)}:${NoteTableEngine.cellName(selection.bottom, selection.right)}"
    } else {
        NoteTableEngine.cellName(selection.anchor.row, selection.anchor.col)
    }

    val cellRawValue = anchorCell?.formula ?: anchorCell?.text ?: ""
    var draftInput by remember(selection.tableId, selection.anchor, cellRawValue) {
        mutableStateOf(cellRawValue)
    }
    LaunchedEffect(cellRawValue) { draftInput = cellRawValue }

    LiquidGlassSurface(
        modifier = modifier,
        shape = RoundedCornerShape(22.dp),
        thick = true,
        elevation = 14.dp
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Row 1: Cell badge + Formula / Value Bar (`fx`)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(palette.uiActive)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = rangeLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = palette.uiAccent
                    )
                }
                Icon(Icons.Rounded.Functions, contentDescription = "Formula", tint = palette.uiMuted, modifier = Modifier.size(18.dp))
                BasicTextField(
                    value = draftInput,
                    onValueChange = { draftInput = it },
                    singleLine = true,
                    textStyle = TextStyle(color = palette.uiText, fontSize = 14.sp),
                    cursorBrush = SolidColor(palette.uiAccent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        onCommitCellInput(selection.anchor.row, selection.anchor.col, draftInput)
                    }),
                    modifier = Modifier
                        .widthIn(min = 180.dp, max = 320.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.surfaceSolid.copy(alpha = 0.7f))
                        .border(1.dp, palette.uiLine, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    decorationBox = { inner ->
                        if (draftInput.isEmpty()) {
                            Text("Value or =A1+B1", color = palette.uiMuted, fontSize = 13.sp)
                        }
                        inner()
                    }
                )
                TableActionChip("Apply", active = false) {
                    onCommitCellInput(selection.anchor.row, selection.anchor.col, draftInput)
                }
                TableActionChip(
                    label = if (rangeSelectMode) "Range: ON" else "Select Range",
                    active = rangeSelectMode,
                    onClick = onToggleRangeSelectMode
                )
            }

            // Row 2: Structure, Merge/Unmerge, Formatting, Move & Paste TSV
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                TableActionChip("+Row", icon = Icons.Rounded.Add, onClick = onAddRow)
                TableActionChip("-Row", icon = Icons.Rounded.Remove, onClick = onRemoveRow)
                TableActionChip("+Col", icon = Icons.Rounded.Add, onClick = onAddCol)
                TableActionChip("-Col", icon = Icons.Rounded.Remove, onClick = onRemoveCol)
                VerticalDivider(modifier = Modifier.height(22.dp), color = palette.uiLine)

                val canMerge = selection.isMultiCell
                val canUnmerge = (anchorCell?.rowSpan ?: 1) > 1 || (anchorCell?.colSpan ?: 1) > 1
                TableActionChip("Merge", icon = Icons.AutoMirrored.Rounded.CallMerge, enabled = canMerge, onClick = onMerge)
                TableActionChip("Unmerge", icon = Icons.AutoMirrored.Rounded.CallSplit, enabled = canUnmerge, onClick = onUnmerge)
                VerticalDivider(modifier = Modifier.height(22.dp), color = palette.uiLine)

                TableIconAction(Icons.Rounded.FormatBold, "Bold cell", active = anchorCell?.style?.bold == true, onClick = onToggleBold)
                TABLE_FILL_SWATCHES.forEach { (hex, name) ->
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .semantics { contentDescription = "Cell fill $name" }
                            .clickable { onSetFillColor(hex) },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(if (hex == null) Color.Transparent else parseComposeColor(hex))
                                .border(1.dp, palette.uiLine, CircleShape)
                        )
                    }
                }
                VerticalDivider(modifier = Modifier.height(22.dp), color = palette.uiLine)

                TableIconAction(Icons.Rounded.ArrowUpward, "Move cells up") { onMoveCells(-1, 0) }
                TableIconAction(Icons.Rounded.ArrowDownward, "Move cells down") { onMoveCells(1, 0) }
                TableIconAction(Icons.AutoMirrored.Rounded.ArrowBack, "Move cells left") { onMoveCells(0, -1) }
                TableIconAction(Icons.AutoMirrored.Rounded.ArrowForward, "Move cells right") { onMoveCells(0, 1) }
                VerticalDivider(modifier = Modifier.height(22.dp), color = palette.uiLine)

                TableActionChip("Paste TSV", icon = Icons.Rounded.ContentPaste, onClick = onPasteTsv)
                TableActionChip("Done", active = true, onClick = onDoneTableEdit)
                TableIconAction(Icons.Rounded.DeleteOutline, "Delete table", tintOverride = palette.danger, onClick = onDeleteTable)
            }
        }
    }
}

@Composable
private fun TableActionChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    active: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val palette = LocalAuraPalette.current
    Row(
        modifier = Modifier
            .height(38.dp)
            .clip(RoundedCornerShape(9999.dp))
            .background(if (active) palette.uiActive else Color.Transparent)
            .border(
                width = if (active) 1.dp else 0.75.dp,
                color = if (active) palette.uiAccent else palette.uiLine,
                shape = RoundedCornerShape(9999.dp)
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (icon != null) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (!enabled) palette.uiMuted.copy(alpha = 0.4f) else if (active) palette.uiAccent else palette.uiText,
                modifier = Modifier.size(15.dp)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            color = if (!enabled) palette.uiMuted.copy(alpha = 0.4f) else if (active) palette.uiAccent else palette.uiText
        )
    }
}

@Composable
private fun TableIconAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean = false,
    tintOverride: Color? = null,
    onClick: () -> Unit
) {
    val palette = LocalAuraPalette.current
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(if (active) palette.uiActive else Color.Transparent)
            .semantics { contentDescription = label }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = tintOverride ?: if (active) palette.uiAccent else palette.uiText,
            modifier = Modifier.size(18.dp)
        )
    }
}
