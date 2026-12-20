import { sanitizeNoteHtml } from './noteHtml';
import { createNoteTable, ensureTableColumns, tableGrid } from './noteTable';

function fromTabs(text: string) {
  if (!text.includes('\t')) return null;
  const rows: string[][] = [[]];
  let value = '', quoted = false;
  const input = text.replace(/\r\n?/g, '\n').replace(/\n$/, '');
  for (let i = 0; i < input.length; i++) {
    const ch = input[i];
    if (ch === '"' && (quoted || !value)) {
      if (quoted && input[i + 1] === '"') { value += '"'; i++; }
      else quoted = !quoted;
    } else if (!quoted && (ch === '\t' || ch === '\n')) {
      rows.at(-1)!.push(value);
      if (ch === '\n') rows.push([]);
      value = '';
    } else value += ch;
  }
  rows.at(-1)!.push(value);
  const width = rows[0].length;
  if (quoted || width < 2 || rows.length * width > 100000 || rows.some(row => row.length !== width)) return null;
  const table = createNoteTable(rows.length, width);
  rows.forEach((line, r) => line.forEach((text, c) => {
    if (text) table.rows[r].cells[c].textContent = text;
  }));
  return table;
}

function pixels(element: HTMLElement, axis: 'width' | 'height') {
  const raw = element.style[axis] || element.getAttribute(axis) || '';
  const match = /^(\d+(?:\.\d+)?|\.\d+)(px|pt|in|cm|mm)?$/i.exec(raw);
  if (!match) return 0;
  const unit = match[2]?.toLowerCase();
  return Math.min(1200, Math.round(Number(match[1]) * (unit === 'pt' ? 96 / 72 :
    unit === 'in' ? 96 : unit === 'cm' ? 96 / 2.54 : unit === 'mm' ? 96 / 25.4 : 1)));
}

// Office often puts the cell formats in .xlNN rules outside the copied table.
// Resolve simple rules in an inert template without attaching any external CSS.
function applyFormats(fragment: DocumentFragment) {
  const rules = new Map<string, string>();
  for (const style of fragment.querySelectorAll('style')) {
    const css = style.textContent?.replace(/\/\*[\s\S]*?\*\/|<!--|-->/g, '') ?? '';
    for (const [, selectors, body] of css.matchAll(/([^{}]+)\{([^{}]*)\}/g)) {
      for (const selector of selectors.split(',')) {
        const key = selector.trim();
        if (/^[a-z]*(?:\.[\w-]+)?$/i.test(key)) rules.set(key, (rules.get(key) ?? '') + body + ';');
      }
    }
  }
  fragment.querySelectorAll('title,style,script,template,iframe,object,svg,xml,link,noscript,[hidden]').forEach(el => el.remove());
  for (const el of fragment.querySelectorAll<HTMLElement>('*')) {
    const tag = el.localName;
    const keys = [tag, ...Array.from(el.classList).flatMap(name => ['.' + name, tag + '.' + name])];
    el.style.cssText = keys.map(key => rules.get(key)).join('') + (el.getAttribute('style') ?? '');
    if (el.style.display === 'none' || el.style.visibility === 'hidden') el.remove();
    for (const [attr, prop] of [['bgcolor', 'background-color'], ['align', 'text-align'], ['valign', 'vertical-align'], ['dir', 'direction']]) {
      if (el.hasAttribute(attr) && !el.style.getPropertyValue(prop)) el.style.setProperty(prop, el.getAttribute(attr)!);
    }
  }
}

function copyContent(source: Element, target: HTMLElement) {
  for (const child of Array.from(source.childNodes)) {
    if (child.nodeType === Node.TEXT_NODE) {
      target.append(child.textContent ?? '');
    } else if (child.nodeType === Node.ELEMENT_NODE) {
      const el = child as HTMLElement;
      if (el.localName === 'br') { target.append(document.createElement('br')); continue; }
      if (!el.textContent && !el.querySelector('br')) continue;
      const tag = /^(b|strong|i|em|s|u|strike|sub|sup|mark|font|p|div)$/.test(el.localName) ? el.localName : 'span';
      const copy = document.createElement(tag);
      copy.style.cssText = el.style.cssText;
      if (tag === 'font') for (const key of ['color', 'face', 'size']) {
        if (el.hasAttribute(key)) copy.setAttribute(key, el.getAttribute(key)!);
      }
      copyContent(el, copy);
      target.append(copy);
    }
  }
}

function fromHtml(html: string) {
  if (!/<table\b/i.test(html)) return null;
  const template = document.createElement('template');
  // Some Windows clipboard bridges include the CF_HTML offsets before the document.
  template.innerHTML = html.replace(/^\s*Version:\d+(?:\.\d+)?\s+StartHTML:[^<]*/i, '');
  const fragment = template.content;
  applyFormats(fragment);
  const source = fragment.querySelector('table');
  if (!source?.rows.length || fragment.querySelectorAll('table').length !== 1) return null;
  // Keep the ordinary paste path for a selection that also includes surrounding prose.
  const outside = document.createTreeWalker(fragment, NodeFilter.SHOW_TEXT);
  while (outside.nextNode()) {
    if (!source.contains(outside.currentNode) && outside.currentNode.textContent?.trim()) return null;
  }
  const grid = tableGrid(source);
  const width = Math.max(...grid.map(line => line.length));
  if (!width || width * grid.length > 100000) return null;
  const table = document.createElement('table');
  const body = table.createTBody();
  const widths: number[] = [];
  for (const col of source.querySelectorAll('col')) {
    for (let i = 0; i < col.span && widths.length < width; i++) widths.push(pixels(col, 'width'));
  }
  Array.from(source.rows).forEach((row, r) => {
    const dest = body.insertRow();
    let height = pixels(row, 'height');
    let c = 0;
    for (const original of Array.from(row.cells)) {
      c = grid[r].indexOf(original, c);
      if (c < 0 || original.colSpan > 999 || original.rowSpan > 999) throw new RangeError('Invalid table span');
      const cell = document.createElement(original.localName === 'th' ? 'th' : 'td');
      dest.append(cell);
      if (original.colSpan > 1) cell.colSpan = original.colSpan;
      const span = Math.min(original.rowSpan || grid.length, grid.length - r);
      if (span > 1) cell.rowSpan = span;
      if (original.colSpan === 1 && !widths[c]) widths[c] = pixels(original, 'width');
      if (span === 1) height = Math.max(height, pixels(original, 'height'));
      for (const ancestor of [source, row.parentElement!, row, original]) {
        cell.style.cssText += ' ' + ancestor.style.cssText;
      }
      copyContent(original, cell);
      if (!cell.hasChildNodes()) cell.append(document.createElement('br'));
      c += original.colSpan;
    }
    if (height) dest.style.height = height + 'px';
  });
  const cols = ensureTableColumns(table);
  widths.forEach((size, i) => {
    if (size) (cols.children[i] as HTMLElement).style.width = size + 'px';
  });
  ensureTableColumns(table);
  template.innerHTML = sanitizeNoteHtml(table.outerHTML);
  return template.content.querySelector('table');
}

export function clipboardTable(html: string, text: string) {
  try {
    return fromHtml(html) ?? fromTabs(text);
  } catch (error) {
    if (error instanceof RangeError) return fromTabs(text);
    throw error;
  }
}
