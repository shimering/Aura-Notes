import { useEffect, useLayoutEffect, useRef, useState } from 'react';
import { clipboardTable } from '../utils/clipboardTable';
import { sanitizeNoteHtml } from '../utils/noteHtml';
import { pasteTableAt, recalculateTable, type TableRange } from '../utils/noteTable';

export function rangeClipboard(range: TableRange) {
  const { grid, top, bottom, left, right } = range;
  const table = document.createElement('table');
  const body = table.createTBody();
  const lines: string[] = [];
  for (let r = top; r < bottom; r++) {
    const row = body.insertRow();
    const values: string[] = [];
    for (let c = left; c < right; c++) {
      const cell = grid[r][c];
      if ((r > top && grid[r - 1][c] === cell) || (c > left && grid[r][c - 1] === cell)) {
        values.push('');
        continue;
      }
      const copy = cell.cloneNode(true) as HTMLTableCellElement;
      copy.removeAttribute('data-cell-formula');
      copy.querySelectorAll('[data-merge-slot]').forEach(node => node.removeAttribute('data-merge-slot'));
      row.append(copy);
      const value = cell.textContent ? (cell.innerText ?? cell.textContent) : '';
      values.push(/[\t\n\r"]/.test(value) ? '"' + value.replaceAll('"', '""') + '"' : value);
    }
    lines.push(values.join('\t'));
  }
  return { html: sanitizeNoteHtml(table.outerHTML), text: lines.join('\n') };
}

interface Props {
  range: TableRange;
  point: { x: number; y: number };
  close: () => void;
  save: (cell?: HTMLTableCellElement) => void;
  merge: (merge: boolean) => void;
}

export function CellActionMenu({ range, point, close, save, merge }: Props) {
  const ref = useRef<HTMLDivElement>(null);
  const [message, setMessage] = useState('');
  const [systemPaste, setSystemPaste] = useState(false);
  const [busy, setBusy] = useState(false);
  const { table, cells, grid, top, left } = range;
  const first = grid[top][left];
  useLayoutEffect(() => {
    const menu = ref.current!;
    const viewport = window.visualViewport;
    const width = viewport?.width ?? window.innerWidth;
    const height = viewport?.height ?? window.innerHeight;
    menu.style.left = Math.max(8, Math.min(point.x - menu.offsetWidth / 2, width - menu.offsetWidth - 8)) + 'px';
    const y = point.y - menu.offsetHeight - 28;
    menu.style.top = Math.max(8, Math.min(y >= 8 ? y : point.y + 28, height - menu.offsetHeight - 8)) + 'px';
    if (systemPaste) menu.querySelector<HTMLElement>('[contenteditable]')?.focus({ preventScroll: true });
  }, [point, message, systemPaste]);
  useEffect(() => {
    const outside = (e: Event) => { if (!ref.current?.contains(e.target as Node)) close(); };
    const escape = (e: KeyboardEvent) => { if (e.key === 'Escape') close(); };
    document.addEventListener('pointerdown', outside, true);
    document.addEventListener('scroll', outside, true);
    document.addEventListener('keydown', escape);
    return () => {
      document.removeEventListener('pointerdown', outside, true);
      document.removeEventListener('scroll', outside, true);
      document.removeEventListener('keydown', escape);
    };
  }, [close]);

  function clear() {
    cells.forEach((_, cell) => {
      delete cell.dataset.cellFormula;
      cell.replaceChildren(document.createElement('br'));
    });
    recalculateTable(table);
    save();
  }

  async function copy(cut: boolean) {
    const { html, text } = rangeClipboard(range);
    setBusy(true);
    try {
      if (navigator.clipboard?.write && typeof ClipboardItem !== 'undefined') {
        await navigator.clipboard.write([new ClipboardItem({
          'text/html': new Blob([html], { type: 'text/html' }),
          'text/plain': new Blob([text], { type: 'text/plain' }),
        })]);
      } else await navigator.clipboard.writeText(text);
      if (!ref.current || !table.isConnected || !table.contains(first)) return;
      if (!cut) close();
      else if (rangeClipboard(range).html === html) clear();
      else setMessage('Selection changed. Copied without clearing.');
    } catch {
      setMessage('Clipboard access failed. Your cells are unchanged.');
    } finally { setBusy(false); }
  }

  function insert(html: string, text: string) {
    if (!ref.current || !table.isConnected || !table.contains(first)) return;
    const incoming = clipboardTable(html, text);
    if (incoming) {
      const pasted = pasteTableAt(first, incoming);
      if (pasted) save(pasted);
      else setMessage('This table is too large to paste here.');
    } else if (text) {
      cells.forEach((_, cell) => { delete cell.dataset.cellFormula; cell.textContent = text; });
      recalculateTable(table);
      save();
    } else setMessage('Copy text or a table first.');
  }

  async function paste() {
    setBusy(true);
    try {
      if (!navigator.clipboard?.read) return insert('', await navigator.clipboard.readText());
      const [item] = await navigator.clipboard.read();
      const read = async (type: string) => item?.types.includes(type) ? (await item.getType(type)).text() : '';
      insert(await read('text/html'), await read('text/plain'));
    } catch {
      setSystemPaste(true);
    } finally { setBusy(false); }
  }

  const hasFormula = [...cells.keys()].some(cell => cell.dataset.cellFormula);
  return <div ref={ref} className="cell-action-menu" role="group" aria-label="Cell actions" data-ink-ui="cell-actions"
    onPaste={event => {
      event.preventDefault();
      event.stopPropagation();
      insert(event.clipboardData.getData('text/html'), event.clipboardData.getData('text/plain'));
    }}>
    {systemPaste ? <div role="textbox" aria-label="Paste into cells" contentEditable suppressContentEditableWarning
      inputMode="none" onBeforeInput={event => event.preventDefault()}>Touch and hold here, then tap Paste</div> : <>
      <button type="button" disabled={busy || hasFormula} title={hasFormula ? 'Cut would discard formulas' : undefined} onClick={() => void copy(true)}>Cut</button>
      <button type="button" disabled={busy} onClick={() => void copy(false)}>Copy</button>
      <button type="button" disabled={busy} onClick={() => void paste()}>Paste</button>
      {cells.size > 1 && !range.error && <button type="button" disabled={busy} onClick={() => merge(true)}>Merge</button>}
      {cells.size === 1 && (first.rowSpan > 1 || first.colSpan > 1) && <button type="button" disabled={busy} onClick={() => merge(false)}>Unmerge</button>}
      <button type="button" disabled={busy} onClick={clear}>Clear contents</button>
    </>}
    {message && <span role="status">{message}</span>}
  </div>;
}
