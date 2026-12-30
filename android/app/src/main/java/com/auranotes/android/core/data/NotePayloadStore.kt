package com.auranotes.android.core.data

import com.auranotes.android.core.model.Note
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong

/**
 * Streaming file-backed storage for full Note JSON payloads plus tiny sidecar summaries.
 *
 * - Full payloads live in `filesDir/note_payloads/<sha256(id)>.json` and are read/written
 *   via `encodeToStream`/`decodeFromStream`, avoiding multi-megabyte intermediate `String`
 *   allocations that trigger `OutOfMemoryError` on notes with large embedded images/PDFs.
 * - Tiny `<sha256(id)>.meta.json` summaries strip multi-KB inline base64 blobs so the
 *   sidebar/index (`allNotes`) uses only a few kilobytes of RAM across dozens of notes.
 */
@OptIn(ExperimentalSerializationApi::class)
class NotePayloadStore(baseDir: File) {

    private val dir: File = File(baseDir, "note_payloads").apply { mkdirs() }

    fun writeNote(noteId: String, note: Note) {
        if (!dir.exists()) dir.mkdirs()
        val target = fileFor(noteId)
        val tmp = createTempFile("note")
        try {
            BufferedOutputStream(FileOutputStream(tmp), STREAM_BUFFER_BYTES).use { out ->
                SyncWireJson.encodeToStream(note, out)
            }
            moveAtomically(tmp, target)
        } catch (t: Throwable) {
            tmp.delete()
            throw t
        }
        writeSummary(noteId, toLightweightSummary(note))
    }

    fun write(noteId: String, payloadJson: String) {
        if (!dir.exists()) dir.mkdirs()
        val target = fileFor(noteId)
        val tmp = createTempFile("raw")
        try {
            tmp.writeText(payloadJson, Charsets.UTF_8)
            moveAtomically(tmp, target)
        } catch (t: Throwable) {
            tmp.delete()
            throw t
        }
    }

    fun readNote(noteId: String): Note? {
        val target = fileFor(noteId)
        if (!target.isFile) return null
        return runCatching {
            BufferedInputStream(FileInputStream(target), STREAM_BUFFER_BYTES).use { input ->
                SyncWireJson.decodeFromStream<Note>(input)
            }
        }.getOrNull()
    }

    fun read(noteId: String): String? {
        val target = fileFor(noteId)
        if (!target.isFile) return null
        return runCatching { target.readText(Charsets.UTF_8) }.getOrNull()
    }

    fun writeSummary(noteId: String, summary: Note) {
        if (!dir.exists()) dir.mkdirs()
        val target = summaryFileFor(noteId)
        val tmp = createTempFile("meta")
        try {
            BufferedOutputStream(FileOutputStream(tmp), 8 * 1024).use { out ->
                AuraJson.encodeToStream(summary, out)
            }
            moveAtomically(tmp, target)
        } catch (_: Throwable) {
            tmp.delete()
        }
    }

    fun readSummary(noteId: String): Note? {
        val target = summaryFileFor(noteId)
        if (!target.isFile) return null
        return runCatching {
            BufferedInputStream(FileInputStream(target), 8 * 1024).use { input ->
                AuraJson.decodeFromStream<Note>(input)
            }
        }.getOrNull()
    }

    fun createTempFile(prefix: String): File {
        if (!dir.exists()) dir.mkdirs()
        return File(dir, ".tmp_${prefix}_${System.nanoTime()}_${revCounter.incrementAndGet()}.json")
    }

    fun commitTempFile(noteId: String, tempFile: File, summary: Note? = null) {
        if (!dir.exists()) dir.mkdirs()
        moveAtomically(tempFile, fileFor(noteId))
        if (summary != null) {
            writeSummary(noteId, summary)
        }
    }

    fun payloadFile(noteId: String): File? = fileFor(noteId).takeIf { it.isFile }

    fun delete(noteId: String) {
        runCatching { fileFor(noteId).delete() }
        runCatching { summaryFileFor(noteId).delete() }
    }

    fun exists(noteId: String): Boolean = fileFor(noteId).isFile

    private fun fileFor(noteId: String): File = File(dir, "${sha256Hex(noteId)}.json")

    private fun summaryFileFor(noteId: String): File = File(dir, "${sha256Hex(noteId)}.meta.json")

    private fun moveAtomically(tmp: File, target: File) {
        if (!tmp.renameTo(target)) {
            tmp.inputStream().use { input ->
                FileOutputStream(target).use { output ->
                    input.copyTo(output, STREAM_BUFFER_BYTES)
                }
            }
            tmp.delete()
        }
    }

    companion object {
        const val FILE_MARKER_PREFIX = "@file:"
        const val PDF_PLACEHOLDER = "@pdf"
        private const val STREAM_BUFFER_BYTES = 32 * 1024
        private const val INLINE_DATA_URI_STRIP_THRESHOLD = 4 * 1024
        private val revCounter = AtomicLong(0L)
        private val INLINE_DATA_URI_REGEX = Regex("data:image/[a-zA-Z0-9.+-]+;base64,[A-Za-z0-9+/=\\s]+")

        fun isFileMarker(payloadHead: String): Boolean =
            payloadHead.startsWith(FILE_MARKER_PREFIX)

        fun newMarker(): String =
            "$FILE_MARKER_PREFIX${System.currentTimeMillis()}-${revCounter.incrementAndGet()}"

        /**
         * Returns a lightweight copy of [note] safe to hold in the sidebar/index list (`allNotes`):
         * - Strips multi-KB inline `data:image/...;base64,...` blobs from HTML `content`
         * - Replaces `pdfImage` with `"@pdf"` so SmartFolder.PDFS and page counts still match
         * - Keeps only a lightweight indicator of `inkStrokes` (1 sentinel if non-empty) so
         *   SmartFolder.HANDWRITING works without keeping tens of thousands of stroke points in RAM
         *
         * NEVER persist a lightweight summary back to disk; always load the full note via
         * [NoteRepository.getNote] before mutating and saving.
         */
        fun toLightweightSummary(note: Note): Note {
            val strippedContent = stripHeavyDataUris(note.content)
            val strippedPdf = if (!note.pdfImage.isNullOrBlank()) PDF_PLACEHOLDER else null
            val lightStrokes = if (note.inkStrokes.isNotEmpty()) listOf(note.inkStrokes.first().copy(points = emptyList())) else emptyList()
            val lightExtras = note.extraPages?.map { page ->
                page.copy(
                    content = stripHeavyDataUris(page.content),
                    inkStrokes = if (page.inkStrokes.isNotEmpty()) listOf(page.inkStrokes.first().copy(points = emptyList())) else emptyList(),
                    pdfImage = if (!page.pdfImage.isNullOrBlank()) PDF_PLACEHOLDER else null,
                    arrows = null
                )
            }
            return note.copy(
                content = strippedContent,
                inkStrokes = lightStrokes,
                pdfImage = strippedPdf,
                arrows = null,
                extraPages = lightExtras
            )
        }

        private fun stripHeavyDataUris(html: String): String {
            if (html.length < INLINE_DATA_URI_STRIP_THRESHOLD || !html.contains("data:image/", ignoreCase = true)) {
                return html
            }
            return INLINE_DATA_URI_REGEX.replace(html) { match ->
                if (match.value.length >= INLINE_DATA_URI_STRIP_THRESHOLD) {
                    "data:image/inline;base64,"
                } else {
                    match.value
                }
            }
        }

        private fun sha256Hex(input: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
            val sb = StringBuilder(digest.size * 2)
            for (b in digest) {
                val v = b.toInt() and 0xFF
                sb.append(HEX[v ushr 4]).append(HEX[v and 0x0F])
            }
            return sb.toString()
        }

        private val HEX = charArrayOf(
            '0', '1', '2', '3', '4', '5', '6', '7',
            '8', '9', 'a', 'b', 'c', 'd', 'e', 'f'
        )
    }
}
