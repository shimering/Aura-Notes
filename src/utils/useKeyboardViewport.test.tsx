// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { expect, it, vi } from 'vitest';
import { useKeyboardViewport } from './useKeyboardViewport';

function Editor() {
  const keyboardOpen = useKeyboardViewport();
  return <input aria-label="Note title" data-keyboard-open={keyboardOpen} />;
}

it('restores the document after WebKit reports a keyboard dismissal before updating its viewport height', () => {
  vi.useFakeTimers();
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  vi.stubGlobal('navigator', { maxTouchPoints: 5 });
  vi.stubGlobal('CSS', { supports: () => true });
  vi.stubGlobal('matchMedia', () => ({ matches: false }));
  const viewport = Object.assign(new EventTarget(), {
    height: window.innerHeight,
    scale: 1,
    offsetTop: 0,
  });
  vi.stubGlobal('visualViewport', viewport);

  const scroller = document.documentElement;
  Object.defineProperty(document, 'scrollingElement', { configurable: true, value: scroller });
  const container = document.createElement('div');
  container.id = 'root';
  document.body.append(container);
  const root = createRoot(container);

  try {
    act(() => root.render(<Editor />));
    const input = container.querySelector('input')!;
    act(() => {
      input.focus();
      viewport.height = window.innerHeight - 260;
      viewport.offsetTop = 85;
      viewport.dispatchEvent(new Event('resize'));
      vi.advanceTimersByTime(32);
    });
    expect(input.dataset.keyboardOpen).toBe('true');
    expect(container.style.getPropertyValue('--app-top')).toBe('85px');

    scroller.scrollTop = 85;
    act(() => {
      viewport.dispatchEvent(new Event('resize'));
      viewport.height = window.innerHeight;
      viewport.offsetTop = 0;
      vi.advanceTimersByTime(48);
    });
    expect(input.dataset.keyboardOpen).toBe('false');
    expect(container.dataset.keyboardOpen).toBeUndefined();
    expect(container.style.getPropertyValue('--app-height')).toBe('');
    expect(scroller.scrollTop).toBe(0);
    expect(document.activeElement).toBe(input);
  } finally {
    act(() => root.unmount());
    container.remove();
    Reflect.deleteProperty(document, 'scrollingElement');
    vi.unstubAllGlobals();
    vi.useRealTimers();
  }
});

it.each([true, false])('adjusts the toolbar only for the Home Screen viewport gap (standalone: %s)', (standalone) => {
  vi.useFakeTimers();
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  vi.stubGlobal('navigator', { maxTouchPoints: 5 });
  vi.stubGlobal('CSS', { supports: () => true });
  vi.stubGlobal('matchMedia', () => ({ matches: standalone }));
  vi.stubGlobal('innerWidth', 402);
  vi.stubGlobal('innerHeight', 812);
  vi.stubGlobal('screen', { width: 402, height: 874 });
  const viewport = Object.assign(new EventTarget(), { height: 812, scale: 1, offsetTop: 0 });
  vi.stubGlobal('visualViewport', viewport);
  const container = document.createElement('div');
  container.id = 'root';
  container.style.paddingTop = '62px';
  document.body.append(container);
  const root = createRoot(container);
  const getReservedBottom = () => container.style.getPropertyValue('--phone-toolbar-reserved-bottom');

  try {
    act(() => root.render(<Editor />));
    expect(getReservedBottom()).toBe(standalone ? '62px' : '');
    expect(container.style.getPropertyValue('--app-height')).toBe(standalone ? '812px' : '');

    act(() => {
      viewport.height = 530;
      container.querySelector('input')!.focus();
      viewport.dispatchEvent(new Event('resize'));
      vi.advanceTimersByTime(32);
    });
    expect(container.dataset.keyboardOpen).toBe('true');
    expect(getReservedBottom()).toBe('');
    expect(container.style.getPropertyValue('--app-height')).toBe('530px');

    act(() => {
      window.innerHeight = 874;
      viewport.height = 874;
      viewport.dispatchEvent(new Event('resize'));
      vi.advanceTimersByTime(48);
    });
    expect(container.dataset.keyboardOpen).toBeUndefined();
    expect(getReservedBottom()).toBe('');
    expect(container.style.getPropertyValue('--app-height')).toBe(standalone ? '874px' : '');
  } finally {
    act(() => root.unmount());
    container.remove();
    vi.unstubAllGlobals();
    vi.useRealTimers();
  }
});

function makeRect(top: number, height: number, width = 200): DOMRect {
  return {
    x: 0,
    y: top,
    top,
    left: 0,
    right: width,
    bottom: top + height,
    width,
    height,
    toJSON() { return this; },
  } as DOMRect;
}

function setupNoteDeskEditor(options: {
  deskTop: number;
  deskBottom: number;
  boxTop: number;
  boxBottom: number;
  caretRect: DOMRect;
  clientRects?: DOMRect[];
}) {
  vi.useFakeTimers();
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  vi.stubGlobal('navigator', { maxTouchPoints: 5 });
  vi.stubGlobal('CSS', { supports: () => true });
  vi.stubGlobal('matchMedia', () => ({ matches: false }));
  vi.stubGlobal('innerHeight', 800);
  const viewport = Object.assign(new EventTarget(), { height: 800, scale: 1, offsetTop: 0 });
  vi.stubGlobal('visualViewport', viewport);

  let resizeCallback: ResizeObserverCallback | null = null;
  const observed: Element[] = [];
  const disconnected = vi.fn();
  class MockResizeObserver {
    constructor(cb: ResizeObserverCallback) { resizeCallback = cb; }
    observe(target: Element) { observed.push(target); }
    unobserve(target: Element) {
      const idx = observed.indexOf(target);
      if (idx >= 0) observed.splice(idx, 1);
    }
    disconnect() { disconnected(); observed.length = 0; }
  }
  vi.stubGlobal('ResizeObserver', MockResizeObserver);

  function NoteEditor() {
    useKeyboardViewport();
    return (
      <div className="note-desk">
        <div contentEditable suppressContentEditableWarning tabIndex={0}>
          <p>Sample text</p>
        </div>
      </div>
    );
  }

  const container = document.createElement('div');
  container.id = 'root';
  document.body.append(container);
  const root = createRoot(container);

  act(() => root.render(<NoteEditor />));
  const desk = container.querySelector<HTMLElement>('.note-desk')!;
  const box = container.querySelector<HTMLElement>('[contenteditable="true"]')!;
  const paragraph = box.querySelector<HTMLElement>('p')!;

  // jsdom does not compute isContentEditable from the attribute.
  Object.defineProperty(box, 'isContentEditable', { configurable: true, value: true });

  let currentDeskBottom = options.deskBottom;
  const deskRect = () => makeRect(options.deskTop, currentDeskBottom - options.deskTop, 400);
  const boxRect = () => makeRect(options.boxTop - desk.scrollTop, options.boxBottom - options.boxTop);
  desk.getBoundingClientRect = deskRect;
  box.getBoundingClientRect = boxRect;
  paragraph.getBoundingClientRect = () => makeRect(0, 0);

  const origGetBoundingClientRect = Range.prototype.getBoundingClientRect;
  const origGetClientRects = Range.prototype.getClientRects;
  Range.prototype.getBoundingClientRect = () => {
    const r = options.caretRect;
    return r.height > 0 ? makeRect(r.top - desk.scrollTop, r.height, r.width) : r;
  };
  Range.prototype.getClientRects = () => {
    const list = (options.clientRects ?? []).map((r) =>
      r.height > 0 ? makeRect(r.top - desk.scrollTop, r.height, r.width) : r,
    );
    return Object.assign(list, { item: (i: number) => list[i] ?? null }) as unknown as DOMRectList;
  };

  const openKeyboard = () => {
    act(() => {
      box.focus();
      const range = document.createRange();
      range.setStart(paragraph, 0);
      range.collapse(true);
      const selection = window.getSelection()!;
      selection.removeAllRanges();
      selection.addRange(range);
      viewport.height = 450;
      viewport.dispatchEvent(new Event('resize'));
      vi.advanceTimersByTime(64);
    });
  };

  const setDeskBottom = (nextBottom: number) => {
    currentDeskBottom = nextBottom;
  };

  const triggerResize = () => {
    act(() => {
      resizeCallback?.([], {} as ResizeObserver);
      vi.advanceTimersByTime(32);
    });
  };

  const cleanup = () => {
    Range.prototype.getBoundingClientRect = origGetBoundingClientRect;
    Range.prototype.getClientRects = origGetClientRects;
    act(() => root.unmount());
    container.remove();
    vi.unstubAllGlobals();
    vi.useRealTimers();
  };

  return { desk, box, openKeyboard, setDeskBottom, triggerResize, observed, cleanup };
}

it('scrolls an empty or zero-height collapsed caret text box above the keyboard', () => {
  const ctx = setupNoteDeskEditor({
    deskTop: 100,
    deskBottom: 450,
    boxTop: 520,
    boxBottom: 556,
    caretRect: makeRect(0, 0, 0),
    clientRects: [],
  });
  try {
    ctx.openKeyboard();
    // 556 - (450 - 36) = 142
    expect(ctx.desk.scrollTop).toBe(142);
  } finally {
    ctx.cleanup();
  }
});

it('scrolls the full multi-line text box above the keyboard when the caret is near its top', () => {
  const ctx = setupNoteDeskEditor({
    deskTop: 100,
    deskBottom: 450,
    boxTop: 400,
    boxBottom: 490,
    caretRect: makeRect(406, 20, 2),
  });
  try {
    ctx.openKeyboard();
    // 490 - (450 - 36) = 76
    expect(ctx.desk.scrollTop).toBe(76);
  } finally {
    ctx.cleanup();
  }
});

it('scrolls to the caret when the text box is taller than the visible desk', () => {
  const ctx = setupNoteDeskEditor({
    deskTop: 100,
    deskBottom: 350,
    boxTop: 120,
    boxBottom: 620,
    caretRect: makeRect(400, 24, 2),
  });
  try {
    ctx.openKeyboard();
    // 424 - (350 - 36) = 110
    expect(ctx.desk.scrollTop).toBe(110);
  } finally {
    ctx.cleanup();
  }
});

it('does not scroll when the edited text box is already above the keyboard', () => {
  const ctx = setupNoteDeskEditor({
    deskTop: 100,
    deskBottom: 450,
    boxTop: 150,
    boxBottom: 220,
    caretRect: makeRect(160, 20, 2),
  });
  try {
    ctx.openKeyboard();
    expect(ctx.desk.scrollTop).toBe(0);
  } finally {
    ctx.cleanup();
  }
});

it('re-scrolls when the note desk shrinks after the keyboard opens', () => {
  const ctx = setupNoteDeskEditor({
    deskTop: 100,
    deskBottom: 450,
    boxTop: 400,
    boxBottom: 490,
    caretRect: makeRect(406, 20, 2),
  });
  try {
    ctx.openKeyboard();
    expect(ctx.desk.scrollTop).toBe(76);
    expect(ctx.observed).toContain(ctx.desk);
    ctx.setDeskBottom(394);
    ctx.triggerResize();
    // 490 - (394 - 36) = 132
    expect(ctx.desk.scrollTop).toBe(132);
  } finally {
    ctx.cleanup();
  }
});

