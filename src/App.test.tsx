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

  it('persists rapid changes to two different notes', async () => {
    await saveNote(note('first'));
    await saveNote(note('second'));
    await mount();

    const pins = [...container.querySelectorAll<HTMLButtonElement>('[title="Pin to top"]')];
    expect(pins).toHaveLength(2);
    await act(async () => {
      for (const pin of pins) pin.click();
      await new Promise((resolve) => setTimeout(resolve, 200));
    });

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
    const pin = heading?.parentElement?.querySelector<HTMLButtonElement>('[title="Pin to top"]');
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

  it('nests notes via drag-and-drop, unnests to root, and promotes children when deleting a parent', async () => {
    await saveNote(note('parent', 'Parent Note'));
    await saveNote(note('child', 'Child Note'));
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

    const parentRow = () => container.querySelector<HTMLElement>('[data-note-drop-id="parent"]')!;
    const childRow = () => container.querySelector<HTMLElement>('[data-note-drop-id="child"]')!;

    const transfer = makeTransfer();
    fireDrag(childRow(), 'dragstart', transfer);
    fireDrag(parentRow(), 'dragover', transfer);
    fireDrag(parentRow(), 'drop', transfer);
    fireDrag(childRow(), 'dragend', transfer);

    await act(async () => { await new Promise((resolve) => setTimeout(resolve, 200)); });
    expect((await getNoteById('child'))?.parentId).toBe('parent');
    expect(container.querySelector('[aria-label="Collapse sub-notes of Parent Note"]')).toBeTruthy();

    // Unnest via the top-level drop zone.
    const unnestTransfer = makeTransfer();
    fireDrag(childRow(), 'dragstart', unnestTransfer);
    const rootZone = container.querySelector<HTMLElement>('[data-root-drop-zone="true"]')!;
    expect(rootZone).toBeTruthy();
    fireDrag(rootZone, 'dragover', unnestTransfer);
    fireDrag(rootZone, 'drop', unnestTransfer);
    await act(async () => { await new Promise((resolve) => setTimeout(resolve, 200)); });
    expect((await getNoteById('child'))?.parentId).toBeUndefined();

    // Re-nest via the accessible Parent note select, then delete parent and confirm child survives at top level.
    await act(async () => {
      childRow().querySelector<HTMLButtonElement>('h3 button')!.click();
    });
    const details = container.querySelector<HTMLDetailsElement>('.notes-list-actions')!;
    details.open = true;
    const select = details.querySelector<HTMLSelectElement>('select[aria-label="Parent note"]')!;
    await act(async () => {
      select.value = 'parent';
      select.dispatchEvent(new Event('change', { bubbles: true }));
    });
    await act(async () => { await new Promise((resolve) => setTimeout(resolve, 200)); });
    expect((await getNoteById('child'))?.parentId).toBe('parent');

    vi.stubGlobal('confirm', () => true);
    await act(async () => {
      parentRow().querySelector<HTMLButtonElement>('[aria-label="Delete note"]')!.click();
    });
    await act(async () => { await new Promise((resolve) => setTimeout(resolve, 200)); });
    expect(await getNoteById('parent')).toBeUndefined();
    expect(await getNoteById('child')).toBeDefined();
    expect((await getNoteById('child'))?.parentId).toBeUndefined();
  });
});
