// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { afterEach, expect, it, vi } from 'vitest';
import { FormatToolbar } from './FormatToolbar';
import { TableCellFormat } from './TableCellFormat';
import { cellRange } from '../utils/noteTable';

const panel = document.createElement('div');
const content = document.createElement('div');
content.className = 'editable-note-content';
document.body.append(panel, content);
const mount = () => {
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  return createRoot(panel);
};
afterEach(() => {
  content.replaceChildren();
  vi.unstubAllGlobals();
});

it('tracks gray, mixed and empty fills and cell alignment', () => {
  const root = mount();
  content.innerHTML = '<table><tbody><tr><td style="background:#aaa;text-align:right;vertical-align:top">1</td><td>2</td></tr></tbody></table>';
  const [a,b] = content.querySelectorAll('td');
  const select = (cell: HTMLTableCellElement, end?: HTMLTableCellElement) => act(() =>
    root.render(<TableCellFormat cell={cell} range={end ? cellRange(cell,end) : null} onSave={() => {}}/>));
  const swatch = () => panel.querySelector<HTMLInputElement>('[aria-label="Cell background color"]')!;
  select(a);
  expect(swatch().value).toBe('#aaaaaa');
  expect(panel.querySelector('[aria-label="Align right"]')?.getAttribute('aria-pressed')).toBe('true');
  expect(panel.querySelector<HTMLSelectElement>('[aria-label="Vertical alignment"]')?.value).toBe('top');
  select(a,b);
  expect(swatch().dataset.swatch).toBe('mixed');
  select(b);
  expect(swatch().dataset.swatch).toBe('none');
  act(() => root.unmount());
});

it('follows formatted text and mixed ranges without changing note content', () => {
  const root = mount();
  content.innerHTML = '<div contenteditable="true"><span style="font-weight:700;font-family:Georgia;font-size:16px;color:#2563eb;background:#fed7aa">Hello</span> world</div>';
  const before = content.innerHTML;
  act(() => root.render(<FormatToolbar onApplyFormat={vi.fn()}/>));
  const select = (node: Node) => act(() => {
    window.getSelection()!.selectAllChildren(node);
    document.dispatchEvent(new Event('selectionchange'));
  });
  select(content.querySelector('span')!);
  expect(panel.querySelector<HTMLSelectElement>('[aria-label="Font family"]')?.value).toBe('Georgia');
  expect(panel.querySelector<HTMLSelectElement>('[aria-label="Font size"]')?.value).toBe('3');
  expect(panel.querySelector('[aria-label="Bold"]')?.getAttribute('aria-pressed')).toBe('true');
  expect(panel.querySelector('.format-sample')?.getAttribute('data-color')).toBe('#2563eb');
  expect(panel.querySelector('.format-sample')?.getAttribute('data-highlight')).toBe('#fed7aa');
  select(content.firstChild!);
  expect(panel.querySelector('.format-sample')?.getAttribute('data-color')).toBe('mixed');
  expect(content.innerHTML).toBe(before);
  act(() => root.unmount());
});
