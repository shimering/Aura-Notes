// @vitest-environment jsdom
import { expect, it } from 'vitest';
import { clipboardTable } from './clipboardTable';
import { sanitizeNoteHtml } from './noteHtml';
import { cellName, changeTableShape, createNoteTable, pasteTableAt, setCellFormula, tableGrid } from './noteTable';

const sample = `<style><!--
.xl65 {background:#ffee00;font-weight:700;border:1pt solid red;text-align:center;}
--></style><table><col width="150"><col style="width:90pt">
<tr style="height:30pt"><td class="xl65" colspan="2"><b>Totals</b></td></tr>
<tr><td rowspan="2" x:fmla="=SUM(A1)" data-cell-formula="=B2+B3" onclick="evil()">1,234.50</td>
<td><p><span style="color:blue;font-size:12pt">Two</span></p></td></tr>
<tr><td><script>evil()</script><img src="https://example.org">Three</td></tr></table>`;

it('round trips Office styles, spans and displayed text only', () => {
  const imported = clipboardTable(sample, 'ignore')!;
  const saved = sanitizeNoteHtml(imported.outerHTML);
  expect(saved).not.toMatch(/evil|https|formula|fmla|SUM/);
  const table = new DOMParser().parseFromString(saved, 'text/html').querySelector('table')!;
  const grid = tableGrid(table);
  expect(grid[0][0]).toBe(grid[0][1]);
  expect(grid[1][0]).toBe(grid[2][0]);
  expect(grid[2][0].textContent).toBe('1,234.50');
  expect(grid[0][0].style.backgroundColor).toBe('rgb(255, 238, 0)');
  expect(grid[0][0].style.borderTopColor).toBe('red');
  expect(grid[0][0].style.textAlign).toBe('center');
  expect(grid[1][1].querySelector('span')?.style.fontSize).toBe('12pt');
  expect(table.style.width).toBe('270px');
  expect(table.rows[0].style.height).toBe('40px');
  expect(cellName(grid[2][1])).toBe('B3');
});

it('expands from a selected cell and replaces its formula without disturbing neighbors', () => {
  const table = createNoteTable(2, 2);
  const first = table.rows[0].cells[0];
  first.textContent = '3';
  const cell = table.rows[1].cells[1];
  setCellFormula(table, cell, '=A1+A1');
  pasteTableAt(cell, clipboardTable(sample, '')!);
  expect(table.querySelector('[data-cell-formula]')).toBeNull();
  expect(first.textContent).toBe('3');
  expect(tableGrid(table)[3][2].textContent).toBe('Three');
  changeTableShape(table, first, 'column', 'add');
  expect(tableGrid(table)[1][2].colSpan).toBe(2);
  changeTableShape(table, tableGrid(table)[2][2], 'row', 'remove');
  expect(tableGrid(table)[2][2].textContent).toBe('1,234.50');
  expect(tableGrid(table)[2][2].rowSpan).toBe(1);
});

it('recognizes tabular plain text including quoted line breaks and leaves prose alone', () => {
  expect(clipboardTable('', 'one\ntwo')).toBeNull();
  expect(clipboardTable('<p>Keep me</p>' + sample, 'Keep me\nTotal')).toBeNull();
  expect(clipboardTable('', 'one\ttwo\nthree')).toBeNull();
  const table = clipboardTable('', '"one\ntwo"\t003\r\n\t=literal\r\n')!;
  expect(table.rows[0].cells[0].textContent).toBe('one\ntwo');
  expect(table.rows[1].cells[1].textContent).toBe('=literal');
  expect(table.querySelector('[data-cell-formula]')).toBeNull();
});
