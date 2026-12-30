package com.auranotes.android.feature.sidebar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.auranotes.android.core.model.BUILT_IN_TEMPLATES
import com.auranotes.android.core.model.Note
import com.auranotes.android.core.model.NoteTemplate
import com.auranotes.android.core.ui.components.LiquidGlassSurface
import com.auranotes.android.core.ui.theme.LocalAuraPalette
import com.auranotes.android.core.ui.theme.parseComposeColor
import com.auranotes.android.feature.tools.NoteToolsEngine
import com.auranotes.android.feature.tools.SmartFolder
import com.auranotes.android.feature.workspace.WorkspaceUiState

/**
 * OneNote-style Miller-column Notes Browser mirroring `src/components/Sidebar.tsx`.
 * Full-screen overlay on Phones; floating 28dp Liquid Glass card drawer on Tablets.
 */
@Composable
fun NotesSidebarOverlay(
    allNotes: List<Note>,
    uiState: WorkspaceUiState,
    isPhone: Boolean,
    onDismiss: () -> Unit,
    onSelectNote: (String, String) -> Unit,
    onOpenFolder: (String) -> Unit,
    onCloseColumnFrom: (Int) -> Unit,
    onCreateFromTemplate: (NoteTemplate, String?) -> Unit,
    onCreateFolder: (String, String?) -> Unit,
    onRename: (String, String) -> Unit,
    onTogglePin: (String) -> Unit,
    onMoveToFolder: (String, String?) -> Unit,
    onAddTag: (String, String) -> Unit,
    onRemoveTag: (String, String) -> Unit,
    onDelete: (String) -> Unit,
    onSearchChange: (String) -> Unit,
    onTagFilterChange: (String?) -> Unit,
    onSmartFolderChange: (SmartFolder) -> Unit = {},
    onOpenSettings: () -> Unit,
    onOpenSyncNotice: () -> Unit
) {
    val palette = LocalAuraPalette.current
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    var showTemplatesDialog by remember { mutableStateOf(false) }
    var folderModalParentId by remember { mutableStateOf<String?>(null) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<Note?>(null) }
    var tagTarget by remember { mutableStateOf<Note?>(null) }
    var moveTarget by remember { mutableStateOf<Note?>(null) }
    var deleteTarget by remember { mutableStateOf<Note?>(null) }

    val allTags = remember(allNotes) {
        allNotes.flatMap { it.tags }.distinct().sorted()
    }
    val allFolders = remember(allNotes) {
        allNotes.filter { it.isFolderEntry }
    }

    val isFiltering = uiState.searchQuery.isNotBlank() ||
        uiState.activeTagFilter != null ||
        uiState.activeSmartFolder != SmartFolder.ALL
    val filteredNotes = remember(allNotes, uiState.searchQuery, uiState.activeTagFilter, uiState.activeSmartFolder) {
        val q = uiState.searchQuery.trim().lowercase()
        val tag = uiState.activeTagFilter
        val base = if (uiState.activeSmartFolder != SmartFolder.ALL) {
            NoteToolsEngine.filterBySmartFolder(allNotes, uiState.activeSmartFolder)
        } else {
            allNotes
        }
        base.filter { n ->
            if (isFiltering && n.isFolderEntry) return@filter false
            val tagOk = tag == null || n.tags.any { it.equals(tag, ignoreCase = true) }
            val queryOk = q.isEmpty() ||
                n.title.lowercase().contains(q) ||
                n.tags.any { it.lowercase().contains(q) } ||
                NoteToolsEngine.extractNoteFullText(n).lowercase().contains(q)
            tagOk && queryOk
        }
    }

    val sidebarBody: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Aura Notes",
                        style = MaterialTheme.typography.headlineSmall,
                        color = palette.uiText
                    )
                    val noteCount = allNotes.count { !it.isFolderEntry }
                    Text(
                        text = "$noteCount ${if (noteCount == 1) "note" else "notes"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.uiMuted
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(
                        modifier = Modifier
                            .height(48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.uiActive)
                            .clickable { showTemplatesDialog = true }
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Templates",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.uiAccent
                        )
                    }
                    if (!isPhone) {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close notes drawer", tint = palette.uiMuted)
                        }
                    }
                }
            }

            // Search bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (palette.isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.045f))
                    .border(1.dp, palette.uiLine, RoundedCornerShape(16.dp))
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.Search, contentDescription = null, tint = palette.uiMuted, modifier = Modifier.size(18.dp))
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (uiState.searchQuery.isEmpty()) {
                        Text("Search notes or scribbles…", color = palette.uiMuted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    BasicTextField(
                        value = uiState.searchQuery,
                        onValueChange = onSearchChange,
                        singleLine = true,
                        textStyle = TextStyle(color = palette.uiText, fontSize = 15.sp),
                        cursorBrush = SolidColor(palette.uiAccent),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (uiState.searchQuery.isNotEmpty()) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = "Clear search",
                        tint = palette.uiMuted,
                        modifier = Modifier
                            .size(20.dp)
                            .clickable { onSearchChange("") }
                    )
                }
            }

            // Smart Folders strip (All, Pinned, Recent, Ink, PDFs, Bookmarks, Untagged)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SmartFolder.entries.forEach { sf ->
                    TagChip(sf.label, active = uiState.activeSmartFolder == sf) {
                        onSmartFolderChange(sf)
                    }
                }
            }

            // Tag filter chips
            if (allTags.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TagChip("All", active = uiState.activeTagFilter == null) { onTagFilterChange(null) }
                    allTags.forEach { tag ->
                        TagChip("#$tag", active = uiState.activeTagFilter.equals(tag, true)) {
                            onTagFilterChange(if (uiState.activeTagFilter.equals(tag, true)) null else tag)
                        }
                    }
                }
            }

            // Miller Columns or Flat Filtered Results
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (isFiltering) {
                    if (filteredNotes.isEmpty()) {
                        EmptyColumnMessage("No notes found")
                    } else {
                        val byId = allNotes.associateBy { it.id }
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            items(filteredNotes, key = { it.id }) { item ->
                                NoteListRow(
                                    item = item,
                                    isSelected = item.id == uiState.selectedNoteId,
                                    parentName = item.parentId?.let { byId[it]?.title },
                                    onClick = { onSelectNote(item.id, uiState.searchQuery) },
                                    onPin = { onTogglePin(item.id) },
                                    onEditTags = { tagTarget = item },
                                    onRename = { renameTarget = item },
                                    onMove = { moveTarget = item },
                                    onDelete = { deleteTarget = item }
                                )
                            }
                        }
                    }
                } else {
                    val columnParents = listOf<String?>(null) + uiState.millerFolderPath
                    val scrollState = rememberScrollState()
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .horizontalScroll(scrollState)
                    ) {
                        columnParents.forEachIndexed { colIndex, parentId ->
                            val isRoot = parentId == null
                            val folderNote = if (!isRoot) allNotes.firstOrNull { it.id == parentId } else null
                            val children = allNotes.filter { it.parentId == parentId }
                            val colWidth = when {
                                columnParents.size == 1 -> if (isPhone) 340.dp else 296.dp
                                isRoot -> if (isPhone) 176.dp else 260.dp
                                else -> if (isPhone) 204.dp else 248.dp
                            }

                            Column(
                                modifier = Modifier
                                    .width(colWidth)
                                    .fillMaxHeight()
                            ) {
                                if (!isRoot && folderNote != null) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(44.dp)
                                            .padding(end = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(10.dp))
                                                .clickable { onCloseColumnFrom(colIndex - 1) }
                                                .padding(horizontal = 4.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(Icons.Rounded.ChevronLeft, contentDescription = "Back", tint = palette.uiMuted, modifier = Modifier.size(18.dp))
                                            Text(
                                                text = folderNote.title,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = palette.uiText,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(palette.uiActive)
                                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                            ) {
                                                Text("${children.size}", style = MaterialTheme.typography.labelSmall, color = palette.uiAccent)
                                            }
                                        }
                                        Row {
                                            IconButton(
                                                onClick = {
                                                    folderModalParentId = folderNote.id
                                                    showCreateFolderDialog = true
                                                },
                                                modifier = Modifier.size(44.dp)
                                            ) {
                                                Icon(Icons.Rounded.CreateNewFolder, contentDescription = "New subfolder", tint = palette.uiMuted, modifier = Modifier.size(18.dp))
                                            }
                                            IconButton(
                                                onClick = { onCreateFromTemplate(BUILT_IN_TEMPLATES.first(), folderNote.id) },
                                                modifier = Modifier.size(44.dp)
                                            ) {
                                                Icon(Icons.Rounded.Add, contentDescription = "New note in folder", tint = palette.uiAccent, modifier = Modifier.size(18.dp))
                                            }
                                        }
                                    }
                                    HorizontalDivider(color = palette.uiLine)
                                }

                                if (children.isEmpty()) {
                                    EmptyColumnMessage(if (isRoot) "No notes yet" else "Empty folder")
                                } else {
                                    val pinned = if (isRoot) children.filter { it.isPinned } else emptyList()
                                    val recent = if (isRoot) children.filterNot { it.isPinned } else children
                                    LazyColumn(
                                        modifier = Modifier.fillMaxSize(),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        if (pinned.isNotEmpty()) {
                                            item {
                                                Text(
                                                    "Pinned",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = palette.uiMuted,
                                                    modifier = Modifier.padding(start = 8.dp, top = 6.dp, bottom = 2.dp)
                                                )
                                            }
                                            items(pinned, key = { it.id }) { item ->
                                                NoteListRow(
                                                    item = item,
                                                    isSelected = item.id == uiState.selectedNoteId || uiState.millerFolderPath.contains(item.id),
                                                    parentName = null,
                                                    onClick = {
                                                        if (item.isFolderEntry) onOpenFolder(item.id)
                                                        else onSelectNote(item.id, "")
                                                    },
                                                    onPin = { onTogglePin(item.id) },
                                                    onEditTags = { tagTarget = item },
                                                    onRename = { renameTarget = item },
                                                    onMove = { moveTarget = item },
                                                    onDelete = { deleteTarget = item }
                                                )
                                            }
                                            item {
                                                Text(
                                                    "Recent",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = palette.uiMuted,
                                                    modifier = Modifier.padding(start = 8.dp, top = 8.dp, bottom = 2.dp)
                                                )
                                            }
                                        }
                                        items(recent, key = { it.id }) { item ->
                                            NoteListRow(
                                                item = item,
                                                isSelected = item.id == uiState.selectedNoteId || uiState.millerFolderPath.contains(item.id),
                                                parentName = null,
                                                onClick = {
                                                    if (item.isFolderEntry) onOpenFolder(item.id)
                                                    else onSelectNote(item.id, "")
                                                },
                                                onPin = { onTogglePin(item.id) },
                                                onEditTags = { tagTarget = item },
                                                onRename = { renameTarget = item },
                                                onMove = { moveTarget = item },
                                                onDelete = { deleteTarget = item }
                                            )
                                        }
                                    }
                                }
                            }

                            if (colIndex < columnParents.lastIndex) {
                                VerticalDivider(modifier = Modifier.padding(horizontal = 6.dp), color = palette.uiLine)
                            }
                        }
                    }
                }
            }

            // Bottom shortcut bar + New Note button
            HorizontalDivider(color = palette.uiLine)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    IconButton(onClick = onOpenSettings, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.Settings, contentDescription = "Settings", tint = palette.uiText)
                    }
                    IconButton(
                        onClick = {
                            folderModalParentId = uiState.millerFolderPath.lastOrNull()
                            showCreateFolderDialog = true
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Rounded.CreateNewFolder, contentDescription = "New folder", tint = palette.uiText)
                    }
                    IconButton(onClick = onOpenSyncNotice, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.Sync, contentDescription = "Sync status", tint = palette.uiText)
                    }
                }

                Box(
                    modifier = Modifier
                        .height(46.dp)
                        .clip(RoundedCornerShape(15.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFF7544B5), Color(0xFF57328F))
                            )
                        )
                        .clickable { onCreateFromTemplate(BUILT_IN_TEMPLATES.first(), uiState.millerFolderPath.lastOrNull()) }
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Text("New note", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = Color.White)
                    }
                }
            }
        }
    }

    if (isPhone) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.desk)
                .padding(top = statusTop, bottom = navBottom)
        ) {
            sidebarBody()
        }
    } else {
        // Tablet floating rounded Liquid Glass drawer
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.scrim)
                .clickable(onClick = onDismiss)
        ) {
            val cols = (1 + uiState.millerFolderPath.size).coerceAtLeast(1)
            val desiredW = (320 + (cols - 1) * 248).dp.coerceAtMost(maxWidth - 24.dp)
            LiquidGlassSurface(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(top = statusTop + 10.dp, bottom = navBottom + 10.dp, start = 10.dp)
                    .width(desiredW)
                    .fillMaxHeight()
                    .clickable(enabled = false) {},
                shape = RoundedCornerShape(28.dp),
                thick = true,
                elevation = 20.dp
            ) {
                sidebarBody()
            }
        }
    }

    // ---- Dialogs ----

    if (showTemplatesDialog) {
        AlertDialog(
            onDismissRequest = { showTemplatesDialog = false },
            title = { Text("New from template") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    BUILT_IN_TEMPLATES.forEach { tpl ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .border(1.dp, palette.uiLine, RoundedCornerShape(14.dp))
                                .clickable {
                                    showTemplatesDialog = false
                                    onCreateFromTemplate(tpl, uiState.millerFolderPath.lastOrNull())
                                }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(parseComposeColor(tpl.color))
                            )
                            Column {
                                Text(tpl.name, style = MaterialTheme.typography.titleMedium, fontSize = 15.sp, color = palette.uiText)
                                Text(tpl.description, style = MaterialTheme.typography.labelSmall, color = palette.uiMuted)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showTemplatesDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showCreateFolderDialog) {
        var name by remember { mutableStateOf("New Folder") }
        AlertDialog(
            onDismissRequest = { showCreateFolderDialog = false },
            title = { Text("Create folder") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text("Folder name") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showCreateFolderDialog = false
                    onCreateFolder(name, folderModalParentId)
                }) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showCreateFolderDialog = false }) { Text("Cancel") }
            }
        )
    }

    renameTarget?.let { target ->
        var name by remember(target.id) { mutableStateOf(target.title) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text(if (target.isFolderEntry) "Rename folder" else "Rename note") },
            text = {
                OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true)
            },
            confirmButton = {
                TextButton(onClick = {
                    onRename(target.id, name)
                    renameTarget = null
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancel") }
            }
        )
    }

    tagTarget?.let { target ->
        val freshNote = allNotes.firstOrNull { it.id == target.id } ?: target
        var input by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { tagTarget = null },
            title = { Text("Tags (${freshNote.tags.size}/12)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = input,
                            onValueChange = { input = it },
                            singleLine = true,
                            placeholder = { Text("Add a tag…") },
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                onAddTag(freshNote.id, input)
                                input = ""
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = "Add tag", tint = palette.uiAccent)
                        }
                    }
                    if (freshNote.tags.isEmpty()) {
                        Text("No tags yet.", style = MaterialTheme.typography.labelSmall, color = palette.uiMuted)
                    } else {
                        freshNote.tags.forEach { t ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("#$t", style = MaterialTheme.typography.bodyMedium, color = palette.uiText)
                                IconButton(onClick = { onRemoveTag(freshNote.id, t) }, modifier = Modifier.size(40.dp)) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Remove $t", tint = palette.uiMuted, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { tagTarget = null }) { Text("Done") }
            }
        )
    }

    moveTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { moveTarget = null },
            title = { Text("Move \"${target.title}\"") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            onMoveToFolder(target.id, null)
                            moveTarget = null
                        }
                    ) { Text("Top level (All notes)") }
                    allFolders.filter { it.id != target.id }.forEach { folder ->
                        TextButton(
                            onClick = {
                                onMoveToFolder(target.id, folder.id)
                                moveTarget = null
                            }
                        ) { Text(folder.title) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { moveTarget = null }) { Text("Cancel") }
            }
        )
    }

    deleteTarget?.let { target ->
        val msg = if (target.isFolderEntry) {
            "Delete folder \"${target.title}\"? Notes inside will be moved up one level."
        } else {
            "Delete \"${target.title}\"?"
        }
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Confirm delete") },
            text = { Text(msg) },
            confirmButton = {
                TextButton(onClick = {
                    onDelete(target.id)
                    deleteTarget = null
                }) { Text("Delete", color = palette.danger) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun TagChip(label: String, active: Boolean, onClick: () -> Unit) {
    val palette = LocalAuraPalette.current
    Box(
        modifier = Modifier
            .height(40.dp)
            .clip(RoundedCornerShape(9999.dp))
            .background(if (active) palette.uiActive else Color.Transparent)
            .border(
                width = if (active) 1.5.dp else 1.dp,
                color = if (active) palette.uiAccent else palette.uiLine,
                shape = RoundedCornerShape(9999.dp)
            )
            .semantics { selected = active }
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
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

@Composable
private fun NoteListRow(
    item: Note,
    isSelected: Boolean,
    parentName: String?,
    onClick: () -> Unit,
    onPin: () -> Unit,
    onEditTags: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit
) {
    val palette = LocalAuraPalette.current
    var menuOpen by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (isSelected) palette.uiActive else Color.Transparent)
            .border(
                width = if (isSelected) 1.dp else 0.dp,
                color = if (isSelected) palette.uiAccent.copy(alpha = 0.35f) else Color.Transparent,
                shape = RoundedCornerShape(16.dp)
            )
            .clickable(onClick = onClick)
            .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (item.isFolderEntry) {
            Icon(Icons.Rounded.Folder, contentDescription = null, tint = palette.uiAccent, modifier = Modifier.size(20.dp))
        } else {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(parseComposeColor(item.color))
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = item.title.ifBlank { if (item.isFolderEntry) "Untitled Folder" else "Untitled Note" },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    color = palette.uiText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (item.isPinned) {
                    Icon(Icons.Rounded.PushPin, contentDescription = "Pinned", tint = palette.pinnedAmber, modifier = Modifier.size(13.dp))
                }
            }
            val subtitle = buildString {
                if (parentName != null) append("in $parentName")
                if (!item.isFolderEntry && item.inkStrokes.isNotEmpty()) {
                    if (isNotEmpty()) append(" · ")
                    append("${item.inkStrokes.size} strokes")
                }
                if (item.tags.isNotEmpty()) {
                    if (isNotEmpty()) append(" · ")
                    append(item.tags.take(2).joinToString(" ") { "#$it" })
                }
            }
            if (subtitle.isNotEmpty()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.uiMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (item.isFolderEntry) {
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = palette.uiMuted, modifier = Modifier.size(18.dp))
        }

        Box {
            IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Rounded.MoreVert, contentDescription = "More actions", tint = palette.uiMuted, modifier = Modifier.size(18.dp))
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text(if (item.isPinned) "Unpin" else "Pin to top") },
                    onClick = { menuOpen = false; onPin() }
                )
                DropdownMenuItem(
                    text = { Text("Rename") },
                    onClick = { menuOpen = false; onRename() }
                )
                if (!item.isFolderEntry) {
                    DropdownMenuItem(
                        text = { Text("Edit tags") },
                        onClick = { menuOpen = false; onEditTags() }
                    )
                }
                DropdownMenuItem(
                    text = { Text("Move to folder…") },
                    onClick = { menuOpen = false; onMove() }
                )
                DropdownMenuItem(
                    text = { Text("Delete", color = palette.danger) },
                    onClick = { menuOpen = false; onDelete() }
                )
            }
        }
    }
}

@Composable
private fun EmptyColumnMessage(message: String) {
    val palette = LocalAuraPalette.current
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(message, style = MaterialTheme.typography.bodyMedium, color = palette.uiMuted)
    }
}
