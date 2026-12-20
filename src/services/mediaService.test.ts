// @vitest-environment jsdom
import { beforeEach, afterEach, describe, expect, it, vi } from 'vitest';
import type { Note } from '../types/note';
import {
  __resetMediaForTests,
  ensureNoteMediaUploaded,
  extractNoteMediaIds,
  getLocalMedia,
  getMediaObjectUrl,
  saveLocalMedia,
  setMediaNamespace,
} from './mediaService';
import { sanitizeNoteHtml } from '../utils/noteHtml';
import { parseNoteData } from '../utils/noteData';

const makeNote = (overrides: Partial<Note> = {}): Note => ({
  id: 'note-1',
  title: 'Media Note',
  content: '',
  inkStrokes: [],
  tags: [],
  color: '#3b82f6',
  createdAt: 1000,
  updatedAt: 2000,
  ...overrides,
});

describe('mediaService', () => {
  beforeEach(() => {
    __resetMediaForTests();
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('deduplicates identical blobs by content hash in local storage', async () => {
    const bytes = new Uint8Array([1, 2, 3, 4, 5, 6]);
    const a = await saveLocalMedia(new Blob([bytes], { type: 'image/png' }));
    const b = await saveLocalMedia(new Blob([bytes], { type: 'image/png' }));

    expect(a.id).toBe(b.id);
    expect(a.url).toBe(`/api/media/${a.id}`);
    const loaded = await getLocalMedia(a.id);
    expect(loaded).not.toBeNull();
    expect(loaded?.size).toBe(6);
  });

  it('extracts media IDs from primary content, pdfImage, and extraPages', () => {
    const id1 = '11111111111111111111111111111111';
    const id2 = '22222222222222222222222222222222';
    const id3 = '33333333333333333333333333333333';
    const note = makeNote({
      content: `<img src="/api/media/${id1}" alt="a.png"><a href="/api/media/${id2}" download="x.pdf">x.pdf</a>`,
      pdfImage: `/api/media/${id3}`,
      extraPages: [
        {
          id: 'p2',
          content: `<img src="/api/media/${id1}" alt="dup.png">`,
          inkStrokes: [],
        },
      ],
    });

    expect(extractNoteMediaIds(note).sort()).toEqual([id1, id2, id3]);
  });

  it('uploads referenced local blobs as raw binary and skips on subsequent syncs', async () => {
    setMediaNamespace('user-1');
    const saved = await saveLocalMedia(new Blob([new Uint8Array([9, 8, 7, 6])], { type: 'image/webp' }));
    const calls: { method: string; url: string; contentType: string | null }[] = [];

    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
        const method = (init?.method || 'GET').toUpperCase();
        const headers = new Headers(init?.headers);
        calls.push({ method, url: String(input), contentType: headers.get('content-type') });
        if (method === 'HEAD') return new Response(null, { status: 404 });
        if (method === 'PUT') return new Response(JSON.stringify({ id: saved.id }), { status: 200 });
        return new Response(null, { status: 404 });
      })
    );

    const note = makeNote({ content: `<img src="${saved.url}" data-media-id="${saved.id}">` });
    await ensureNoteMediaUploaded(note);
    await ensureNoteMediaUploaded(note);

    expect(calls).toEqual([
      { method: 'HEAD', url: saved.url, contentType: null },
      { method: 'PUT', url: saved.url, contentType: 'image/webp' },
    ]);
  });

  it('downloads remote-only media and caches it locally', async () => {
    setMediaNamespace('user-2');
    const remoteId = 'abcdef0123456789abcdef0123456789';
    const remoteBytes = new Uint8Array([42, 43, 44]);
    const fetchMock = vi.fn(async () => new Response(remoteBytes, {
      status: 200,
      headers: { 'Content-Type': 'image/jpeg' },
    }));
    vi.stubGlobal('fetch', fetchMock);

    const url = await getMediaObjectUrl(remoteId);
    expect(url).toBeTruthy();
    expect(fetchMock).toHaveBeenCalledTimes(1);

    const cached = await getLocalMedia(remoteId);
    expect(cached?.size).toBe(3);
  });
});

describe('media HTML sanitization and noteData validation', () => {
  const MEDIA_ID = '9f86d081884c7d659a2feaa0c55ad015';

  it('normalizes live blob URLs with valid data-media-id back to /api/media/:id and strips bare blob URLs', () => {
    const html = [
      `<img src="blob:https://notes.example/1234" data-media-id="${MEDIA_ID}" alt="photo.png">`,
      `<a href="blob:https://notes.example/5678" data-media-id="${MEDIA_ID}" download="doc.pdf">doc.pdf</a>`,
      `<img src="blob:https://notes.example/bad" alt="untracked.png">`,
    ].join('');

    const sanitized = sanitizeNoteHtml(html);
    const doc = new DOMParser().parseFromString(sanitized, 'text/html');
    const imgs = doc.querySelectorAll('img');
    expect(imgs).toHaveLength(1);
    expect(imgs[0].getAttribute('src')).toBe(`/api/media/${MEDIA_ID}`);
    expect(doc.querySelector('a')?.getAttribute('href')).toBe(`/api/media/${MEDIA_ID}`);
  });

  it('accepts /api/media/:id in pdfImage while rejecting external URLs', () => {
    const valid = parseNoteData(makeNote({ pdfImage: `/api/media/${MEDIA_ID}` }));
    expect(valid?.pdfImage).toBe(`/api/media/${MEDIA_ID}`);
    expect(parseNoteData(makeNote({ pdfImage: 'https://evil.example/page.jpg' }))).toBeNull();
  });
});
