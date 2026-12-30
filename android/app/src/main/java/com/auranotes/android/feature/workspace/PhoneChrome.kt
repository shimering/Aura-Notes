package com.auranotes.android.feature.workspace

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingFlat
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixOff
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.Create
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.HighlightAlt
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auranotes.android.core.model.ArrowKind
import com.auranotes.android.core.model.InkBackground
import com.auranotes.android.core.model.Note
import com.auranotes.android.core.model.NotePage
import com.auranotes.android.core.model.PageLayout
import com.auranotes.android.core.model.PenTool
import com.auranotes.android.core.ui.components.LiquidGlassSurface
import com.auranotes.android.core.ui.theme.AuraMotion
import com.auranotes.android.core.ui.theme.INK_PALETTE
import com.auranotes.android.core.ui.theme.LocalAuraPalette
import com.auranotes.android.core.ui.theme.parseComposeColor
import kotlin.math.roundToInt

/**
 * Compact phone editor chrome: floating top header capsule, collapsible bottom
 * tool capsule, quick Draw strip, Paper/More panel, and Pages bottom sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoxScope.PhoneChromeOverlay(
    note: Note?,
    page: NotePage?,
    uiState: WorkspaceUiState,
    capsuleExpanded: Boolean,
    onSetCapsuleExpanded: (Boolean) -> Unit,
    onBackToNotes: () -> Unit,
    onTitleChange: (String) -> Unit,
    onSelectTab: (RibbonTab) -> Unit,
    onSelectTool: (PenTool) -> Unit,
    onSelectColor: (String) -> Unit,
    onUndo: () -> Unit,
    onTogglePagePicker: () -> Unit,
    onSelectPage: (Int) -> Unit,
    onAddPage: () -> Unit,
    onDeletePage: () -> Unit,
    onToggleBookmark: () -> Unit,
    onSetPageLayout: (PageLayout) -> Unit,
    onSetInkBackground: (InkBackground) -> Unit,
    onSetPageColor: (String?) -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onFitPage: () -> Unit,
    onAddTextBox: () -> Unit = {},
    onPickPicture: () -> Unit = {},
    onInsertTable: () -> Unit = {},
    onOpenNoteTools: () -> Unit = {},
    onToggleArrowCreate: (ArrowKind) -> Unit = {}
) {
    val palette = LocalAuraPalette.current
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    var showColorStrip by remember { mutableStateOf(false) }

    // Top floating header capsule
    LiquidGlassSurface(
        modifier = Modifier
            .align(Alignment.TopCenter)
            .fillMaxWidth()
            .padding(top = statusTop + 6.dp, start = 10.dp, end = 10.dp),
        shape = RoundedCornerShape(9999.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .height(48.dp)
                    .clip(RoundedCornerShape(9999.dp))
                    .clickable(role = Role.Button, onClick = onBackToNotes)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.ChevronLeft, contentDescription = "Notes", tint = palette.uiAccent, modifier = Modifier.size(22.dp))
                Text("Notes", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = palette.uiAccent)
            }
            BasicTextField(
                value = note?.title ?: "",
                onValueChange = onTitleChange,
                singleLine = true,
                textStyle = TextStyle(color = palette.uiText, fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                cursorBrush = SolidColor(palette.uiAccent),
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 6.dp),
                decorationBox = { inner ->
                    if (note?.title.isNullOrEmpty()) {
                        Text("Untitled Note", color = palette.uiMuted, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    inner()
                }
            )
            Box(
                modifier = Modifier
                    .height(48.dp)
                    .clip(RoundedCornerShape(9999.dp))
                    .clickable(role = Role.Button, onClick = onTogglePagePicker)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                val count = note?.pageCount() ?: 1
                Text(
                    text = "${uiState.currentPageIndex + 1}/$count",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.uiText
                )
            }
        }
    }

    // Bottom collapsible tool capsule + panel
    Column(
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .padding(bottom = navBottom + 10.dp, start = 12.dp, end = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        AnimatedVisibility(
            visible = capsuleExpanded,
            enter = fadeIn(AuraMotion.springStandard()) + slideInVertically { it / 2 },
            exit = fadeOut(AuraMotion.springStandard()) + slideOutVertically { it / 2 }
        ) {
            LiquidGlassSurface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                thick = true
            ) {
                Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (uiState.activeTab == RibbonTab.PAPER && page != null) {
                        PaperRibbonContent(page, onSetPageLayout, onSetInkBackground, onSetPageColor)
                        // Zoom row in Paper/More panel
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Zoom ${(uiState.camera.zoom * 100).roundToInt()}%", style = MaterialTheme.typography.labelMedium, color = palette.uiMuted)
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onZoomOut), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Rounded.Remove, contentDescription = "Zoom out", tint = palette.uiText, modifier = Modifier.size(18.dp))
                                }
                                Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onZoomIn), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Rounded.Add, contentDescription = "Zoom in", tint = palette.uiText, modifier = Modifier.size(18.dp))
                                }
                                Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onFitPage), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Rounded.FitScreen, contentDescription = "Fit page", tint = palette.uiText, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    } else {
                        // Draw quick strip (horizontally scrollable so all 48dp targets fit on 360dp phones)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PhoneQuickIcon(Icons.Rounded.Create, "Pen", uiState.activeTool.isWritingTool) {
                                onSelectTool(uiState.lastWritingTool)
                            }
                            PhoneQuickIcon(Icons.Rounded.AutoFixOff, "Eraser", uiState.activeTool == PenTool.ERASER) {
                                onSelectTool(PenTool.ERASER)
                            }
                            PhoneQuickIcon(Icons.Rounded.HighlightAlt, "Select", uiState.activeTool == PenTool.SELECT) {
                                onSelectTool(PenTool.SELECT)
                            }
                            PhoneQuickIcon(Icons.Rounded.TextFields, "Text box", uiState.activeTool == PenTool.TEXT) {
                                onAddTextBox()
                            }
                            PhoneQuickIcon(Icons.Rounded.Image, "Picture", false) {
                                onPickPicture()
                            }
                            PhoneQuickIcon(Icons.AutoMirrored.Rounded.TrendingFlat, "Arrow", uiState.arrowCreateKind != null) {
                                onToggleArrowCreate(ArrowKind.STRAIGHT)
                            }
                            PhoneQuickIcon(Icons.Rounded.GridOn, "Table", uiState.activeTableSelection != null) {
                                onInsertTable()
                            }
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .clickable { showColorStrip = !showColorStrip },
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
                            PhoneQuickIcon(Icons.AutoMirrored.Rounded.Undo, "Undo", false, enabled = uiState.canUndo, onClick = onUndo)
                        }
                        if (showColorStrip) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly
                            ) {
                                INK_PALETTE.take(6).forEach { sw ->
                                    val hex = sw.hex ?: return@forEach
                                    Box(
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .clickable {
                                                onSelectColor(hex)
                                                showColorStrip = false
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(24.dp)
                                                .clip(CircleShape)
                                                .background(parseComposeColor(hex))
                                                .border(
                                                    width = if (uiState.penColor.equals(hex, true)) 2.5.dp else 1.dp,
                                                    color = if (uiState.penColor.equals(hex, true)) palette.uiAccent else palette.uiLine,
                                                    shape = CircleShape
                                                )
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        AnimatedContent(targetState = capsuleExpanded, label = "PhoneCapsule") { expanded ->
            if (!expanded) {
                LiquidGlassSurface(
                    modifier = Modifier
                        .size(52.dp)
                        .clickable(role = Role.Button) { onSetCapsuleExpanded(true) },
                    shape = CircleShape
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Rounded.ExpandLess,
                            contentDescription = "Expand toolbar",
                            tint = palette.uiAccent,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
            } else {
                LiquidGlassSurface(shape = RoundedCornerShape(9999.dp)) {
                    Row(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        listOf(
                            RibbonTab.DRAW to "Draw",
                            RibbonTab.PAPER to "Paper"
                        ).forEach { (tab, label) ->
                            val active = uiState.activeTab == tab
                            Box(
                                modifier = Modifier
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(9999.dp))
                                    .background(if (active) palette.uiActive else Color.Transparent)
                                    .clickable { onSelectTab(tab) }
                                    .padding(horizontal = 16.dp),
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
                        Box(
                            modifier = Modifier
                                .height(48.dp)
                                .clip(RoundedCornerShape(9999.dp))
                                .clickable(onClick = onOpenNoteTools)
                                .padding(horizontal = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = "Note tools", tint = palette.uiAccent, modifier = Modifier.size(18.dp))
                        }
                        Box(
                            modifier = Modifier
                                .height(48.dp)
                                .clip(RoundedCornerShape(9999.dp))
                                .clickable(onClick = onAddPage)
                                .padding(horizontal = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("New Pg", style = MaterialTheme.typography.labelMedium, color = palette.uiText)
                        }
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .semantics { contentDescription = "Collapse toolbar" }
                                .clickable { onSetCapsuleExpanded(false) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.ExpandMore, contentDescription = null, tint = palette.uiMuted)
                        }
                    }
                }
            }
        }
    }

    // Pages Modal Bottom Sheet
    if (uiState.showPagePicker && note != null) {
        val sheetState = rememberModalBottomSheetState()
        ModalBottomSheet(
            onDismissRequest = onTogglePagePicker,
            sheetState = sheetState,
            containerColor = palette.surfaceSolid,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            PagePickerContent(
                note = note,
                currentIndex = uiState.currentPageIndex,
                onSelectPage = onSelectPage,
                onAddPage = onAddPage,
                onDeletePage = onDeletePage,
                onToggleBookmark = onToggleBookmark
            )
        }
    }
}

@Composable
private fun PhoneQuickIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val palette = LocalAuraPalette.current
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(if (active) palette.uiActive else Color.Transparent)
            .semantics { contentDescription = label }
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = when {
                !enabled -> palette.uiMuted.copy(alpha = 0.35f)
                active -> palette.uiAccent
                else -> palette.uiText
            },
            modifier = Modifier.size(22.dp)
        )
    }
}
