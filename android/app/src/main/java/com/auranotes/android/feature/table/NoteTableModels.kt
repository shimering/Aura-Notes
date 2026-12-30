package com.auranotes.android.feature.table

import com.auranotes.android.feature.richtext.PageObject
import com.auranotes.android.feature.richtext.newObjectId
import com.auranotes.android.feature.richtext.normalizeDegrees
import java.util.UUID

data class TableCellStyle(
    val bgColor: String? = null,
    val textColor: String? = null,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val textAlign: String? = null,
    val verticalAlign: String? = null,
    val rtl: Boolean = false
)

data class TableCellData(
    val id: String = newCellId(),
    val text: String = "",
    val formula: String? = null,
    val rowSpan: Int = 1,
    val colSpan: Int = 1,
    /** Original `"r,c" -> text` slots preserved during lossless merge/unmerge (`data-merge-slot`). */
    val mergeSlots: Map<String, String>? = null,
    val style: TableCellStyle = TableCellStyle()
)

data class CellCoord(val row: Int, val col: Int)

data class TableCellSelection(
    val tableId: String,
    val anchor: CellCoord,
    val focus: CellCoord = anchor
) {
    val top: Int get() = minOf(anchor.row, focus.row)
    val bottom: Int get() = maxOf(anchor.row, focus.row)
    val left: Int get() = minOf(anchor.col, focus.col)
    val right: Int get() = maxOf(anchor.col, focus.col)
    val isMultiCell: Boolean get() = top != bottom || left != right
}

/**
 * Native Android spreadsheet table object matching `<div data-note-positioned="true" data-note-table="true"><table>...</table></div>`.
 * Each logical position `(r, c)` in [grid] points to the owning [TableCellData] (shared by ID across merged spans).
 */
data class NoteTableObject(
    override val id: String = newObjectId(),
    override val x: Double = 64.0,
    override val y: Double = 120.0,
    override val width: Double = 336.0,
    override val height: Double = 128.0,
    override val scale: Double = 1.0,
    override val rotationDeg: Double = 0.0,
    val colWidths: List<Double>,
    val rowHeights: List<Double>,
    val grid: List<List<TableCellData>>
) : PageObject {
    val rowCount: Int get() = grid.size
    val colCount: Int get() = colWidths.size

    override fun withGeometry(
        x: Double,
        y: Double,
        width: Double,
        height: Double,
        scale: Double,
        rotationDeg: Double
    ): NoteTableObject = copy(
        x = x,
        y = y,
        width = width.coerceIn(80.0, 8192.0),
        height = height.coerceAtLeast(48.0),
        scale = scale.coerceIn(0.25, 6.0),
        rotationDeg = normalizeDegrees(rotationDeg)
    )
}

fun newCellId(): String = "c-${UUID.randomUUID().toString().replace("-", "").take(8)}"
