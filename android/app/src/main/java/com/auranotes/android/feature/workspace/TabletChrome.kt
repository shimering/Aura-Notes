package com.auranotes.android.feature.workspace

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatAlignLeft
import androidx.compose.material.icons.automirrored.rounded.FormatAlignRight
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.TrendingFlat
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.FormatAlignCenter
import androidx.compose.material.icons.rounded.FormatBold
import androidx.compose.material.icons.rounded.FormatClear
import androidx.compose.material.icons.rounded.FormatItalic
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.FormatStrikethrough
import androidx.compose.material.icons.rounded.FormatUnderlined
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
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
import com.auranotes.android.core.model.TabletDockEdge
import com.auranotes.android.core.ui.components.LiquidGlassSurface
import com.auranotes.android.core.ui.theme.LocalAuraPalette
import com.auranotes.android.core.ui.theme.PAGE_COLORS
import com.auranotes.android.core.ui.theme.parseComposeColor
import com.auranotes.android.feature.richtext.RichFormatCommand
import kotlin.math.roundToInt

/**
 * Tablet 3-island Liquid Glass header, Paper/Type/Insert ribbon bars,
 * zoom capsule, page picker popover, and Focus Mode.
 */
@Composable
fun BoxScope.TabletChromeOverlay(
    note: Note?,
    page: NotePage?,
    uiState: WorkspaceUiState,
    dockEdge: TabletDockEdge,
    onOpenNotes: () -> Unit,
    onTitleChange: (String) -> Unit,
    onSelectTab: (RibbonTab) -> Unit,
    onToggleFocusMode: () -> Unit,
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
    onResetZoom: () -> Unit,
    onFitPage: () -> Unit,
    onOpenSync: () -> Unit,
    onAddTextBox: () -> Unit,
    onPickPicture: () -> Unit,
    onInsertTable: () -> Unit,
    onScanDocument: () -> Unit,
    onImportPdf: () -> Unit,
    onOpenNoteTools: () -> Unit,
    onToggleArrowCreate: (ArrowKind) -> Unit,
    onRichFormat: (RichFormatCommand) -> Unit,
    onRichTextColor: (Int?) -> Unit,
    onRichHighlightColor: (Int?) -> Unit,
    onTextBoxAlign: (String) -> Unit,
    onNotifyComingSoon: (String) -> Unit
) {
    val palette = LocalAuraPalette.current
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    if (uiState.isFocusMode) {
        // Focus Mode keeps only the Exit button top-right
        LiquidGlassSurface(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = statusTop + 10.dp, end = 12.dp)
                .size(48.dp)
                .clickable(role = Role.Button, onClick = onToggleFocusMode),
            shape = CircleShape
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.CloseFullscreen,
                    contentDescription = "Exit focus mode",
                    tint = palette.uiText,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        return
    }

    // Optical top gradient veil behind floating islands
    Box(
        modifier = Modifier
            .align(Alignment.TopCenter)
            .fillMaxWidth()
            .height(statusTop + 76.dp)
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        palette.desk.copy(alpha = 0.85f),
                        palette.desk.copy(alpha = 0f)
                    )
                )
            )
    )

    // 3 Floating Liquid Glass Header Islands
    Row(
        modifier = Modifier
            .align(Alignment.TopCenter)
            .fillMaxWidth()
            .padding(top = statusTop + 8.dp, start = 12.dp, end = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Leading island: Notes toggle + Note Title
        LiquidGlassSurface(
            modifier = Modifier.widthIn(max = 340.dp),
            shape = RoundedCornerShape(9999.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .semantics { contentDescription = "Open notes" }
                        .clickable(role = Role.Button, onClick = onOpenNotes),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Menu, contentDescription = null, tint = palette.uiText, modifier = Modifier.size(22.dp))
                }
                BasicTextField(
                    value = note?.title ?: "",
                    onValueChange = onTitleChange,
                    singleLine = true,
                    textStyle = TextStyle(
                        color = palette.uiText,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    cursorBrush = SolidColor(palette.uiAccent),
                    decorationBox = { inner ->
                        Box(
                            modifier = Modifier
                                .padding(end = 16.dp)
                                .widthIn(min = 120.dp, max = 260.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (note?.title.isNullOrEmpty()) {
                                Text(
                                    text = "Untitled Note",
                                    color = palette.uiMuted,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            inner()
                        }
                    }
                )
            }
        }

        // Center island: Mode Tabs
        LiquidGlassSurface(shape = RoundedCornerShape(9999.dp)) {
            Row(
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RibbonTab.entries.forEach { tab ->
                    val active = uiState.activeTab == tab
                    Box(
                        modifier = Modifier
                            .height(48.dp)
                            .clip(RoundedCornerShape(9999.dp))
                            .background(if (active) palette.uiActive else Color.Transparent)
                            .border(
                                width = if (active) 1.dp else 0.dp,
                                color = if (active) palette.uiAccent.copy(alpha = 0.45f) else Color.Transparent,
                                shape = RoundedCornerShape(9999.dp)
                            )
                            .semantics { selected = active }
                            .clickable(role = Role.Tab) { onSelectTab(tab) }
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = tab.tabletLabel,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = if (active) palette.uiAccent else palette.uiText
                        )
                    }
                }
            }
        }

        // Trailing island: Save Status + Pages 1/N + Focus Mode
        LiquidGlassSurface(shape = RoundedCornerShape(9999.dp)) {
            Row(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                val (statusIcon, statusText, statusTint) = when {
                    uiState.isSaving -> Triple(Icons.Rounded.Sync, "Saving", palette.warning)
                    !uiState.isOnline -> Triple(Icons.Rounded.CloudOff, "Offline", palette.warning)
                    uiState.syncError != null -> Triple(Icons.Rounded.ErrorOutline, "Sync failed", palette.warning)
                    uiState.isSyncing -> Triple(Icons.Rounded.Sync, "Syncing", palette.uiAccent)
                    else -> Triple(Icons.Rounded.Check, "Saved", palette.uiAccent)
                }
                Row(
                    modifier = Modifier
                        .height(48.dp)
                        .clip(RoundedCornerShape(9999.dp))
                        .clickable(role = Role.Button, onClick = onOpenSync)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = statusIcon,
                        contentDescription = statusText,
                        tint = statusTint,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (statusTint == palette.warning) palette.warning else palette.uiText
                    )
                }

                Box(
                    modifier = Modifier
                        .height(48.dp)
                        .clip(RoundedCornerShape(9999.dp))
                        .background(if (uiState.showPagePicker) palette.uiActive else Color.Transparent)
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

                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .semantics { contentDescription = "Focus mode" }
                        .clickable(role = Role.Button, onClick = onToggleFocusMode),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.OpenInFull, contentDescription = null, tint = palette.uiText, modifier = Modifier.size(18.dp))
                }
            }
        }
    }

    // Secondary floating ribbon bar when Paper / Type / Insert tab is active
    if (uiState.activeTab != RibbonTab.DRAW && page != null) {
        val barTopOffset = if (dockEdge == TabletDockEdge.TOP) statusTop + 132.dp else statusTop + 68.dp
        LiquidGlassSurface(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = barTopOffset, start = 16.dp, end = 16.dp),
            shape = RoundedCornerShape(9999.dp)
        ) {
            when (uiState.activeTab) {
                RibbonTab.PAPER -> PaperRibbonContent(
                    page = page,
                    onSetLayout = onSetPageLayout,
                    onSetBackground = onSetInkBackground,
                    onSetPageColor = onSetPageColor
                )
                RibbonTab.TYPE -> TypeRibbonContent(
                    hasEditingBox = uiState.editingTextBoxId != null,
                    onAddTextBox = onAddTextBox,
                    onRichFormat = onRichFormat,
                    onRichTextColor = onRichTextColor,
                    onRichHighlightColor = onRichHighlightColor,
                    onAlign = onTextBoxAlign
                )
                RibbonTab.INSERT -> Row(
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    RibbonChip("Text Box", Icons.Rounded.TextFields, active = false, onClick = onAddTextBox)
                    RibbonChip("Picture", Icons.Rounded.Image, active = false, onClick = onPickPicture)
                    RibbonChip(
                        "Arrow",
                        Icons.AutoMirrored.Rounded.TrendingFlat,
                        active = uiState.arrowCreateKind == ArrowKind.STRAIGHT,
                        onClick = { onToggleArrowCreate(ArrowKind.STRAIGHT) }
                    )
                    RibbonChip(
                        "Curved Arrow",
                        Icons.Rounded.Timeline,
                        active = uiState.arrowCreateKind == ArrowKind.CURVED,
                        onClick = { onToggleArrowCreate(ArrowKind.CURVED) }
                    )
                    VerticalDivider(modifier = Modifier.height(22.dp), color = palette.uiLine)
                    RibbonChip("New Page", Icons.Rounded.Add, active = false, onClick = onAddPage)
                    RibbonChip("Table", Icons.Rounded.GridOn, active = uiState.activeTableSelection != null, onClick = onInsertTable)
                    RibbonChip("Scan", Icons.Rounded.DocumentScanner, active = false, onClick = onScanDocument)
                    RibbonChip("Import PDF", Icons.Rounded.PictureAsPdf, active = false, onClick = onImportPdf)
                    RibbonChip("Tools & AI", Icons.Rounded.AutoAwesome, active = uiState.showNoteTools, onClick = onOpenNoteTools)
                }
                RibbonTab.DRAW -> Unit
            }
        }
    }

    // Bottom-right Zoom Capsule (lifts up when toolbar is docked at BOTTOM)
    val zoomBottomPad = if (dockEdge == TabletDockEdge.BOTTOM) navBottom + 84.dp else navBottom + 16.dp
    val zoomEndPad = if (dockEdge == TabletDockEdge.RIGHT) 78.dp else 16.dp
    LiquidGlassSurface(
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(bottom = zoomBottomPad, end = zoomEndPad),
        shape = RoundedCornerShape(9999.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .semantics { contentDescription = "Zoom out" }
                    .clickable(onClick = onZoomOut),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Remove, contentDescription = null, tint = palette.uiText, modifier = Modifier.size(18.dp))
            }
            Box(
                modifier = Modifier
                    .height(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onResetZoom)
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "${(uiState.camera.zoom * 100).roundToInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.uiText
                )
            }
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .semantics { contentDescription = "Zoom in" }
                    .clickable(onClick = onZoomIn),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, tint = palette.uiText, modifier = Modifier.size(18.dp))
            }
            VerticalDivider(modifier = Modifier.height(20.dp).padding(horizontal = 2.dp), color = palette.uiLine)
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .semantics { contentDescription = "Fit page" }
                    .clickable(onClick = onFitPage),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.FitScreen, contentDescription = null, tint = palette.uiText, modifier = Modifier.size(18.dp))
            }
        }
    }

    // Top-right Page Picker Popover
    if (uiState.showPagePicker && note != null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(onClick = onTogglePagePicker)
        ) {
            LiquidGlassSurface(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = statusTop + 64.dp, end = 12.dp)
                    .width(340.dp)
                    .clickable(enabled = false) {},
                shape = RoundedCornerShape(24.dp),
                thick = true,
                elevation = 18.dp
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
}

@Composable
fun PaperRibbonContent(
    page: NotePage,
    onSetLayout: (PageLayout) -> Unit,
    onSetBackground: (InkBackground) -> Unit,
    onSetPageColor: (String?) -> Unit
) {
    val palette = LocalAuraPalette.current
    val curLayout = page.pageLayout ?: PageLayout.PORTRAIT
    val curBg = page.inkBackground ?: InkBackground.NONE

    Row(
        modifier = Modifier
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        listOf(
            PageLayout.PORTRAIT to "Portrait",
            PageLayout.LANDSCAPE to "Landscape",
            PageLayout.CANVAS to "Canvas"
        ).forEach { (layout, label) ->
            RibbonChip(label, active = curLayout == layout) { onSetLayout(layout) }
        }
        VerticalDivider(modifier = Modifier.height(22.dp).padding(horizontal = 4.dp), color = palette.uiLine)
        listOf(
            InkBackground.NONE to "Blank",
            InkBackground.RULED to "Ruled",
            InkBackground.GRID to "Grid",
            InkBackground.DOTTED to "Dotted"
        ).forEach { (bg, label) ->
            RibbonChip(label, active = curBg == bg) { onSetBackground(bg) }
        }
        VerticalDivider(modifier = Modifier.height(22.dp).padding(horizontal = 4.dp), color = palette.uiLine)
        PAGE_COLORS.forEach { sw ->
            val active = page.pageColor.equals(sw.hex, ignoreCase = true) || (page.pageColor == null && sw.hex == null)
            val swatchColor = if (sw.hex == null) palette.paper else parseComposeColor(sw.hex)
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .semantics { contentDescription = "${sw.name} paper" }
                    .clickable { onSetPageColor(sw.hex) },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(swatchColor)
                        .border(
                            width = if (active) 2.5.dp else 1.dp,
                            color = if (active) palette.uiAccent else palette.uiLine,
                            shape = RoundedCornerShape(6.dp)
                        )
                )
            }
        }
    }
}

@Composable
private fun RibbonChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    active: Boolean,
    onClick: () -> Unit
) {
    val palette = LocalAuraPalette.current
    Row(
        modifier = Modifier
            .height(44.dp)
            .clip(RoundedCornerShape(9999.dp))
            .background(if (active) palette.uiActive else Color.Transparent)
            .border(
                width = if (active) 1.dp else 0.dp,
                color = if (active) palette.uiAccent.copy(alpha = 0.45f) else Color.Transparent,
                shape = RoundedCornerShape(9999.dp)
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        icon?.let { Icon(it, contentDescription = null, tint = if (active) palette.uiAccent else palette.uiText, modifier = Modifier.size(16.dp)) }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            color = if (active) palette.uiAccent else palette.uiText
        )
    }
}

@Composable
fun PagePickerContent(
    note: Note,
    currentIndex: Int,
    onSelectPage: (Int) -> Unit,
    onAddPage: () -> Unit,
    onDeletePage: () -> Unit,
    onToggleBookmark: () -> Unit
) {
    val palette = LocalAuraPalette.current
    val pages = note.allPages()
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Pages (${pages.size})",
                style = MaterialTheme.typography.titleMedium,
                color = palette.uiText
            )
            val isBookmarked = pages.getOrNull(currentIndex)?.bookmarked == true
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onToggleBookmark),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                    contentDescription = "Bookmark current page",
                    tint = if (isBookmarked) palette.pinnedAmber else palette.uiMuted
                )
            }
        }
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .height((pages.size * 50).coerceAtMost(260).dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            itemsIndexed(pages) { index, p ->
                val isCurrent = index == currentIndex
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isCurrent) palette.uiActive else Color.Transparent)
                        .clickable { onSelectPage(index) }
                        .padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (p.bookmarked == true) {
                            Icon(Icons.Rounded.Bookmark, contentDescription = null, tint = palette.pinnedAmber, modifier = Modifier.size(16.dp))
                        }
                        Text(
                            text = "Page ${index + 1}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                            color = if (isCurrent) palette.uiAccent else palette.uiText
                        )
                    }
                    if (isCurrent) {
                        Icon(Icons.Rounded.Check, contentDescription = "Current page", tint = palette.uiAccent, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
        HorizontalDivider(color = palette.uiLine)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.uiAccent)
                    .clickable(onClick = onAddPage),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, tint = if (palette.isDark) Color(0xFF2E125E) else Color.White, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "Add page",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (palette.isDark) Color(0xFF2E125E) else Color.White
                )
            }
            val canDelete = pages.size > 1
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .border(1.dp, if (canDelete) palette.danger.copy(alpha = 0.5f) else palette.uiLine, RoundedCornerShape(14.dp))
                    .clickable(enabled = canDelete, onClick = onDeletePage),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Rounded.DeleteOutline,
                    contentDescription = null,
                    tint = if (canDelete) palette.danger else palette.uiMuted.copy(alpha = 0.4f),
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "Delete",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (canDelete) palette.danger else palette.uiMuted.copy(alpha = 0.4f)
                )
            }
        }
    }
}

@Composable
private fun TypeRibbonContent(
    hasEditingBox: Boolean,
    onAddTextBox: () -> Unit,
    onRichFormat: (RichFormatCommand) -> Unit,
    onRichTextColor: (Int?) -> Unit,
    onRichHighlightColor: (Int?) -> Unit,
    onAlign: (String) -> Unit
) {
    val palette = LocalAuraPalette.current
    Row(
        modifier = Modifier
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        RibbonChip("New Text Box", Icons.Rounded.TextFields, active = false, onClick = onAddTextBox)
        VerticalDivider(modifier = Modifier.height(22.dp).padding(horizontal = 2.dp), color = palette.uiLine)

        FormatIconButton(Icons.Rounded.FormatBold, "Bold", enabled = hasEditingBox) { onRichFormat(RichFormatCommand.BOLD) }
        FormatIconButton(Icons.Rounded.FormatItalic, "Italic", enabled = hasEditingBox) { onRichFormat(RichFormatCommand.ITALIC) }
        FormatIconButton(Icons.Rounded.FormatUnderlined, "Underline", enabled = hasEditingBox) { onRichFormat(RichFormatCommand.UNDERLINE) }
        FormatIconButton(Icons.Rounded.FormatStrikethrough, "Strikethrough", enabled = hasEditingBox) { onRichFormat(RichFormatCommand.STRIKETHROUGH) }

        VerticalDivider(modifier = Modifier.height(22.dp).padding(horizontal = 2.dp), color = palette.uiLine)

        RibbonChip("H1", active = false) { if (hasEditingBox) onRichFormat(RichFormatCommand.HEADING_1) else onAddTextBox() }
        RibbonChip("H2", active = false) { if (hasEditingBox) onRichFormat(RichFormatCommand.HEADING_2) else onAddTextBox() }
        FormatIconButton(Icons.Rounded.FormatQuote, "Quote", enabled = hasEditingBox) { onRichFormat(RichFormatCommand.QUOTE) }
        FormatIconButton(Icons.AutoMirrored.Rounded.FormatListBulleted, "Bullet list", enabled = hasEditingBox) { onRichFormat(RichFormatCommand.BULLET_LIST) }
        FormatIconButton(Icons.Rounded.FormatListNumbered, "Numbered list", enabled = hasEditingBox) { onRichFormat(RichFormatCommand.NUMBERED_LIST) }

        VerticalDivider(modifier = Modifier.height(22.dp).padding(horizontal = 2.dp), color = palette.uiLine)

        // Quick text color swatches
        listOf(
            0xFF1E293B.toInt() to "Ink",
            0xFF7C3AED.toInt() to "Violet",
            0xFFDC2626.toInt() to "Red",
            0xFF2563EB.toInt() to "Blue",
            0xFF16A34A.toInt() to "Green"
        ).forEach { (colorInt, name) ->
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .semantics { contentDescription = "Text color $name" }
                    .clickable(enabled = hasEditingBox) { onRichTextColor(colorInt) },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(Color(colorInt))
                        .border(1.dp, palette.uiLine, CircleShape)
                )
            }
        }

        // Quick highlight toggle
        RibbonChip("Highlight", active = false) {
            if (hasEditingBox) onRichHighlightColor(0x66FACC15)
        }

        VerticalDivider(modifier = Modifier.height(22.dp).padding(horizontal = 2.dp), color = palette.uiLine)

        FormatIconButton(Icons.AutoMirrored.Rounded.FormatAlignLeft, "Align left", enabled = true) { onAlign("left") }
        FormatIconButton(Icons.Rounded.FormatAlignCenter, "Align center", enabled = true) { onAlign("center") }
        FormatIconButton(Icons.AutoMirrored.Rounded.FormatAlignRight, "Align right", enabled = true) { onAlign("right") }
        FormatIconButton(Icons.Rounded.FormatClear, "Clear formatting", enabled = hasEditingBox) {
            onRichFormat(RichFormatCommand.CLEAR_FORMATTING)
            onRichTextColor(null)
            onRichHighlightColor(null)
        }
    }
}

@Composable
private fun FormatIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val palette = LocalAuraPalette.current
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .semantics { contentDescription = label }
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) palette.uiText else palette.uiMuted.copy(alpha = 0.45f),
            modifier = Modifier.size(20.dp)
        )
    }
}
