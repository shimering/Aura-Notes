// @vitest-environment jsdom
import { act, createRef, useState } from 'react';
import { createRoot } from 'react-dom/client';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { InkCanvas } from './InkCanvas';
import { readTabletTools } from './TabletTools';
import type { NoteArrow, Stroke } from '../types/note';
import { TextEditor, type TextEditorRef } from './TextEditor';

let container: HTMLDivElement;
let root: ReturnType<typeof createRoot>;
const onChangeStrokes = vi.fn();

function pointer(target: Element, type: string, x: number, y: number, pointerType = 'touch', buttons = 0) {
  const event = new MouseEvent(type, { bubbles: true, cancelable: true, clientX: x, clientY: y, buttons });
  Object.assign(event, { pointerId: 1, pointerType, isPrimary: true, pressure: buttons ? 0.5 : 0 });
  act(() => target.dispatchEvent(event));
}

function touch(target: Element, type: string, x = 0, y = 0) {
  const event = new Event(type, { bubbles: true, cancelable: true });
  const touches = type === 'touchend' ? [] : [{ clientX: x, clientY: y, identifier: 1, target }];
  Object.defineProperty(event, 'touches', { value: touches });
  act(() => target.dispatchEvent(event));
}

beforeEach(() => {
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  vi.stubGlobal('matchMedia', () => ({ matches: false }));
  vi.stubGlobal('ResizeObserver', class { observe() {} unobserve() {} disconnect() {} });
  vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockReturnValue(null);
  vi.spyOn(Element.prototype, 'clientWidth', 'get').mockReturnValue(1024);
  Object.defineProperty(navigator, 'maxTouchPoints', { configurable: true, value: 2 });
  onChangeStrokes.mockClear();
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  act(() => root.render(<InkCanvas noteId="scratch" defaultTool="pen" strokes={[]} onChangeStrokes={onChangeStrokes} onScribbleToText={() => {}} />));
});

afterEach(() => {
  act(() => root.unmount());
  container.remove();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

it('stores a complete favorite and restores it with the same tablet layout after remount', () => {
  const mount = (key: string) => act(() => root.render(<InkCanvas key={key} noteId="tablet"
    isTablet defaultTool="pen" defaultColor="#2563eb" defaultWidth={5} strokes={[]}
    onChangeStrokes={onChangeStrokes} onScribbleToText={() => {}} />));
  const click = (selector: string) => act(() => container.querySelector<HTMLButtonElement>(selector)!.click());
  try {
    mount('first');
    click('.dock-grip');
    click('.dock-settings div button:nth-child(2)');
    click('.dock-settings > button');
    click('[aria-label="Highlighter"]');
    click('button[aria-label="Ink color"]');
    click('[aria-label="Save favorite 1"]');
    mount('second');
    expect(readTabletTools()).toMatchObject({ edge: 'bottom', glass: false });
    expect(readTabletTools().favorites[0]).toEqual({ tool: 'highlighter', color: '#2563eb', width: 5 });
    click('.favorite-inks button');
    expect(container.querySelector('[aria-label="Highlighter"]')?.getAttribute('aria-pressed')).toBe('true');
    click('[aria-label="Eraser"]');
    click('.favorite-inks button:nth-child(3)');
    expect(container.querySelector('[aria-label="Ink color"]')?.getAttribute('title')).toContain('#dc2626');
  } finally {
    localStorage.removeItem('aura.tablet.tools.v1');
  }
});

it('ignores malformed device preferences', () => {
  localStorage.setItem('aura.tablet.tools.v1', '{"edge":"left","glass":true,"favorites":[null,null,null,null]}');
  try {
    expect(readTabletTools().edge).toBe('top');
    expect(readTabletTools().favorites).toHaveLength(4);
  } finally {
    localStorage.removeItem('aura.tablet.tools.v1');
  }
});

it('pans the sheet with two fingers even with a little drift in finger spacing', () => {
  const viewport = container.querySelector<HTMLElement>('.note-desk')!;
  const canvas = container.querySelector<HTMLElement>('.ink-canvas')!;
  const paper = container.querySelector<HTMLElement>('.note-paper-scale')!;
  viewport.scrollLeft = 180;
  viewport.scrollTop = 180;
  const initialScale = paper.style.transform;
  const fingers = (points: number[][]) => points.map(([clientX, clientY], identifier) => ({ clientX, clientY, identifier, target: canvas }));
  const fire = (type: string, points: number[][]) => {
    const event = new Event(type, { bubbles: true, cancelable: true });
    Object.defineProperty(event, 'touches', { value: fingers(points) });
    act(() => canvas.dispatchEvent(event));
  };

  fire('touchstart', [[100, 100]]);
  fire('touchstart', [[100, 100], [200, 100]]);
  fire('touchmove', [[70, 60], [176, 60]]);
  expect(viewport.scrollLeft).toBe(207);
  expect(viewport.scrollTop).toBe(220);
  expect(paper.style.transform).toBe(initialScale);
  fire('touchend', [[70, 60]]);
  fire('touchmove', [[50, 50]]);
  expect(viewport.scrollLeft).toBe(207);
  fire('touchend', []);
  expect(onChangeStrokes).not.toHaveBeenCalled();
});

it('scrolls a blank swipe and only sets the insertion point on a tap', () => {
  const viewport = container.querySelector<HTMLElement>('.note-desk')!;
  const canvas = container.querySelector<HTMLElement>('.ink-canvas')!;
  viewport.scrollLeft = viewport.scrollTop = 100;

  const chooseTool = (current: string, next: string) => {
    act(() => container.querySelector<HTMLButtonElement>(`button[title="Tool: ${current}"]`)!.click());
    const option = Array.from(container.querySelectorAll<HTMLButtonElement>('[aria-label="Tools"] button'))
      .find((button) => button.textContent?.startsWith(next))!;
    act(() => option.click());
  };
  expect(container.querySelector('[aria-label="Pan with touch"]')).toBeNull();
  chooseTool('Text', 'Select');
  pointer(canvas, 'pointerdown', 150, 150);
  touch(canvas, 'touchstart', 150, 150);
  touch(canvas, 'touchmove', 113, 101);
  pointer(canvas, 'pointerup', 113, 101);
  touch(canvas, 'touchend');
  expect([viewport.scrollLeft, viewport.scrollTop]).toEqual([137, 149]);
  expect(container.querySelector('.note-paper svg')).toBeNull();
  expect(container.querySelector('.note-insertion-point')).toBeNull();
  pointer(canvas, 'pointerdown', 140, 140);
  pointer(canvas, 'pointerup', 140, 140);
  expect(container.querySelector('.note-insertion-point')).toBeNull();
  expect(onChangeStrokes).not.toHaveBeenCalled();

  chooseTool('Select', 'Text');
  pointer(canvas, 'pointerdown', 160, 170);
  pointer(canvas, 'pointerup', 160, 170);
  expect(container.querySelector('.note-insertion-point')).toBeNull();
});

it('dismisses the quick palette by tapping outside, closing it, or choosing a tool', () => {
  const findButton = (label: string) => container.querySelector<HTMLButtonElement>(`button[aria-label="${label}"], button[title="${label}"]`)!;
  const dialog = () => container.querySelector('[role="dialog"]');
  const open = () => {
    for (let press = 0; press < 2; press++) {
      act(() => {
        window.dispatchEvent(new KeyboardEvent('keydown', { code: 'StylusButtonPrimary' }));
        window.dispatchEvent(new KeyboardEvent('keyup', { code: 'StylusButtonPrimary' }));
      });
    }
    expect(dialog()).not.toBeNull();
  };

  open();
  act(() => findButton('Dismiss quick palette').click());
  expect(dialog()).toBeNull();
  open();
  act(() => findButton('Close quick palette').click());
  expect(dialog()).toBeNull();
  open();
  const highlighter = Array.from(dialog()!.querySelectorAll('button')).find((button) => button.textContent?.includes('Highlighter'))!;
  act(() => highlighter.click());
  expect(dialog()).toBeNull();
  expect(onChangeStrokes).not.toHaveBeenCalled();
});

it('opens Insert and places a new box only when requested at the marked canvas coordinates', () => {
  const editorRef = createRef<TextEditorRef>();
  const save = vi.fn();
  const note = { id: 'scratch', title: 'Scratch', content: '<p>Existing text</p>', inkStrokes: [],
    tags: [], color: '', createdAt: 0, updatedAt: 0 };
  act(() => root.render(<InkCanvas noteId={note.id} defaultTool="pen" strokes={note.inkStrokes}
    onChangeStrokes={onChangeStrokes} onScribbleToText={() => {}} onChangeBackground={() => {}}
    textEditor={editorRef}
    textLayer={<TextEditor ref={editorRef} note={note} onChangeContent={save} embedded />} />));

  expect(container.querySelector('[role="tab"][aria-selected="true"]')?.textContent).toBe('Insert');
  const clickTextBox = () => {
    const button = Array.from(container.querySelectorAll('button')).find((button) => button.textContent?.trim() === 'Text Box')!;
    act(() => button.click());
  };
  clickTextBox();
  expect(container.querySelectorAll('[data-note-positioned]')).toHaveLength(2);
  expect(document.activeElement).toBe(container.querySelector('[data-note-positioned]:last-child'));
  const edited = document.activeElement as HTMLElement;
  edited.textContent = 'Keep this edit';

  const canvas = container.querySelector<HTMLCanvasElement>('.ink-canvas')!;
  const pointer = (type: string, clientX = 132, clientY = 81) => {
    const event = new MouseEvent(type, { bubbles: true, cancelable: true, clientX, clientY });
    Object.assign(event, { pointerId: 1, pointerType: 'touch', isPrimary: true, width: 48, height: 44 });
    act(() => canvas.dispatchEvent(event));
  };
  pointer('pointerdown');
  pointer('pointerup');
  expect(edited.hasAttribute('contenteditable')).toBe(false);
  expect(save).toHaveBeenLastCalledWith(expect.stringContaining('Keep this edit'));
  expect(container.querySelectorAll('[data-note-positioned]')).toHaveLength(2);

  Object.defineProperties(edited, { offsetWidth: { value: 96 }, offsetHeight: { value: 35 } });
  // A single tap selects the box without starting text input.
  pointer('pointerdown', 45, 15);
  pointer('pointerup', 45, 15);
  expect(container.querySelector('.text-box-tools')).toBeNull();
  expect(container.querySelector('.text-scale-knob')).not.toBeNull();
  expect(edited.hasAttribute('contenteditable')).toBe(false);
  pointer('pointerdown');
  pointer('pointerup');
  expect(edited.hasAttribute('contenteditable')).toBe(false);
  expect(container.querySelector('[data-ink-ui="selection"]')).toBeNull();
  vi.useFakeTimers();
  try {
    pointer('pointerdown', 45, 15);
    act(() => vi.advanceTimersByTime(1100));
    expect(edited.hasAttribute('contenteditable')).toBe(false);
    pointer('pointerup', 45, 15);
    expect(edited.hasAttribute('contenteditable')).toBe(false);
  } finally {
    vi.useRealTimers();
  }
  pointer('pointerdown', 45, 15);
  pointer('pointerup', 45, 15);
  expect(edited.hasAttribute('contenteditable')).toBe(false);
  pointer('pointerdown', 45, 15);
  pointer('pointerup', 45, 15);
  expect(document.activeElement).toBe(edited);
  // A tap on blank paper clears the selection and marks the insertion point.
  pointer('pointerdown');
  pointer('pointerup');
  expect(container.querySelector('[data-ink-ui="selection"]')).toBeNull();
  expect(container.querySelectorAll('[data-note-positioned]')).toHaveLength(2);

  // A separate tap can move the insertion marker without opening the editor.
  pointer('pointerdown', 162, 81);
  // Dismissing contextual controls can shift the sheet before the finger lifts.
  vi.spyOn(canvas, 'getBoundingClientRect').mockReturnValue(new DOMRect(0, 40, 0, 0));
  pointer('pointerup', 162, 81);
  expect(container.querySelectorAll('[data-note-positioned]')).toHaveLength(2);
  expect(container.querySelector('[contenteditable="true"]')).toBeNull();
  expect(container.querySelector('.note-insertion-point')).toBeNull();
  clickTextBox();
  const inserted = document.activeElement as HTMLElement;
  expect(inserted.dataset.notePositioned).toBe('true');
  expect(inserted.style.left).toBe('162px');
  expect(inserted.style.top).toBe('81px');
  expect(container.querySelector('.note-insertion-point')).toBeNull();

  // A tap inside the box being edited keeps the caret instead of selecting.
  const tapInserted = (type: string) => {
    const event = new MouseEvent(type, { bubbles: true, cancelable: true, clientX: 172, clientY: 130 });
    Object.assign(event, { pointerId: 2, pointerType: 'touch', isPrimary: true, width: 10, height: 10 });
    act(() => inserted.dispatchEvent(event));
  };
  tapInserted('pointerdown');
  tapInserted('pointerup');
  expect(inserted.hasAttribute('contenteditable')).toBe(true);
  expect(container.querySelector('[data-ink-ui="selection"]')).toBeNull();
  act(() => inserted.remove());

  // A double tap still opens the remaining box after the other was removed.
  pointer('pointerdown', 45, 55);
  pointer('pointerup', 45, 55);
  pointer('pointerdown', 45, 55);
  pointer('pointerup', 45, 55);
  expect(inserted.isConnected).toBe(false);
  expect(document.activeElement).toBe(edited);

  act(() => editorRef.current?.editBox(edited));
  const viewport = container.querySelector<HTMLElement>('.note-desk')!;
  viewport.scrollTop = 100;
  const originalLeft = edited.style.left;
  const swipe = (type: string, y: number) => {
    const event = new MouseEvent(type, { bubbles: true, cancelable: true, clientX: 45, clientY: y });
    Object.assign(event, { pointerType: 'touch', isPrimary: true, pointerId: 3 });
    act(() => edited.dispatchEvent(event));
  };
  swipe('pointerdown', 55);
  touch(edited, 'touchstart', 45, 55);
  touch(edited, 'touchmove', 45, 25);
  swipe('pointerup', 25);
  touch(edited, 'touchend');
  expect(viewport.scrollTop).toBe(130);
  expect(edited.hasAttribute('contenteditable')).toBe(true);
  expect(edited.style.left).toBe(originalLeft);
  expect(save).toHaveBeenLastCalledWith(expect.stringContaining('Keep this edit'));
  expect(onChangeStrokes).not.toHaveBeenCalled();
});

it('keeps hover and corner scaling separate from the arrow selection', async () => {
  const editorRef = createRef<TextEditorRef>();
  const save = vi.fn();
  const note = { id: 'scratch', title: 'Scratch', content: '<p>Existing text</p>', inkStrokes: [],
    tags: [], color: '', createdAt: 0, updatedAt: 0 };
  act(() => root.render(<InkCanvas noteId={note.id} strokes={[]} onChangeStrokes={onChangeStrokes}
    onScribbleToText={() => {}} textEditor={editorRef}
    arrows={[{ id: 'arrow', kind: 'straight', color: '#000', width: 2, start: { x: 180, y: 200 }, end: { x: 250, y: 200 } }]}
    onChangeArrows={() => {}}
    textLayer={<TextEditor ref={editorRef} note={note} onChangeContent={save} embedded />} />));
  const box = container.querySelector<HTMLElement>('[data-note-positioned]')!;
  Object.defineProperties(box, {
    offsetWidth: { value: 100 }, offsetHeight: { value: 40 },
    offsetLeft: { get: () => parseFloat(box.style.left) || 0 },
    offsetTop: { get: () => parseFloat(box.style.top) || 0 },
  });
  const canvas = container.querySelector('.ink-canvas')!;
  const frame = () => container.querySelector('[data-ink-ui="selection"]');
  const arrowPath = container.querySelectorAll('[data-note-arrow] path')[1];
  const arrowSelected = () => container.querySelector('[aria-label="Move arrowhead"]');
  pointer(arrowPath, 'pointerdown', 215, 200, 'mouse', 1);
  pointer(arrowPath, 'pointerup', 215, 200, 'mouse');

  pointer(box, 'pointermove', 40, 20, 'mouse');
  expect(frame()?.hasAttribute('data-ink-hover')).toBe(true);
  expect(frame()?.textContent).not.toContain('Edit text');
  expect(arrowSelected()).not.toBeNull();

  const corner = frame()!.querySelectorAll('[aria-label="Resize selection"]')[3];
  pointer(corner, 'pointerdown', 100, 40, 'mouse', 1);
  pointer(box, 'pointermove', 150, 60, 'mouse', 1);
  pointer(box, 'pointerup', 150, 60, 'mouse');
  expect(box.style.scale).toBe('1.5');
  expect(box.offsetWidth).toBe(100);
  expect(box.textContent).toBe('Existing text');
  await vi.waitFor(() => expect(save).toHaveBeenCalledWith(expect.stringContaining('scale: 1.5')));
  expect(arrowSelected()).not.toBeNull();

  pointer(canvas, 'pointermove', 190, 150, 'mouse');
  expect(frame()).toBeNull();
  pointer(box, 'pointerdown', 40, 20, 'mouse', 1);
  pointer(box, 'pointermove', 90, 80, 'mouse', 1);
  pointer(box, 'pointerup', 90, 80, 'mouse');
  expect(box.style.left).toBe('50px');
  expect(box.style.top).toBe('60px');
  expect(arrowSelected()).not.toBeNull();

  pointer(box, 'pointerdown', 90, 80, 'mouse', 1);
  pointer(box, 'pointerup', 90, 80, 'mouse');
  expect(arrowSelected()).not.toBeNull();

  pointer(canvas, 'pointerdown', 280, 180, 'mouse', 1);
  pointer(canvas, 'pointerup', 280, 180, 'mouse');
  expect(arrowSelected()).toBeNull();

  pointer(box, 'pointerdown', 90, 80, 'mouse', 1);
  pointer(box, 'pointerup', 90, 80, 'mouse');
  expect(frame()?.hasAttribute('data-ink-hover')).toBe(false);
  expect(frame()?.textContent).toContain('Edit text');
  act(() => box.dispatchEvent(new MouseEvent('dblclick', { bubbles: true, clientX: 90, clientY: 80 })));
  expect(document.activeElement).toBe(box);
  expect(frame()).toBeNull();
});

it.each([
  ['Table', true, '132px', '81px'],
  ['Table', false, '277px', '542px'],
  ['Picture', true, '132px', '81px'],
  ['Picture', false, '257px', '492px'],
] as const)('inserts %s at the marked point when marked is %s', async (kind, marked, left, top) => {
  const editorRef = createRef<TextEditorRef>();
  const note = { id: 'scratch', title: 'Scratch', content: '', inkStrokes: [],
    tags: [], color: '', createdAt: 0, updatedAt: 0 };
  let onSave!: (content: string) => void;
  const saved = new Promise<string>((resolve) => { onSave = vi.fn(resolve); });
  vi.spyOn(HTMLElement.prototype, 'offsetWidth', 'get').mockImplementation(function (this: HTMLElement) {
    return this.matches('[data-note-table]') ? 240 : 0;
  });
  vi.spyOn(HTMLElement.prototype, 'offsetHeight', 'get').mockImplementation(function (this: HTMLElement) {
    return this.matches('[data-note-table]') ? 40 : 0;
  });
  vi.spyOn(HTMLImageElement.prototype, 'naturalWidth', 'get').mockReturnValue(200);
  vi.spyOn(HTMLImageElement.prototype, 'naturalHeight', 'get').mockReturnValue(100);
  act(() => root.render(<InkCanvas noteId={note.id} strokes={[]} onChangeStrokes={onChangeStrokes}
    onScribbleToText={() => {}} onChangeBackground={() => {}} textEditor={editorRef}
    textLayer={<TextEditor ref={editorRef} note={note} onChangeContent={onSave} embedded />} />));

  if (marked) {
    const canvas = container.querySelector('.ink-canvas')!;
    pointer(canvas, 'pointerdown', 132, 81, 'mouse', 1);
    pointer(canvas, 'pointerup', 132, 81, 'mouse');
    expect(container.querySelector('.note-insertion-point')).toBeNull();
    expect(container.querySelector('[contenteditable="true"]')).toBeNull();
  }
  if (kind === 'Table') {
    const tableButton = Array.from(container.querySelectorAll('button')).find((button) => button.textContent?.trim() === 'Table')!;
    act(() => tableButton.click());
    const form = container.querySelector('form.ribbon-table-form')!;
    await act(async () => { form.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true })); await saved; });
  } else {
    const input = container.querySelector<HTMLInputElement>('.note-ribbon input[accept^="image/"]')!;
    Object.defineProperty(input, 'files', { value: [new File(['image'], 'image.png', { type: 'image/png' })] });
    await act(async () => { input.dispatchEvent(new Event('change', { bubbles: true })); await saved; });
  }
  const object = container.querySelector<HTMLElement>(kind === 'Table' ? '[data-note-table]' : '[data-note-editor] img')!;
  expect(object.style.left).toBe(left);
  expect(object.style.top).toBe(top);
  expect(container.querySelector('.note-insertion-point')).toBeNull();
  if (kind === 'Table') {
    const grip = () => container.querySelector<HTMLButtonElement>('[aria-label="Scale table"]')!;
    const markup = object.querySelector('table')!.outerHTML;
    const x = parseFloat(grip().style.left);
    const y = parseFloat(grip().style.top);
    pointer(grip(), 'pointerdown', x, y, 'touch', 1);
    pointer(grip(), 'pointermove', x - 129, y - 29, 'touch', 1);
    expect(object.style.transform).toContain('scale(0.5)');
    pointer(grip(), 'pointerup', x - 129, y - 29);
    expect(object.style.scale).toBe('0.5');
    expect(onSave).toHaveBeenLastCalledWith(expect.stringContaining('scale: 0.5'));
    expect(object.querySelector('table')!.outerHTML).toBe(markup);
    expect(container.querySelector('.table-resize-column')).not.toBeNull();
    expect(container.querySelector('.table-resize-row')).not.toBeNull();
  }
});

it('flushes rapid pen strokes on lift without clearing either layer, even with resting touches', () => {
  const ctx = {
    clearRect: vi.fn(), save: vi.fn(), restore: vi.fn(), beginPath: vi.fn(),
    moveTo: vi.fn(), lineTo: vi.fn(), quadraticCurveTo: vi.fn(), stroke: vi.fn()
  };
  vi.mocked(HTMLCanvasElement.prototype.getContext).mockReturnValue(ctx as unknown as CanvasRenderingContext2D);
  const canvas = container.querySelector('.ink-canvas')!;
  const event = new Event('touchstart', { bubbles: true, cancelable: true });
  Object.defineProperty(event, 'touches', { value: [1, 2].map(identifier =>
    ({ identifier, target: canvas, clientX: identifier * 40, clientY: 80 })) });
  act(() => canvas.dispatchEvent(event));
  ctx.clearRect.mockClear();
  for (let i = 0; i < 20; i++) {
    pointer(canvas, 'pointerdown', i, 10, 'pen', 1);
    pointer(canvas, 'pointermove', i, 20, 'pen', 1);
    pointer(canvas, 'pointermove', i, 30, 'pen', 1);
    pointer(canvas, 'pointerup', i, 30, 'pen');
  }
  expect(onChangeStrokes).toHaveBeenCalledTimes(20);
  expect(onChangeStrokes.mock.lastCall?.[0]).toHaveLength(20);
  expect(ctx.quadraticCurveTo).toHaveBeenCalledTimes(20);
  expect(ctx.clearRect).not.toHaveBeenCalled();
});

it.each([
  ['pointermove', -1, 5, 1],
  ['pointerdown', 2, 3, 2],
  ['pointerdown', 5, 32, 5],
] as const)('erases on held S Pen contact via %s button %i and returns to ink', (type, button, buttons, barrel) => {
  const canvas = container.querySelector('.ink-canvas')!;
  const draw = () => {
    pointer(canvas, 'pointerdown', 40, 40, 'pen', 1);
    pointer(canvas, 'pointermove', 50, 50, 'pen', 1);
    pointer(canvas, 'pointerup', 50, 50, 'pen');
  };
  const pen = (kind: string, changed: number, mask: number, pressure: number) => {
    const event = new MouseEvent(kind, {
      bubbles: true, cancelable: true, button: changed, buttons: mask, clientX: 40, clientY: 40
    });
    Object.assign(event, { pointerType: 'pen', pointerId: 1, isPrimary: true, pressure });
    act(() => canvas.dispatchEvent(event));
  };
  draw();
  expect(onChangeStrokes.mock.lastCall?.[0]).toHaveLength(1);
  vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'performance'] });
  try {
    pen('pointermove', barrel, buttons & ~1, 0);
    act(() => { vi.advanceTimersByTime(300); });
    expect(onChangeStrokes).toHaveBeenCalledTimes(1);
    pen(type, button, buttons, 0.5);
    pen('pointerup', barrel, 0, 0);
    expect(onChangeStrokes.mock.lastCall?.[0]).toHaveLength(0);
    draw();
    expect(onChangeStrokes.mock.lastCall?.[0]).toHaveLength(1);
  } finally {
    vi.useRealTimers();
  }
});

it('toggles erase and write after Samsung hover holds with no reported contact', () => {
  const canvas = container.querySelector('.ink-canvas')!;
  const stroke = () => {
    pointer(canvas, 'pointerdown', 40, 40, 'pen', 1);
    pointer(canvas, 'pointermove', 50, 50, 'pen', 1);
    pointer(canvas, 'pointerup', 50, 50, 'pen');
  };
  const hover = (buttons: number) => {
    const event = new MouseEvent('pointermove', { bubbles: true, button: -1, buttons });
    Object.assign(event, { pointerId: 1, pointerType: 'pen', isPrimary: true, pressure: 0 });
    act(() => canvas.dispatchEvent(event));
  };
  vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'performance'] });
  try {
    stroke();
    for (const remaining of [0, 1]) {
      act(() => { vi.advanceTimersByTime(150); });
      hover(1);
      hover(1);
      act(() => { vi.advanceTimersByTime(600); });
      hover(0);
      stroke();
      expect(onChangeStrokes.mock.lastCall?.[0]).toHaveLength(remaining);
    }
  } finally {
    vi.useRealTimers();
  }
});

it('keeps an iPad Pencil stroke open through zero force and records dots without hover ink', () => {
  vi.spyOn(navigator, 'platform', 'get').mockReturnValue('MacIntel');
  act(() => root.render(<InkCanvas noteId="ipad" defaultTool="pen" strokes={[]}
    onChangeStrokes={onChangeStrokes} onScribbleToText={() => {}} />));
  const canvas = container.querySelector('.ink-canvas')!;
  pointer(canvas, 'pointerdown', 20, 20, 'pen', 1);
  pointer(canvas, 'pointermove', 21, 21, 'pen', 1);
  pointer(canvas, 'pointermove', 22, 22, 'pen', 0);
  pointer(canvas, 'pointermove', 23, 23, 'pen', 0);
  pointer(canvas, 'pointermove', 24, 24, 'pen', 1);
  expect(onChangeStrokes).not.toHaveBeenCalled();
  pointer(canvas, 'pointerup', 24, 24, 'pen');
  pointer(canvas, 'pointermove', 25, 25, 'pen');
  pointer(canvas, 'pointerdown', 27, 27, 'pen', 1);
  pointer(canvas, 'pointerup', 27, 27, 'pen');
  expect(onChangeStrokes.mock.lastCall?.[0].map((s: Stroke) => s.points.length)).toEqual([5, 1]);
});

it('switches from Text to Draw on the first pen contact and records that stroke', () => {
  const editorRef = createRef<TextEditorRef>();
  act(() => root.render(<InkCanvas noteId="scratch" defaultTool="pen" strokes={[]} textEditor={editorRef}
    onChangeBackground={() => {}} onScribbleToText={() => {}} onChangeStrokes={onChangeStrokes} />));
  const canvas = container.querySelector('.ink-canvas')!;
  const activeTab = () => container.querySelector('[role="tab"][aria-selected="true"]')?.textContent;
  expect(container.querySelector('[aria-label="Text tool"]')?.getAttribute('aria-pressed')).toBe('true');
  pointer(canvas, 'pointermove', 30, 30, 'pen');
  expect(activeTab()).toBe('Insert');
  pointer(canvas, 'pointerdown', 30, 30, 'pen', 1);
  expect(activeTab()).toBe('Draw');
  pointer(canvas, 'pointermove', 60, 60, 'pen', 1);
  pointer(canvas, 'pointerup', 60, 60, 'pen');
  expect(onChangeStrokes).toHaveBeenCalledWith([expect.objectContaining({ tool: 'pen' })]);
});

it.each([1, 2])('resumes typing at offset %i after drawing clears the selection', end => {
  const editor = createRef<TextEditorRef>();
  const note = { id: 'scratch', title: 'Scratch', content: '', inkStrokes: [],
    tags: [], color: '', createdAt: 0, updatedAt: 0 };
  act(() => root.render(<TextEditor ref={editor} note={note} onChangeContent={() => {}} embedded />));
  act(() => editor.current!.focusEditor());
  const box = container.querySelector('[contenteditable="true"]')!;
  box.textContent = 'abc';
  const text = box.firstChild!;
  const selection = window.getSelection()!;
  selection.setBaseAndExtent(text, 1, text, end);
  act(() => editor.current!.finishEditing());
  selection.removeAllRanges();
  act(() => editor.current!.focusEditor());
  expect(selection.anchorNode).toBe(text);
  expect(selection.anchorOffset).toBe(end);
  expect(selection.isCollapsed).toBe(true);
});

it.each(['clipboard API', 'iPad system Paste', 'blocked clipboard fallback'])('places a pasted image at the chosen point via %s', async (method) => {
  const editorRef = createRef<TextEditorRef>();
  const note = { id: 'scratch', title: 'Scratch', content: '', inkStrokes: [],
    tags: [], color: '', createdAt: 0, updatedAt: 0 };
  let saved!: (content: string) => void;
  const save = new Promise<string>((resolve) => { saved = resolve; });
  act(() => root.render(<InkCanvas noteId={note.id} strokes={[]} onChangeStrokes={onChangeStrokes}
    onScribbleToText={() => {}} textEditor={editorRef}
    textLayer={<TextEditor ref={editorRef} note={note} onChangeContent={saved} embedded />} />));
  const canvas = container.querySelector('.ink-canvas')!;
  const menu = () => container.querySelector<HTMLButtonElement>('[data-ink-ui="paste-image"]');
  act(() => canvas.dispatchEvent(new MouseEvent('contextmenu', {
    bubbles: true, cancelable: true, clientX: 100, clientY: 130,
  })));
  expect(menu()?.textContent).toContain('Paste image');
  act(() => window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' })));
  expect(menu()).toBeNull();
  vi.useFakeTimers();
  try {
    pointer(canvas, 'pointerdown', 120, 160);
    act(() => vi.advanceTimersByTime(500));
    pointer(canvas, 'pointerup', 120, 160);
    expect(menu()).not.toBeNull();
    expect(container.querySelector('[contenteditable="true"]')).toBeNull();
  } finally {
    vi.useRealTimers();
  }
  const webKit = method === 'iPad system Paste';
  vi.stubGlobal('CSS', { supports: (property: string) => webKit && property === '-webkit-touch-callout' });
  const filename = 'clipboard.png';
  const imageFile = new File(['image'], filename, { type: 'image/png' });
  const read = vi.fn(async () => {
    if (method === 'blocked clipboard fallback') throw new DOMException('Blocked', 'NotAllowedError');
    return [{ types: [imageFile.type], getType: async () => imageFile }];
  });
  Object.defineProperty(navigator, 'clipboard', { configurable: true, value: { read } });
  const execCommand = vi.fn(() => {
    expect(document.activeElement?.getAttribute('aria-label')).toBe('Paste image or table here');
    return false;
  });
  Object.defineProperty(document, 'execCommand', { configurable: true, value: execCommand });
  try {
    if (method === 'clipboard API') {
      await act(async () => { menu()!.click(); await save; });
    } else {
      await act(async () => menu()!.click());
      const target = container.querySelector('[aria-label="Paste image or table here"]')!;
      expect(target).toBe(document.activeElement);
      const paste = new Event('paste', { bubbles: true, cancelable: true });
      Object.defineProperty(paste, 'clipboardData', {
        value: webKit
          ? { files: [], items: [{ kind: 'file', type: imageFile.type, getAsFile: () => imageFile }] }
          : { files: [imageFile], items: [] },
      });
      await act(async () => { target.dispatchEvent(paste); await save; });
      expect(paste.defaultPrevented).toBe(true);
      expect(target.isConnected).toBe(false);
    }
    expect(read).toHaveBeenCalledTimes(webKit ? 0 : 1);
    if (webKit) expect(execCommand).toHaveBeenCalledWith('paste');
    else expect(execCommand).not.toHaveBeenCalled();
    const image = container.querySelector<HTMLImageElement>('[data-note-editor] img')!;
    expect(image.style.left).toBe('120px');
    expect(image.style.top).toBe('160px');
  } finally {
    Reflect.deleteProperty(navigator, 'clipboard');
    Reflect.deleteProperty(document, 'execCommand');
  }
});

it('opens on a phone-sized canvas at 100% and resizes with ink instead of scrolling', () => {
  const open = (strokes: Stroke[] = [], noteId = 'scratch') => act(() => root.render(
    <InkCanvas noteId={noteId} pageLayout="canvas" defaultTool="pen"
      strokes={strokes} onChangeStrokes={onChangeStrokes} onScribbleToText={() => {}} />,
  ));
  open();

  const paper = container.querySelector<HTMLElement>('.note-paper')!;
  const scale = container.querySelector<HTMLElement>('.note-paper-scale')!;
  const viewport = container.querySelector<HTMLElement>('.note-desk')!;
  const size = () => [paper.style.width, paper.style.height];
  expect(paper.dataset.layout).toBe('canvas');
  expect(size()).toEqual(['585px', '1266px']);
  expect(scale.style.transform).toBe('scale(1)');
  expect(container.querySelector('.note-page-footer')).toBeNull();

  viewport.scrollTop = 900;
  act(() => viewport.dispatchEvent(new Event('scroll')));
  expect(size()).toEqual(['585px', '1266px']);

  open([{ id: 'far-ink', tool: 'pen', width: 4, color: '#111', points: [{ x: 800, y: 1300, pressure: 0.5, time: 0 }] }]);
  expect(size()).toEqual(['997px', '1724px']);
  open();
  expect(size()).toEqual(['585px', '1266px']);

  act(() => viewport.dispatchEvent(new WheelEvent('wheel', { bubbles: true, cancelable: true, deltaY: 100 })));
  expect(scale.style.transform).not.toBe('scale(1)');
  expect(size()).toEqual(['585px', '1266px']);
  open([], 'another-page');
  expect(scale.style.transform).toBe('scale(1)');
  expect(viewport.scrollTop).toBe(0);
});

it('updates the canvas when positioned text moves or is removed', async () => {
  act(() => root.render(
    <InkCanvas noteId="scratch" pageLayout="canvas" defaultTool="pen" strokes={[]}
      onChangeStrokes={onChangeStrokes} onScribbleToText={() => {}}
      textLayer={<div data-note-editor="true" />} />,
  ));
  const paper = container.querySelector<HTMLElement>('.note-paper')!;
  const editor = container.querySelector('[data-note-editor]')!;
  vi.spyOn(paper, 'getBoundingClientRect').mockReturnValue(new DOMRect(20, 40, 585, 1266));
  const box = document.createElement('div');
  box.dataset.notePositioned = 'true';
  box.style.left = '800px';
  vi.spyOn(box, 'getBoundingClientRect').mockImplementation(() =>
    new DOMRect(20 + parseFloat(box.style.left), 1240, 240, 90));
  const size = () => [paper.style.width, paper.style.height];

  await act(async () => { editor.append(box); });
  expect(size()).toEqual(['1235px', '1712px']);

  await act(async () => { box.style.left = '100px'; });
  expect(size()).toEqual(['585px', '1712px']);

  await act(async () => { box.remove(); });
  expect(size()).toEqual(['585px', '1266px']);
});

it('starts mobile tools collapsed and closes them on a canvas touch', () => {
  act(() => root.render(
    <InkCanvas isPhone noteId="scratch" pageLayout="canvas" strokes={[]} textEditor={createRef<TextEditorRef>()}
      onChangeBackground={() => {}} onChangeStrokes={onChangeStrokes} onScribbleToText={() => {}} />,
  ));
  const tools = container.querySelector<HTMLElement>('[aria-label="Editor tools"]')!;
  const toggle = container.querySelector<HTMLButtonElement>('[aria-label="Expand editor tools"]')!;
  const paper = container.querySelector('.note-paper')!;
  expect(tools.hasAttribute('inert')).toBe(true);
  expect(toggle.getAttribute('aria-expanded')).toBe('false');
  expect(container.querySelector('[aria-label="Canvas interaction"]')).toBeNull();

  act(() => toggle.click());
  expect(tools.hasAttribute('inert')).toBe(false);
  const insert = Array.from(tools.querySelectorAll('button')).find((button) => button.textContent?.trim() === 'Insert')!;
  act(() => insert.click());
  expect(container.querySelector('.phone-insert-panel')).not.toBeNull();

  pointer(paper, 'pointerdown', 100, 100);
  pointer(paper, 'pointerup', 100, 100);
  expect(tools.hasAttribute('inert')).toBe(true);
  expect(toggle.getAttribute('aria-expanded')).toBe('false');
  expect(container.querySelector('.phone-insert-panel')).toBeNull();
  expect(container.querySelector('.note-insertion-point')).toBeNull();

  act(() => toggle.click());
  act(() => toggle.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true })));
  expect(tools.hasAttribute('inert')).toBe(true);
  expect(document.activeElement).toBe(toggle);
});

it('tints the page surface on every page layout', () => {
  const render = (pageLayout: 'canvas' | 'portrait' | 'landscape') => act(() => root.render(
    <InkCanvas noteId="scratch" pageLayout={pageLayout} defaultTool="pen"
      strokes={[]} onChangeStrokes={onChangeStrokes} onScribbleToText={() => {}}
      background="dotted" pageColor="#e6ecdf" />));

  for (const pageLayout of ['canvas', 'portrait', 'landscape'] as const) {
    render(pageLayout);
    const paper = container.querySelector<HTMLElement>('.note-paper')!;
    expect(paper.dataset.background).toBe('dotted');
    expect(paper.dataset.layout).toBe(pageLayout);
    // The tint feeds CSS so dark mode can deepen it for light ink and text.
    expect(paper.getAttribute('data-page-color')).toBe('');
    expect(paper.style.getPropertyValue('--page-color')).toBe('#e6ecdf');
    expect(paper.getAttribute('data-page-tone')).toBe('light');
  }
});

it('deepens the page tint under light ink', () => {
  act(() => root.render(<InkCanvas noteId="scratch" pageLayout="portrait" defaultTool="pen"
    defaultColor="#ffffff" strokes={[]} onChangeStrokes={onChangeStrokes}
    onScribbleToText={() => {}} pageColor="#e6ecdf" />));

  const paper = container.querySelector<HTMLElement>('.note-paper')!;
  expect(paper.getAttribute('data-page-tone')).toBe('dark');
  expect(paper.style.getPropertyValue('--page-color')).toBe('#e6ecdf');
});

it('leaves the surface untinted without a page colour', () => {
  const paper = container.querySelector<HTMLElement>('.note-paper')!;
  expect(paper.hasAttribute('data-page-color')).toBe(false);
  expect(paper.hasAttribute('data-page-tone')).toBe(false);
  expect(paper.style.getPropertyValue('--page-color')).toBe('');
});

it('offers page colours on the endless canvas and on A4 sheets', () => {
  const editorRef = createRef<TextEditorRef>();
  const note = { id: 'scratch', title: 'Scratch', content: '<p>Text</p>', inkStrokes: [],
    tags: [], color: '', createdAt: 0, updatedAt: 0 };
  const render = (pageLayout: 'canvas' | 'portrait' | 'landscape') => act(() => root.render(
    <InkCanvas noteId={note.id} pageLayout={pageLayout} strokes={[]}
      onChangeStrokes={onChangeStrokes} onScribbleToText={() => {}}
      textEditor={editorRef} background="none" pageColor="#e6ecdf"
      onChangeBackground={() => {}} onPageColorChange={() => {}}
      textLayer={<TextEditor ref={editorRef} note={note} onChangeContent={() => {}} embedded />} />));
  const swatches = (space: 'Canvas' | 'Page') =>
    container.querySelectorAll(`button[aria-label^="${space} color:"]`);
  const chooseTab = () => {
    const tab = Array.from(container.querySelectorAll<HTMLButtonElement>('button[role="tab"]'))
      .find((button) => button.textContent?.trim() === 'Page Layout')!;
    act(() => tab.click());
  };

  render('canvas');
  chooseTab();
  expect(swatches('Canvas')).toHaveLength(9);
  expect(container.querySelector('[aria-label="Canvas color: Sage"]')?.getAttribute('aria-pressed')).toBe('true');

  render('portrait');
  chooseTab();
  expect(swatches('Page')).toHaveLength(9);
  expect(container.querySelector('[aria-label="Page color: Paper (default)"]')).not.toBeNull();
  expect(container.querySelector('[aria-label="Page color: Sage"]')?.getAttribute('aria-pressed')).toBe('true');

  render('landscape');
  chooseTab();
  expect(swatches('Page')).toHaveLength(9);
});

it('zooms the endless canvas with a plain mouse wheel', () => {
  act(() => root.render(<InkCanvas noteId="scratch" pageLayout="canvas" defaultTool="pen"
    strokes={[]} onChangeStrokes={onChangeStrokes} onScribbleToText={() => {}} />));

  const viewport = container.querySelector<HTMLElement>('.note-desk')!;
  const scaleTransform = () => container.querySelector<HTMLElement>('.note-paper-scale')!.style.transform;

  const zoomIn = new WheelEvent('wheel', { bubbles: true, cancelable: true, deltaY: -100, clientX: 200, clientY: 200 });
  act(() => viewport.dispatchEvent(zoomIn));
  expect(zoomIn.defaultPrevented).toBe(true);
  expect(scaleTransform()).not.toBe('scale(1)');
  const zoomed = scaleTransform();

  const zoomOut = new WheelEvent('wheel', { bubbles: true, cancelable: true, deltaY: 100, clientX: 200, clientY: 200 });
  act(() => viewport.dispatchEvent(zoomOut));
  expect(scaleTransform()).not.toBe(zoomed);
});

it('draws a straight arrow from the Insert tab and shows its handles', () => {
  const onChangeArrows = vi.fn();
  const editorRef = createRef<TextEditorRef>();
  const note = { id: 'scratch', title: 'Scratch', content: '<p>Text</p>', inkStrokes: [],
    tags: [], color: '', createdAt: 0, updatedAt: 0 };
  const render = (arrows: NoteArrow[] = []) => act(() => root.render(
    <InkCanvas noteId={note.id} strokes={[]} onChangeStrokes={onChangeStrokes}
      onChangeArrows={onChangeArrows} arrows={arrows}
      onScribbleToText={() => {}} textEditor={editorRef}
      background="none" onChangeBackground={() => {}}
      textLayer={<TextEditor ref={editorRef} note={note} onChangeContent={() => {}} embedded />} />));

  render();
  const straight = Array.from(container.querySelectorAll<HTMLButtonElement>('button'))
    .find((button) => button.textContent?.includes('Straight arrow'))!;
  act(() => straight.click());
  expect(straight.getAttribute('aria-pressed')).toBe('true');

  const canvas = container.querySelector<HTMLElement>('.ink-canvas')!;
  pointer(canvas, 'pointerdown', 100, 120);
  pointer(canvas, 'pointermove', 260, 200);
  pointer(canvas, 'pointerup', 260, 200);

  expect(onChangeArrows).toHaveBeenCalledTimes(1);
  const [arrow] = onChangeArrows.mock.calls[0][0];
  expect(arrow.kind).toBe('straight');
  expect([arrow.start.x, arrow.start.y]).toEqual([100, 120]);
  expect([arrow.end.x, arrow.end.y]).toEqual([260, 200]);
  // The tool turns itself off after one arrow.
  expect(straight.getAttribute('aria-pressed')).not.toBe('true');

  render([arrow]);
  expect(container.querySelector('[data-note-arrow] path')).not.toBeNull();

  const hitPath = container.querySelectorAll('[data-note-arrow] path')[1];
  pointer(hitPath, 'pointerdown', 180, 160, 'mouse', 1);
  expect(container.querySelector('[aria-label="Move arrowhead"]')).not.toBeNull();
  expect(container.querySelector('[aria-label="Move tail"]')).not.toBeNull();
  // The arrow's tools are in the ribbon, not floating over its handles.
  expect(container.querySelector('[role="tab"][aria-selected="true"]')?.textContent).toBe('Arrow Tools');
  expect(container.querySelector('[aria-label="Arrow color"]')).not.toBeNull();
  expect(container.querySelector('[data-ink-ui="arrow-selection"] button[title="Delete arrow"]')).toBeNull();
  pointer(hitPath, 'pointerup', 180, 160, 'mouse');

  // The arrow follows its handles while they are dragged, before it is saved.
  const shaft = () => container.querySelectorAll('[data-note-arrow] path')[0].getAttribute('d');
  const before = shaft();
  onChangeArrows.mockClear();
  pointer(container.querySelector('[aria-label="Move arrowhead"]')!, 'pointerdown', 260, 200, 'mouse', 1);
  pointer(window as unknown as Element, 'pointermove', 320, 260, 'mouse', 1);
  expect(shaft()).not.toBe(before);
  expect(onChangeArrows).not.toHaveBeenCalled();
  pointer(window as unknown as Element, 'pointerup', 320, 260, 'mouse');
  expect(onChangeArrows).toHaveBeenCalledTimes(1);
  expect([onChangeArrows.mock.calls[0][0][0].end.x, onChangeArrows.mock.calls[0][0][0].end.y]).toEqual([320, 260]);
});

it('snaps directly to the edge of a PDF attachment inside a text box', async () => {
  const onChangeArrows = vi.fn();
  const onChangeContent = vi.fn();
  const editorRef = createRef<TextEditorRef>();
  const note = { id: 'scratch', title: 'Scratch',
    content: '<div data-note-positioned="true"><a href="data:application/pdf;base64,JVBERi0=" download="Handout.pdf">Handout.pdf</a></div>',
    inkStrokes: [], tags: [], color: '', createdAt: 0, updatedAt: 0 };
  act(() => root.render(
    <InkCanvas noteId={note.id} strokes={[]} onChangeStrokes={onChangeStrokes}
      onChangeArrows={onChangeArrows} onScribbleToText={() => {}} textEditor={editorRef}
      onChangeBackground={() => {}}
      textLayer={<TextEditor ref={editorRef} note={note} onChangeContent={onChangeContent} embedded />} />));
  const box = container.querySelector<HTMLElement>('[data-note-positioned]')!;
  const attachment = box.querySelector('a')!;
  Object.defineProperties(box, { offsetWidth: { value: 260 }, offsetHeight: { value: 160 } });
  Object.defineProperties(attachment, {
    offsetParent: { value: box }, offsetLeft: { value: 20 }, offsetTop: { value: 20 },
    offsetWidth: { value: 100 }, offsetHeight: { value: 30 },
  });

  const straight = Array.from(container.querySelectorAll<HTMLButtonElement>('button'))
    .find((button) => button.textContent?.includes('Straight arrow'))!;
  act(() => straight.click());
  const canvas = container.querySelector('.ink-canvas')!;
  pointer(canvas, 'pointerdown', 126, 35, 'mouse', 1);
  pointer(canvas, 'pointermove', 350, 45, 'mouse', 1);
  pointer(canvas, 'pointerup', 350, 45, 'mouse');
  expect(attachment.dataset.noteId).toBeTruthy();
  expect(onChangeArrows).toHaveBeenCalledWith([expect.objectContaining({
    start: { x: 120, y: 35 },
    startAnchor: { objectId: attachment.dataset.noteId, side: 'right' },
  })]);
  await vi.waitFor(() => expect(onChangeContent).toHaveBeenCalledWith(
    expect.stringContaining(`data-note-id="${attachment.dataset.noteId}"`)));
});

it('opens a link on a plain touch without selecting its text box', () => {
  const editorRef = createRef<TextEditorRef>();
  const note = { id: 'scratch', title: 'Scratch',
    content: '<p>Visit https://example.com/path?item=one&amp;page=two.</p>',
    inkStrokes: [], tags: [], color: '', createdAt: 0, updatedAt: 0 };
  act(() => root.render(<InkCanvas noteId={note.id} defaultTool="select" strokes={[]}
    onChangeStrokes={onChangeStrokes} onScribbleToText={() => {}} textEditor={editorRef}
    textLayer={<TextEditor ref={editorRef} note={note} onChangeContent={() => {}} embedded />} />));

  act(() => container.querySelector<HTMLButtonElement>('button[title="Tool: Text"]')!.click());
  act(() => Array.from(container.querySelectorAll<HTMLButtonElement>('[aria-label="Tools"] button'))
    .find((button) => button.textContent?.startsWith('Select'))!.click());

  const link = container.querySelector<HTMLAnchorElement>('[data-note-positioned] a')!;
  expect(link.href).toBe('https://example.com/path?item=one&page=two');
  expect(link.target).toBe('_blank');
  expect(link.rel).toBe('noopener noreferrer');
  const clickLink = () => {
    const click = new MouseEvent('click', { bubbles: true, cancelable: true, detail: 1 });
    act(() => link.dispatchEvent(click));
    return click;
  };

  pointer(link, 'pointerdown', 40, 20);
  pointer(link, 'pointerup', 40, 20);
  expect(clickLink().defaultPrevented).toBe(false);
  expect(container.querySelector('[data-ink-ui="selection"]')).toBeNull();

  pointer(link, 'pointerdown', 40, 20);
  pointer(link, 'pointermove', 75, 20);
  pointer(link, 'pointerup', 40, 20);
  expect(clickLink().defaultPrevented).toBe(true);
});

it('opens a link when a mouse clicks it inside the editable text layer', () => {
  const editorRef = createRef<TextEditorRef>();
  const note = { id: 'scratch', title: 'Scratch',
    content: '<p><a href="https://example.com">https://example.com</a></p>',
    inkStrokes: [], tags: [], color: '', createdAt: 0, updatedAt: 0 };
  const open = vi.spyOn(window, 'open').mockImplementation(() => null);
  act(() => root.render(<InkCanvas noteId={note.id} defaultTool="text" strokes={[]}
    onChangeStrokes={onChangeStrokes} onScribbleToText={() => {}} textEditor={editorRef}
    textLayer={<TextEditor ref={editorRef} note={note} onChangeContent={() => {}} embedded />} />));

  const link = container.querySelector<HTMLAnchorElement>('a[href="https://example.com"]')!;
  const box = link.closest<HTMLElement>('[data-note-positioned]')!;
  act(() => editorRef.current!.editBox(box));
  expect(link.target).toBe('_blank');
  pointer(link, 'pointerdown', 20, 20, 'mouse', 1);
  pointer(link, 'pointerup', 20, 20, 'mouse');

  expect(open).not.toHaveBeenCalled();
  const click = new MouseEvent('click', { bubbles: true, cancelable: true, detail: 1 });
  act(() => link.dispatchEvent(click));
  expect(click.defaultPrevented).toBe(true);
  expect(open).toHaveBeenCalledExactlyOnceWith('https://example.com/', '_blank', 'noopener,noreferrer');
});

it('can drag a canvas text box past the default column while selected and while editing', async () => {
  const editorRef = createRef<TextEditorRef>();
  const onSave = vi.fn();
  const note = { id: 'scratch', title: 'Scratch', content: '<p>Text to rewrap</p>',
    inkStrokes: [], tags: [], color: '', createdAt: 0, updatedAt: 0 };
  function TestCanvas() {
    const [editingBox, setEditingBox] = useState<HTMLElement | null>(null);
    return <InkCanvas noteId={note.id} pageLayout="canvas" strokes={[]}
      onChangeStrokes={onChangeStrokes} onScribbleToText={() => {}} textEditor={editorRef} editingBox={editingBox}
      textLayer={<TextEditor ref={editorRef} note={note} onChangeContent={onSave}
        onEditingChange={setEditingBox} embedded />} />;
  }
  act(() => root.render(<TestCanvas />));
  const editor = container.querySelector<HTMLElement>('[data-note-editor]')!;
  const box = editor.querySelector<HTMLElement>('[data-note-positioned]')!;
  Object.defineProperty(editor, 'clientWidth', { value: 294 });
  Object.defineProperties(box, {
    offsetWidth: { get: () => parseFloat(box.style.width) || 294 },
    offsetHeight: { value: 40 },
  });
  const getGrip = () => container.querySelector<HTMLButtonElement>('[aria-label="Resize text box width"]');
  const drag = async (from: number, to: number) => {
    expect(getGrip()).not.toBeNull();
    await act(async () => {
      pointer(getGrip()!, 'pointerdown', from, 20, 'mouse', 1);
      pointer(box, 'pointermove', to, 20, 'mouse', 1);
      pointer(box, 'pointerup', to, 20, 'mouse');
    });
  };

  pointer(box, 'pointerdown', 40, 20, 'mouse', 1);
  pointer(box, 'pointerup', 40, 20, 'mouse');
  expect(getGrip()?.closest('[data-ink-ui="selection"]:not([data-ink-hover])')).not.toBeNull();
  await drag(294, 394);
  expect(box.style.width).toBe('394px');

  act(() => box.dispatchEvent(new MouseEvent('dblclick', { bubbles: true, clientX: 40, clientY: 20 })));
  expect(document.activeElement).toBe(box);
  expect(container.querySelector('[data-ink-ui="selection"]')).toBeNull();
  await drag(394, 344);
  expect(box.style.width).toBe('344px');
  expect(document.activeElement).toBe(box);
  expect(onSave).toHaveBeenLastCalledWith(expect.stringContaining('width: 344px'));
});

it('leaves a plain mouse wheel to scroll A4 pages', () => {
  act(() => root.render(<InkCanvas noteId="scratch" pageLayout="portrait" defaultTool="pen"
    strokes={[]} onChangeStrokes={onChangeStrokes} onScribbleToText={() => {}} />));

  const viewport = container.querySelector<HTMLElement>('.note-desk')!;
  const scale = container.querySelector<HTMLElement>('.note-paper-scale')!.style.transform;
  const wheel = new WheelEvent('wheel', { bubbles: true, cancelable: true, deltaY: -100 });
  act(() => viewport.dispatchEvent(wheel));
  expect(wheel.defaultPrevented).toBe(false);
  expect(container.querySelector<HTMLElement>('.note-paper-scale')!.style.transform).toBe(scale);
});

it('defaults stylus-only on (single finger pans, no ink) and draws with 1 finger / pans with 2 fingers when off', () => {
  const onChangeStylusOnly = vi.fn();
  act(() => root.render(<InkCanvas key="finger-draw" noteId="finger-draw" isTablet defaultTool="pen" strokes={[]}
    onChangeStrokes={onChangeStrokes} onScribbleToText={() => {}} onChangeStylusOnly={onChangeStylusOnly} />));
  const viewport = container.querySelector<HTMLElement>('.note-desk')!;
  const canvas = container.querySelector<HTMLElement>('.ink-canvas')!;
  viewport.scrollLeft = 100;
  viewport.scrollTop = 100;

  // Stylus-only starts ON: single finger pans instead of drawing.
  const openStylusToggle = () => {
    act(() => container.querySelector<HTMLButtonElement>('button[aria-label="More drawing tools"]')!.click());
    return [...container.querySelectorAll<HTMLButtonElement>('[aria-label="Tools"] button')]
      .find((el) => el.textContent?.includes('Stylus only'))!;
  };
  expect(openStylusToggle().getAttribute('aria-pressed')).toBe('true');
  act(() => container.querySelector<HTMLButtonElement>('button[aria-label="More drawing tools"]')!.click());

  pointer(canvas, 'pointerdown', 120, 120, 'touch', 1);
  touch(canvas, 'touchstart', 120, 120);
  touch(canvas, 'touchmove', 90, 80);
  pointer(canvas, 'pointermove', 90, 80, 'touch', 1);
  pointer(canvas, 'pointerup', 90, 80, 'touch', 0);
  touch(canvas, 'touchend');
  expect(onChangeStrokes).not.toHaveBeenCalled();
  expect([viewport.scrollLeft, viewport.scrollTop]).toEqual([130, 140]);

  // Turn stylus-only OFF: single finger now draws and does NOT pan.
  const toggleBtn = openStylusToggle();
  act(() => toggleBtn.click());
  expect(onChangeStylusOnly).toHaveBeenCalledWith(false);
  viewport.scrollLeft = 100;
  viewport.scrollTop = 100;

  touch(canvas, 'touchstart', 120, 120);
  pointer(canvas, 'pointerdown', 120, 120, 'touch', 1);
  touch(canvas, 'touchmove', 160, 170);
  pointer(canvas, 'pointermove', 160, 170, 'touch', 1);
  pointer(canvas, 'pointerup', 160, 170, 'touch', 0);
  touch(canvas, 'touchend');
  expect(onChangeStrokes).toHaveBeenCalledTimes(1);
  expect(onChangeStrokes.mock.lastCall?.[0][0].points.length).toBeGreaterThanOrEqual(2);
  expect([viewport.scrollLeft, viewport.scrollTop]).toEqual([100, 100]);

  // Two fingers pan smoothly and abort any accidental single-finger stroke.
  onChangeStrokes.mockClear();
  const fireTwo = (type: string, points: number[][]) => {
    const event = new Event(type, { bubbles: true, cancelable: true });
    Object.defineProperty(event, 'touches', {
      value: points.map(([clientX, clientY], identifier) => ({ clientX, clientY, identifier, target: canvas }))
    });
    act(() => canvas.dispatchEvent(event));
  };
  touch(canvas, 'touchstart', 100, 100);
  pointer(canvas, 'pointerdown', 100, 100, 'touch', 1);
  fireTwo('touchstart', [[100, 100], [200, 100]]);
  fireTwo('touchmove', [[70, 60], [170, 60]]);
  expect([viewport.scrollLeft, viewport.scrollTop]).toEqual([130, 140]);
  pointer(canvas, 'pointerup', 70, 60, 'touch', 0);
  fireTwo('touchend', []);
  expect(onChangeStrokes).not.toHaveBeenCalled();
});

it('keeps an Android pen dot without adding hover or finger marks', () => {
  vi.spyOn(navigator, 'userAgent', 'get').mockReturnValue('Android 17');
  const canvas = container.querySelector('.ink-canvas')!;
  pointer(canvas, 'pointermove', 15, 10, 'pen');
  pointer(canvas, 'pointerdown', 20, 20, 'pen', 1);
  pointer(canvas, 'pointerup', 20, 20, 'pen');
  pointer(canvas, 'pointermove', 25, 20, 'pen');
  pointer(canvas, 'pointerdown', 30, 20);
  pointer(canvas, 'pointerup', 30, 20);
  expect(onChangeStrokes).toHaveBeenCalledTimes(1);
  expect(onChangeStrokes.mock.lastCall?.[0][0].points).toHaveLength(1);
});

it('stores a snapped line with constant pressure as one undoable stroke', () => {
  localStorage.setItem('aura.writing', JSON.stringify({ pressure: false, shapes: true }));
  try {
    act(() => root.render(<InkCanvas key="line" noteId="line" isTablet defaultTool="pen" strokes={[]}
      onChangeStrokes={onChangeStrokes} onScribbleToText={() => {}} />));
    const canvas = container.querySelector('.ink-canvas')!;
    for (const [type,x,y,pressure] of [
      ['pointerdown',10,10,.2], ['pointermove',50,12,.6], ['pointermove',110,10,.9], ['pointerup',110,10,0]
    ] as const) {
      const event = new MouseEvent(type, { bubbles:true, clientX:x, clientY:y, buttons:pressure ? 1 : 0 });
      Object.assign(event, { pointerId:1, pointerType:'pen', isPrimary:true, pressure });
      act(() => canvas.dispatchEvent(event));
    }
    expect(onChangeStrokes.mock.lastCall?.[0][0].points).toMatchObject([
      { x:10, y:10, pressure:.5 }, { x:110, y:10, pressure:.5 }
    ]);
    act(() => container.querySelector<HTMLButtonElement>('[aria-label="Undo stroke"]')!.click());
    expect(onChangeStrokes.mock.lastCall?.[0]).toEqual([]);
  } finally {
    localStorage.removeItem('aura.writing');
  }
});

it.each(['paper', 'empty text box', 'paste menu'])('pastes a native table via %s then fills its active cell', async (method) => {
  const editorRef = createRef<TextEditorRef>();
  const note = { id: 'paste', title: '', content: '', inkStrokes: [], tags: [], color: '', createdAt: 0, updatedAt: 0 };
  const save = vi.fn();
  act(() => root.render(<InkCanvas noteId={note.id} strokes={[]} onChangeStrokes={onChangeStrokes}
    onScribbleToText={() => {}} textEditor={editorRef}
    textLayer={<TextEditor ref={editorRef} note={note} onChangeContent={save} embedded />} />));
  function paste(target: Element, html: string, text: string) {
    const event = new Event('paste', { bubbles: true, cancelable: true });
    Object.assign(event, { clipboardData: { getData: (type: string) => type === 'text/html' ? html : text } });
    act(() => { target.dispatchEvent(event); });
    expect(event.defaultPrevented).toBe(true);
  }
  const html = '<table><tr><td colspan="2">Total</td></tr></table>';
  if (method === 'paste menu') {
    const previous = Object.getOwnPropertyDescriptor(navigator, 'clipboard');
    const getType = vi.fn(async () => ({ text: async () => html }));
    Object.defineProperty(navigator, 'clipboard', { configurable: true, value: {
      read: async () => [{ types: ['image/png', 'text/html'], getType }],
    } });
    try {
      act(() => { container.querySelector('.ink-canvas')!.dispatchEvent(new MouseEvent('contextmenu', {
        bubbles: true, cancelable: true, clientX: 100, clientY: 130,
      })); });
      await act(async () => { container.querySelector<HTMLButtonElement>('[data-ink-ui="paste-image"]')!.click(); });
      expect(getType).toHaveBeenCalledWith('text/html');
      expect(getType).not.toHaveBeenCalledWith('image/png');
    } finally {
      if (previous) Object.defineProperty(navigator, 'clipboard', previous);
      else Reflect.deleteProperty(navigator, 'clipboard');
    }
  } else if (method === 'empty text box') {
    act(() => { editorRef.current!.insertTextBox({ x: 15, y: 20 }); });
    paste(container.querySelector('[contenteditable=true]')!, html, 'Total');
    expect(container.querySelectorAll('[data-note-positioned]')).toHaveLength(1);
  } else paste(document.body, html, 'Total');
  const box = container.querySelector<HTMLElement>('[data-note-table]')!;
  expect(box.querySelector('td')?.colSpan).toBe(2);
  act(() => editorRef.current!.editBox(box));
  paste(box.querySelector('td')!, '', '10\t20');
  expect(container.querySelectorAll('table')).toHaveLength(1);
  expect(Array.from(box.querySelectorAll('td'), cell => cell.textContent)).toEqual(['10', '20']);
  expect(save.mock.lastCall?.[0]).toContain('20');
  await act(async () => { await new Promise(resolve => setTimeout(resolve, 0)); });
});

it.each(['tap', 'drag', 'shift-click'])('selects a rectangle by %s, merges and unmerges without moving the table', async (method) => {
  const editorRef = createRef<TextEditorRef>();
  const note = { id: 'merge', title: '', content: '', inkStrokes: [], tags: [], color: '', createdAt: 0, updatedAt: 0 };
  const save = vi.fn();
  act(() => root.render(<InkCanvas noteId={note.id} strokes={[]} onChangeStrokes={onChangeStrokes}
    onChangeBackground={() => {}} onScribbleToText={() => {}} textEditor={editorRef}
    textLayer={<TextEditor ref={editorRef} note={note} onChangeContent={save} embedded />} />));
  const paste = new Event('paste', { bubbles: true, cancelable: true });
  Object.assign(paste, { clipboardData: { getData: (type: string) => type === 'text/plain' ? 'A\tB\nC\tD' : '' } });
  act(() => { document.body.dispatchEvent(paste); });
  const table = container.querySelector<HTMLTableElement>('[data-note-table] table')!;
  const button = (label: string) => Array.from(container.querySelectorAll('button')).find(b => b.textContent === label)!;
  const end = table.rows[1].cells[1];
  if (method === 'shift-click') {
    const event = new MouseEvent('pointerdown', { bubbles: true, cancelable: true, shiftKey: true, button: 0 });
    Object.assign(event, { pointerType: 'mouse', pointerId: 1, isPrimary: true });
    act(() => { end.dispatchEvent(event); });
    pointer(end, 'pointerup', 140, 44, 'mouse');
  } else {
    act(() => button('Select cells').click());
    if (method === 'drag') {
      pointer(table.rows[0].cells[0], 'pointerdown', 5, 5, 'touch', 1);
      pointer(end, 'pointermove', 140, 44, 'touch', 1);
    } else pointer(end, 'pointerdown', 140, 44, 'touch', 1);
    pointer(end, 'pointerup', 140, 44);
  }
  expect(table.querySelectorAll('[data-range-cell]')).toHaveLength(4);
  expect(button('Merge cells').disabled).toBe(false);
  act(() => button('Merge cells').click());
  expect(table.querySelectorAll('td')).toHaveLength(1);
  expect(save.mock.lastCall?.[0]).toContain('colspan="2"');
  expect(save.mock.lastCall?.[0]).not.toContain('data-range-cell');
  act(() => button('Unmerge').click());
  expect(Array.from(table.querySelectorAll('td'), cell => cell.textContent)).toEqual(['A','B','C','D']);
  expect(save.mock.lastCall?.[0]).not.toContain('colspan');
  await act(async () => { await new Promise(resolve => setTimeout(resolve, 0)); });
});

it.each(['iPad', 'Android tablet'])('double-taps a table on %s to edit the tapped cell from Draw', async device => {
  vi.spyOn(navigator, 'userAgent', 'get').mockReturnValue(device);
  const editor = createRef<TextEditorRef>();
  const note = { id: 'touch-table', title: '', content: '<div data-note-positioned="true" data-note-table="true"><table><tbody><tr><td>A</td><td>B</td></tr></tbody></table></div>',
    inkStrokes: [], tags: [], color: '', createdAt: 0, updatedAt: 0 };
  const save = vi.fn();
  function Workspace() {
    const [editable, setEditable] = useState(false);
    return <InkCanvas noteId={note.id} isTablet pageLayout="canvas" defaultTool="pen" strokes={[]}
      onChangeStrokes={onChangeStrokes} onChangeBackground={() => {}} onScribbleToText={() => {}}
      onToolChange={tool => setEditable(tool === 'text')} textEditor={editor}
      textLayer={<TextEditor ref={editor} note={note} editable={editable} onChangeContent={save} embedded />} />;
  }
  act(() => root.render(<Workspace />));
  const box = container.querySelector<HTMLElement>('[data-note-table]')!;
  Object.defineProperties(box, { offsetWidth: { value: 200 }, offsetHeight: { value: 50 } });
  const cells = box.querySelectorAll('td');
  cells.forEach((cell, i) => vi.spyOn(cell, 'getBoundingClientRect').mockReturnValue(new DOMRect(i * 100, 0, 100, 50)));
  const canvas = container.querySelector('.ink-canvas')!;
  const tap = (x: number) => {
    pointer(canvas, 'pointerdown', x, 25, 'touch', 1);
    pointer(canvas, 'pointerup', x, 25);
  };
  tap(95);
  expect(box.querySelector('[contenteditable]')).toBeNull();
  tap(105);
  expect(box.querySelector('[contenteditable]')).toBeNull();
  tap(105);
  expect(document.activeElement).toBe(cells[1]);
  expect(cells[1].getAttribute('contenteditable')).toBe('true');
  expect(onChangeStrokes).not.toHaveBeenCalled();
  await act(async () => { await new Promise(resolve => setTimeout(resolve, 0)); });
});

it('formats a selection including a merged cell and saves only the intended cells', async () => {
  const editor = createRef<TextEditorRef>();
  const save = vi.fn();
  const note = { id: 'format-table', title: '', content: '', inkStrokes: [], tags: [], color: '', createdAt: 0, updatedAt: 0 };
  act(() => root.render(<InkCanvas noteId={note.id} isTablet strokes={[]} onChangeStrokes={onChangeStrokes}
    onChangeBackground={() => {}} onScribbleToText={() => {}} textEditor={editor}
    textLayer={<TextEditor ref={editor} note={note} onChangeContent={save} embedded />} />));
  const paste = new Event('paste', { bubbles: true, cancelable: true });
  const html = '<table><tr><td colspan="2"><p style="text-align:right">AB</p></td><td>X</td></tr><tr><td>C</td><td>D</td><td>Y</td></tr></table>';
  Object.assign(paste, { clipboardData: { getData: (type: string) => type === 'text/html' ? html : '' } });
  act(() => { document.body.dispatchEvent(paste); });
  const table = container.querySelector<HTMLTableElement>('[data-note-table] table')!;
  const click = (name: string) => act(() => Array.from(container.querySelectorAll('button')).find(b =>
    b.textContent?.trim() === name || b.getAttribute('aria-label') === name)!.click());
  const choose = (name: string, value: string) => {
    const input = container.querySelector<HTMLInputElement | HTMLSelectElement>(`[aria-label="${name}"]`)!;
    Object.getOwnPropertyDescriptor(Object.getPrototypeOf(input), 'value')!.set!.call(input, value);
    act(() => { input.dispatchEvent(new Event('change', { bubbles: true })); });
  };
  click('Select cells');
  const end = table.rows[1].cells[1];
  pointer(end, 'pointerdown', 140, 44, 'touch', 1);
  pointer(end, 'pointerup', 140, 44);
  choose('Cell background color', '#ff0000');
  click('Fill');
  click('Align center');
  choose('Vertical alignment', 'middle');
  choose('Border placement', 'outside');
  choose('Border color', '#0000ff');
  choose('Border width', '3');
  choose('Border style', 'dashed');
  click('Apply borders');
  const saved = new DOMParser().parseFromString(save.mock.lastCall![0], 'text/html').querySelector('table')!;
  for (const cell of [saved.rows[0].cells[0], saved.rows[1].cells[0], saved.rows[1].cells[1]]) {
    expect(cell.style.backgroundColor).toBe('rgb(255, 0, 0)');
    expect(cell.style.textAlign).toBe('center');
    expect(cell.style.verticalAlign).toBe('middle');
  }
  expect(saved.querySelector('p')?.style.textAlign).toBe('');
  expect(saved.rows[0].cells[0].style.borderRightColor).toBe('rgb(0, 0, 255)');
  expect(saved.rows[0].cells[0].style.borderBottomStyle).toBe('');
  expect(saved.rows[1].cells[0].style.borderBottomStyle).toBe('dashed');
  expect(saved.rows[1].cells[1].style.borderRightWidth).toBe('3px');
  expect(saved.rows[0].cells[1].style.cssText).toBe('');
  expect(saved.rows[1].cells[2].style.cssText).toBe('');
  click('Clear fill');
  choose('Border placement', 'none');
  click('Apply borders');
  expect(end.style.backgroundColor).toBe('');
  expect(end.style.borderLeftWidth).toBe('0px');
  expect(save.mock.lastCall?.[0]).toContain('border-left-width: 0px');
  expect(table.querySelectorAll('[data-range-cell]')).toHaveLength(3);
  await act(async () => { await new Promise(resolve => setTimeout(resolve, 0)); });
});

it('uses table headers, blue dots and a separate move grip on touch screens', async () => {
  const editor = createRef<TextEditorRef>();
  const save = vi.fn();
  const note = { id: 'touch-grips', title: '', content: '', inkStrokes: [], tags: [], color: '', createdAt: 0, updatedAt: 0 };
  act(() => root.render(<InkCanvas noteId={note.id} isTablet pageLayout="canvas" strokes={[]} onChangeStrokes={onChangeStrokes}
    onChangeBackground={() => {}} onScribbleToText={() => {}} textEditor={editor}
    textLayer={<TextEditor ref={editor} note={note} onChangeContent={save} embedded />} />));
  const paste = new Event('paste', { bubbles: true, cancelable: true });
  Object.assign(paste, { clipboardData: { getData: (type: string) => type === 'text/plain' ? '1\t2\t3\n4\t5\t6' : '' } });
  act(() => { document.body.dispatchEvent(paste); });
  const box = container.querySelector<HTMLElement>('[data-note-table]')!;
  Object.defineProperties(box, { offsetWidth: { value: 336 }, offsetHeight: { value: 64 } });
  const control = (name: string) => container.querySelector<HTMLButtonElement>(`[aria-label="${name}"]`)!;
  const selected = () => Array.from(box.querySelectorAll('[data-range-cell]'), cell => cell.textContent);
  const canvas = container.querySelector('.ink-canvas')!;
  pointer(control('Extend selection top right'), 'pointerdown', 112, 0, 'touch', 1);
  pointer(canvas, 'pointermove', 170, 48, 'touch', 1);
  pointer(canvas, 'pointerup', 170, 48);
  expect(selected()).toEqual(['1','2','4','5']);
  act(() => control('Select column C').click());
  expect(selected()).toEqual(['3','6']);
  act(() => control('Select row 2').click());
  expect(selected()).toEqual(['4','5','6']);
  pointer(control('Move table'), 'pointerdown', 10, 10, 'touch', 1);
  pointer(canvas, 'pointerup', 10, 10);
  expect(selected()).toHaveLength(6);
  pointer(control('Move table'), 'pointerdown', 10, 10, 'touch', 1);
  pointer(canvas, 'pointermove', 60, 40, 'touch', 1);
  pointer(canvas, 'pointerup', 60, 40);
  expect(box.style.left).toBe('50px');
  expect(box.style.top).toBe('30px');
  expect(save.mock.lastCall?.[0]).not.toContain('data-range-cell');
  await act(async () => { await new Promise(resolve => setTimeout(resolve, 0)); });
});

it.each(['pen', 'select'] as const)('double-tapping blank paper in %s focuses one new text box', async tool => {
  const editor = createRef<TextEditorRef>();
  const note = { id: 'blank', title: '', content: '', inkStrokes: [], tags: [], color: '', createdAt: 0, updatedAt: 0 };
  function Workspace() {
    const [editable, setEditable] = useState(false);
    return <InkCanvas noteId={note.id} isTablet defaultTool={tool} strokes={[]} pageLayout="portrait"
      onChangeStrokes={onChangeStrokes} onChangeBackground={() => {}} onScribbleToText={() => {}}
      onToolChange={next => setEditable(next === 'text')} textEditor={editor}
      textLayer={<TextEditor ref={editor} note={note} editable={editable} onChangeContent={() => {}} embedded />} />;
  }
  act(() => root.render(<Workspace />));
  const canvas = container.querySelector('.ink-canvas')!;
  const tap = (x: number) => {
    pointer(canvas, 'pointerdown', x, 154, 'touch', 1);
    pointer(canvas, 'pointerup', x, 154);
  };
  tap(60);
  tap(240);
  expect(container.querySelector('[data-note-positioned]')).toBeNull();
  tap(243);
  expect(container.querySelectorAll('[data-note-positioned]')).toHaveLength(1);
  const box = container.querySelector<HTMLElement>('[data-note-positioned]')!;
  expect(document.activeElement).toBe(box);
  expect(box.getAttribute('contenteditable')).toBe('true');
  expect(box.style.left).toBe('243px');
  expect(box.style.top).toBe('154px');
  expect(onChangeStrokes).not.toHaveBeenCalled();
  await act(async () => { await new Promise(resolve => setTimeout(resolve, 0)); });
});

it('taps and drags table count handles, commits on release and cancels safely', async () => {
  const editor = createRef<TextEditorRef>();
  const save = vi.fn();
  const note = { id: 'edge', title: '', content: '', inkStrokes: [], tags: [], color: '', createdAt: 0, updatedAt: 0 };
  act(() => root.render(<InkCanvas noteId={note.id} isTablet pageLayout="canvas" strokes={[]} onChangeStrokes={onChangeStrokes}
    onChangeBackground={() => {}} onScribbleToText={() => {}} textEditor={editor}
    textLayer={<TextEditor ref={editor} note={note} onChangeContent={save} embedded />} />));
  const paste = new Event('paste', { bubbles: true, cancelable: true });
  Object.assign(paste, { clipboardData: { getData: (type: string) => type === 'text/plain' ? 'a\tb\nc\td' : '' } });
  act(() => { document.body.dispatchEvent(paste); });
  const table = container.querySelector<HTMLTableElement>('[data-note-table] table')!;
  const canvas = container.querySelector('.ink-canvas')!;
  const start = (axis: string) => pointer(container.querySelector(`[aria-label="Add or remove ${axis}"]`)!,
    'pointerdown', 300, 300, 'touch', 1);
  start('rows');
  pointer(canvas, 'pointermove', 300, 364, 'touch', 1);
  expect(table.rows.length).toBe(2);
  expect(container.querySelector('.table-count-handle span')?.textContent).toBe('4 rows');
  pointer(canvas, 'pointerup', 300, 364);
  expect(table.rows.length).toBe(4);
  start('rows');
  pointer(canvas, 'pointerup', 300, 236);
  expect(table.rows.length).toBe(2);
  start('columns');
  pointer(canvas, 'pointerup', 300, 300);
  expect(table.rows[0].cells.length).toBe(3);
  start('columns');
  pointer(canvas, 'pointermove', 524, 300, 'touch', 1);
  pointer(canvas, 'pointercancel', 524, 300);
  expect(table.rows[0].cells.length).toBe(3);
  start('columns');
  pointer(canvas, 'pointerup', 524, 300);
  expect(table.rows[0].cells.length).toBe(5);
  const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false);
  start('columns');
  pointer(canvas, 'pointerup', -160, 300);
  expect(confirm).toHaveBeenCalledOnce();
  expect(table.rows[0].cells.length).toBe(5);
  confirm.mockReturnValue(true);
  start('columns');
  pointer(canvas, 'pointerup', -160, 300);
  expect(table.rows[0].cells.length).toBe(1);
  expect(table.textContent).toBe('ac');
  expect(save.mock.lastCall?.[0]).not.toContain('>b<');
  await act(async () => { await new Promise(resolve => setTimeout(resolve, 0)); });
});

function mountRangeTable() {
  const editor = createRef<TextEditorRef>();
  const save = vi.fn();
  const note = { id: 'multi-size', title: '', content: '', inkStrokes: [], tags: [], color: '', createdAt: 0, updatedAt: 0 };
  act(() => root.render(<InkCanvas noteId={note.id} isTablet pageLayout="canvas" strokes={[]} onChangeStrokes={onChangeStrokes}
    onChangeBackground={() => {}} onScribbleToText={() => {}} textEditor={editor}
    textLayer={<TextEditor ref={editor} note={note} onChangeContent={save} embedded />} />));
  const paste = new Event('paste', { bubbles: true, cancelable: true });
  Object.assign(paste, { clipboardData: { getData: (type: string) => type === 'text/plain' ? '1\t2\t3\n4\t5\t6\n7\t8\t9' : '' } });
  act(() => { document.body.dispatchEvent(paste); });
  const table = container.querySelector<HTMLTableElement>('[data-note-table] table')!;
  const control = (name: string) => container.querySelector<HTMLButtonElement>(`[aria-label="${name}"]`)!;
  const canvas = container.querySelector('.ink-canvas')!;
  function drag(name: string, x: number, y: number, cancel = false) {
    pointer(control(name), 'pointerdown', 10, 10, 'touch', 1);
    pointer(canvas, 'pointermove', 10 + x, 10 + y, 'touch', 1);
    pointer(canvas, cancel ? 'pointercancel' : 'pointerup', 10 + x, 10 + y);
  }
  return { table, control, drag, canvas, save };
}

it('drags across letters or numbers and resizes just those columns or rows together', async () => {
  const { table, drag, save } = mountRangeTable();
  const widths = () => Array.from(table.querySelectorAll('col'), col => col.style.width);
  const heights = () => Array.from(table.rows, row => row.style.height);
  drag('Select column B', 0, 0);
  pointer(container.querySelector('[aria-label="Extend selection top right"]')!, 'pointerdown', 224, 0, 'touch', 1);
  pointer(container.querySelector('.ink-canvas')!, 'pointermove', 260, 50, 'touch', 1);
  pointer(container.querySelector('.ink-canvas')!, 'pointerup', 260, 50);
  expect(table.querySelectorAll('[data-range-cell]')).toHaveLength(6);
  drag('Resize column C', 56, 0);
  expect(widths()).toEqual(['112px', '140px', '140px']);
  drag('Resize column C', 60, 0, true);
  expect(widths()).toEqual(['112px', '140px', '140px']);
  drag('Select row 2', 0, -32);
  drag('Resize row 2', 0, 40);
  expect(heights()).toEqual(['52px', '52px', '']);
  expect(save.mock.lastCall?.[0]).toContain('height: 52px');
  drag('Select row 3', 0, 0);
  drag('Resize row 3', 0, 10);
  expect(heights()).toEqual(['52px', '52px', '42px']);
  await act(async () => { await new Promise(resolve => setTimeout(resolve, 0)); });
});

it('holds selected columns for actions, keeps data on denied cut and pastes a copied range', async () => {
  const { table, drag, control, canvas } = mountRangeTable();
  const previous = Object.getOwnPropertyDescriptor(navigator, 'clipboard');
  const writeText = vi.fn().mockRejectedValueOnce(new Error('Denied')).mockResolvedValue(undefined);
  Object.defineProperty(navigator, 'clipboard', { configurable: true,
    value: { writeText, readText: async () => writeText.mock.lastCall?.[0] } });
  function hold() {
    vi.useFakeTimers();
    try {
      pointer(control('Select column B'), 'pointerdown', 130, 32, 'touch', 1);
      act(() => vi.advanceTimersByTime(500));
      pointer(canvas, 'pointerup', 130, 32);
    } finally { vi.useRealTimers(); }
  }
  const action = (name: string) => Array.from(container.querySelectorAll<HTMLButtonElement>('.cell-action-menu button'))
    .find(button => button.textContent === name)!;
  try {
    drag('Select column A', 112, 0);
    hold();
    expect(table.querySelectorAll('[data-range-cell]')).toHaveLength(6);
    await act(async () => action('Cut').click());
    expect(table.textContent).toBe('123456789');
    expect(writeText).toHaveBeenCalledWith('1\t2\n4\t5\n7\t8');
    await act(async () => action('Cut').click());
    expect(table.textContent).toBe('369');
    hold();
    await act(async () => action('Paste').click());
    expect(table.textContent).toBe('123456789');
    await act(async () => { await new Promise(resolve => setTimeout(resolve, 0)); });
  } finally {
    if (previous) Object.defineProperty(navigator, 'clipboard', previous);
    else Reflect.deleteProperty(navigator, 'clipboard');
  }
});

it.each(['row', 'column'])('shows a shared %s grip, point label, compact menu and insertion panel', async axis => {
  const { table, control, canvas, drag } = mountRangeTable();
  const row = axis === 'row';
  const name = row ? 'Row' : 'Column';
  const header = row ? 'Select row 1' : 'Select column A';
  drag(header, 0, 0);
  const grip = container.querySelector('.axis-resize-grip')!;
  pointer(grip, 'pointerdown', 0, 0, 'touch', 1);
  pointer(canvas, 'pointermove', 32, 32, 'touch', 1);
  expect(grip.textContent).toBe(row ? '48 pt' : '108 pt');
  pointer(canvas, 'pointerup', 32, 32);
  expect(grip.textContent).toBe('');
  drag(header, 0, 0);
  expect(control('Delete ' + name)).toBeTruthy();
  expect(container.querySelector('.compact-actions')?.textContent).toContain('Select Cells');
  act(() => control(name + ' actions').click());
  expect(container.querySelectorAll('.axis-icons button')).toHaveLength(4);
  expect(container.querySelectorAll('.axis-insert button')).toHaveLength(2);
  const insert = (index: number) => act(() => container.querySelectorAll<HTMLButtonElement>('.axis-insert button')[index].click());
  const count = () => row ? table.rows.length : table.rows[0].cells.length;
  insert(0);
  expect(count()).toBe(4);
  expect(table.rows[0].cells[0].textContent).toBe('');
  expect(table.rows[row ? 1 : 0].cells[row ? 0 : 1].textContent).toBe('1');
  drag(row ? 'Select row 4' : 'Select column D', 0, 0);
  act(() => control(name + ' actions').click());
  insert(1);
  expect(count()).toBe(5);
  expect(table.rows[row ? 4 : 0].cells[row ? 0 : 4].textContent).toBe('');
  act(() => control(name + ' actions').click());
  act(() => control('Delete ' + name).click());
  expect(count()).toBe(4);
  await act(async () => { await new Promise(resolve => setTimeout(resolve, 0)); });
});

it('drops an item-only photo at the scaled canvas coordinates with a missing MIME type', async () => {
  const { canvas } = mountRangeTable();
  Object.defineProperties(canvas, { offsetWidth: { value: 500 }, offsetHeight: { value: 400 } });
  vi.spyOn(canvas, 'getBoundingClientRect').mockReturnValue(new DOMRect(-100, -80, 1000, 800));
  const dataTransfer = {
    types: [], files: [], dropEffect: '',
    items: [{ kind: 'file', getAsFile: () => new File(['photo'], 'Camera.JPG') }],
  };
  const send = (name: string) => {
    const event = new MouseEvent(name, { bubbles: true, cancelable: true, clientX: 140, clientY: 240 });
    Object.assign(event, { dataTransfer });
    canvas.dispatchEvent(event);
    expect(event.defaultPrevented).toBe(true);
  };
  await act(async () => {
    send('dragenter');
    send('dragover');
    expect(dataTransfer.dropEffect).toBe('copy');
    send('drop');
    await vi.waitFor(() => expect(container.querySelector('[data-note-editor] img')).toBeTruthy());
  });
  const image = container.querySelector<HTMLImageElement>('[data-note-editor] img')!;
  expect(image.alt).toBe('Camera.JPG');
  expect(image.style.left).toBe('120px');
  expect(image.style.top).toBe('160px');
});
