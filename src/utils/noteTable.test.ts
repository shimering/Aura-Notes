// @vitest-environment jsdom
import { expect, it } from 'vitest';
import { mergeCells, unmergeCell, changeTableShape, createNoteTable, recalculateTable, setCellFormula, setTableDimension } from './noteTable';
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
