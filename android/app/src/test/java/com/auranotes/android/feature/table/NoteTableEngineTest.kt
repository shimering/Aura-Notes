package com.auranotes.android.feature.table

import com.auranotes.android.feature.richtext.NoteHtmlCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteTableEngineTest {

    @Test
    fun columnNamingMatchesExcel() {
        assertEquals("A", NoteTableEngine.columnName(0))
        assertEquals("Z", NoteTableEngine.columnName(25))
        assertEquals("AA", NoteTableEngine.columnName(26))
        assertEquals(0, NoteTableEngine.columnIndex("A"))
        assertEquals(26, NoteTableEngine.columnIndex("AA"))
    }

    @Test
    fun evaluatesFormulasChainsCyclesAndRefErrors() {
        var t = NoteTableEngine.createTable(3, 3)
        t = NoteTableEngine.updateCellInput(t, 0, 0, "10") // A1
        t = NoteTableEngine.updateCellInput(t, 0, 1, "25") // B1
        t = NoteTableEngine.updateCellInput(t, 0, 2, "=A1+B1") // C1 -> 35
        assertEquals("35", t.grid[0][2].text)

        t = NoteTableEngine.updateCellInput(t, 1, 0, "5") // A2
        t = NoteTableEngine.updateCellInput(t, 1, 2, "=C1-A2") // C2 -> 30
        assertEquals("30", t.grid[1][2].text)

        // Cycle detection: A1 = C1 + B1 -> #ERROR
        val cyclic = NoteTableEngine.updateCellInput(t, 0, 0, "=C1+B1")
        assertEquals("#ERROR", cyclic.grid[0][0].text)
        assertEquals("#ERROR", cyclic.grid[0][2].text)

        // Removing column B shifts C1 (=A1+B1) -> B1 (=A1+#REF!) -> #ERROR
        val removed = NoteTableEngine.removeColumn(t, 1)
        assertEquals("=A1+#REF!", removed.grid[0][1].formula)
        assertEquals("#ERROR", removed.grid[0][1].text)
    }

    @Test
    fun losslessMergeAndUnmergeRestoresOriginalCells() {
        var t = NoteTableEngine.createTable(2, 2)
        t = NoteTableEngine.updateCellInput(t, 0, 0, "Alpha")
        t = NoteTableEngine.updateCellInput(t, 0, 1, "Beta")
        t = NoteTableEngine.updateCellInput(t, 1, 0, "Gamma")
        t = NoteTableEngine.updateCellInput(t, 1, 1, "Delta")

        val sel = TableCellSelection(t.id, CellCoord(0, 0), CellCoord(1, 1))
        val (merged, err) = NoteTableEngine.mergeRange(t, sel)
        assertNull(err)
        assertEquals(2, merged.grid[0][0].rowSpan)
        assertEquals(2, merged.grid[0][0].colSpan)
        assertEquals(merged.grid[0][0].id, merged.grid[1][1].id)

        // Round-trip through HTML codec (data-merge-slot) before unmerging!
        val html = NoteHtmlCodec.serialize(listOf(merged))
        assertTrue(html.contains("""data-merge-slot="0,0""""))
        assertTrue(html.contains("""data-merge-slot="1,1""""))

        val reparsed = NoteHtmlCodec.parse(html).first() as NoteTableObject
        val unmerged = NoteTableEngine.unmergeCell(reparsed, 0, 0)
        assertEquals("Alpha", unmerged.grid[0][0].text)
        assertEquals("Beta", unmerged.grid[0][1].text)
        assertEquals("Gamma", unmerged.grid[1][0].text)
        assertEquals("Delta", unmerged.grid[1][1].text)
    }

    @Test
    fun addingRowShiftsFormulasAndMovingCellsUpdatesReferences() {
        var t = NoteTableEngine.createTable(3, 3)
        t = NoteTableEngine.updateCellInput(t, 0, 0, "10") // A1
        t = NoteTableEngine.updateCellInput(t, 1, 0, "20") // A2
        t = NoteTableEngine.updateCellInput(t, 2, 0, "=A1+A2") // A3 -> 30
        assertEquals("30", t.grid[2][0].text)

        // Insert a row after row 0 -> A2 moves to A3, A3 moves to A4 (=A1+A3)
        val expanded = NoteTableEngine.addRow(t, afterRow = 0)
        assertEquals(4, expanded.rowCount)
        assertEquals("=A1+A3", expanded.grid[3][0].formula)
        assertEquals("30", expanded.grid[3][0].text)

        // Move A1 right by 1 column to B1 -> formula at A4 updates to =B1+A3
        val moved = NoteTableEngine.moveCells(expanded, TableCellSelection(expanded.id, CellCoord(0, 0)), dy = 0, dx = 1)
        assertNotNull(moved)
        assertEquals("10", moved!!.grid[0][1].text)
        assertEquals("=B1+A3", moved.grid[3][0].formula)
        assertEquals("30", moved.grid[3][0].text)
    }

    @Test
    fun parsesTsvClipboardWithFormulas() {
        val tsv = "10\t20\t=A1+B1\n5\t15\t=A2+B2"
        val t = NoteTableEngine.parseTsvToTable(tsv)
        assertNotNull(t)
        assertEquals(2, t!!.rowCount)
        assertEquals(3, t.colCount)
        assertEquals("30", t.grid[0][2].text)
        assertEquals("20", t.grid[1][2].text)
    }
}
