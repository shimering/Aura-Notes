// @vitest-environment jsdom
import { expect, it } from 'vitest';
import { setTableCount, tableGrid, selectionCorners, cellRange, moveCells, mergeCells, unmergeCell, changeTableShape, createNoteTable, recalculateTable, setCellFormula, setTableDimension } from './noteTable';
import { sanitizeNoteHtml } from './noteHtml';

it('recalculates cell dependencies after values change and keeps formulas saved', () => {
  const table = createNoteTable(2, 3);
  const [a, b, c] = Array.from(table.rows[0].cells);
  const d = table.rows[1].cells[0];
  a.textContent = '9';
  b.textContent = '4';
  expect(setCellFormula(table, c, '=a1-b1')).toBe(true);
  expect(setCellFormula(table, d, '=C1+A1')).toBe(true);
  expect([c.textContent, d.textContent]).toEqual(['5', '14']);
  b.textContent = '7';
  recalculateTable(table);
  expect([c.textContent, d.textContent]).toEqual(['2', '11']);
  expect(sanitizeNoteHtml(table.outerHTML)).toContain('data-cell-formula="=A1-B1"');
  expect(setCellFormula(table, a, '=C1+B1')).toBe(true);
  expect([a.textContent, c.textContent, d.textContent]).toEqual(['#ERROR', '#ERROR', '#ERROR']);
});

it('moves formula references with their cells and preserves sizes through sanitation', () => {
  const table = createNoteTable(2, 3);
  const [a, b, c] = Array.from(table.rows[0].cells);
  a.textContent = '2';
  b.textContent = '4';
  setCellFormula(table, c, '=A1+B1');
  const inserted = changeTableShape(table, a, 'column', 'add')!;
  expect(c.dataset.cellFormula).toBe('=A1+C1');
  expect(c.textContent).toBe('6');
  setTableDimension(table, inserted, 'column', 170);
  setTableDimension(table, inserted, 'row', 56);
  const saved = sanitizeNoteHtml(table.outerHTML);
  const restored = new DOMParser().parseFromString(saved, 'text/html');
  expect(restored.querySelectorAll('col')[1].style.width).toBe('170px');
  expect(restored.querySelector('tr')?.style.height).toBe('56px');
  changeTableShape(table, b, 'column', 'remove');
  expect(c.dataset.cellFormula).toBe('=A1+#REF!');
  expect(sanitizeNoteHtml(table.outerHTML)).toContain('data-cell-formula="=A1+#REF!"');
  expect(c.textContent).toBe('#ERROR');
});

it('merges a reversed rectangle and restores rich values after saving and reopening', () => {
  const table = createNoteTable(3, 3);
  const first = table.rows[0].cells[0];
  first.innerHTML = '<b>Title</b>';
  table.rows[1].cells[1].innerHTML = '<i>Value</i>';
  table.rows[1].cells[2].textContent = 'Outside';
  const merged = mergeCells(table.rows[1].cells[1], first)!;
  expect([merged.rowSpan, merged.colSpan]).toEqual([2, 2]);
  expect(merged.textContent).toBe('TitleValue');
  expect(table.rows[1].cells[0].textContent).toBe('Outside');
  const saved = sanitizeNoteHtml(table.outerHTML);
  const restored = new DOMParser().parseFromString(saved, 'text/html').querySelector('table')!;
  unmergeCell(restored.rows[0].cells[0]);
  expect(restored.rows[0].cells[0].innerHTML).toBe('<b>Title</b>');
  expect(restored.rows[0].cells[1].textContent).toBe('');
  expect(restored.rows[1].cells[1].innerHTML).toBe('<i>Value</i>');
  expect(restored.rows[1].cells[2].textContent).toBe('Outside');
  expect(restored.querySelector('[rowspan],[colspan],[data-merge-slot]')).toBeNull();
});

it('refuses partial merges and formulas, and keeps imported or edited content together on unmerge', () => {
  const table = createNoteTable(3, 3);
  const merged = mergeCells(table.rows[0].cells[1], table.rows[1].cells[1])!;
  const original = table.outerHTML;
  expect(mergeCells(table.rows[1].cells[0], table.rows[1].cells[1])).toBeNull();
  expect(table.outerHTML).toBe(original);
  merged.innerHTML = '<strong>Edited</strong>';
  unmergeCell(merged);
  expect(merged.innerHTML).toBe('<strong>Edited</strong>');
  expect(table.rows[1].cells[1].textContent).toBe('');
  setCellFormula(table, merged, '=A1+A2');
  expect(mergeCells(merged, table.rows[1].cells[2])).toBeNull();
  expect(merged.dataset.cellFormula).toBe('=A1+A2');
});

it('restores individual values after expanding a previously merged region', () => {
  const table = createNoteTable(2, 2);
  Array.from(table.querySelectorAll('td')).forEach((cell, i) => { cell.textContent = String(i); });
  const right = mergeCells(table.rows[0].cells[1], table.rows[1].cells[1])!;
  const all = mergeCells(table.rows[0].cells[0], right)!;
  expect(table.querySelectorAll('td')).toHaveLength(1);
  expect(all.textContent).toBe('0123');
  unmergeCell(all);
  expect(Array.from(table.querySelectorAll('td'), cell => cell.textContent)).toEqual(['0', '1', '2', '3']);
});

it('expands touch selection to whole merged cells and moves them with their styles', () => {
  const table = createNoteTable(4, 4);
  const first = table.rows[0].cells[0];
  first.innerHTML = '<b>Budget</b>';
  first.style.color = 'red';
  mergeCells(first, table.rows[1].cells[1]);
  const grid = tableGrid(table);
  const corners = selectionCorners(grid, {row: 1, column: 1}, {row: 1, column: 2})!;
  expect(corners.start).toBe(first);
  const source = cellRange(corners.start, corners.end)!;
  expect(source.label).toBe('A1:C2');
  expect(moveCells(source, 2, 1)).toBe(true);
  const after = tableGrid(table);
  expect(after[2][1]).toBe(first);
  expect(after[3][2]).toBe(first);
  expect(first.style.color).toBe('red');
  expect(first.querySelector('b')?.textContent).toBe('Budget');
  expect(after[0][0].textContent).toBe('');
});

it('supports overlapping moves, tracks formulas and refuses to overwrite occupied cells by default', () => {
  const table = createNoteTable(2, 4);
  const [a,b,c,d] = Array.from(table.rows[0].cells);
  a.textContent = '5';
  b.textContent = '7';
  d.textContent = 'keep';
  const total = table.rows[1].cells[0];
  setCellFormula(table, total, '=A1+B1');
  const source = cellRange(a,b)!;
  expect(moveCells(source, 0, 2)).toBe(false);
  expect(moveCells(source, -1, 0)).toBe(false);
  expect(moveCells(source, 0, 1)).toBe(true);
  expect(table.rows[0].cells[1]).toBe(a);
  expect(table.rows[0].cells[2]).toBe(b);
  expect(table.contains(c)).toBe(false);
  expect(total.dataset.cellFormula).toBe('=B1+C1');
  expect(total.textContent).toBe('12');
  expect(d.textContent).toBe('keep');
});

it('trims merged edges and invalidates references to removed cells', () => {
  const table = createNoteTable(3, 4);
  const merged = mergeCells(table.rows[0].cells[1], table.rows[1].cells[3])!;
  merged.textContent = 'Keep';
  const total = table.rows[2].cells[0];
  setCellFormula(table, total, '=D3+B3');
  expect(setTableCount(table, 'column', 2, 112, () => false)).toBe(true);
  expect(merged.colSpan).toBe(1);
  expect(merged.rowSpan).toBe(2);
  expect(total.dataset.cellFormula).toBe('=#REF!+B3');
  expect(setTableCount(table, 'row', 1, 32, () => false)).toBe(false);
  expect(setTableCount(table, 'row', 1, 32, () => true)).toBe(true);
  expect(merged.rowSpan).toBe(1);
  expect(merged.textContent).toBe('Keep');
  expect(setTableCount(table, 'row', 0, 32, () => true)).toBe(false);
});

it('inserts before the first column and updates formula references across a group deletion', () => {
  const table = createNoteTable(2, 4);
  const [a, b, c, d] = Array.from(table.rows[0].cells);
  a.textContent = '4';
  b.textContent = '2';
  c.textContent = '3';
  setCellFormula(table, d, '=A1+C1');
  changeTableShape(table, a, 'column', 'add', { index: 0 });
  expect(d.dataset.cellFormula).toBe('=B1+D1');
  expect(d.textContent).toBe('7');
  changeTableShape(table, b, 'column', 'remove', { index: 2, removeCount: 2 });
  expect(table.rows[0].cells.length).toBe(3);
  expect(table.rows[0].cells[2]).toBe(d);
  expect(d.dataset.cellFormula).toBe('=B1+#REF!');
  expect(d.textContent).toBe('#ERROR');
});
