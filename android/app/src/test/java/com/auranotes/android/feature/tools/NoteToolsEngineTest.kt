package com.auranotes.android.feature.tools

import com.auranotes.android.core.model.Note
import com.auranotes.android.core.model.NotePage
import com.auranotes.android.core.model.PenTool
import com.auranotes.android.core.model.Stroke
import com.auranotes.android.core.model.StrokePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteToolsEngineTest {

    private fun sampleNote(
        id: String,
        title: String,
        content: String = "",
        tags: List<String> = emptyList(),
        pinned: Boolean = false,
        strokes: List<Stroke> = emptyList(),
        pdfImage: String? = null,
        bookmarked: Boolean = false,
        linkedNoteIds: List<String>? = null,
        updatedAt: Long = 1_700_000_000_000L,
        extraPages: List<NotePage>? = null
    ) = Note(
        id = id,
        title = title,
        content = content,
        tags = tags,
        pinned = pinned,
        inkStrokes = strokes,
        pdfImage = pdfImage,
        bookmarked = bookmarked,
        linkedNoteIds = linkedNoteIds,
        createdAt = updatedAt,
        updatedAt = updatedAt,
        extraPages = extraPages
    )

    @Test
    fun findsMatchesAcrossMultiplePagesIncludingRecognizedHandwriting() {
        val note = sampleNote(
            id = "n1",
            title = "Lecture",
            content = "<div data-note-positioned=\"true\">Physics introduction</div>",
            extraPages = listOf(
                NotePage(id = "p2", content = "", recognizedText = "Quantum entanglement formula")
            )
        )
        val hits = NoteToolsEngine.findPagesMatching(note, "quantum")
        assertEquals(1, hits.size)
        assertEquals(1, hits[0].pageIndex)
        assertTrue(hits[0].snippet.contains("Quantum"))
    }

    @Test
    fun extractsTopRecurringHighlightsInOriginalOrder() {
        val prose = """
            Kotlin Jetpack Compose powers the native Aura Notes Android interface.
            Weather today is sunny.
            Aura Notes uses Jetpack Compose for crisp tablet handwriting and spreadsheet tables.
            Milk and eggs on the grocery list.
            Offline Jetpack Compose rendering keeps Aura Notes smooth at 120Hz.
        """.trimIndent()
        val summary = NoteToolsEngine.extractHighlights(prose)
        assertTrue(summary.contains("Kotlin Jetpack Compose"))
        assertTrue(summary.contains("Offline Jetpack Compose"))
    }

    @Test
    fun detectsWebAndEmailLinksWithTrailingPunctuationTrimmed() {
        val links = NoteToolsEngine.findNoteLinks("Visit https://aura-notes.dev/docs, or email hi@aura.app.")
        assertEquals(2, links.size)
        assertEquals("https://aura-notes.dev/docs", links[0].href)
        assertEquals("mailto:hi@aura.app", links[1].href)
    }

    @Test
    fun filtersSmartFoldersAndComputesBacklinks() {
        val now = 2_000_000_000_000L
        val stroke = Stroke("s1", listOf(StrokePoint(1.0, 2.0)), "#000000", 3.0, PenTool.FOUNTAIN)
        val n1 = sampleNote("n1", "Pinned Ink", pinned = true, strokes = listOf(stroke), updatedAt = now - 1000L)
        val n2 = sampleNote("n2", "PDF Lecture", pdfImage = "data:image/jpeg;base64,AA==", bookmarked = true, tags = listOf("study"), linkedNoteIds = listOf("n1"), updatedAt = now - 900_000_000L)
        val notes = listOf(n1, n2)

        assertEquals(listOf("n1"), NoteToolsEngine.filterBySmartFolder(notes, SmartFolder.PINNED, now).map { it.id })
        assertEquals(listOf("n1"), NoteToolsEngine.filterBySmartFolder(notes, SmartFolder.HANDWRITING, now).map { it.id })
        assertEquals(listOf("n2"), NoteToolsEngine.filterBySmartFolder(notes, SmartFolder.PDFS, now).map { it.id })
        assertEquals(listOf("n2"), NoteToolsEngine.filterBySmartFolder(notes, SmartFolder.BOOKMARKED, now).map { it.id })
        assertEquals(listOf("n1"), NoteToolsEngine.filterBySmartFolder(notes, SmartFolder.UNTAGGED, now).map { it.id })
        assertEquals(listOf("n1"), NoteToolsEngine.filterBySmartFolder(notes, SmartFolder.RECENT, now).map { it.id })
        assertEquals(listOf("n2"), NoteToolsEngine.findBacklinks(notes, "n1").map { it.id })
    }
}
