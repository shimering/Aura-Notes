
import { cellFormula } from './noteHtml';

export const tableBoxSelector = '[data-note-table="true"]';
const columnWidth = 112;
const rowHeight = 32;
const referencePattern = /([A-Z]{1,3})([1-9]\d{0,2})/gi;

function columnIndex(letters: string) {
  return Array.from(letters.toUpperCase()).reduce((value, letter) => value * 26 + letter.charCodeAt(0) - 64, 0) - 1;
}

export function columnName(index: number) {
  let name = '';
  for (let value = index + 1; value > 0; value = Math.floor((value - 1) / 26)) {
    name = String.fromCharCode(65 + (value - 1) % 26) + name;
  }
  return name;
}

type Cell = HTMLTableCellElement;
type Grid = Cell[][];

// Each covered position points to the same cell, including across row spans.
export function tableGrid(table: HTMLTableElement): Grid {
  const grid: Grid = Array.from(table.rows, () => []);
  let remaining = 100000;
  Array.from(table.rows).forEach((row, r) => {
    let c = 0;
    for (const cell of Array.from(row.cells)) {
      while (grid[r][c]) c++;
      const height = Math.min(cell.rowSpan || grid.length, grid.length - r);
      remaining -= height * cell.colSpan;
      if (remaining < 0 || c + cell.colSpan > 100000) throw new RangeError('Table is too large');
      for (let y = r; y < r + height; y++) {
        for (let x = c; x < c + cell.colSpan; x++) grid[y][x] = cell;
      }
      c += cell.colSpan;
    }
  });
  return grid;
}

export function logicalColumn(cell: Cell) {
  const table = cell.closest('table');
  if (!table?.querySelector('[rowspan],[colspan]')) return cell.cellIndex;
  return tableGrid(table)[(cell.parentElement as HTMLTableRowElement).rowIndex].indexOf(cell);
}

function blankCell() {
  const cell = document.createElement('td');
  cell.append(document.createElement('br'));
  return cell;
}

function renderGrid(table: HTMLTableElement, grid: Grid, width: number) {
  grid.forEach((line, r) => {
    const cells: Cell[] = [];
    for (let c = 0; c < width; c++) {
      const cell = line[c] ??= blankCell();
      if (line[c - 1] === cell || grid[r - 1]?.[c] === cell) continue;
      let w = 1, h = 1;
      while (line[c + w] === cell) w++;
      while (grid[r + h]?.[c] === cell) h++;
      if (w > 1) cell.colSpan = w;
      else cell.removeAttribute('colspan');
      if (h > 1) cell.rowSpan = h;
      else cell.removeAttribute('rowspan');
      cells.push(cell);
    }
    table.rows[r].replaceChildren(...cells);
  });
  ensureTableColumns(table);
}

export function cellRange(start: Cell, end: Cell) {
  const table = start.closest('table');
  if (!table || table !== end.closest('table')) return null;
  const grid = tableGrid(table);
  const row = (cell: Cell) => (cell.parentElement as HTMLTableRowElement).rowIndex;
  const column = (cell: Cell) => grid[row(cell)].indexOf(cell);
  const top = Math.min(row(start), row(end));
  const bottom = Math.max(row(start) + start.rowSpan, row(end) + end.rowSpan);
  const left = Math.min(column(start), column(end));
  const right = Math.max(column(start) + start.colSpan, column(end) + end.colSpan);
  const cells = new Map<Cell, { r: number; c: number }>();
  let error = '';
  for (let r = top; r < bottom; r++) {
    for (let c = left; c < right; c++) {
      const cell = grid[r]?.[c];
      if (!cell) return null;
      if (cells.has(cell)) continue;
      if (grid[r - 1]?.[c] === cell || grid[r][c - 1] === cell ||
          r + cell.rowSpan > bottom || c + cell.colSpan > right) {
        error = 'Select the entire merged cell or unmerge it first.';
      }
      cells.set(cell, { r: r - top, c: c - left });
    }
  }
  if (bottom - top > 999 || right - left > 999) error = 'Select at most 999 rows and columns.';
  if (cells.size > 1 && [...cells.keys()].some(cell => cell.dataset.cellFormula)) {
    error = 'Clear formulas in the selected cells before merging.';
  }
  const label = columnName(left) + (top + 1) + ':' + columnName(right - 1) + bottom;
  return { table, grid, cells, top, bottom, left, right, label, error };
}

function savedParts(cell: Cell) {
  const parts = new Map<string, HTMLElement>();
  if (cell.dataset.cellFormula || !cell.childNodes.length) return null;
  for (const node of Array.from(cell.childNodes)) {
    if (!(node instanceof HTMLElement) || !node.dataset.mergeSlot) return null;
    const [r, c] = node.dataset.mergeSlot.split(',').map(Number);
    if (!Number.isInteger(r) || !Number.isInteger(c) || r < 0 || c < 0 ||
        r >= cell.rowSpan || c >= cell.colSpan || parts.has(r + ',' + c)) return null;
    parts.set(r + ',' + c, node);
  }
  return parts;
}

export function mergeCells(start: Cell, end: Cell) {
  const range = cellRange(start, end);
  if (!range || range.error || range.cells.size < 2) return null;
  const { table, grid, cells, top, bottom, left, right } = range;
  const first = grid[top][left];
  const width = right - left;
  const content = new Map<number, HTMLElement>();
  for (const [cell, { r, c }] of cells) {
    if (!cell.textContent?.trim() && !cell.querySelector('img,hr,a')) continue;
    const parts = savedParts(cell);
    if (parts) {
      for (const [slot, part] of parts) {
        const [y, x] = slot.split(',').map(Number);
        part.dataset.mergeSlot = (r + y) + ',' + (c + x);
        content.set((r + y) * width + c + x, part);
      }
      continue;
    }
    // Keep each value editable and remember its position across saves.
    const part = document.createElement('div');
    part.dataset.mergeSlot = r + ',' + c;
    part.append(...Array.from(cell.childNodes));
    content.set(r * width + c, part);
  }
  const ordered = document.createDocumentFragment();
  for (const key of [...content.keys()].sort((a, b) => a - b)) ordered.append(content.get(key)!);
  first.replaceChildren(content.size ? ordered : document.createElement('br'));
  for (let r = top; r < bottom; r++) grid[r].fill(first, left, right);
  renderGrid(table, grid, Math.max(...grid.map(line => line.length)));
  recalculateTable(table);
  return first;
}

export function unmergeCell(cell: Cell) {
  const range = cellRange(cell, cell);
  if (!range || (cell.rowSpan === 1 && cell.colSpan === 1)) return null;
  const { table, grid, top, bottom, left, right } = range;
  for (let r = top; r < bottom; r++) {
    for (let c = left; c < right; c++) {
      if (r === top && c === left) continue;
      const empty = document.createElement(cell.localName === 'th' ? 'th' : 'td');
      empty.style.cssText = cell.style.cssText;
      empty.append(document.createElement('br'));
      grid[r][c] = empty;
    }
  }

  // Imported merges and free-form edits stay together in the top-left cell.
  const parts = savedParts(cell);
  if (parts) {
    cell.replaceChildren(document.createElement('br'));
    for (const [slot, part] of parts) {
      const [r, c] = slot.split(',').map(Number);
      grid[top + r][left + c].replaceChildren(...Array.from(part.childNodes));
    }
  }
  renderGrid(table, grid, Math.max(...grid.map(line => line.length)));
  recalculateTable(table);
  return cell;
}


export function pasteTableAt(cell: Cell, source: HTMLTableElement) {
  const table = cell.closest('table')!;
  const grid = tableGrid(table);
  const incoming = tableGrid(source);
  const top = (cell.parentElement as HTMLTableRowElement).rowIndex;
  const left = grid[top].indexOf(cell);
  const width = Math.max(...incoming.map(line => line.length));
  const columns = ensureTableColumns(table);
  const total = Math.max(columns.children.length, left + width);
  if (total * Math.max(grid.length, top + incoming.length) > 100000) return null;

  // Split touched merges. Content outside the pasted rectangle stays at its original anchor.
  const touched = new Set<Cell>();
  incoming.forEach((_, r) => grid[top + r]?.slice(left, left + width).forEach(item => touched.add(item)));
  const seen = new Set<Cell>();
  grid.forEach(line => line.forEach((item, c) => {
    if (!touched.has(item)) return;
    if (seen.has(item)) line[c] = blankCell();
    seen.add(item);
  }));
  const sizes = source.querySelectorAll('col');
  while (columns.children.length < total) {
    columns.append(makeColumn(parseInt(sizes[columns.children.length - left]?.style.width) || columnWidth));
  }
  incoming.forEach((line, r) => {
    if (!grid[top + r]) {
      table.insertRow().style.height = source.rows[r].style.height;
      grid.push([]);
    }
    for (let c = 0; c < width; c++) grid[top + r][left + c] = line[c] ?? blankCell();
  });
  renderGrid(table, grid, total);
  recalculateTable(table);
  return grid[top][left];
}


export function cellName(cell: HTMLTableCellElement) {
  return columnName(logicalColumn(cell)) + ((cell.parentElement as HTMLTableRowElement).rowIndex + 1);
}

function makeColumn(width = columnWidth) {
  const column = document.createElement('col');
  column.style.width = `${width}px`;
  return column;
}

export function createNoteTable(rows: number, columns: number) {
  const table = document.createElement('table');
  const body = table.createTBody();
  for (let r = 0; r < rows; r++) {
    const row = body.insertRow();
    for (let c = 0; c < columns; c++) row.insertCell().append(document.createElement('br'));
  }
  ensureTableColumns(table);
  return table;
}

export function ensureTableColumns(table: HTMLTableElement) {
  let columns = table.querySelector<HTMLTableColElement>(':scope > colgroup');
  if (!columns) {
    columns = document.createElement('colgroup');
    table.prepend(columns);
  }
  const count = Math.max(1, ...tableGrid(table).map(line => line.length));
  while (columns.children.length < count) columns.append(makeColumn());
  fitTable(table, columns);
  return columns;
}

function fitTable(table: HTMLTableElement, columns: HTMLTableColElement) {
  const width = Array.from(columns.children).reduce((total, node) =>
    total + (parseInt((node as HTMLElement).style.width, 10) || columnWidth), 0);
  table.style.width = `${width}px`;
}

export function dimensionTarget(table: HTMLTableElement, index: number, axis: 'row' | 'column') {
  return axis === 'row' ? table.rows[index] : table.querySelectorAll<HTMLTableColElement>(':scope > colgroup > col')[index];
}

export function dimensionSize(table: HTMLTableElement, index: number, axis: 'row' | 'column') {
  const target = dimensionTarget(table, index, axis);
  return axis === 'row' ? parseInt(target?.style.height) || target?.offsetHeight || rowHeight
    : parseInt(target?.style.width) || columnWidth;
}

export function tableDimensions(table: HTMLTableElement, cell: HTMLTableCellElement) {
  return {
    width: dimensionSize(table, logicalColumn(cell), 'column'),
    height: dimensionSize(table, (cell.parentElement as HTMLTableRowElement).rowIndex, 'row'),
  };
}

export function setTableDimension(table: HTMLTableElement, cell: HTMLTableCellElement | number, axis: 'row' | 'column', size: number, count = 1) {
  if (!Number.isFinite(size)) return;
  const index = typeof cell === 'number' ? cell : axis === 'row'
    ? (cell.parentElement as HTMLTableRowElement).rowIndex : logicalColumn(cell);
  const pixels = `${Math.max(24, Math.min(1200, Math.round(size)))}px`;
  if (axis === 'row') {
    for (let i = index; i < index + count; i++) table.rows[i].style.height = pixels;
  }
  else {
    const columns = ensureTableColumns(table);
    for (let i = index; i < index + count; i++) (columns.children[i] as HTMLElement).style.width = pixels;
    fitTable(table, columns);
  }
}

export function recalculateTable(table: HTMLTableElement) {
  if (!table.querySelector("[data-cell-formula]")) return;
  const grid = tableGrid(table);
  const values = new Map<HTMLTableCellElement, number>();
  const visiting = new Set<HTMLTableCellElement>();

  const evaluate = (cell: HTMLTableCellElement): number => {
    const previous = values.get(cell);
    if (previous !== undefined) return previous;
    if (visiting.has(cell)) return NaN;
    const formula = cell.dataset.cellFormula;
    if (!formula) return Number(cell.textContent?.trim() ?? '');
    if (!cellFormula.test(formula)) return NaN;
    visiting.add(cell);
    let result = 0;
    for (const token of formula.toUpperCase().matchAll(/([=+-]) *(?:([A-Z]{1,3})(\d+)|(#REF!))/g)) {
      const [, operator, column, row] = token;
      const other = row ? grid[Number(row) - 1]?.[columnIndex(column)] : undefined;
      if (!other) {
        result = NaN;
        break;
      }
      result += (operator === '-' ? -1 : 1) * evaluate(other);
    }
    visiting.delete(cell);
    values.set(cell, result);
    return result;
  };

  table.querySelectorAll<HTMLTableCellElement>('[data-cell-formula]').forEach((cell) => {
    const value = evaluate(cell);
    const text = Number.isFinite(value) ? String(Number(value.toPrecision(12))) : '#ERROR';
    if (cell.textContent !== text) cell.textContent = text;
  });
}

export function setCellFormula(table: HTMLTableElement, cell: HTMLTableCellElement, input: string) {
  const formula = input.trim().toUpperCase();
  if (formula && !cellFormula.test(formula)) return false;
  if (formula) cell.dataset.cellFormula = formula;
  else delete cell.dataset.cellFormula;
  recalculateTable(table);
  return true;
}

/** Insert after the current cell, or remove its row/column. References follow surviving cells. */
export function changeTableShape(
  table: HTMLTableElement, cell: HTMLTableCellElement, axis: 'row' | 'column', action: 'add' | 'remove',
  edge?: { index: number; removeCount?: number },
): HTMLTableCellElement | null {
  const row = cell.parentElement as HTMLTableRowElement;
  const columns = ensureTableColumns(table);
  const rowIndex = row.rowIndex;
  const grid = tableGrid(table);
  const colIndex = grid[rowIndex].indexOf(cell);
  const vertical = axis === 'row';
  const index = edge?.index ?? ((vertical ? rowIndex : colIndex) + (action === 'add' ? (vertical ? cell.rowSpan : cell.colSpan) : 0));
  const removeCount = edge?.removeCount ?? 1;
  const count = vertical ? table.rows.length : columns.children.length;
  if (index < 0 || index > count || removeCount < 1) return cell;
  if (action === 'remove' && (count <= removeCount || index + removeCount > count)) return cell;
  if (action === 'add' && (grid.length + Number(vertical)) * (columns.children.length + Number(!vertical)) > 100000) return cell;

  if (vertical) {
    if (action === 'remove') {
      for (let i = 0; i < removeCount; i++) table.deleteRow(index);
      grid.splice(index, removeCount);
    } else {
      table.insertRow(index);
      grid.splice(index, 0, Array.from(columns.children, (_, c) => {
        const above = grid[index - 1]?.[c];
        return above && above === grid[index]?.[c] ? above : blankCell();
      }));
    }
  } else if (action === 'remove') {
    for (let i = 0; i < removeCount; i++) columns.children[index]?.remove();
    grid.forEach(line => line.splice(index, removeCount));
  } else {
    columns.insertBefore(makeColumn(), columns.children[index] ?? null);
    grid.forEach(line => line.splice(index, 0, line[index] && line[index] === line[index - 1] ? line[index] : blankCell()));
  }
  renderGrid(table, grid, columns.children.length);

  table.querySelectorAll<HTMLTableCellElement>('[data-cell-formula]').forEach((item) => {
    item.dataset.cellFormula = item.dataset.cellFormula!.replace(referencePattern, (reference, column: string, number: string) => {
      const r = Number(number) - 1;
      const c = columnIndex(column);
      const current = axis === 'row' ? r : c;
      if (current < index) return reference;
      if (current < index + removeCount && action === 'remove') return '#REF!';
      const shift = action === 'add' ? 1 : -removeCount;
      return axis === 'row' ? column + (r + shift + 1) : columnName(c + shift) + (r + 1);
    });
  });
  fitTable(table, columns);
  recalculateTable(table);
  return grid[Math.min(vertical ? index : rowIndex, grid.length - 1)]?.[Math.min(vertical ? colIndex : index, columns.children.length - 1)] ?? null;
}

export type TableRange = NonNullable<ReturnType<typeof cellRange>>;
export type GridPosition = { row: number; column: number };

// A touch selection must include every merged cell it intersects in full.
export function selectionCorners(grid: Grid, a: GridPosition, b: GridPosition) {
  let top = Math.min(a.row, b.row), bottom = Math.max(a.row, b.row);
  let left = Math.min(a.column, b.column), right = Math.max(a.column, b.column);
  if (!grid[top]?.[left] || !grid[bottom]?.[right]) return null;
  let changed = true;
  while (changed) {
    changed = false;
    for (let c = left; c <= right; c++) {
      if (grid[top][c] && grid[top - 1]?.[c] === grid[top][c]) { top--; changed = true; }
      if (grid[bottom][c] && grid[bottom + 1]?.[c] === grid[bottom][c]) { bottom++; changed = true; }
    }
    for (let r = top; r <= bottom; r++) {
      if (grid[r][left] && grid[r][left - 1] === grid[r][left]) { left--; changed = true; }
      if (grid[r][right] && grid[r][right + 1] === grid[r][right]) { right++; changed = true; }
    }
  }
  return { start: grid[top][left], end: grid[bottom][right] };
}

export function moveDestination(source: TableRange, dy: number, dx: number) {
  const { grid, top, bottom, left, right, cells } = source;
  const targets = new Set<Cell>();
  let occupied = false;
  for (let r = top; r < bottom; r++) {
    for (let c = left; c < right; c++) {
      const cell = grid[r + dy]?.[c + dx];
      if (!cell) return null;
      if (targets.has(cell)) continue;
      if (!cells.has(cell)) {
        if (cell.rowSpan > 1 || cell.colSpan > 1) return null;
        if (cell.textContent?.trim() || cell.dataset.cellFormula || cell.querySelector('img,hr,a')) occupied = true;
      }
      targets.add(cell);
    }
  }
  return { targets, occupied };
}

// Move the cell nodes themselves to retain rich content, formatting and merge slots.
export function moveCells(source: TableRange, dy: number, dx: number, replace = false) {
  const { grid, table, top, bottom, left, right } = source;
  const dest = moveDestination(source, dy, dx);
  if (!dest || (dest.occupied && !replace) || (!dx && !dy)) return false;
  const corners = selectionCorners(grid, { row: top, column: left }, { row: bottom - 1, column: right - 1 });
  if (!corners || !table.contains(corners.start) || !table.contains(corners.end)) return false;
  const expanded = cellRange(corners.start, corners.end);
  if (!expanded || expanded.top !== top || expanded.bottom !== bottom || expanded.left !== left || expanded.right !== right) return false;
  // A remote edit or undo during the drag must not be overwritten by a stale grid.
  if (expanded.grid.length !== grid.length || expanded.grid.some((line, r) =>
    line.length !== grid[r].length || line.some((cell, c) => grid[r][c] !== cell))) return false;
  const block = grid.slice(top, bottom).map(line => line.slice(left, right));
  for (let r = top; r < bottom; r++) {
    for (let c = left; c < right; c++) grid[r][c] = blankCell();
  }
  block.forEach((line, r) => line.forEach((cell, c) => { grid[top + r + dy][left + c + dx] = cell; }));
  renderGrid(table, grid, Math.max(...grid.map(line => line.length)));
  table.querySelectorAll<Cell>('[data-cell-formula]').forEach(cell => {
    cell.dataset.cellFormula = cell.dataset.cellFormula!.replace(referencePattern, (ref, name, number) => {
      const r = Number(number) - 1, c = columnIndex(name);
      return r >= top && r < bottom && c >= left && c < right ? columnName(c + dx) + (r + dy + 1) : ref;
    });
  });
  recalculateTable(table);
  return true;
}

// Resize from the trailing edge in one pass. Retained cells keep their identity,
// including merged cells that cross the new edge.
export function setTableCount(table: HTMLTableElement, axis: 'row' | 'column', count: number,
  size: number, confirmRemoval: () => boolean) {
  const grid = tableGrid(table);
  const vertical = axis === 'row';
  const columns = table.querySelector(':scope > colgroup');
  if (!columns || !Number.isInteger(count) || count < 1) return false;
  const old = vertical ? grid.length : columns.children.length;
  const width = vertical ? columns.children.length : count;
  if (count === old || width * (vertical ? count : grid.length) > 100000) return false;

  if (count < old) {
    const removesData = grid.some((line, r) => line.some((cell, c) =>
      (vertical ? r : c) >= count && line[c - 1] !== cell && grid[r - 1]?.[c] !== cell &&
      (cell.dataset.cellFormula || cell.textContent?.trim() || cell.querySelector('img,hr,a'))));
    if (removesData && !confirmRemoval()) return false;
  }

  if (vertical) {
    while (grid.length > count) { table.deleteRow(-1); grid.pop(); }
    while (grid.length < count) {
      table.insertRow().style.height = Math.round(size) + 'px';
      grid.push([]);
    }
  } else {
    while (columns.children.length > count) columns.lastElementChild!.remove();
    while (columns.children.length < count) columns.append(makeColumn(Math.round(size)));
    for (const line of grid) line.length = count;
  }
  renderGrid(table, grid, width);
  if (count < old) {
    table.querySelectorAll<Cell>('[data-cell-formula]').forEach(cell => {
      cell.dataset.cellFormula = cell.dataset.cellFormula!.replace(referencePattern, (ref, col, row) =>
        (vertical ? Number(row) - 1 : columnIndex(col)) >= count ? '#REF!' : ref);
    });
  }
  recalculateTable(table);
  return true;
}


export function resizeGroup(range: TableRange | null, axis: 'row' | 'column', index: number) {
  if (range) {
    const row = axis === 'row';
    const full = row ? range.left === 0 && range.right === range.grid[0].length
      : range.top === 0 && range.bottom === range.grid.length;
    const start = row ? range.top : range.left;
    const end = row ? range.bottom : range.right;
    if (full && index >= start && index < end) return { start, count: end - start };
  }
  return { start: index, count: 1 };
}
