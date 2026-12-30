package com.auranotes.android.core.data

import com.auranotes.android.core.data.db.NoteDao
import com.auranotes.android.core.data.db.NoteEntity
import com.auranotes.android.core.data.db.NoteRowMeta
import com.auranotes.android.core.model.InkBackground
import com.auranotes.android.core.model.Note
import com.auranotes.android.core.model.NotePage
import com.auranotes.android.core.model.NoteTemplate
import com.auranotes.android.core.model.PageLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

val AuraJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = false
    explicitNulls = false
}

/**
 * Wire JSON codec for Cloudflare Worker sync & JSON backups.
 * Always encodes defaults (`content: ""`, `inkStrokes: []`, `tags: []`) so Worker
 * `validateNote()` accepts every note while omitting null optional fields.
 */
val SyncWireJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
}

@OptIn(ExperimentalSerializationApi::class)
class NoteRepository(
    private val dao: NoteDao,
    private val payloadStore: NotePayloadStore
) {

    companion object {
        const val MAX_TAGS = 12
        const val MAX_TAG_LENGTH = 24

        /**
         * Max characters stored in Room's `searchable_text` / FTS4 column so no SQLite
         * row can ever approach Android's 2 MB CursorWindow limit.
         */
        const val MAX_SEARCHABLE_CHARS = 200_000

        /**
         * Chunk size in characters for safely reading legacy inline `payload_json` rows
         * out of SQLite via `substr()`. Even worst-case 4-byte UTF-8 stays <= 1 MB.
         */
        const val SQLITE_CHUNK_CHARS = 250_000

        private val HTML_TAG_REGEX = Regex("<[^>]+>")
        private val WHITESPACE_REGEX = Regex("\\s+")
    }

    private data class CachedSummary(
        val marker: String,
        val updatedAt: Long,
        val summary: Note
    )

    private val summaryCache = ConcurrentHashMap<String, CachedSummary>()
    private val migrationMutex = Mutex()

    /**
     * Emits lightweight [Note] summaries (base64 blobs stripped) suitable for the sidebar,
     * folder tree, smart folders, and search without pinning hundreds of MB of images in RAM.
     * Use [getNote] to load the full lossless [Note] for editing or export.
     */
    val notes: Flow<List<Note>> = dao.observeAllMeta()
        .map { metas ->
            val activeIds = HashSet<String>(metas.size)
            val resolved = ArrayList<Note>(metas.size)
            for (meta in metas) {
                activeIds.add(meta.id)
                resolveSummary(meta)?.let { resolved.add(it) }
            }
            summaryCache.keys.retainAll(activeIds)
            resolved
        }
        .flowOn(Dispatchers.IO)

    /**
     * Loads the full, lossless [Note] (including all embedded images, PDFs, and ink strokes)
     * directly from streaming disk storage.
     */
    suspend fun getNote(id: String): Note? = withContext(Dispatchers.IO) {
        val meta = dao.getMetaById(id) ?: return@withContext null
        resolveFullNote(meta)
    }

    /**
     * Returns lightweight `id -> updatedAt` metadata directly from SQLite without touching
     * any note payload files on disk — ideal for memory-efficient Account Sync diffing.
     */
    suspend fun getAllUpdatedAtMap(): Map<String, Long> = withContext(Dispatchers.IO) {
        dao.getAllMetaOnce().associate { it.id to it.updatedAt }
    }

    /**
     * Returns the full payload file on disk for streaming upload, ensuring any legacy
     * SQLite row is migrated first.
     */
    suspend fun getPayloadFile(id: String): File? = withContext(Dispatchers.IO) {
        val meta = dao.getMetaById(id) ?: return@withContext null
        if (!NotePayloadStore.isFileMarker(meta.payloadHead)) {
            migrateLegacyRow(meta)
        }
        payloadStore.payloadFile(id)
    }

    fun createTempDownloadFile(prefix: String = "sync_dl"): File =
        payloadStore.createTempFile(prefix)

    /**
     * Parses a streamed downloaded JSON file, validates its ID and freshness, atomically
     * commits the file straight into [NotePayloadStore] (no re-serialization!), writes its
     * tiny sidecar summary, and updates Room metadata. Returns the lightweight summary or
     * null if skipped/invalid.
     */
    suspend fun saveDownloadedNoteFile(
        tempFile: File,
        expectedId: String,
        localUpdatedAt: Long?
    ): Note? = withContext(Dispatchers.IO) {
        val decoded = runCatching {
            BufferedInputStream(FileInputStream(tempFile), 32 * 1024).use { input ->
                SyncWireJson.decodeFromStream<Note>(input)
            }
        }.getOrNull() ?: return@withContext null
        if (decoded.id != expectedId) return@withContext null
        if (localUpdatedAt != null && localUpdatedAt > decoded.updatedAt) return@withContext null

        val summary = NotePayloadStore.toLightweightSummary(decoded)
        val marker = NotePayloadStore.newMarker()
        val entity = encodeMetaEntity(decoded, marker)
        payloadStore.commitTempFile(decoded.id, tempFile, summary)
        summaryCache[decoded.id] = CachedSummary(marker = marker, updatedAt = decoded.updatedAt, summary = summary)
        dao.upsert(entity)
        summary
    }

    suspend fun getAllNotesOnce(): List<Note> = withContext(Dispatchers.IO) {
        dao.getAllMetaOnce().mapNotNull { resolveFullNote(it) }
    }

    suspend fun upsertAll(notes: List<Note>) = withContext(Dispatchers.IO) {
        for (note in notes) {
            persistNote(note)
        }
    }

    suspend fun deleteLocalOnly(id: String) = withContext(Dispatchers.IO) {
        dao.deleteById(id)
        summaryCache.remove(id)
        payloadStore.delete(id)
    }

    suspend fun ensureSeeded(): Note {
        val now = System.currentTimeMillis()
        val id = newId()
        val welcome = Note(
            id = id,
            title = "Welcome to Aura Notes",
            tags = listOf("Quick Start"),
            color = "#7c3aed",
            pinned = true,
            createdAt = now,
            updatedAt = now,
            inkBackground = InkBackground.DOTTED,
            pageLayout = PageLayout.PORTRAIT
        )
        saveNote(welcome)
        return welcome
    }

    suspend fun isEmpty(): Boolean = dao.count() == 0

    suspend fun saveNote(note: Note) = withContext(Dispatchers.IO) {
        persistNote(note)
    }

    suspend fun createFromTemplate(template: NoteTemplate, parentId: String? = null): Note {
        val now = System.currentTimeMillis()
        val note = Note(
            id = newId(),
            title = template.title,
            parentId = parentId,
            tags = template.tags,
            color = template.color,
            createdAt = now,
            updatedAt = now,
            content = template.content,
            inkBackground = template.defaultBackground,
            pageLayout = template.defaultLayout
        )
        saveNote(note)
        return note
    }

    suspend fun createFolder(title: String, parentId: String? = null): Note {
        val now = System.currentTimeMillis()
        val folder = Note(
            id = newId(),
            title = title.trim().ifEmpty { "Untitled Folder" },
            parentId = parentId,
            isFolder = true,
            color = "#7c3aed",
            createdAt = now,
            updatedAt = now
        )
        saveNote(folder)
        return folder
    }

    suspend fun groupNotesInNewFolder(
        draggedId: String,
        targetId: String,
        folderTitle: String
    ): Note? {
        val dragged = getNote(draggedId) ?: return null
        val target = getNote(targetId) ?: return null
        if (dragged.id == target.id) return null
        val folder = createFolder(folderTitle, parentId = target.parentId)
        val now = System.currentTimeMillis()
        saveNote(dragged.copy(parentId = folder.id, updatedAt = now))
        saveNote(target.copy(parentId = folder.id, updatedAt = now))
        return folder
    }

    suspend fun renameNote(id: String, newTitle: String) {
        val existing = getNote(id) ?: return
        val fallback = if (existing.isFolderEntry) "Untitled Folder" else "Untitled Note"
        saveNote(existing.copy(title = newTitle.trim().ifEmpty { fallback }, updatedAt = System.currentTimeMillis()))
    }

    suspend fun togglePin(id: String) {
        val existing = getNote(id) ?: return
        saveNote(existing.copy(pinned = !existing.isPinned, updatedAt = System.currentTimeMillis()))
    }

    suspend fun moveToFolder(id: String, newParentId: String?, allNotes: List<Note>) {
        if (id == newParentId) return
        // Prevent dropping a folder inside one of its own descendants
        if (newParentId != null && isDescendant(candidateId = newParentId, ancestorId = id, allNotes = allNotes)) {
            return
        }
        val existing = getNote(id) ?: return
        saveNote(existing.copy(parentId = newParentId, updatedAt = System.currentTimeMillis()))
    }

    suspend fun addTag(noteId: String, rawTag: String) {
        val existing = getNote(noteId) ?: return
        val cleaned = rawTag.trim().removePrefix("#").trim().take(MAX_TAG_LENGTH)
        if (cleaned.isEmpty()) return
        if (existing.tags.size >= MAX_TAGS) return
        if (existing.tags.any { it.equals(cleaned, ignoreCase = true) }) return
        saveNote(existing.copy(tags = existing.tags + cleaned, updatedAt = System.currentTimeMillis()))
    }

    suspend fun removeTag(noteId: String, tag: String) {
        val existing = getNote(noteId) ?: return
        saveNote(
            existing.copy(
                tags = existing.tags.filterNot { it.equals(tag, ignoreCase = true) },
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun deleteNoteOrFolder(id: String) = withContext(Dispatchers.IO) {
        val existing = getNote(id) ?: return@withContext
        if (existing.isFolderEntry) {
            val now = System.currentTimeMillis()
            val allMetas = dao.getAllMetaOnce()
            for (m in allMetas) {
                val summary = resolveSummary(m) ?: continue
                if (summary.parentId == existing.id) {
                    val fullChild = getNote(m.id) ?: continue
                    persistNote(fullChild.copy(parentId = existing.parentId, updatedAt = now))
                }
            }
            dao.promoteChildren(
                deletedFolderId = existing.id,
                newParentId = existing.parentId,
                now = now
            )
        }
        dao.deleteById(id)
        summaryCache.remove(id)
        payloadStore.delete(id)
    }

    suspend fun createBlankPage(
        inkBackground: InkBackground? = null,
        pageLayout: PageLayout? = null,
        pageColor: String? = null
    ): NotePage = NotePage(
        id = newId(),
        inkBackground = inkBackground,
        pageLayout = pageLayout,
        pageColor = pageColor
    )

    suspend fun findMatchingPageIndex(note: Note, query: String): Int {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return 0
        val pages = note.allPages()
        val idx = pages.indexOfFirst { page ->
            stripHtml(page.content).lowercase().contains(needle) ||
                (page.recognizedText?.lowercase()?.contains(needle) == true) ||
                (page.pdfText?.lowercase()?.contains(needle) == true)
        }
        return if (idx >= 0) idx else 0
    }

    private fun isDescendant(candidateId: String, ancestorId: String, allNotes: List<Note>): Boolean {
        val byId = allNotes.associateBy { it.id }
        var cur: String? = candidateId
        val visited = mutableSetOf<String>()
        while (cur != null && visited.add(cur)) {
            if (cur == ancestorId) return true
            cur = byId[cur]?.parentId
        }
        return false
    }

    private suspend fun persistNote(note: Note) {
        payloadStore.writeNote(note.id, note)
        val summary = NotePayloadStore.toLightweightSummary(note)
        val marker = NotePayloadStore.newMarker()
        summaryCache[note.id] = CachedSummary(marker = marker, updatedAt = note.updatedAt, summary = summary)
        val entity = encodeMetaEntity(note, marker)
        dao.upsert(entity)
    }

    private suspend fun resolveSummary(meta: NoteRowMeta): Note? {
        if (NotePayloadStore.isFileMarker(meta.payloadHead)) {
            summaryCache[meta.id]?.let { cached ->
                if (cached.marker == meta.payloadHead && cached.updatedAt == meta.updatedAt) {
                    return cached.summary
                }
            }
            payloadStore.readSummary(meta.id)?.let { diskSummary ->
                summaryCache[meta.id] = CachedSummary(meta.payloadHead, meta.updatedAt, diskSummary)
                return diskSummary
            }
            // One-time backfill of sidecar `.meta.json` for notes written before summaries existed
            val full = payloadStore.readNote(meta.id) ?: return null
            val summary = NotePayloadStore.toLightweightSummary(full)
            payloadStore.writeSummary(meta.id, summary)
            summaryCache[meta.id] = CachedSummary(meta.payloadHead, meta.updatedAt, summary)
            return summary
        }
        val migrated = migrateLegacyRow(meta) ?: return null
        return NotePayloadStore.toLightweightSummary(migrated)
    }

    private suspend fun resolveFullNote(meta: NoteRowMeta): Note? {
        if (NotePayloadStore.isFileMarker(meta.payloadHead)) {
            return payloadStore.readNote(meta.id)
        }
        return migrateLegacyRow(meta)
    }

    /**
     * Migrates a legacy SQLite row whose full JSON was stored inline in `payload_json`
     * (including rows larger than Android's 2 MB CursorWindow) to [NotePayloadStore]
     * using safe chunked `substr()` reads, with zero data loss.
     */
    private suspend fun migrateLegacyRow(meta: NoteRowMeta): Note? = migrationMutex.withLock {
        val fresh = dao.getMetaById(meta.id) ?: return@withLock null
        if (NotePayloadStore.isFileMarker(fresh.payloadHead)) {
            return@withLock payloadStore.readNote(fresh.id)
        }
        val rawJson = readLegacyPayloadChunked(fresh.id, fresh.payloadLength)
        if (rawJson.isEmpty()) {
            return@withLock payloadStore.readNote(fresh.id)
        }
        val decoded = decodeJson(rawJson) ?: return@withLock null
        val summary = NotePayloadStore.toLightweightSummary(decoded)
        payloadStore.write(fresh.id, rawJson)
        payloadStore.writeSummary(fresh.id, summary)
        val marker = NotePayloadStore.newMarker()
        summaryCache[fresh.id] = CachedSummary(marker = marker, updatedAt = fresh.updatedAt, summary = summary)
        dao.markPayloadOffloaded(fresh.id, marker, MAX_SEARCHABLE_CHARS)
        decoded
    }

    private suspend fun readLegacyPayloadChunked(id: String, totalLength: Int): String {
        if (totalLength <= 0) return ""
        val sb = StringBuilder(totalLength)
        var pos = 1 // SQLite substr() is 1-based
        while (pos <= totalLength) {
            val chunk = dao.readPayloadChunk(id, pos, SQLITE_CHUNK_CHARS)
            if (chunk.isNullOrEmpty()) break
            sb.append(chunk)
            pos += chunk.length
        }
        return sb.toString()
    }

    private fun encodeMetaEntity(note: Note, payloadMarker: String): NoteEntity {
        val tagsJson = AuraJson.encodeToString(note.tags)
        val searchable = buildString {
            append(note.title).append(' ')
            append(note.tags.joinToString(" ")).append(' ')
            note.allPages().forEach { page ->
                if (length >= MAX_SEARCHABLE_CHARS) return@forEach
                if (page.content.isNotBlank()) append(stripHtml(page.content)).append(' ')
                if (!page.recognizedText.isNullOrBlank()) append(page.recognizedText).append(' ')
                if (!page.pdfText.isNullOrBlank()) append(page.pdfText).append(' ')
            }
        }.trim().take(MAX_SEARCHABLE_CHARS)
        return NoteEntity(
            id = note.id,
            title = note.title,
            parentId = note.parentId,
            isFolder = note.isFolderEntry,
            pinned = note.isPinned,
            color = note.color,
            tagsJson = tagsJson,
            payloadJson = payloadMarker,
            searchableText = searchable,
            createdAt = note.createdAt,
            updatedAt = note.updatedAt
        )
    }

    private fun decodeJson(raw: String): Note? = runCatching {
        AuraJson.decodeFromString<Note>(raw)
    }.getOrNull()

    private fun stripHtml(html: String): String =
        html.replace(HTML_TAG_REGEX, " ").replace(WHITESPACE_REGEX, " ").trim()

    fun newId(): String = UUID.randomUUID().toString()
}
