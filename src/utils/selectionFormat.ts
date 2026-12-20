export function colorHex(color: string) {
  if (color.startsWith('#')) return color.toLowerCase();
  const channels = color.match(/[\d.]+/g);
  if (!color.startsWith('rgb') || !channels || channels.length < 3 || Number(channels[3]) === 0) return '';
  return '#' + channels.slice(0, 3).map(n => Math.round(Number(n)).toString(16).padStart(2, '0')).join('');
}

export function alignment(style: CSSStyleDeclaration) {
  const align = style.textAlign.replace('-webkit-', '');
  if (!align || align === 'start') return style.direction === 'rtl' ? 'right' : 'left';
  if (align === 'end') return style.direction === 'rtl' ? 'left' : 'right';
  return align;
}

// Keep each shared property independently so a mixed font doesn't hide a common color.
export function combine<T extends Record<string, string>>(current: T | undefined, next: T): T {
  if (!current) return next;
  for (const key in current) {
    if (current[key] !== next[key]) current[key] = 'mixed' as T[typeof key];
  }
  return current;
}

function textRun(element: HTMLElement, host: HTMLElement) {
  const style = getComputedStyle(element);
  let highlight = '', decorations = '', script = '';
  for (let node: HTMLElement | null = element; node; node = node.parentElement) {
    const css = node === element ? style : getComputedStyle(node);
    decorations += ' ' + (css.textDecorationLine || css.textDecoration);
    if (!script && ['sub', 'super'].includes(css.verticalAlign)) script = css.verticalAlign;
    if (node === host) break;
    highlight ||= colorHex(css.backgroundColor);
  }
  const list = element.closest('ol,ul')?.localName;
  const align = alignment(style);
  const size = element.closest('font[size]')?.getAttribute('size');
  const pt = Math.round(parseFloat(style.fontSize) * 75) / 100;
  return {
    color: colorHex(style.color), highlight,
    font: style.fontFamily.split(',')[0].trim().replace(/["']/g, ''),
    size: size || (pt ? pt + ' pt' : ''),
    block: element.closest('p,h1,h2,h3,h4,h5,h6,blockquote')?.localName ?? 'p',
    bold: String(parseInt(style.fontWeight) >= 600 || style.fontWeight === 'bold'),
    italic: String(style.fontStyle === 'italic' || style.fontStyle === 'oblique'),
    underline: String(decorations.includes('underline')),
    strikeThrough: String(decorations.includes('line-through')),
    superscript: String(script === 'super'), subscript: String(script === 'sub'),
    insertOrderedList: String(list === 'ol'), insertUnorderedList: String(list === 'ul'),
    justifyLeft: String(align === 'left'), justifyCenter: String(align === 'center'),
    justifyRight: String(align === 'right'), justifyFull: String(align === 'justify'),
  };
}

export function selectedTextFormat() {
  const selection = window.getSelection();
  if (!selection?.rangeCount) return;
  const range = selection.getRangeAt(0);
  const root = range.commonAncestorContainer;
  const element = root instanceof HTMLElement ? root : root.parentElement;
  const host = element?.closest<HTMLElement>('.editable-note-content [contenteditable="true"]');
  if (!element || !host) return;
  if (range.collapsed) {
    const result = textRun(element, host);
    // A formatting command at a caret can change the next character before any DOM change.
    if (document.queryCommandState) {
      for (const key of ['bold','italic','underline','strikeThrough','subscript','superscript'] as const) {
        result[key] = String(document.queryCommandState(key));
      }
    }
    if (document.queryCommandValue) {
      const pendingSize = document.queryCommandValue('fontSize');
      if (/^[1-7]$/.test(pendingSize) && (element.closest('font[size]') || element === host && !host.textContent)) {
        result.size = pendingSize;
      }
      result.color = colorHex(document.queryCommandValue('foreColor')) || result.color;
      result.font = document.queryCommandValue('fontName').split(',')[0].trim().replace(/["']/g, '') || result.font;
      result.highlight = colorHex(document.queryCommandValue('hiliteColor')) || result.highlight;
    }
    return result;
  }
  if (root.nodeType === Node.TEXT_NODE) return textRun(element, host);
  const walker = document.createTreeWalker(root, NodeFilter.SHOW_ELEMENT | NodeFilter.SHOW_TEXT, {
    acceptNode(node) {
      if (!range.intersectsNode(node)) return NodeFilter.FILTER_REJECT;
      if (node.nodeType !== Node.TEXT_NODE || !node.textContent ||
          (node === range.startContainer && range.startOffset === node.textContent.length) ||
          (node === range.endContainer && range.endOffset === 0)) return NodeFilter.FILTER_SKIP;
      return NodeFilter.FILTER_ACCEPT;
    },
  });
  let result: ReturnType<typeof textRun> | undefined;
  while (walker.nextNode()) result = combine(result, textRun(walker.currentNode.parentElement!, host));
  return result ?? textRun(element, host);
}
