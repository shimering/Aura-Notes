package com.auranotes.android.feature.ink

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixOff
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Create
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.auranotes.android.core.model.EraserMode
import com.auranotes.android.core.model.PenTool
import com.auranotes.android.core.ui.components.LiquidGlassSurface
import com.auranotes.android.core.ui.theme.ERASER_SIZE_PRESETS
import com.auranotes.android.core.ui.theme.HIGHLIGHTER_PALETTE
import com.auranotes.android.core.ui.theme.INK_PALETTE
import com.auranotes.android.core.ui.theme.LocalAuraPalette
import com.auranotes.android.core.ui.theme.PEN_SIZE_PRESETS
import com.auranotes.android.core.ui.theme.parseComposeColor
import kotlin.math.roundToInt

/**
 * Floating S-Pen Quick Palette matching `src/components/SPenQuickMenu.tsx`.
 * Triggered by double-pressing the S-Pen barrel button.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SPenQuickMenu(
    anchorX: Float,
    anchorY: Float,
    activeTool: PenTool,
    penColor: String,
    penWidth: Double,
    eraserWidth: Double,
    eraserMode: EraserMode,
    onSelectTool: (PenTool) -> Unit,
    onSelectColor: (String) -> Unit,
    onSelectPenWidth: (Double) -> Unit,
    onSelectEraserWidth: (Double) -> Unit,
    onSelectEraserMode: (EraserMode) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalAuraPalette.current
    val density = LocalDensity.current

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .clickable(onClick = onDismiss)
    ) {
        val marginPx = with(density) { 16.dp.toPx() }
        val menuW = with(density) { 320.dp.toPx().coerceAtMost(maxWidth.toPx() - marginPx * 2) }
        val estH = with(density) { 360.dp.toPx() }
        val maxW = with(density) { maxWidth.toPx() }
        val maxH = with(density) { maxHeight.toPx() }

        val targetX = (anchorX + with(density) { 15.dp.toPx() })
            .coerceIn(marginPx, (maxW - menuW - marginPx).coerceAtLeast(marginPx))
        val targetY = (anchorY - with(density) { 40.dp.toPx() })
            .coerceIn(marginPx, (maxH - estH - marginPx).coerceAtLeast(marginPx))

        LiquidGlassSurface(
            modifier = Modifier
                .offset { IntOffset(targetX.roundToInt(), targetY.roundToInt()) }
                .widthIn(max = 320.dp)
                .clickable(enabled = false) {},
            shape = RoundedCornerShape(28.dp),
            thick = true,
            elevation = 18.dp
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "S-Pen Quick Palette",
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.uiText
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close quick palette",
                            tint = palette.uiMuted
                        )
                    }
                }

                // 2x2 Pen Type grid
                val tools = listOf(
                    Triple(PenTool.FOUNTAIN, "Fountain", Icons.Rounded.Create),
                    Triple(PenTool.PEN, "Ballpoint", Icons.Rounded.Edit),
                    Triple(PenTool.HIGHLIGHTER, "Highlighter", Icons.Rounded.Brush),
                    Triple(PenTool.ERASER, "Eraser", Icons.Rounded.AutoFixOff)
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (rowTools in tools.chunked(2)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowTools.forEach { (tool, label, icon) ->
                                val isActive = activeTool == tool
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(if (isActive) palette.uiActive else Color.Transparent)
                                        .border(
                                            width = if (isActive) 1.5.dp else 0.75.dp,
                                            color = if (isActive) palette.uiAccent else palette.uiLine,
                                            shape = RoundedCornerShape(14.dp)
                                        )
                                        .semantics {
                                            selected = isActive
                                            contentDescription = label
                                        }
                                        .clickable(role = Role.Button) { onSelectTool(tool) }
                                        .padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        tint = if (isActive) palette.uiAccent else palette.uiText,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isActive) palette.uiAccent else palette.uiText
                                    )
                                }
                            }
                        }
                    }
                }

                if (activeTool == PenTool.ERASER) {
                    Text(
                        text = "Eraser Mode",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.uiMuted
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(EraserMode.OBJECT to "Object", EraserMode.PIXEL to "Pixel").forEach { (mode, label) ->
                            val isActive = eraserMode == mode
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isActive) palette.uiActive else Color.Transparent)
                                    .border(
                                        width = if (isActive) 1.5.dp else 0.75.dp,
                                        color = if (isActive) palette.uiAccent else palette.uiLine,
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .clickable { onSelectEraserMode(mode) },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isActive) palette.uiAccent else palette.uiText
                                )
                            }
                        }
                    }

                    Text(
                        text = "Eraser Size · ${eraserWidth.toInt()}px",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.uiMuted
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ERASER_SIZE_PRESETS.forEach { size ->
                            val isActive = eraserWidth == size
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isActive) palette.uiActive else Color.Transparent)
                                    .border(
                                        width = if (isActive) 1.5.dp else 0.75.dp,
                                        color = if (isActive) palette.uiAccent else palette.uiLine,
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .clickable { onSelectEraserWidth(size) },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${size.toInt()}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isActive) palette.uiAccent else palette.uiText
                                )
                            }
                        }
                    }
                } else {
                    val swatches = if (activeTool == PenTool.HIGHLIGHTER) HIGHLIGHTER_PALETTE else INK_PALETTE
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Color",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.uiMuted
                        )
                        Text(
                            text = penColor.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.uiMuted
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        swatches.forEach { sw ->
                            val hex = sw.hex ?: return@forEach
                            val isActive = penColor.equals(hex, ignoreCase = true)
                            val c = parseComposeColor(hex)
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .clickable { onSelectColor(hex) },
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(if (isActive) 30.dp else 26.dp)
                                        .clip(CircleShape)
                                        .background(c)
                                        .border(
                                            width = if (isActive) 2.5.dp else 1.dp,
                                            color = if (isActive) palette.uiAccent else palette.uiLine,
                                            shape = CircleShape
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isActive) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = "${sw.name} selected",
                                            tint = if (hex.equals("#ffffff", true) || hex.equals("#e2e8f0", true) || hex.equals("#fef08a", true)) {
                                                Color(0xFF1E293B)
                                            } else {
                                                Color.White
                                            },
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Text(
                        text = "Thickness · ${penWidth.toInt()}px",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.uiMuted
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PEN_SIZE_PRESETS.forEach { size ->
                            val isActive = penWidth == size
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isActive) palette.uiActive else Color.Transparent)
                                    .border(
                                        width = if (isActive) 1.5.dp else 0.75.dp,
                                        color = if (isActive) palette.uiAccent else palette.uiLine,
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .clickable { onSelectPenWidth(size) },
                                contentAlignment = Alignment.Center
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size((size.toFloat() * 0.9f).coerceIn(4f, 12f).dp)
                                            .clip(CircleShape)
                                            .background(if (isActive) palette.uiAccent else palette.uiText)
                                    )
                                    Text(
                                        text = "${size.toInt()}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (isActive) palette.uiAccent else palette.uiText
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
