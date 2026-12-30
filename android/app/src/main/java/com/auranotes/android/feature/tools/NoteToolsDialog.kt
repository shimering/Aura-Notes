package com.auranotes.android.feature.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.auranotes.android.core.model.Note
import com.auranotes.android.core.model.NotePage
import com.auranotes.android.core.ui.components.LiquidGlassSurface
import com.auranotes.android.core.ui.theme.LocalAuraPalette

/**
 * Multi-page Note Tools dialog combining:
 * - Find in Note across all pages
 * - Offline ML Kit Digital Ink Handwriting OCR (English / Arabic) + Insert as Text Box
 * - Local Extractive Highlights & optional Gemini AI Summary
 * - Linked Notes & Backlinks
 * - PDF Import, Multi-Page PDF Export & ML Kit Document Scanner
 */
@Composable
fun NoteToolsDialog(
    note: Note,
    page: NotePage,
    allNotes: List<Note>,
    geminiApiKey: String,
    isOcrBusy: Boolean,
    isSummaryBusy: Boolean,
    summaryOutput: String?,
    toolsError: String?,
    onJumpToPage: (Int) -> Unit,
    onRunOcr: (languageTag: String) -> Unit,
    onInsertRecognizedText: (String) -> Unit,
    onRunLocalHighlights: () -> Unit,
    onRunGeminiSummary: () -> Unit,
    onToggleLinkNote: (targetNoteId: String) -> Unit,
    onOpenLinkedNote: (noteId: String) -> Unit,
    onImportPdf: () -> Unit,
    onExportPdf: () -> Unit,
    onScanDocument: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalAuraPalette.current
    var findQuery by remember { mutableStateOf("") }
    var ocrLang by remember { mutableStateOf("en-US") }
    val findHits = remember(note, findQuery) { NoteToolsEngine.findPagesMatching(note, findQuery) }
    val backlinks = remember(allNotes, note.id) { NoteToolsEngine.findBacklinks(allNotes, note.id) }
    val linkableNotes = remember(allNotes, note.id) {
        allNotes.filter { !it.isFolderEntry && it.id != note.id }.take(12)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        LiquidGlassSurface(
            modifier = Modifier
                .widthIn(max = 580.dp)
                .fillMaxWidth(0.92f)
                .heightIn(max = 760.dp),
            shape = RoundedCornerShape(28.dp),
            thick = true,
            solid = true,
            elevation = 20.dp
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Note Tools & AI", style = MaterialTheme.typography.headlineSmall, color = palette.uiText)
                    IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close tools", tint = palette.uiMuted)
                    }
                }

                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    toolsError?.let { err ->
                        Text(err, style = MaterialTheme.typography.labelMedium, color = palette.danger)
                    }

                    // 1. PDF & Document Scanner
                    ToolsSectionHeader("PDF & Document Scanner")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onDismiss(); onScanDocument() },
                            modifier = Modifier.weight(1f).height(46.dp)
                        ) {
                            Icon(Icons.Rounded.DocumentScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Scan", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { onDismiss(); onImportPdf() },
                            modifier = Modifier.weight(1f).height(46.dp)
                        ) {
                            Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Import PDF", maxLines = 1)
                        }
                        Button(
                            onClick = { onDismiss(); onExportPdf() },
                            modifier = Modifier.weight(1f).height(46.dp)
                        ) {
                            Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Export PDF", maxLines = 1)
                        }
                    }

                    HorizontalDivider(color = palette.uiLine)

                    // 2. Find across pages
                    ToolsSectionHeader("Find in Note (${note.pageCount()} page${if (note.pageCount() == 1) "" else "s"})")
                    OutlinedTextField(
                        value = findQuery,
                        onValueChange = { findQuery = it },
                        label = { Text("Search text, PDF text & handwriting") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (findQuery.isNotBlank()) {
                        if (findHits.isEmpty()) {
                            Text("No matches in this note.", style = MaterialTheme.typography.labelSmall, color = palette.uiMuted)
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                findHits.forEach { hit ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(palette.uiActive)
                                            .clickable {
                                                onJumpToPage(hit.pageIndex)
                                                onDismiss()
                                            }
                                            .padding(10.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            "P${hit.pageIndex + 1}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = palette.uiAccent
                                        )
                                        Text(
                                            hit.snippet,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = palette.uiText,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = palette.uiLine)

                    // 3. Offline ML Kit Handwriting Recognition (Digital Ink)
                    ToolsSectionHeader("Handwriting OCR (Offline ML Kit)")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        listOf("en-US" to "English", "ar" to "العربية").forEach { (tag, label) ->
                            val active = ocrLang == tag
                            Box(
                                modifier = Modifier
                                    .height(42.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (active) palette.uiActive else palette.surfaceSolid)
                                    .border(1.dp, if (active) palette.uiAccent else palette.uiLine, RoundedCornerShape(12.dp))
                                    .clickable { ocrLang = tag }
                                    .padding(horizontal = 14.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    color = if (active) palette.uiAccent else palette.uiText
                                )
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        Button(
                            onClick = { onRunOcr(ocrLang) },
                            enabled = !isOcrBusy && page.inkStrokes.isNotEmpty(),
                            modifier = Modifier.height(44.dp)
                        ) {
                            if (isOcrBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("Recognizing…")
                            } else {
                                Icon(Icons.Rounded.Draw, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Recognize Ink")
                            }
                        }
                    }
                    page.recognizedText?.takeIf { it.isNotBlank() }?.let { rec ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .border(1.dp, palette.uiLine, RoundedCornerShape(14.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(rec, style = MaterialTheme.typography.bodyMedium, color = palette.uiText)
                            TextButton(onClick = { onInsertRecognizedText(rec); onDismiss() }) {
                                Icon(Icons.Rounded.TextFields, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Insert as Text Box")
                            }
                        }
                    }

                    HorizontalDivider(color = palette.uiLine)

                    // 4. Summary (Offline Highlights & optional Gemini AI)
                    ToolsSectionHeader("Summary & Key Highlights")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onRunLocalHighlights,
                            enabled = !isSummaryBusy,
                            modifier = Modifier.weight(1f).height(46.dp)
                        ) {
                            Text("Local Highlights")
                        }
                        Button(
                            onClick = onRunGeminiSummary,
                            enabled = !isSummaryBusy && geminiApiKey.isNotBlank(),
                            modifier = Modifier.weight(1f).height(46.dp)
                        ) {
                            if (isSummaryBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("Thinking…")
                            } else {
                                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Gemini Summary")
                            }
                        }
                    }
                    if (geminiApiKey.isBlank()) {
                        Text(
                            "Local Highlights works 100% offline. Add an optional Gemini API key in Settings to enable Gemini AI summaries.",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.uiMuted
                        )
                    }
                    summaryOutput?.takeIf { it.isNotBlank() }?.let { summary ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(palette.uiActive)
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(summary, style = MaterialTheme.typography.bodyMedium, color = palette.uiText)
                            TextButton(onClick = { onInsertRecognizedText(summary); onDismiss() }) {
                                Text("Insert Summary into Page")
                            }
                        }
                    }

                    HorizontalDivider(color = palette.uiLine)

                    // 5. Linked Notes & Backlinks
                    ToolsSectionHeader("Linked Notes & Backlinks")
                    if (backlinks.isNotEmpty()) {
                        Text("Backlinks (${backlinks.size})", style = MaterialTheme.typography.labelSmall, color = palette.uiMuted)
                        backlinks.forEach { bl ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onOpenLinkedNote(bl.id); onDismiss() }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Rounded.Link, contentDescription = null, tint = palette.uiAccent, modifier = Modifier.size(16.dp))
                                Text(bl.title.ifBlank { "Untitled" }, style = MaterialTheme.typography.bodyMedium, color = palette.uiAccent)
                            }
                        }
                    }
                    if (linkableNotes.isNotEmpty()) {
                        Text("Link to another note", style = MaterialTheme.typography.labelSmall, color = palette.uiMuted)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            linkableNotes.forEach { candidate ->
                                val linked = candidate.id in note.linkedNoteIds.orEmpty()
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (linked) palette.uiActive else palette.surfaceSolid)
                                        .border(0.75.dp, if (linked) palette.uiAccent else palette.uiLine, RoundedCornerShape(10.dp))
                                        .clickable { onToggleLinkNote(candidate.id) }
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        candidate.title.ifBlank { "Untitled" },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.uiText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        if (linked) "Linked" else "Link",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (linked) palette.uiAccent else palette.uiMuted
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

@Composable
private fun ToolsSectionHeader(title: String) {
    val palette = LocalAuraPalette.current
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = palette.uiAccent
    )
}
