import { useEffect, useLayoutEffect, useRef, useState } from 'react';
import { Scissors, Copy, ClipboardPaste, Trash2, ChevronRight, ChevronLeft } from 'lucide-react';
import { clipboardTable } from '../utils/clipboardTable';
import { sanitizeNoteHtml } from '../utils/noteHtml';
import { columnName, pasteTableAt, recalculateTable, type TableRange } from '../utils/noteTable';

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
  axis: 'row' | 'column' | null;
  panel: boolean;
  changeAxis: (action: 'before' | 'after' | 'delete') => void;
  selectCells: () => void;
  range: TableRange;
  point: { x: number; y: number };
  close: () => void;
  save: (cell?: HTMLTableCellElement) => void;
  merge: (merge: boolean) => void;
}

export function CellActionMenu({ axis, panel, changeAxis, selectCells, range, point, close, save, merge }: Props) {
  const ref = useRef<HTMLDivElement>(null);
  const [more, setMore] = useState(false);
  const [message, setMessage] = useState('');
  const [systemPaste, setSystemPaste] = useState(false);
  const [busy, setBusy] = useState(false);
  const { table, cells, grid, top, left } = range;
  const first = grid[top][left];
  useLayoutEffect(() => {
    const menu = ref.current!;
    if (systemPaste) menu.querySelector<HTMLElement>('[contenteditable]')?.focus({ preventScroll: true });
    if (panel) return;
    const viewport = window.visualViewport;
    const width = viewport?.width ?? window.innerWidth;
    const height = viewport?.height ?? window.innerHeight;
    const firstRect = first.getBoundingClientRect();
    const lastRect = grid[range.bottom - 1][range.right - 1].getBoundingClientRect();
    const start = Math.max(0, Math.min(firstRect.left, lastRect.left));
    const end = Math.min(width, Math.max(firstRect.right, lastRect.right));
    const center = end > start ? (start + end) / 2 : point.x;
    const above = Math.min(firstRect.top, lastRect.top) - menu.offsetHeight - (axis === 'column' ? 42 : 14);
    const below = Math.max(firstRect.bottom, lastRect.bottom) + 14;
    const y = above >= 8 ? above : below + menu.offsetHeight < height ? below : point.y - menu.offsetHeight - 32;
    menu.style.left = Math.max(8, Math.min(center - menu.offsetWidth / 2, width - menu.offsetWidth - 8)) + 'px';
    menu.style.top = Math.max(8, Math.min(y, height - menu.offsetHeight - 8)) + 'px';
  }, [point, message, systemPaste, panel, more, range, grid, first, axis]);
  useEffect(() => {
    const outside = (e: Event) => { if (!ref.current?.contains(e.target as Node) && !(e.target instanceof Element && e.target.closest('.table-action-trigger'))) close(); };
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
  const row = axis === 'row';
  const name = row ? 'Row' : 'Column';
  const count = row ? range.bottom - top : range.right - left;
  const canDelete = count < (row ? grid.length : grid[0].length);
  const deleteLabel = 'Delete ' + name + (count > 1 ? 's' : '');
  const label = (index: number) => row ? String(index + 1) : columnName(index);
  const start = row ? top : left;
  const title = name + (count > 1 ? 's ' : ' ') + label(start) + (count > 1 ? '–' + label(start + count - 1) : '');
  const actions = <>
    <button type="button" aria-label="Cut" disabled={busy || hasFormula} title={hasFormula ? 'Cut would discard formulas' : 'Cut'} onClick={() => void copy(true)}>{panel ? <Scissors /> : 'Cut'}</button>
    <button type="button" aria-label="Copy" title="Copy" disabled={busy} onClick={() => void copy(false)}>{panel ? <Copy /> : 'Copy'}</button>
    <button type="button" aria-label="Paste" title="Paste" disabled={busy} onClick={() => void paste()}>{panel ? <ClipboardPaste /> : 'Paste'}</button>
    {axis && <button type="button" className="axis-delete" title={deleteLabel} aria-label={deleteLabel} disabled={busy || !canDelete}
      onClick={() => changeAxis('delete')}>{panel ? <Trash2 /> : deleteLabel}</button>}
  </>;
  const extra = <>
    {cells.size > 1 && !range.error && <button type="button" disabled={busy} onClick={() => merge(true)}>Merge</button>}
    {cells.size === 1 && (first.rowSpan > 1 || first.colSpan > 1) && <button type="button" disabled={busy} onClick={() => merge(false)}>Unmerge</button>}
    <button type="button" disabled={busy} onClick={clear}>Clear contents</button>
  </>;
  return <div ref={ref} className={panel ? 'cell-action-menu axis-panel' : 'cell-action-menu compact-actions'} role="group" aria-label="Cell actions" data-ink-ui="cell-actions"
    onPaste={event => {
      event.preventDefault();
      event.stopPropagation();
      insert(event.clipboardData.getData('text/html'), event.clipboardData.getData('text/plain'));
    }}>
    {systemPaste ? <div role="textbox" aria-label="Paste into cells" contentEditable suppressContentEditableWarning
      inputMode="none" onBeforeInput={event => event.preventDefault()}>Touch and hold here, then tap Paste</div> : panel ? <>
      <strong>{title}</strong>
      <div className="axis-icons">{actions}</div>
      <div className="axis-insert">
        <button disabled={busy} type="button" onClick={() => changeAxis('before')}>Add {name} <span>{row ? 'Above' : 'Before'}</span></button>
        <button disabled={busy} type="button" onClick={() => changeAxis('after')}>Add {name} <span>{row ? 'Below' : 'After'}</span></button>
      </div>
    </> : more ? <>
      <button type="button" aria-label="Previous actions" onClick={() => setMore(false)}><ChevronLeft size={17} /></button>
      {extra}
    </> : <>
      {actions}
      {axis ? <>
        <button type="button" disabled={busy} onClick={selectCells}>Select Cells…</button>
        <button type="button" aria-label="More actions" onClick={() => setMore(true)}><ChevronRight size={17} /></button>
      </> : extra}
    </>}
    {message && <span role="status">{message}</span>}
  </div>;
}
