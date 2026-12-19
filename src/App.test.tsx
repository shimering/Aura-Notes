// @vitest-environment jsdom
import { act, type ReactNode } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import App from './App';
import { rememberOfflineAccount, readOfflineAccountId } from './services/authService';
import {
  __resetStorageForTests, getNoteById, saveNote, setStorageNamespace
} from './services/storage';
import { saveSettings } from './services/syncService';
import type { Note } from './types/note';

vi.mock('./components/InkCanvas', () => ({
  InkCanvas: ({ textLayer }: { textLayer: ReactNode }) => textLayer,
}));

function note(id: string, title = id): Note {
  return {
    id, title, content: '<p>A note</p>', tags: [], inkStrokes: [], color: '',
    createdAt: 1000, updatedAt: 2000,
  };
}

const accountUser = { id: 'test-account', name: 'Note owner', email: 'owner@example.test' };

describe('note persistence in the workspace', () => {
  let root: Root;
  let container: HTMLDivElement;

  beforeEach(async () => {
    vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
    vi.stubGlobal('matchMedia', vi.fn(() => ({ matches: false })));
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      if (url === '/api/auth/get-session') return Response.json(null);
      if (url === '/api/auth-config') return Response.json({ available: true });
      return Response.json({}, { status: 404 });
    }));
    await __resetStorageForTests();
    await saveSettings({ syncVaultKey: '', autoSyncEnabled: true });
    localStorage.clear();
    container = document.createElement('div');
    document.body.append(container);
    root = createRoot(container);
  });

  afterEach(async () => {
    await act(async () => root.unmount());
    container.remove();
    vi.unstubAllGlobals();
  });

  async function mount() {
    await act(async () => root.render(<App />));
  }

  function button(label: string): HTMLButtonElement {
    const match = [...container.querySelectorAll('button')].find((el) => el.textContent?.trim() === label);
    if (!match) throw new Error(`No button labeled "${label}"`);
    return match;
  }

  it('keeps a tablet note visible when entering split view and leaves the keyboard closed on creation', async () => {
    vi.stubGlobal('innerWidth', 1280);
    vi.stubGlobal('matchMedia', (query: string) => ({ matches: query === '(any-pointer: coarse)' }));
    await saveNote(note('existing'));
    await mount();
    expect(container.querySelector('.tablet-modes')).toBeTruthy();
    await act(async () => button('Notes').click());
    expect(container.querySelector('main')?.hasAttribute('inert')).toBe(true);
    await act(async () => button('New note').click());
    const title = container.querySelector<HTMLInputElement>('main [aria-label="Note title"]');
    expect(title?.value).toBe('Untitled Note');
    expect(document.activeElement).not.toBe(title);
    vi.stubGlobal('innerWidth', 600);
    await act(async () => { window.dispatchEvent(new Event('resize')); });
    expect(container.querySelector('main')?.hasAttribute('inert')).toBe(false);
    expect(container.querySelector<HTMLElement>('#notes-sidebar')?.hidden).toBe(true);
  });

  it('opens the full phone notes list and focuses the title of a new blank note', async () => {
    vi.stubGlobal('innerWidth', 390);
    await saveNote(note('existing', 'Existing note'));
    await mount();

    const list = container.querySelector<HTMLElement>('#notes-sidebar')!;
    expect(list.hidden).toBe(false);
    expect(container.querySelector('main')?.hasAttribute('inert')).toBe(true);

    const openNote = list.querySelector<HTMLButtonElement>('[aria-label="Existing note"]')!;
    const search = list.querySelector<HTMLInputElement>('[aria-label="Search notes"]')!;
    await act(async () => {
      Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(search, 'existing');
      search.dispatchEvent(new Event('input', { bubbles: true }));
    });
    const noteList = list.querySelector<HTMLElement>('.notes-list-items')!;
    noteList.scrollTop = 150;
    await act(async () => openNote.click());
    expect(list.hidden).toBe(true);
    expect(container.querySelector<HTMLInputElement>('main [aria-label="Note title"]')?.value).toBe('Existing note');

    await act(async () => button('Notes').click());
    expect(list.hidden).toBe(false);
    expect(noteList.scrollTop).toBe(150);
    expect(document.activeElement).toBe(openNote);
    expect(search.value).toBe('existing');
    await act(async () => button('New note').click());
    const title = container.querySelector<HTMLInputElement>('main [aria-label="Note title"]')!;
    expect(list.hidden).toBe(true);
    expect(document.activeElement).toBe(title);
    expect(title.selectionEnd).toBe(title.value.length);
    expect(title.selectionStart).toBe(0);
  });

  it.each([390, 1280])('shows only the note title at width %i', async width => {
    vi.stubGlobal('innerWidth', width);
    await saveNote(note('title-only', 'First note'));
    await mount();
    const row = container.querySelector('[data-note-drop-id="title-only"]');
    expect(row?.textContent?.trim()).toBe('First note');
    expect(row?.querySelector('[aria-label="Actions for First note"]')).toBeTruthy();
  });

  it('previews menu opacity and restores it after remounting', async () => {
    await saveNote(note('first'));
    await mount();
    const opacity = () => document.documentElement.style.getPropertyValue('--menu-opacity');
    expect(opacity()).toBe('25%');
    await act(async () => button('Settings').click());
    const slider = container.querySelector<HTMLInputElement>('#menu-opacity')!;
    await act(async () => {
      Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(slider, '41');
      slider.dispatchEvent(new Event('input', { bubbles: true }));
    });
    expect(opacity()).toBe('41%');
    await act(async () => root.render(null));
    expect(opacity()).toBe('');
    await mount();
    expect(opacity()).toBe('41%');
  });

  it('saves empty folders and subfolders without moving the current note', async () => {
    await saveNote(note('existing'));
    await mount();
    for (const label of ['New folder', 'New folder in New Folder']) {
      await act(async () => container.querySelector<HTMLButtonElement>(`[aria-label="${label}"]`)!.click());
      await act(async () => button('Create Folder').click());
    }
    const folders = [...container.querySelectorAll<HTMLElement>('[data-folder="true"]')];
    expect(folders).toHaveLength(2);
    await act(async () => { await new Promise(resolve => setTimeout(resolve, 200)); });
    const [parent, child] = await Promise.all(folders.map(el => getNoteById(el.dataset.noteDropId!)));
    expect(parent?.isFolder).toBe(true);
    expect(child?.parentId).toBe(parent?.id);
    expect((await getNoteById('existing'))?.parentId).toBeUndefined();
  });

  it('targets the selected row for tags and export and keeps sync in settings', async () => {
    await saveNote(note('first'));
    await saveNote(note('second'));
    await mount();
    expect(container.querySelector('.notes-list-actions, [aria-label="Cross-device sync"]')).toBeNull();
    const id = container.querySelector('[aria-current="true"]')?.textContent === 'first' ? 'second' : 'first';
    const click = (label: string) => act(async () => container.querySelector<HTMLButtonElement>(`[aria-label="${label}"]`)!.click());
    await click(`Actions for ${id}`);
    await click('Edit tags');
    const input = container.querySelector<HTMLInputElement>('[aria-label="New tag"]')!;
    await act(async () => {
      Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(input, 'research');
      input.dispatchEvent(new Event('input', { bubbles: true }));
    });
    await click('Add tag');
    vi.stubGlobal('URL', class extends URL {
      static createObjectURL = () => 'blob:test';
      static revokeObjectURL = () => {};
    });
    const download = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {});
    try {
      await click('Export note');
      expect((download.mock.contexts[0] as HTMLAnchorElement).download).toBe(`${id}.md`);
    } finally {
      download.mockRestore();
    }
    await act(async () => { await new Promise(resolve => setTimeout(resolve, 200)); });
    expect((await getNoteById(id))?.tags).toEqual(['research']);
    await click('Open settings');
    expect(container.textContent).toContain('Cross-device sync');
  });

  it('persists rapid changes to two different notes', async () => {
    await saveNote(note('first'));
    await saveNote(note('second'));
    await mount();

    const toggles = [...container.querySelectorAll<HTMLButtonElement>('[aria-label^="Actions for "]')];
    expect(toggles).toHaveLength(2);
    for (const toggle of toggles) {
      await act(async () => toggle.click());
      await act(async () => container.querySelector<HTMLButtonElement>('[title="Pin to top"]')?.click());
    }
    await act(async () => { await new Promise((resolve) => setTimeout(resolve, 200)); });

    expect((await getNoteById('first'))?.pinned).toBe(true);
    expect((await getNoteById('second'))?.pinned).toBe(true);
  });

  it('closes the tablet drawer when creating a note and focuses its title', async () => {
    vi.stubGlobal('innerWidth', 820);
    await saveNote(note('existing'));
    await mount();

    const notesToggle = container.querySelector<HTMLButtonElement>('main [aria-controls="notes-sidebar"]')!;
    const main = container.querySelector('main')!;
    expect(notesToggle.getAttribute('aria-expanded')).toBe('false');
    await act(async () => notesToggle.click());
    expect(main.hasAttribute('inert')).toBe(true);
    await act(async () => button('New note').click());
    expect(notesToggle.getAttribute('aria-expanded')).toBe('false');
    expect(main.hasAttribute('inert')).toBe(false);
    expect(document.activeElement).toBe(main.querySelector('[aria-label="Note title"]'));
  });

  it('persists a remote vault deletion and keeps an unrelated edit made during sync', async () => {
    await saveNote(note('vault-deleted'));
    await saveNote(note('keep-edit'));
    await saveSettings({ syncVaultKey: 'fixture-vault' });
    let reply!: (value: Response) => void;
    const syncResponse = new Promise<Response>((resolve) => { reply = resolve; });
    vi.mocked(fetch).mockImplementation(async (input) => {
      const url = String(input);
      if (url === '/api/auth/get-session') return Response.json(null);
      if (url === '/api/auth-config') return Response.json({ available: true });
      if (url === '/api/sync/vault/fixture-vault') return syncResponse;
      return Response.json({}, { status: 404 });
    });
    await mount();
    expect(container.textContent).toContain('vault-deleted');
    const heading = [...container.querySelectorAll('h3')].find((el) => el.textContent === 'keep-edit');
    const row = heading?.closest<HTMLElement>('[data-note-drop-id]');
    expect(row?.querySelector('[title="Pin to top"]')).toBeNull();
    const toggle = row?.querySelector<HTMLButtonElement>('[aria-label="Actions for keep-edit"]');
    expect(toggle?.getAttribute('aria-expanded')).toBe('false');
    await act(async () => toggle?.click());
    expect(toggle?.getAttribute('aria-expanded')).toBe('true');
    await act(async () => {
      toggle?.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true }));
    });
    expect(toggle?.getAttribute('aria-expanded')).toBe('false');
    expect(document.activeElement).toBe(toggle);
    await act(async () => toggle?.click());
    const pin = row?.querySelector<HTMLButtonElement>('[title="Pin to top"]');
    expect(pin).toBeDefined();
    await act(async () => pin?.click());
    await act(async () => {
      reply(Response.json({ notes: [note('keep-edit')], deletedNoteIds: ['vault-deleted'] }));
      await syncResponse;
    });

    expect(container.textContent).not.toContain('vault-deleted');
    expect(await getNoteById('vault-deleted')).toBeUndefined();
    expect((await getNoteById('keep-edit'))?.pinned).toBe(true);
  });

  it('opens cached account notes only by choice and resumes sync for the verified owner', async () => {
    await saveNote(note('device-notebook'));
    setStorageNamespace(accountUser.id);
    await saveNote(note('cached-account-note'));
    setStorageNamespace(null);
    rememberOfflineAccount(accountUser.id);
    let user: typeof accountUser | undefined;
    vi.mocked(fetch).mockImplementation(async (input) => {
      const url = String(input);
      if (url === '/api/auth/get-session') {
        return user ? Response.json({ user }) : Response.json({}, { status: 503 });
      }
      if (url === '/api/auth-config') return Response.json({ available: true });
      if (url === '/api/notes') return Response.json({ notes: [] });
      if (url.startsWith('/api/notes/watch')) return Response.json({}, { status: 404 });
      if (url.startsWith('/api/notes/')) return Response.json({ ok: true });
      return Response.json({}, { status: 404 });
    });

    await mount();
    expect(container.textContent).not.toContain('cached-account-note');
    await act(async () => button('Open cached account notes').click());
    expect(container.textContent).toContain('cached-account-note');
    expect(container.textContent).not.toContain('device-notebook');
    expect(vi.mocked(fetch).mock.calls.some(([url]) => String(url).startsWith('/api/notes'))).toBe(false);

    user = { ...accountUser, id: 'different-account' };
    await act(async () => { window.dispatchEvent(new Event('online')); });
    expect(container.textContent).toContain('Sync is paused');
    expect(vi.mocked(fetch).mock.calls.some(([url]) => String(url).startsWith('/api/notes'))).toBe(false);

    user = accountUser;
    await act(async () => { window.dispatchEvent(new Event('online')); });
    expect(container.textContent).not.toContain('Sync is paused');
    expect(fetch).toHaveBeenCalledWith('/api/notes', expect.objectContaining({
      headers: expect.objectContaining({ 'X-Aura-Account': accountUser.id })
    }));
  });

  it('clears cached access when the server confirms sign-out', async () => {
    rememberOfflineAccount(accountUser.id);
    await saveNote(note('device-notebook'));
    await mount();
    expect(container.textContent).toContain('device-notebook');
    expect(readOfflineAccountId()).toBeNull();
  });

  it('forms named folders on drag-and-drop, opens nested columns, shows note counts, and promotes children on delete', async () => {
    await saveNote(note('note-a', 'Note A'));
    await saveNote(note('note-b', 'Note B'));
    await saveNote(note('note-c', 'Note C'));
    await mount();

    const makeTransfer = () => {
      const store = new Map<string, string>();
      return {
        effectAllowed: 'move',
        dropEffect: 'move',
        setData: (k: string, v: string) => { store.set(k, v); },
        getData: (k: string) => store.get(k) ?? '',
      };
    };
    const fireDrag = (el: Element, type: string, dataTransfer: ReturnType<typeof makeTransfer>) => {
      const event = new Event(type, { bubbles: true, cancelable: true });
      Object.defineProperty(event, 'dataTransfer', { value: dataTransfer });
      act(() => { el.dispatchEvent(event); });
    };
    const setInputValue = (input: HTMLInputElement, value: string) => {
      const setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value')!.set!;
      setter.call(input, value);
      input.dispatchEvent(new Event('input', { bubbles: true }));
    };

    const row = (id: string) => container.querySelector<HTMLElement>(`[data-note-drop-id="${id}"]`)!;

    // 1. Dragging Note A onto Note B opens the Create folder popup.
    const t1 = makeTransfer();
    fireDrag(row('note-a'), 'dragstart', t1);
    fireDrag(row('note-b'), 'dragover', t1);
    fireDrag(row('note-b'), 'drop', t1);
    fireDrag(row('note-a'), 'dragend', t1);

    const folderInput = container.querySelector<HTMLInputElement>('input[aria-label="Folder name"]');
    expect(folderInput).toBeTruthy();
    await act(async () => {
      setInputValue(folderInput!, 'Work');
      folderInput!.form!.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }));
    });
    await act(async () => { await new Promise((resolve) => setTimeout(resolve, 200)); });

    const workFolderEl = container.querySelector<HTMLElement>('[data-folder="true"]')!;
    expect(workFolderEl).toBeTruthy();
    const workId = workFolderEl.dataset.noteDropId!;
    expect((await getNoteById(workId))?.isFolder).toBe(true);
    expect((await getNoteById(workId))?.title).toBe('Work');
    expect((await getNoteById('note-a'))?.parentId).toBe(workId);
    expect((await getNoteById('note-b'))?.parentId).toBe(workId);
    expect(workFolderEl.querySelector('.folder-count-badge')?.textContent).toBe('2');

    // Second column opened automatically on the right with Note A and Note B inside.
    const col1 = container.querySelector<HTMLElement>(`[data-column-index="1"][data-column-parent-id="${workId}"]`)!;
    expect(col1).toBeTruthy();
    expect(col1.querySelector('[data-note-drop-id="note-a"]')).toBeTruthy();
    expect(col1.querySelector('[data-note-drop-id="note-b"]')).toBeTruthy();

    // 2. Dragging Note C onto the Work folder adds it directly without opening a popup.
    const t2 = makeTransfer();
    fireDrag(row('note-c'), 'dragstart', t2);
    fireDrag(row(workId), 'dragover', t2);
    fireDrag(row(workId), 'drop', t2);
    fireDrag(row('note-c'), 'dragend', t2);
    await act(async () => { await new Promise((resolve) => setTimeout(resolve, 200)); });

    expect(container.querySelector('input[aria-label="Folder name"]')).toBeNull();
    expect((await getNoteById('note-c'))?.parentId).toBe(workId);
    expect(row(workId).querySelector('.folder-count-badge')?.textContent).toBe('3');

    // 3. Dragging Note A onto Note B inside Work creates a nested subfolder "Q4" and opens column 3.
    const t3 = makeTransfer();
    fireDrag(col1.querySelector('[data-note-drop-id="note-a"]')!, 'dragstart', t3);
    fireDrag(col1.querySelector('[data-note-drop-id="note-b"]')!, 'dragover', t3);
    fireDrag(col1.querySelector('[data-note-drop-id="note-b"]')!, 'drop', t3);
    fireDrag(col1.querySelector('[data-note-drop-id="note-a"]')!, 'dragend', t3);

    const subInput = container.querySelector<HTMLInputElement>('input[aria-label="Folder name"]')!;
    expect(subInput).toBeTruthy();
    await act(async () => {
      setInputValue(subInput, 'Q4');
      subInput.form!.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }));
    });
    await act(async () => { await new Promise((resolve) => setTimeout(resolve, 200)); });

    const q4El = col1.querySelector<HTMLElement>('[data-folder="true"]')!;
    const q4Id = q4El.dataset.noteDropId!;
    expect((await getNoteById(q4Id))?.parentId).toBe(workId);
    expect(q4El.querySelector('.folder-count-badge')?.textContent).toBe('2');
    expect(row(workId).querySelector('.folder-count-badge')?.textContent).toBe('3');

    const col2 = container.querySelector<HTMLElement>(`[data-column-index="2"][data-column-parent-id="${q4Id}"]`)!;
    expect(col2).toBeTruthy();
    expect(col2.querySelector('[data-note-drop-id="note-a"]')).toBeTruthy();

    // 4. Dragging Note C to the root drop zone moves it back to top level.
    const t4 = makeTransfer();
    fireDrag(row('note-c'), 'dragstart', t4);
    const rootZone = container.querySelector<HTMLElement>('[data-root-drop-zone="true"]')!;
    expect(rootZone).toBeTruthy();
    fireDrag(rootZone, 'dragover', t4);
    fireDrag(rootZone, 'drop', t4);
    await act(async () => { await new Promise((resolve) => setTimeout(resolve, 200)); });
    expect((await getNoteById('note-c'))?.parentId).toBeUndefined();
    expect(row(workId).querySelector('.folder-count-badge')?.textContent).toBe('2');

    // 5. Deleting folder Q4 promotes its children to Work without losing them.
    vi.stubGlobal('confirm', () => true);
    expect(q4El.querySelector('[aria-label="Delete folder"]')).toBeNull();
    await act(async () => {
      q4El.querySelector<HTMLButtonElement>('[aria-label="Actions for Q4"]')!.click();
    });
    expect(q4El.querySelector('[aria-label="Rename folder Q4"]')).toBeTruthy();
    await act(async () => {
      q4El.querySelector<HTMLButtonElement>('[aria-label="Delete folder"]')!.click();
    });
    await act(async () => { await new Promise((resolve) => setTimeout(resolve, 200)); });
    expect(await getNoteById(q4Id)).toBeUndefined();
    expect((await getNoteById('note-a'))?.parentId).toBe(workId);
    expect((await getNoteById('note-b'))?.parentId).toBe(workId);
  });

  it('uses custom pointer drag on long press without native draggable, portals ghost to body, and drops cleanly', async () => {
    vi.stubGlobal('innerWidth', 1280);
    vi.stubGlobal('matchMedia', (query: string) => ({
      matches: query === '(pointer: coarse)' || query === '(any-pointer: coarse)',
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
    }));
    await saveNote(note('note-a', 'Note A'));
    await saveNote(note('note-b', 'Note B'));
    await mount();

    await act(async () => button('Notes').click());

    const row = (id: string) => container.querySelector<HTMLElement>(`[data-note-drop-id="${id}"]`)!;
    expect(row('note-a').draggable).toBe(false);
    expect(row('note-b').draggable).toBe(false);

    const originalElementsFromPoint = document.elementsFromPoint;
    let pointTargets: Element[] = [row('note-b')];
    Object.defineProperty(document, 'elementsFromPoint', {
      configurable: true,
      value: vi.fn(() => pointTargets),
    });

    const firePointer = (target: EventTarget, type: string, x: number, y: number) => {
      const event = new Event(type, { bubbles: true, cancelable: true }) as PointerEvent;
      Object.defineProperties(event, {
        clientX: { value: x },
        clientY: { value: y },
        pointerId: { value: 7 },
        pointerType: { value: 'touch' },
        isPrimary: { value: true },
      });
      act(() => { target.dispatchEvent(event); });
      return event;
    };

    try {
      // 1. Long-press on Note A activates custom ghost portaled to document.body.
      firePointer(row('note-a'), 'pointerdown', 40, 40);
      await act(async () => { await new Promise((resolve) => setTimeout(resolve, 420)); });

      const ghost = document.body.querySelector<HTMLElement>('.note-drag-ghost');
      expect(ghost).toBeTruthy();
      expect(ghost?.textContent).toBe('Note A');
      expect(container.querySelector('#notes-sidebar .note-drag-ghost')).toBeNull();
      expect(row('note-a').dataset.dragging).toBe('true');

      // Native dragstart and touchmove scrolling are blocked during the touch drag.
      const dragStart = new Event('dragstart', { bubbles: true, cancelable: true });
      act(() => { row('note-a').dispatchEvent(dragStart); });
      expect(dragStart.defaultPrevented).toBe(true);

      const touchMove = new Event('touchmove', { bubbles: true, cancelable: true });
      act(() => { row('note-a').dispatchEvent(touchMove); });
      expect(touchMove.defaultPrevented).toBe(true);

      // 2. Dragging over Note B highlights it, then moving off to empty space cancels the drop.
      pointTargets = [row('note-b')];
      firePointer(window, 'pointermove', 40, 140);
      expect(row('note-b').dataset.dropTarget).toBe('true');

      pointTargets = [];
      firePointer(window, 'pointerup', 400, 400);
      expect(container.querySelector('input[aria-label="Folder name"]')).toBeNull();
      expect(document.body.querySelector('.note-drag-ghost')).toBeNull();

      // 3. Long-press again, drag onto Note B, and release opens Create folder dialog.
      pointTargets = [row('note-b')];
      firePointer(row('note-a'), 'pointerdown', 40, 40);
      await act(async () => { await new Promise((resolve) => setTimeout(resolve, 420)); });
      firePointer(window, 'pointermove', 40, 140);
      expect(row('note-b').dataset.dropTarget).toBe('true');
      firePointer(window, 'pointerup', 40, 140);

      expect(container.querySelector('input[aria-label="Folder name"]')).toBeTruthy();
      expect(document.body.querySelector('.note-drag-ghost')).toBeNull();

      // 4. Synthetic click right after drop does not activate the row button.
      const clickAfterDrop = new MouseEvent('click', { bubbles: true, cancelable: true });
      act(() => { row('note-a').querySelector('button')!.dispatchEvent(clickAfterDrop); });
      expect(clickAfterDrop.defaultPrevented).toBe(true);
    } finally {
      Object.defineProperty(document, 'elementsFromPoint', {
        configurable: true,
        value: originalElementsFromPoint,
      });
    }
  });
});
