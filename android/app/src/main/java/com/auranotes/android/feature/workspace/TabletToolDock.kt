package com.auranotes.android.feature.workspace

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AutoFixOff
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Create
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.HighlightAlt
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.auranotes.android.core.model.EraserMode
import com.auranotes.android.core.model.FavoritePenSlot
import com.auranotes.android.core.model.PenTool
import com.auranotes.android.core.model.SelectMode
import com.auranotes.android.core.model.TabletDockEdge
import com.auranotes.android.core.model.TabletToolbarPrefs
import com.auranotes.android.core.model.WritingOptions
import com.auranotes.android.core.ui.components.LiquidGlassSurface
import com.auranotes.android.core.ui.theme.ERASER_SIZE_PRESETS
import com.auranotes.android.core.ui.theme.HIGHLIGHTER_PALETTE
import com.auranotes.android.core.ui.theme.INK_PALETTE
import com.auranotes.android.core.ui.theme.LocalAuraPalette
import com.auranotes.android.core.ui.theme.PEN_SIZE_PRESETS
import com.auranotes.android.core.ui.theme.parseComposeColor
import kotlin.math.abs

/**
 * Tablet 4-edge dockable pencil palette mirroring `src/components/TabletTools.tsx`.
 * Supports drag-to-edge snapping, double-tap tool swap, Liquid Glass toggle,
 * 4 favorite slots, and single-open clamped popovers.
 */
@Composable
fun BoxScope.TabletToolDock(
    uiState: WorkspaceUiState,
    toolbarPrefs: TabletToolbarPrefs,
    stylusOnly: Boolean,
    writingOptions: WritingOptions,
    onSelectTool: (PenTool) -> Unit,
    onSelectMode: (SelectMode) -> Unit,
    onSwapPreviousTool: () -> Unit,
    onApplyFavorite: (FavoritePenSlot) -> Unit,
    onSaveFavorite: (Int, Boolean) -> Unit,
    onSelectColor: (String) -> Unit,
    onSelectPenWidth: (Double) -> Unit,
    onSelectEraserWidth: (Double) -> Unit,
    onSelectEraserMode: (EraserMode) -> Unit,
    onToggleStylusOnly: (Boolean) -> Unit,
    onUpdateWritingOptions: ((WritingOptions) -> WritingOptions) -> Unit,
    onSetDockEdge: (TabletDockEdge) -> Unit,
    onSetGlass: (Boolean) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onClearInk: () -> Unit,
    onTogglePopover: (String) -> Unit,
    onDismissPopovers: () -> Unit
) {
    val palette = LocalAuraPalette.current
    val edge = toolbarPrefs.edge
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    var dragOffset by remember { mutableStateOf(Offset.Zero) }
    var draggingEdge by remember { mutableStateOf<TabletDockEdge?>(null) }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val maxW = with(density) { maxWidth.toPx() }
        val maxH = with(density) { maxHeight.toPx() }

        // Floating snap target indicator while dragging the DockHandle
        draggingEdge?.let { snapTarget ->
            val snapAlign = when (snapTarget) {
                TabletDockEdge.TOP -> Alignment.TopCenter
                TabletDockEdge.BOTTOM -> Alignment.BottomCenter
                TabletDockEdge.LEFT -> Alignment.CenterStart
                TabletDockEdge.RIGHT -> Alignment.CenterEnd
            }
            val snapPad = when (snapTarget) {
                TabletDockEdge.TOP -> Modifier.padding(top = statusTop + 66.dp)
                TabletDockEdge.BOTTOM -> Modifier.padding(bottom = navBottom + 16.dp)
                TabletDockEdge.LEFT -> Modifier.padding(start = 12.dp, top = statusTop + 56.dp)
                TabletDockEdge.RIGHT -> Modifier.padding(end = 12.dp, top = statusTop + 56.dp)
            }
            Box(
                modifier = Modifier
                    .align(snapAlign)
                    .then(snapPad)
                    .clip(RoundedCornerShape(9999.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(Color(0xFF7C3AED), Color(0xFF4F46E5))
                        )
                    )
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                Text(
                    text = "Move to ${snapTarget.label}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
            }
        }

        val dockAlignment = when (edge) {
            TabletDockEdge.TOP -> Alignment.TopCenter
            TabletDockEdge.BOTTOM -> Alignment.BottomCenter
            TabletDockEdge.LEFT -> Alignment.CenterStart
            TabletDockEdge.RIGHT -> Alignment.CenterEnd
        }

        val dockPadding = when (edge) {
            TabletDockEdge.TOP -> Modifier.padding(top = statusTop + 68.dp, start = 12.dp, end = 12.dp)
            TabletDockEdge.BOTTOM -> Modifier.padding(bottom = navBottom + 12.dp, start = 12.dp, end = 12.dp)
            TabletDockEdge.LEFT -> Modifier.padding(start = 10.dp, top = statusTop + 68.dp, bottom = navBottom + 12.dp)
            TabletDockEdge.RIGHT -> Modifier.padding(end = 10.dp, top = statusTop + 68.dp, bottom = navBottom + 12.dp)
        }

        LiquidGlassSurface(
            modifier = Modifier
                .align(dockAlignment)
                .then(dockPadding),
            shape = RoundedCornerShape(9999.dp),
            solid = !toolbarPrefs.glass,
            elevation = 12.dp
        ) {
            val content: @Composable () -> Unit = {
                // Drag / Options / Double-tap swap handle
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .semantics { contentDescription = "Position toolbar" }
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onTap = { onTogglePopover("dock") },
                                onDoubleTap = { onSwapPreviousTool() }
                            )
                        }
                        .pointerInput(maxW, maxH) {
                            detectDragGestures(
                                onDragStart = { dragOffset = Offset.Zero },
                                onDragEnd = {
                                    draggingEdge?.let { onSetDockEdge(it) }
                                    draggingEdge = null
                                    dragOffset = Offset.Zero
                                },
                                onDragCancel = {
                                    draggingEdge = null
                                    dragOffset = Offset.Zero
                                },
                                onDrag = { change, amount ->
                                    change.consume()
                                    dragOffset += amount
                                    if (dragOffset.getDistance() >= 24f) {
                                        draggingEdge = if (abs(dragOffset.x) > abs(dragOffset.y)) {
                                            if (dragOffset.x < 0) TabletDockEdge.LEFT else TabletDockEdge.RIGHT
                                        } else {
                                            if (dragOffset.y < 0) TabletDockEdge.TOP else TabletDockEdge.BOTTOM
                                        }
                                    }
                                }
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DragIndicator,
                        contentDescription = null,
                        tint = palette.uiMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }

                DockToolButton(
                    icon = Icons.Rounded.Create,
                    label = "Fountain pen",
                    active = uiState.activeTool == PenTool.FOUNTAIN && !uiState.barrelEraserActive,
                    onClick = { onSelectTool(PenTool.FOUNTAIN) }
                )
                DockToolButton(
                    icon = Icons.Rounded.Edit,
                    label = "Ballpoint pen",
                    active = uiState.activeTool == PenTool.PEN && !uiState.barrelEraserActive,
                    onClick = { onSelectTool(PenTool.PEN) }
                )
                DockToolButton(
                    icon = Icons.Rounded.Brush,
                    label = "Highlighter",
                    active = uiState.activeTool == PenTool.HIGHLIGHTER && !uiState.barrelEraserActive,
                    onClick = { onSelectTool(PenTool.HIGHLIGHTER) }
                )
                DockToolButton(
                    icon = Icons.Rounded.AutoFixOff,
                    label = "Eraser",
                    active = uiState.activeTool == PenTool.ERASER || uiState.barrelEraserActive,
                    onClick = { onSelectTool(PenTool.ERASER) }
                )
                DockToolButton(
                    icon = Icons.Rounded.HighlightAlt,
                    label = "Select",
                    active = uiState.activeTool == PenTool.SELECT,
                    onClick = { onSelectTool(PenTool.SELECT) }
                )

                DockDivider(horizontal = edge.isHorizontal)

                // 4 Favorite Ink Slots
                val favs = toolbarPrefs.favorites.ifEmpty { TabletToolbarPrefs.DEFAULT_FAVORITES }
                favs.take(4).forEachIndexed { idx, slot ->
                    val matchesColor = uiState.penColor.equals(slot.color, ignoreCase = true)
                    val matchesTool = slot.tool == null || uiState.activeTool == slot.tool
                    val matchesWidth = slot.width == null || uiState.penWidth == slot.width
                    val isActive = uiState.activeTool.isWritingTool && matchesColor && matchesTool && matchesWidth
                    val swatchColor = parseComposeColor(slot.color)
                    val isBright = slot.color.equals("#ffffff", true) ||
                        slot.color.equals("#e2e8f0", true) ||
                        slot.color.equals("#fef08a", true)

                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .semantics {
                                selected = isActive
                                contentDescription = "Favorite ink ${idx + 1}"
                            }
                            .clickable(role = Role.Button) { onApplyFavorite(slot) },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(if (isActive) 28.dp else 22.dp)
                                .clip(CircleShape)
                                .background(swatchColor)
                                .border(
                                    width = if (isActive) 2.5.dp else 1.dp,
                                    color = if (isActive) palette.uiAccent else palette.uiLine,
                                    shape = CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            when {
                                isActive -> Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = if (isBright) Color(0xFF1E293B) else Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                                slot.tool != null -> Icon(
                                    imageVector = Icons.Rounded.Star,
                                    contentDescription = null,
                                    tint = if (isBright) Color(0xFF1E293B) else Color.White,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                        }
                    }
                }

                DockDivider(horizontal = edge.isHorizontal)

                // Current Ink Color trigger
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .semantics { contentDescription = "Ink color" }
                        .clickable(role = Role.Button) { onTogglePopover("color") },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(parseComposeColor(uiState.penColor))
                            .border(2.dp, palette.uiLine, CircleShape)
                    )
                }

                // Pen / Eraser Size trigger
                val displaySize = if (uiState.activeTool == PenTool.ERASER) uiState.eraserWidth else uiState.penWidth
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(if (uiState.openPopoverId == "size") palette.uiActive else Color.Transparent)
                        .semantics { contentDescription = "Pen size" }
                        .clickable(role = Role.Button) { onTogglePopover("size") },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "${displaySize.toInt()}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = palette.uiText
                    )
                }

                DockDivider(horizontal = edge.isHorizontal)

                DockToolButton(
                    icon = Icons.AutoMirrored.Rounded.Undo,
                    label = "Undo stroke",
                    active = false,
                    enabled = uiState.canUndo,
                    onClick = onUndo
                )
                DockToolButton(
                    icon = Icons.AutoMirrored.Rounded.Redo,
                    label = "Redo stroke",
                    active = false,
                    enabled = uiState.canRedo,
                    onClick = onRedo
                )
                DockToolButton(
                    icon = Icons.Rounded.MoreHoriz,
                    label = "More drawing tools",
                    active = uiState.openPopoverId == "more",
                    onClick = { onTogglePopover("more") }
                )
            }

            if (edge.isHorizontal) {
                Row(
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    content()
                }
            } else {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    content()
                }
            }
        }

        // Single active popover anchored cleanly beside the dock
        val openId = uiState.openPopoverId
        if (openId == "dock" || openId == "color" || openId == "size" || openId == "more") {
            val popAlign = when (edge) {
                TabletDockEdge.TOP -> Alignment.TopCenter
                TabletDockEdge.BOTTOM -> Alignment.BottomCenter
                TabletDockEdge.LEFT -> Alignment.CenterStart
                TabletDockEdge.RIGHT -> Alignment.CenterEnd
            }
            val popPad = when (edge) {
                TabletDockEdge.TOP -> Modifier.padding(top = statusTop + 132.dp, start = 16.dp, end = 16.dp)
                TabletDockEdge.BOTTOM -> Modifier.padding(bottom = navBottom + 78.dp, start = 16.dp, end = 16.dp)
                TabletDockEdge.LEFT -> Modifier.padding(start = 76.dp, top = statusTop + 72.dp, bottom = 16.dp)
                TabletDockEdge.RIGHT -> Modifier.padding(end = 76.dp, top = statusTop + 72.dp, bottom = 16.dp)
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(onClick = onDismissPopovers)
            ) {
                LiquidGlassSurface(
                    modifier = Modifier
                        .align(popAlign)
                        .then(popPad)
                        .widthIn(min = 240.dp, max = 336.dp)
                        .clickable(enabled = false) {},
                    shape = RoundedCornerShape(24.dp),
                    thick = true,
                    solid = !toolbarPrefs.glass,
                    elevation = 16.dp
                ) {
                    when (openId) {
                        "dock" -> DockSettingsPopover(
                            currentEdge = edge,
                            glass = toolbarPrefs.glass,
                            onSelectEdge = {
                                onSetDockEdge(it)
                                onDismissPopovers()
                            },
                            onToggleGlass = onSetGlass
                        )
                        "color" -> InkColorPopover(
                            activeTool = uiState.activeTool,
                            penColor = uiState.penColor,
                            penWidth = uiState.penWidth,
                            favorites = toolbarPrefs.favorites,
                            onSelectColor = onSelectColor,
                            onSaveFavorite = onSaveFavorite
                        )
                        "size" -> SizePopover(
                            isEraser = uiState.activeTool == PenTool.ERASER,
                            penWidth = uiState.penWidth,
                            eraserWidth = uiState.eraserWidth,
                            eraserMode = uiState.eraserMode,
                            onSelectPenWidth = onSelectPenWidth,
                            onSelectEraserWidth = onSelectEraserWidth,
                            onSelectEraserMode = onSelectEraserMode
                        )
                        "select" -> SelectModePopover(
                            currentMode = uiState.selectMode,
                            onSelectMode = onSelectMode
                        )
                        "more" -> MoreDrawingPopover(
                            stylusOnly = stylusOnly,
                            writingOptions = writingOptions,
                            onToggleStylusOnly = onToggleStylusOnly,
                            onUpdateWritingOptions = onUpdateWritingOptions,
                            onOpenDockSettings = { onTogglePopover("dock") },
                            onClearInk = {
                                onClearInk()
                                onDismissPopovers()
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DockToolButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val palette = LocalAuraPalette.current
    val tint = when {
        !enabled -> palette.uiMuted.copy(alpha = 0.35f)
        active -> palette.uiAccent
        else -> palette.uiText
    }
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(if (active) palette.uiActive else Color.Transparent)
            .border(
                width = if (active) 1.5.dp else 0.dp,
                color = if (active) palette.uiAccent.copy(alpha = 0.55f) else Color.Transparent,
                shape = CircleShape
            )
            .semantics {
                selected = active
                contentDescription = label
            }
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun DockDivider(horizontal: Boolean) {
    val palette = LocalAuraPalette.current
    if (horizontal) {
        VerticalDivider(
            modifier = Modifier
                .height(24.dp)
                .padding(horizontal = 4.dp),
            color = palette.uiLine
        )
    } else {
        HorizontalDivider(
            modifier = Modifier
                .width(24.dp)
                .padding(vertical = 4.dp),
            color = palette.uiLine
        )
    }
}

@Composable
private fun DockSettingsPopover(
    currentEdge: TabletDockEdge,
    glass: Boolean,
    onSelectEdge: (TabletDockEdge) -> Unit,
    onToggleGlass: (Boolean) -> Unit
) {
    val palette = LocalAuraPalette.current
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Toolbar position", style = MaterialTheme.typography.titleMedium, color = palette.uiText)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TabletDockEdge.entries.forEach { e ->
                val active = e == currentEdge
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (active) palette.uiActive else Color.Transparent)
                        .border(
                            width = if (active) 1.5.dp else 0.75.dp,
                            color = if (active) palette.uiAccent else palette.uiLine,
                            shape = RoundedCornerShape(12.dp)
                        )
                        .clickable { onSelectEdge(e) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = e.label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = if (active) palette.uiAccent else palette.uiText
                    )
                }
            }
        }
        HorizontalDivider(color = palette.uiLine)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Liquid glass", style = MaterialTheme.typography.bodyMedium, color = palette.uiText)
            Switch(checked = glass, onCheckedChange = onToggleGlass)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InkColorPopover(
    activeTool: PenTool,
    penColor: String,
    penWidth: Double,
    favorites: List<FavoritePenSlot>,
    onSelectColor: (String) -> Unit,
    onSaveFavorite: (Int, Boolean) -> Unit
) {
    val palette = LocalAuraPalette.current
    var includeToolAndWidth by remember { mutableStateOf(true) }
    val swatches = if (activeTool == PenTool.HIGHLIGHTER) HIGHLIGHTER_PALETTE else INK_PALETTE

    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Ink color", style = MaterialTheme.typography.titleMedium, color = palette.uiText)
            Text(penColor.uppercase(), style = MaterialTheme.typography.labelMedium, color = palette.uiMuted)
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            swatches.forEach { sw ->
                val hex = sw.hex ?: return@forEach
                val active = penColor.equals(hex, ignoreCase = true)
                val bright = hex.equals("#ffffff", true) || hex.equals("#e2e8f0", true) || hex.equals("#fef08a", true)
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .clickable { onSelectColor(hex) },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(if (active) 30.dp else 26.dp)
                            .clip(CircleShape)
                            .background(parseComposeColor(hex))
                            .border(
                                width = if (active) 2.5.dp else 1.dp,
                                color = if (active) palette.uiAccent else palette.uiLine,
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (active) {
                            Icon(
                                Icons.Rounded.Check,
                                contentDescription = null,
                                tint = if (bright) Color(0xFF1E293B) else Color.White,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }
        }
        HorizontalDivider(color = palette.uiLine)
        Text("Replace a favorite", style = MaterialTheme.typography.labelMedium, color = palette.uiMuted)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { includeToolAndWidth = !includeToolAndWidth },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(checked = includeToolAndWidth, onCheckedChange = { includeToolAndWidth = it })
            Text(
                text = "Include tool and width (${penWidth.toInt()} px)",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.uiText
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val list = favorites.ifEmpty { TabletToolbarPrefs.DEFAULT_FAVORITES }
            list.take(4).forEachIndexed { idx, slot ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .border(1.dp, palette.uiLine, RoundedCornerShape(12.dp))
                        .clickable { onSaveFavorite(idx, includeToolAndWidth) },
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(parseComposeColor(slot.color))
                        )
                        Text("${idx + 1}", style = MaterialTheme.typography.labelMedium, color = palette.uiText)
                    }
                }
            }
        }
    }
}

@Composable
private fun SizePopover(
    isEraser: Boolean,
    penWidth: Double,
    eraserWidth: Double,
    eraserMode: EraserMode,
    onSelectPenWidth: (Double) -> Unit,
    onSelectEraserWidth: (Double) -> Unit,
    onSelectEraserMode: (EraserMode) -> Unit
) {
    val palette = LocalAuraPalette.current
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (isEraser) {
            Text("Eraser mode", style = MaterialTheme.typography.titleMedium, color = palette.uiText)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(EraserMode.OBJECT to "Object", EraserMode.PIXEL to "Pixel").forEach { (mode, label) ->
                    val active = eraserMode == mode
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (active) palette.uiActive else Color.Transparent)
                            .border(
                                width = if (active) 1.5.dp else 0.75.dp,
                                color = if (active) palette.uiAccent else palette.uiLine,
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clickable { onSelectEraserMode(mode) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(label, style = MaterialTheme.typography.labelMedium, color = if (active) palette.uiAccent else palette.uiText)
                    }
                }
            }
            Text("Eraser size · ${eraserWidth.toInt()} px", style = MaterialTheme.typography.labelMedium, color = palette.uiMuted)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ERASER_SIZE_PRESETS.forEach { sz ->
                    val active = eraserWidth == sz
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (active) palette.uiActive else Color.Transparent)
                            .border(
                                width = if (active) 1.5.dp else 0.75.dp,
                                color = if (active) palette.uiAccent else palette.uiLine,
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clickable { onSelectEraserWidth(sz) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("${sz.toInt()}", style = MaterialTheme.typography.labelMedium, color = if (active) palette.uiAccent else palette.uiText)
                    }
                }
            }
        } else {
            Text("Stroke thickness · ${penWidth.toInt()} px", style = MaterialTheme.typography.titleMedium, color = palette.uiText)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PEN_SIZE_PRESETS.forEach { sz ->
                    val active = penWidth == sz
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (active) palette.uiActive else Color.Transparent)
                            .border(
                                width = if (active) 1.5.dp else 0.75.dp,
                                color = if (active) palette.uiAccent else palette.uiLine,
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clickable { onSelectPenWidth(sz) },
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Box(
                                modifier = Modifier
                                    .size((sz.toFloat() * 0.9f).coerceIn(4f, 12f).dp)
                                    .clip(CircleShape)
                                    .background(if (active) palette.uiAccent else palette.uiText)
                            )
                            Text("${sz.toInt()}", style = MaterialTheme.typography.labelSmall, color = palette.uiText)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MoreDrawingPopover(
    stylusOnly: Boolean,
    writingOptions: WritingOptions,
    onToggleStylusOnly: (Boolean) -> Unit,
    onUpdateWritingOptions: ((WritingOptions) -> WritingOptions) -> Unit,
    onOpenDockSettings: () -> Unit,
    onClearInk: () -> Unit
) {
    val palette = LocalAuraPalette.current
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Drawing options", style = MaterialTheme.typography.titleMedium, color = palette.uiText)
        ToggleOptionRow("Stylus only (palm shield)", stylusOnly, onToggleStylusOnly)
        ToggleOptionRow("Pen pressure", writingOptions.pressure) { v ->
            onUpdateWritingOptions { it.copy(pressure = v) }
        }
        ToggleOptionRow("Smooth on lift", writingOptions.smoothing) { v ->
            onUpdateWritingOptions { it.copy(smoothing = v) }
        }
        ToggleOptionRow("Snap shapes", writingOptions.shapes) { v ->
            onUpdateWritingOptions { it.copy(shapes = v) }
        }
        HorizontalDivider(color = palette.uiLine)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onOpenDockSettings)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Toolbar position & glass…", style = MaterialTheme.typography.bodyMedium, color = palette.uiText)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onClearInk)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = palette.danger, modifier = Modifier.size(18.dp))
            Text("Clear handwriting", style = MaterialTheme.typography.bodyMedium, color = palette.danger)
        }
    }
}

@Composable
private fun ToggleOptionRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val palette = LocalAuraPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clickable { onCheckedChange(!checked) },
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = palette.uiText)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SelectModePopover(
    currentMode: SelectMode,
    onSelectMode: (SelectMode) -> Unit
) {
    val palette = LocalAuraPalette.current
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Selection shape", style = MaterialTheme.typography.titleMedium, color = palette.uiText)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                SelectMode.RECT to "Rect",
                SelectMode.ELLIPSE to "Ellipse",
                SelectMode.LASSO to "Lasso"
            ).forEach { (mode, label) ->
                val active = mode == currentMode
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (active) palette.uiActive else Color.Transparent)
                        .border(
                            width = if (active) 1.5.dp else 0.75.dp,
                            color = if (active) palette.uiAccent else palette.uiLine,
                            shape = RoundedCornerShape(12.dp)
                        )
                        .semantics { selected = active }
                        .clickable { onSelectMode(mode) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = if (active) palette.uiAccent else palette.uiText
                    )
                }
            }
        }
        Text(
            text = "Drag to marquee strokes & objects, or tap any stroke, box, picture, or arrow.",
            style = MaterialTheme.typography.labelSmall,
            color = palette.uiMuted
        )
    }
}
