package com.auranotes.android.core.data

import com.auranotes.android.core.data.db.NoteDao
import com.auranotes.android.core.data.db.NoteEntity
import com.auranotes.android.core.data.db.NoteRowMeta
import com.auranotes.android.core.model.Note
import com.auranotes.android.core.model.NotePage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class NoteRepositoryPayloadStoreTest {

    private class FakeNoteDao : NoteDao {
        val rows = LinkedHashMap<String, NoteEntity>()
        private val updates = MutableStateFlow(0)
        var chunkReadCount = 0

        private fun toMeta(e: NoteEntity): NoteRowMeta = NoteRowMeta(
            id = e.id,
            updatedAt = e.updatedAt,
            payloadHead = e.payloadJson.take(64),
            payloadLength = e.payloadJson.length
        )

        private fun orderedMetas(): List<NoteRowMeta> = rows.values
            .sortedWith(compareByDescending<NoteEntity> { it.pinned }.thenByDescending { it.updatedAt })
            .map(::toMeta)

        override fun observeAllMeta(): Flow<List<NoteRowMeta>> = updates.map { orderedMetas() }

        override suspend fun getAllMetaOnce(): List<NoteRowMeta> = orderedMetas()

        override suspend fun getMetaById(id: String): NoteRowMeta? = rows[id]?.let(::toMeta)

        override suspend fun readPayloadChunk(id: String, start1Based: Int, chunkLen: Int): String? {
            chunkReadCount++
            val text = rows[id]?.payloadJson ?: return null
            val start0 = (start1Based - 1).coerceAtLeast(0)
            if (start0 >= text.length) return ""
            val end = (start0 + chunkLen).coerceAtMost(text.length)
            return text.substring(start0, end)
        }

        override suspend fun markPayloadOffloaded(id: String, marker: String, maxSearchableChars: Int) {
            val cur = rows[id] ?: return
            rows[id] = cur.copy(
                payloadJson = marker,
                searchableText = cur.searchableText.take(maxSearchableChars)
            )
            updates.value++
        }

        override suspend fun count(): Int = rows.size

        override suspend fun upsert(entity: NoteEntity) {
            rows[entity.id] = entity
            updates.value++
        }

        override suspend fun deleteById(id: String) {
            rows.remove(id)
            updates.value++
        }

        override suspend fun promoteChildren(deletedFolderId: String, newParentId: String?, now: Long) {
            for ((k, v) in rows.toMap()) {
                if (v.parentId == deletedFolderId) {
                    rows[k] = v.copy(parentId = newParentId, updatedAt = now)
                }
            }
            updates.value++
        }

        override suspend fun searchFtsMeta(ftsQuery: String): List<NoteRowMeta> = orderedMetas()
    }

    private fun tempDir(): File = Files.createTempDirectory("aura-payload-test").toFile()

    @Test
    fun `saving a 4MB note keeps SQLite row tiny and round-trips losslessly`() = runTest {
        val dir = tempDir()
        try {
            val dao = FakeNoteDao()
            val store = NotePayloadStore(dir)
            val repo = NoteRepository(dao, store)

            // ~4 MB base64 image exceeding Android's 2 MB CursorWindow limit
            val largePdfImage = "data:image/jpeg;base64," + "A".repeat(4_000_000)
            val largePdfText = "searchable ".repeat(40_000) // > 400k chars
            val bigNote = Note(
                id = "big-pdf-note",
                title = "Big PDF",
                createdAt = 1_000L,
                updatedAt = 2_000L,
                pdfImage = largePdfImage,
                pdfText = largePdfText,
                extraPages = listOf(
                    NotePage(id = "p2", pdfImage = "data:image/jpeg;base64," + "B".repeat(500_000))
                )
            )

            repo.saveNote(bigNote)

            val storedRow = dao.rows["big-pdf-note"]
            assertNotNull(storedRow)
            assertTrue(
                "DB payload_json should be a tiny @file marker, was ${storedRow!!.payloadJson.length} chars",
                NotePayloadStore.isFileMarker(storedRow.payloadJson) && storedRow.payloadJson.length < 64
            )
            assertTrue(
                "searchable_text should be capped <= MAX_SEARCHABLE_CHARS",
                storedRow.searchableText.length <= NoteRepository.MAX_SEARCHABLE_CHARS
            )

            // Read back through a fresh repository instance (cold cache)
            val freshRepo = NoteRepository(dao, NotePayloadStore(dir))
            val loaded = freshRepo.getNote("big-pdf-note")
            assertEquals(bigNote, loaded)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `migrates legacy 3MB inline SQLite row via chunked reads with zero data loss`() = runTest {
        val dir = tempDir()
        try {
            val dao = FakeNoteDao()
            val store = NotePayloadStore(dir)

            val legacyNote = Note(
                id = "legacy-huge-note",
                title = "Legacy Synced Note",
                createdAt = 1_000L,
                updatedAt = 3_000L,
                pdfImage = "data:image/jpeg;base64," + "Z".repeat(3_200_000)
            )
            val rawLegacyJson = AuraJson.encodeToString(legacyNote)
            assertTrue(rawLegacyJson.length > 3_000_000)

            // Seed a legacy inline row directly into SQLite (just like pre-fix aura_notes.db)
            dao.rows[legacyNote.id] = NoteEntity(
                id = legacyNote.id,
                title = legacyNote.title,
                parentId = null,
                isFolder = false,
                pinned = false,
                color = legacyNote.color,
                tagsJson = "[]",
                payloadJson = rawLegacyJson,
                searchableText = "X".repeat(300_000),
                createdAt = legacyNote.createdAt,
                updatedAt = legacyNote.updatedAt
            )

            val repo = NoteRepository(dao, store)
            val observed = repo.notes.first()

            assertEquals(1, observed.size)
            assertEquals(legacyNote.id, observed.first().id)
            assertEquals(legacyNote.title, observed.first().title)
            assertEquals(
                "List summary should replace large pdfImage with lightweight marker",
                NotePayloadStore.PDF_PLACEHOLDER,
                observed.first().pdfImage
            )
            assertEquals(
                "Full getNote() must return lossless migrated note",
                legacyNote,
                repo.getNote(legacyNote.id)
            )
            assertTrue("Should have read in multiple safe chunks", dao.chunkReadCount >= 12)
            assertTrue(
                "Legacy DB row should now hold @file marker",
                NotePayloadStore.isFileMarker(dao.rows[legacyNote.id]!!.payloadJson)
            )
            assertTrue(
                "Legacy oversized searchable_text should be capped",
                dao.rows[legacyNote.id]!!.searchableText.length <= NoteRepository.MAX_SEARCHABLE_CHARS
            )
            assertTrue("Payload file should exist on disk", store.exists(legacyNote.id))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `saveDownloadedNoteFile streams large note without re-serialization and strips base64 from list summary`() = runTest {
        val dir = tempDir()
        try {
            val dao = FakeNoteDao()
            val store = NotePayloadStore(dir)
            val repo = NoteRepository(dao, store)

            val hugeInlineImg = "<img src=\"data:image/png;base64," + "Q".repeat(4_000_000) + "\"><p>Hello</p>"
            val remoteNote = Note(
                id = "remote-png-note",
                title = "Big PNG",
                content = hugeInlineImg,
                createdAt = 100L,
                updatedAt = 500L
            )
            val tmp = repo.createTempDownloadFile("test")
            tmp.writeText(SyncWireJson.encodeToString(remoteNote), Charsets.UTF_8)

            val summary = repo.saveDownloadedNoteFile(tmp, expectedId = remoteNote.id, localUpdatedAt = null)
            assertNotNull(summary)
            assertTrue("Summary content should strip 4MB inline base64", summary!!.content.length < 256)
            assertTrue("Summary should still retain surrounding HTML text", summary.content.contains("<p>Hello</p>"))
            assertEquals(remoteNote, repo.getNote(remoteNote.id))
            assertEquals(mapOf(remoteNote.id to 500L), repo.getAllUpdatedAtMap())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `deleteLocalOnly removes both DB row and payload file and same-ms updates invalidate cache`() = runTest {
        val dir = tempDir()
        try {
            val dao = FakeNoteDao()
            val store = NotePayloadStore(dir)
            val repo = NoteRepository(dao, store)

            val v1 = Note(id = "n1", title = "V1", createdAt = 10L, updatedAt = 100L)
            val v2 = Note(id = "n1", title = "V2", createdAt = 10L, updatedAt = 100L)
            repo.saveNote(v1)
            assertEquals("V1", repo.getNote("n1")?.title)

            repo.saveNote(v2)
            assertEquals("V2", repo.getNote("n1")?.title)

            repo.deleteLocalOnly("n1")
            assertNull(repo.getNote("n1"))
            assertFalse(store.exists("n1"))
        } finally {
            dir.deleteRecursively()
        }
    }
}
