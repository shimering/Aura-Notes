package com.auranotes.android.feature.richtext

import com.auranotes.android.feature.table.NoteTableObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteHtmlCodecTest {

    @Test
    fun roundTripsPositionedTextBoxWithRichInlineHtml() {
        val original = TextBoxObject(
            id = "obj-textbox01",
            x = 120.0,
            y = 180.0,
            width = 320.0,
            scale = 1.25,
            rotationDeg = 15.0,
            innerHtml = "<b>Project Plan</b><br><i>Phase 3</i> — <u>Native Rich Text</u>",
            textAlign = "center"
        )
        val html = NoteHtmlCodec.serialize(listOf(original))
        assertTrue(html.contains("""data-note-positioned="true""""))
        assertTrue(html.contains("""data-note-id="obj-textbox01""""))
        assertTrue(html.contains("left: 120px;"))
        assertTrue(html.contains("top: 180px;"))
        assertTrue(html.contains("width: 320px;"))
        assertTrue(html.contains("scale: 1.25;"))
        assertTrue(html.contains("rotate: 15deg;"))

        val parsed = NoteHtmlCodec.parse(html)
        assertEquals(1, parsed.size)
        val box = parsed.first() as TextBoxObject
        assertEquals("obj-textbox01", box.id)
        assertEquals(120.0, box.x, 0.01)
        assertEquals(180.0, box.y, 0.01)
        assertEquals(320.0, box.width, 0.01)
        assertEquals(1.25, box.scale, 0.01)
        assertEquals(15.0, box.rotationDeg, 0.01)
        assertEquals("center", box.textAlign)
        assertTrue(box.innerHtml.contains("Project Plan"))
        assertTrue(box.innerHtml.contains("Phase 3"))
    }

    @Test
    fun roundTripsFreePositionedPictureWithLayerAndMediaId() {
        val pic = PictureObject(
            id = "obj-picture01",
            x = 90.0,
            y = 240.0,
            width = 300.0,
            rotationDeg = 90.0,
            src = "/api/media/abcdef1234567890",
            mediaId = "abcdef1234567890",
            alt = "Diagram",
            wrap = PictureWrap.FREE,
            layer = PictureLayer.BACK
        )
        val html = NoteHtmlCodec.serialize(listOf(pic))
        val parsed = NoteHtmlCodec.parse(html)
        assertEquals(1, parsed.size)
        val out = parsed.first() as PictureObject
        assertEquals("obj-picture01", out.id)
        assertEquals(90.0, out.x, 0.01)
        assertEquals(240.0, out.y, 0.01)
        assertEquals(300.0, out.width, 0.01)
        assertEquals(90.0, out.rotationDeg, 0.01)
        assertEquals("/api/media/abcdef1234567890", out.src)
        assertEquals("abcdef1234567890", out.mediaId)
        assertEquals(PictureLayer.BACK, out.layer)
    }

    @Test
    fun preservesWebTableHtmlLosslesslyWithFormulaAndMergeSlot() {
        val webHtml = """<div data-note-positioned="true" data-note-table="true" data-note-id="obj-tbl12345" style="left: 80px; top: 300px;"><table><tr><td data-cell-formula="=A1+B1">42</td><td colspan="2"><div data-merge-slot="0,1">X</div></td></tr></table></div>"""
        val parsed = NoteHtmlCodec.parse(webHtml)
        assertEquals(1, parsed.size)
        val tbl = parsed.first() as NoteTableObject
        assertEquals("obj-tbl12345", tbl.id)
        assertEquals("=A1+B1", tbl.grid[0][0].formula)
        assertEquals(2, tbl.grid[0][1].colSpan)

        val moved = tbl.withGeometry(x = 140.0, y = 340.0)
        val serialized = NoteHtmlCodec.serialize(listOf(moved))
        assertTrue(serialized.contains("""data-note-table="true""""))
        assertTrue(serialized.contains("""data-cell-formula="=A1+B1""""))
        assertTrue(serialized.contains("""data-merge-slot="0,1""""))
        assertTrue(serialized.contains("left: 140px;"))
        assertTrue(serialized.contains("top: 340px;"))
    }
}
