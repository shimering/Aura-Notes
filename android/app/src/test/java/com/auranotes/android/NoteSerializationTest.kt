package com.auranotes.android

import com.auranotes.android.core.data.AuraJson
import com.auranotes.android.core.model.InkBackground
import com.auranotes.android.core.model.Note
import com.auranotes.android.core.model.NotePage
import com.auranotes.android.core.model.PageLayout
import com.auranotes.android.core.model.PenTool
import com.auranotes.android.core.model.Stroke
import com.auranotes.android.core.model.StrokeLayer
import com.auranotes.android.core.model.StrokePoint
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteSerializationTest {

    @Test
    fun serializedJsonMatchesWebNoteSchemaKeys() {
        val note = Note(
            id = "note-1",
            title = "Tab S10 Sketch",
            tags = listOf("Design", "Android"),
            color = "#7c3aed",
            pinned = true,
            createdAt = 1700000000000L,
            updatedAt = 1700000001000L,
            inkBackground = InkBackground.DOTTED,
            pageLayout = PageLayout.LANDSCAPE,
            inkStrokes = listOf(
                Stroke(
                    id = "s-1",
                    points = listOf(StrokePoint(12.5, 34.0, 0.72, 100L)),
                    color = "#1e293b",
                    width = 4.0,
                    tool = PenTool.FOUNTAIN,
                    layer = StrokeLayer.FRONT
                )
            ),
            extraPages = listOf(
                NotePage(id = "page-2", inkBackground = InkBackground.RULED)
            )
        )

        val json = AuraJson.encodeToString(note)
        assertTrue(json.contains("\"tool\":\"fountain\""))
        assertTrue(json.contains("\"layer\":\"front\""))
        assertTrue(json.contains("\"inkBackground\":\"dotted\""))
        assertTrue(json.contains("\"pageLayout\":\"landscape\""))
        assertTrue(json.contains("\"extraPages\""))
        assertTrue(json.contains("\"inkBackground\":\"ruled\""))

        val decoded = AuraJson.decodeFromString<Note>(json)
        assertEquals(note.id, decoded.id)
        assertEquals(2, decoded.pageCount())
        assertEquals(PenTool.FOUNTAIN, decoded.inkStrokes.first().tool)
        assertEquals(InkBackground.RULED, decoded.pageAt(1).inkBackground)
    }

    @Test
    fun decoderIgnoresUnknownFutureWebFields() {
        val webPayload = """
            {
              "id": "web-note",
              "title": "From PWA",
              "content": "<p>Hello</p>",
              "inkStrokes": [],
              "tags": ["Web"],
              "color": "#3b82f6",
              "createdAt": 1700000000000,
              "updatedAt": 1700000005000,
              "futureField": "safe-to-ignore"
            }
        """.trimIndent()

        val decoded = AuraJson.decodeFromString<Note>(webPayload)
        assertEquals("web-note", decoded.id)
        assertEquals("From PWA", decoded.title)
        assertEquals(listOf("Web"), decoded.tags)
    }
}
