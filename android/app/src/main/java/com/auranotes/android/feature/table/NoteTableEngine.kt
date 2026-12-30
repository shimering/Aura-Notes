package com.auranotes.android.feature.table

import com.auranotes.android.feature.richtext.NoteHtmlCodec
import com.auranotes.android.feature.richtext.newObjectId
import org.jsoup.nodes.Element
import java.math.BigDecimal
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Pure-Kotlin port of `src/utils/noteTable.ts` and `src/utils/clipboardTable.ts`.
 * Handles Excel-style column naming, `=A1+B1-C2` formula evaluation with cycle
 * detection & `#REF!`, lossless merge/unmerge (`data-merge-slot`), row/col shape
 * changes with reference shifting, cell block moves, TSV paste, and lossless HTML codec.
 */
object NoteTableEngine {

    const val DEFAULT_COL_WIDTH = 112.0
    const val DEFAULT_ROW_HEIGHT = 36.0
    const val MAX_CELLS = 100_000

    val CELL_FORMULA_REGEX = Regex(
        "^=(?:[A-Z]{1,3}[1-9]\\d{0,2}|#REF!)(?: *[+-] *(?:[A-Z]{1,3}[1-9]\\d{0,2}|#REF!))+$",
        RegexOption.IGNORE_CASE
    )
    private val TOKEN_REGEX = Regex("([=+-]) *(?:([A-Z]{1,3})(\\d+)|(#REF!))")
    private val REF_REGEX = Regex("([A-Z]{1,3})([1-9]\\d{0,2})", RegexOption.IGNORE_CASE)

    fun columnIndex(letters: String): Int {
        var value = 0
        for (ch in letters.uppercase(Locale.US)) {
            value = value * 26 + (ch.code - 64)
        }
        return value - 1
    }

    fun columnName(index: Int): String {
        var v = index + 1
        val sb = StringBuilder()
        while (v > 0) {
            sb.insert(0, ('A'.code + (v - 1) % 26).toChar())
            v = (v - 1) / 26
        }
        return sb.toString()
    }

    fun cellName(row: Int, col: Int): String = "${columnName(col)}${row + 1}"

    fun createTable(
        rows: Int = 3,
        cols: Int = 3,
        x: Double = 64.0,
        y: Double = 140.0
    ): NoteTableObject {
        val rCount = rows.coerceIn(1, 50)
        val cCount = cols.coerceIn(1, 26)
        val colWidths = List(cCount) { DEFAULT_COL_WIDTH }
        val rowHeights = List(rCount) { DEFAULT_ROW_HEIGHT }
        val grid = List(rCount) { List(cCount) { TableCellData() } }
        return NoteTableObject(
            id = newObjectId(),
            x = x,
            y = y,
            width = colWidths.sum(),
            height = rowHeights.sum(),
            colWidths = colWidths,
            rowHeights = rowHeights,
            grid = grid
        )
    }

    fun updateCellInput(table: NoteTableObject, row: Int, col: Int, rawInput: String): NoteTableObject {
        if (row !in table.grid.indices || col !in table.grid[row].indices) return table
        val target = table.grid[row][col]
        val trimmed = rawInput.trim()
        val updatedCell = if (trimmed.startsWith("=") && CELL_FORMULA_REGEX.matches(trimmed)) {
            target.copy(formula = trimmed.uppercase(Locale.US), text = trimmed, mergeSlots = null)
        } else {
            target.copy(formula = null, text = rawInput, mergeSlots = null)
        }
        return recalculate(replaceCellById(table, target.id, updatedCell))
    }

    fun updateSelectionStyle(
        table: NoteTableObject,
        sel: TableCellSelection,
        transform: (TableCellStyle) -> TableCellStyle
    ): NoteTableObject {
        val touchedIds = mutableSetOf<String>()
        for (r in sel.top..sel.bottom) {
            if (r !in table.grid.indices) continue
            for (c in sel.left..sel.right) {
                if (c !in table.grid[r].indices) continue
                touchedIds.add(table.grid[r][c].id)
            }
        }
        if (touchedIds.isEmpty()) return table
        val newGrid = table.grid.map { line ->
            line.map { cell -> if (cell.id in touchedIds) cell.copy(style = transform(cell.style)) else cell }
        }
        return table.copy(grid = newGrid)
    }

    /**
     * Evaluates every cell with a `formula` (`=A1+B1-C2`), handling chained refs,
     * cycle detection (`#ERROR`), and `#REF!`, matching `recalculateTable()` in `src/utils/noteTable.ts`.
     */
    fun recalculate(table: NoteTableObject): NoteTableObject {
        val hasAnyFormula = table.grid.any { line -> line.any { !it.formula.isNullOrBlank() } }
        if (!hasAnyFormula) return table

        val values = mutableMapOf<String, Double>()
        val visiting = mutableSetOf<String>()

        fun evaluate(cell: TableCellData): Double {
            values[cell.id]?.let { return it }
            if (cell.id in visiting) return Double.NaN
            val formula = cell.formula
            if (formula.isNullOrBlank()) {
                val n = cell.text.trim().toDoubleOrNull()
                return n ?: Double.NaN
            }
            if (!CELL_FORMULA_REGEX.matches(formula)) return Double.NaN
            visiting.add(cell.id)
            var result = 0.0
            for (m in TOKEN_REGEX.findAll(formula.uppercase(Locale.US))) {
                val op = m.groupValues[1]
                val colLetters = m.groupValues[2]
                val rowStr = m.groupValues[3]
                val other = if (rowStr.isNotEmpty()) {
                    val rIdx = rowStr.toInt() - 1
                    val cIdx = columnIndex(colLetters)
                    table.grid.getOrNull(rIdx)?.getOrNull(cIdx)
                } else null
                if (other == null) {
                    result = Double.NaN
                    break
                }
                val otherVal = evaluate(other)
                if (otherVal.isNaN()) {
                    result = Double.NaN
                    break
                }
                result += (if (op == "-") -1.0 else 1.0) * otherVal
            }
            visiting.remove(cell.id)
            values[cell.id] = result
            return result
        }

        val updatedById = mutableMapOf<String, TableCellData>()
        for (line in table.grid) {
            for (cell in line) {
                if (!cell.formula.isNullOrBlank() && cell.id !in updatedById) {
                    val v = evaluate(cell)
                    val display = if (v.isFinite()) formatNumber(v) else "#ERROR"
                    updatedById[cell.id] = cell.copy(text = display)
                }
            }
        }
        val newGrid = table.grid.map { line -> line.map { updatedById[it.id] ?: it } }
        return table.copy(grid = newGrid)
    }

    /**
     * Losslessly merges the rectangular range `[top..bottom, left..right]` (inclusive),
     * saving each non-empty cell's relative `(r, c)` inside `mergeSlots` (`data-merge-slot`).
     * Returns `Pair(updatedTable, errorMessage)`.
     */
    fun mergeRange(table: NoteTableObject, sel: TableCellSelection): Pair<NoteTableObject, String?> {
        val top = sel.top.coerceIn(0, table.rowCount - 1)
        val bottom = sel.bottom.coerceIn(top, table.rowCount - 1)
        val left = sel.left.coerceIn(0, table.colCount - 1)
        val right = sel.right.coerceIn(left, table.colCount - 1)

        val unique = linkedMapOf<String, Pair<TableCellData, CellCoord>>()
        for (r in top..bottom) {
            for (c in left..right) {
                val cell = table.grid[r][c]
                if (cell.id !in unique) {
                    // Reject partial overlap with an existing merged cell
                    if ((r > 0 && table.grid[r - 1][c].id == cell.id) ||
                        (c > 0 && table.grid[r][c - 1].id == cell.id) ||
                        (r + cell.rowSpan - 1 > bottom) ||
                        (c + cell.colSpan - 1 > right)
                    ) {
                        return table to "Select the entire merged cell or unmerge it first."
                    }
                    unique[cell.id] = cell to CellCoord(r - top, c - left)
                }
            }
        }
        if (unique.size < 2) return table to null
        if (unique.values.any { !it.first.formula.isNullOrBlank() }) {
            return table to "Clear formulas in the selected cells before merging."
        }

        val first = table.grid[top][left]
        val slots = linkedMapOf<String, String>()
        for ((cell, rel) in unique.values) {
            if (cell.mergeSlots != null) {
                for ((k, v) in cell.mergeSlots) {
                    val parts = k.split(',')
                    val sr = parts.getOrNull(0)?.toIntOrNull() ?: 0
                    val sc = parts.getOrNull(1)?.toIntOrNull() ?: 0
                    slots["${rel.row + sr},${rel.col + sc}"] = v
                }
            } else if (cell.text.isNotBlank()) {
                slots["${rel.row},${rel.col}"] = cell.text
            }
        }
        val joinedText = slots.values.joinToString("\n")
        val mergedCell = first.copy(
            text = joinedText,
            formula = null,
            rowSpan = bottom - top + 1,
            colSpan = right - left + 1,
            mergeSlots = slots.ifEmpty { null }
        )

        val mutable = table.grid.map { it.toMutableList() }.toMutableList()
        for (r in top..bottom) {
            for (c in left..right) {
                mutable[r][c] = mergedCell
            }
        }
        return recalculate(normalizeSpans(table.copy(grid = mutable))) to null
    }

    /**
     * Unmerges the cell at `(row, col)` and restores any saved `mergeSlots` back to their
     * exact original `(top + r, left + c)` positions!
     */
    fun unmergeCell(table: NoteTableObject, row: Int, col: Int): NoteTableObject {
        if (row !in table.grid.indices || col !in table.grid[row].indices) return table
        val target = table.grid[row][col]
        if (target.rowSpan <= 1 && target.colSpan <= 1) return table

        // Find top-left origin of this merged cell
        var top = row
        var left = col
        outer@ for (r in table.grid.indices) {
            for (c in table.grid[r].indices) {
                if (table.grid[r][c].id == target.id) {
                    top = r
                    left = c
                    break@outer
                }
            }
        }
        val mutable = table.grid.map { it.toMutableList() }.toMutableList()
        val slots = target.mergeSlots
        for (r in top until (top + target.rowSpan).coerceAtMost(table.rowCount)) {
            for (c in left until (left + target.colSpan).coerceAtMost(table.colCount)) {
                if (mutable[r][c].id != target.id) continue
                val relKey = "${r - top},${c - left}"
                val restoredText = when {
                    slots != null -> slots[relKey] ?: ""
                    r == top && c == left -> target.text
                    else -> ""
                }
                mutable[r][c] = if (r == top && c == left) {
                    target.copy(text = restoredText, rowSpan = 1, colSpan = 1, mergeSlots = null)
                } else {
                    TableCellData(text = restoredText, style = target.style)
                }
            }
        }
        return recalculate(normalizeSpans(table.copy(grid = mutable)))
    }

    /** Inserts a row after [afterRow] (or appends at end) and shifts all formula refs. */
    fun addRow(table: NoteTableObject, afterRow: Int): NoteTableObject {
        val insertIdx = (afterRow + 1).coerceIn(0, table.rowCount)
        if ((table.rowCount + 1) * table.colCount > MAX_CELLS) return table
        val mutable = table.grid.map { it.toMutableList() }.toMutableList()
        val newRow = MutableList(table.colCount) { c ->
            val above = mutable.getOrNull(insertIdx - 1)?.getOrNull(c)
            val below = mutable.getOrNull(insertIdx)?.getOrNull(c)
            if (above != null && below != null && above.id == below.id) above else TableCellData()
        }
        mutable.add(insertIdx, newRow)
        val heights = table.rowHeights.toMutableList().apply { add(insertIdx, DEFAULT_ROW_HEIGHT) }
        val shifted = shiftFormulas(table.copy(grid = mutable, rowHeights = heights), isRow = true, index = insertIdx, delta = 1)
        return recalculate(normalizeSpans(shifted))
    }

    fun removeRow(table: NoteTableObject, rowIndex: Int): NoteTableObject {
        if (table.rowCount <= 1 || rowIndex !in table.grid.indices) return table
        val mutable = table.grid.map { it.toMutableList() }.toMutableList()
        mutable.removeAt(rowIndex)
        val heights = table.rowHeights.toMutableList().apply { removeAt(rowIndex) }
        val shifted = shiftFormulas(table.copy(grid = mutable, rowHeights = heights), isRow = true, index = rowIndex, delta = -1)
        return recalculate(normalizeSpans(shifted))
    }

    fun addColumn(table: NoteTableObject, afterCol: Int): NoteTableObject {
        val insertIdx = (afterCol + 1).coerceIn(0, table.colCount)
        if (table.rowCount * (table.colCount + 1) > MAX_CELLS) return table
        val mutable = table.grid.map { line ->
            val m = line.toMutableList()
            val left = m.getOrNull(insertIdx - 1)
            val right = m.getOrNull(insertIdx)
            val cell = if (left != null && right != null && left.id == right.id) left else TableCellData()
            m.add(insertIdx, cell)
            m
        }
        val widths = table.colWidths.toMutableList().apply { add(insertIdx, DEFAULT_COL_WIDTH) }
        val shifted = shiftFormulas(table.copy(grid = mutable, colWidths = widths), isRow = false, index = insertIdx, delta = 1)
        return recalculate(normalizeSpans(shifted))
    }

    fun removeColumn(table: NoteTableObject, colIndex: Int): NoteTableObject {
        if (table.colCount <= 1 || colIndex !in table.colWidths.indices) return table
        val mutable = table.grid.map { line -> line.toMutableList().apply { removeAt(colIndex) } }
        val widths = table.colWidths.toMutableList().apply { removeAt(colIndex) }
        val shifted = shiftFormulas(table.copy(grid = mutable, colWidths = widths), isRow = false, index = colIndex, delta = -1)
        return recalculate(normalizeSpans(shifted))
    }

    fun resizeColumn(table: NoteTableObject, colIndex: Int, newWidth: Double): NoteTableObject {
        if (colIndex !in table.colWidths.indices) return table
        val next = table.colWidths.toMutableList()
        next[colIndex] = newWidth.coerceIn(48.0, 600.0)
        return table.copy(colWidths = next, width = next.sum())
    }

    fun resizeRow(table: NoteTableObject, rowIndex: Int, newHeight: Double): NoteTableObject {
        if (rowIndex !in table.rowHeights.indices) return table
        val next = table.rowHeights.toMutableList()
        next[rowIndex] = newHeight.coerceIn(28.0, 400.0)
        return table.copy(rowHeights = next, height = next.sum())
    }

    /** Moves the selected rectangular cell block by `(dy, dx)` and rewrites formulas pointing to it. */
    fun moveCells(table: NoteTableObject, sel: TableCellSelection, dy: Int, dx: Int): NoteTableObject? {
        if (dy == 0 && dx == 0) return null
        val newTop = sel.top + dy
        val newBottom = sel.bottom + dy
        val newLeft = sel.left + dx
        val newRight = sel.right + dx
        if (newTop < 0 || newBottom >= table.rowCount || newLeft < 0 || newRight >= table.colCount) return null

        val sourceIds = mutableSetOf<String>()
        for (r in sel.top..sel.bottom) for (c in sel.left..sel.right) sourceIds.add(table.grid[r][c].id)
        // Refuse moving onto a merged cell outside selection
        for (r in newTop..newBottom) {
            for (c in newLeft..newRight) {
                val dest = table.grid[r][c]
                if (dest.id !in sourceIds && (dest.rowSpan > 1 || dest.colSpan > 1)) return null
            }
        }

        val block = (sel.top..sel.bottom).map { r -> (sel.left..sel.right).map { c -> table.grid[r][c] } }
        val mutable = table.grid.map { it.toMutableList() }.toMutableList()
        for (r in sel.top..sel.bottom) for (c in sel.left..sel.right) mutable[r][c] = TableCellData()
        for (r in block.indices) {
            for (c in block[r].indices) {
                mutable[newTop + r][newLeft + c] = block[r][c]
            }
        }

        // Shift formula references that targeted moved cells
        val rewritten = mutable.map { line ->
            line.map { cell ->
                val f = cell.formula ?: return@map cell
                val nf = REF_REGEX.replace(f) { m ->
                    val r = m.groupValues[2].toInt() - 1
                    val c = columnIndex(m.groupValues[1])
                    if (r in sel.top..sel.bottom && c in sel.left..sel.right) {
                        cellName(r + dy, c + dx)
                    } else m.value
                }
                if (nf == f) cell else cell.copy(formula = nf)
            }
        }
        return recalculate(normalizeSpans(table.copy(grid = rewritten)))
    }

    /** Parses tab-separated spreadsheet data (Excel / Google Sheets clipboard) into a [NoteTableObject]. */
    fun parseTsvToTable(raw: String, x: Double = 64.0, y: Double = 140.0): NoteTableObject? {
        if (!raw.contains('\t')) return null
        val normalized = raw.replace("\r\n", "\n").replace('\r', '\n').trimEnd('\n')
        val rows = normalized.split('\n').map { it.split('\t') }
        val width = rows.firstOrNull()?.size ?: return null
        if (width < 2 || rows.any { it.size != width } || rows.size * width > MAX_CELLS) return null
        val base = createTable(rows.size, width, x, y)
        val grid = rows.map { line ->
            line.map { cellText ->
                val trimmed = cellText.trim()
                if (trimmed.startsWith("=") && CELL_FORMULA_REGEX.matches(trimmed)) {
                    TableCellData(text = trimmed, formula = trimmed.uppercase(Locale.US))
                } else {
                    TableCellData(text = cellText)
                }
            }
        }
        return recalculate(base.copy(grid = grid))
    }

    // ---- Lossless HTML Codec (100% compatible with src/utils/noteTable.ts & noteHtml.ts) ----

    fun parseTableElement(wrapperDiv: Element, id: String, x: Double, y: Double, scale: Double, rotDeg: Double): NoteTableObject? {
        val tableEl = wrapperDiv.selectFirst("table") ?: return null
        val trEls = tableEl.select("tr")
        if (trEls.isEmpty()) return null

        val rowCount = trEls.size
        val gridRows = MutableList<MutableList<TableCellData?>>(rowCount) { mutableListOf() }
        var maxCols = 0

        for ((r, tr) in trEls.withIndex()) {
            var c = 0
            for (cellEl in tr.select("> td, > th")) {
                while (c < gridRows[r].size && gridRows[r][c] != null) c++
                val colSpan = cellEl.attr("colspan").toIntOrNull()?.coerceIn(1, 999) ?: 1
                val rowSpan = (cellEl.attr("rowspan").toIntOrNull()?.coerceIn(1, 999) ?: 1)
                    .coerceAtMost(rowCount - r)

                val formula = cellEl.attr("data-cell-formula")
                    .takeIf { it.isNotBlank() && CELL_FORMULA_REGEX.matches(it) }
                    ?.uppercase(Locale.US)

                val mergeSlotEls = cellEl.select("> div[data-merge-slot]")
                val mergeSlots = if (mergeSlotEls.isNotEmpty() && formula == null) {
                    linkedMapOf<String, String>().apply {
                        for (slot in mergeSlotEls) {
                            put(slot.attr("data-merge-slot"), slot.text())
                        }
                    }
                } else null

                val text = if (mergeSlots != null) {
                    mergeSlots.values.joinToString("\n")
                } else {
                    cellEl.text()
                }

                val styles = NoteHtmlCodec.parseInlineStyles(cellEl.attr("style"))
                val style = TableCellStyle(
                    bgColor = styles["background-color"],
                    textColor = styles["color"],
                    bold = styles["font-weight"] in setOf("bold", "700", "800", "900"),
                    italic = styles["font-style"] == "italic",
                    textAlign = styles["text-align"],
                    verticalAlign = styles["vertical-align"],
                    rtl = styles["direction"]?.equals("rtl", true) == true
                )

                val data = TableCellData(
                    text = text,
                    formula = formula,
                    rowSpan = rowSpan,
                    colSpan = colSpan,
                    mergeSlots = mergeSlots,
                    style = style
                )
                for (yy in r until r + rowSpan) {
                    while (gridRows[yy].size < c + colSpan) gridRows[yy].add(null)
                    for (xx in c until c + colSpan) {
                        gridRows[yy][xx] = data
                    }
                }
                c += colSpan
                maxCols = max(maxCols, c)
            }
        }
        if (maxCols == 0) return null

        val normalizedGrid = gridRows.map { line ->
            List(maxCols) { idx -> line.getOrNull(idx) ?: TableCellData() }
        }

        val colEls = tableEl.select("> colgroup > col")
        val colWidths = List(maxCols) { idx ->
            val raw = colEls.getOrNull(idx)?.attr("style").orEmpty()
            NoteHtmlCodec.parseInlineStyles(raw)["width"]
                ?.removeSuffix("px")?.toDoubleOrNull()?.coerceIn(48.0, 600.0)
                ?: DEFAULT_COL_WIDTH
        }
        val rowHeights = List(rowCount) { idx ->
            val raw = trEls.getOrNull(idx)?.attr("style").orEmpty()
            NoteHtmlCodec.parseInlineStyles(raw)["height"]
                ?.removeSuffix("px")?.toDoubleOrNull()?.coerceIn(28.0, 400.0)
                ?: DEFAULT_ROW_HEIGHT
        }

        return recalculate(
            NoteTableObject(
                id = id,
                x = x,
                y = y,
                width = colWidths.sum(),
                height = rowHeights.sum(),
                scale = scale,
                rotationDeg = rotDeg,
                colWidths = colWidths,
                rowHeights = rowHeights,
                grid = normalizedGrid
            )
        )
    }

    fun serializeTable(table: NoteTableObject): String {
        val wrapperStyles = buildList {
            add("left: ${table.x.roundToInt()}px;")
            add("top: ${table.y.roundToInt()}px;")
            if (kotlin.math.abs(table.scale - 1.0) > 0.0005) {
                add("scale: ${formatDecimal(table.scale)};")
            }
            if (kotlin.math.abs(table.rotationDeg) > 0.005) {
                add("rotate: ${formatDecimal(table.rotationDeg)}deg;")
            }
        }.joinToString(" ")

        val sb = StringBuilder()
        sb.append("<div data-note-positioned=\"true\" data-note-table=\"true\" data-note-id=\"")
            .append(escapeHtml(table.id))
            .append("\" style=\"")
            .append(wrapperStyles)
            .append("\">")
        sb.append("<table style=\"width: ${table.colWidths.sum().roundToInt()}px;\">")
        sb.append("<colgroup>")
        for (w in table.colWidths) {
            sb.append("<col style=\"width: ${w.roundToInt()}px;\">")
        }
        sb.append("</colgroup><tbody>")

        val emitted = mutableSetOf<String>()
        for (r in table.grid.indices) {
            val rowH = table.rowHeights.getOrElse(r) { DEFAULT_ROW_HEIGHT }.roundToInt()
            sb.append("<tr style=\"height: ${rowH}px;\">")
            for (c in table.grid[r].indices) {
                val cell = table.grid[r][c]
                if (!emitted.add(cell.id)) continue
                sb.append("<td")
                if (cell.colSpan > 1) sb.append(" colspan=\"${cell.colSpan}\"")
                if (cell.rowSpan > 1) sb.append(" rowspan=\"${cell.rowSpan}\"")
                cell.formula?.takeIf { CELL_FORMULA_REGEX.matches(it) }?.let { f ->
                    sb.append(" data-cell-formula=\"").append(escapeHtml(f)).append("\"")
                }
                val cellStyles = buildCellStyleAttr(cell.style)
                if (cellStyles.isNotEmpty()) {
                    sb.append(" style=\"").append(cellStyles).append("\"")
                }
                sb.append(">")
                when {
                    cell.mergeSlots != null && cell.formula == null -> {
                        for ((slotKey, slotText) in cell.mergeSlots) {
                            sb.append("<div data-merge-slot=\"").append(escapeHtml(slotKey)).append("\">")
                                .append(escapeHtml(slotText).replace("\n", "<br>"))
                                .append("</div>")
                        }
                    }
                    cell.text.isEmpty() -> sb.append("<br>")
                    else -> sb.append(escapeHtml(cell.text).replace("\n", "<br>"))
                }
                sb.append("</td>")
            }
            sb.append("</tr>")
        }
        sb.append("</tbody></table></div>")
        return sb.toString()
    }

    // ---- Internal Helpers ----

    private fun replaceCellById(table: NoteTableObject, cellId: String, updated: TableCellData): NoteTableObject {
        val newGrid = table.grid.map { line -> line.map { if (it.id == cellId) updated else it } }
        return table.copy(grid = newGrid)
    }

    private fun normalizeSpans(table: NoteTableObject): NoteTableObject {
        val seen = mutableSetOf<String>()
        val updatedById = mutableMapOf<String, TableCellData>()
        for (r in table.grid.indices) {
            for (c in table.grid[r].indices) {
                val cell = table.grid[r][c]
                if (!seen.add(cell.id)) continue
                var w = 1
                while (c + w < table.grid[r].size && table.grid[r][c + w].id == cell.id) w++
                var h = 1
                while (r + h < table.grid.size && table.grid[r + h][c].id == cell.id) h++
                updatedById[cell.id] = cell.copy(colSpan = w, rowSpan = h)
            }
        }
        val newGrid = table.grid.map { line -> line.map { updatedById[it.id] ?: it } }
        return table.copy(
            grid = newGrid,
            width = table.colWidths.sum(),
            height = table.rowHeights.sum()
        )
    }

    private fun shiftFormulas(table: NoteTableObject, isRow: Boolean, index: Int, delta: Int): NoteTableObject {
        val newGrid = table.grid.map { line ->
            line.map { cell ->
                val f = cell.formula ?: return@map cell
                val shifted = REF_REGEX.replace(f) { m ->
                    val colLetters = m.groupValues[1]
                    val r = m.groupValues[2].toInt() - 1
                    val c = columnIndex(colLetters)
                    val cur = if (isRow) r else c
                    when {
                        cur < index -> m.value
                        delta < 0 && cur < index - delta -> "#REF!"
                        isRow -> "${colLetters.uppercase(Locale.US)}${r + delta + 1}"
                        else -> "${columnName(c + delta)}${r + 1}"
                    }
                }
                if (shifted == f) cell else cell.copy(formula = shifted)
            }
        }
        return table.copy(grid = newGrid)
    }

    private fun buildCellStyleAttr(s: TableCellStyle): String = buildList {
        s.bgColor?.takeIf { it.isNotBlank() }?.let { add("background-color: $it;") }
        s.textColor?.takeIf { it.isNotBlank() }?.let { add("color: $it;") }
        if (s.bold) add("font-weight: bold;")
        if (s.italic) add("font-style: italic;")
        s.textAlign?.takeIf { it.isNotBlank() }?.let { add("text-align: $it;") }
        s.verticalAlign?.takeIf { it.isNotBlank() }?.let { add("vertical-align: $it;") }
        if (s.rtl) add("direction: rtl;")
    }.joinToString(" ")

    private fun formatNumber(value: Double): String {
        if (value == value.toLong().toDouble()) return value.toLong().toString()
        return BigDecimal.valueOf(value)
            .stripTrailingZeros()
            .toPlainString()
    }

    private fun formatDecimal(value: Double): String {
        val rounded = kotlin.math.round(value * 1000.0) / 1000.0
        return if (rounded == rounded.toLong().toDouble()) rounded.toLong().toString()
        else String.format(Locale.US, "%.3f", rounded).trimEnd('0').trimEnd('.')
    }

    private fun escapeHtml(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
}
