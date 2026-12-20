import { createStore, get, set } from 'idb-keyval';
import type { Note } from '../types/note';

/**
 * Binary media storage for pictures, PDF attachments, and PDF page backgrounds.
 *
 * Media blobs are stored locally in IndexedDB (keyed by content hash) and
 * synced as raw binary objects to `/api/media/:id` (Cloudflare R2), keeping
 * note JSON payloads tiny and avoiding base64 bloat or Worker memory limits.
 */

export const MEDIA_URL_PREFIX = '/api/media/';
export const MEDIA_ID_PATTERN = /^[A-Za-z0-9_-]{16,64}$/;
export const MEDIA_URL_PATTERN = /^\/api\/media\/([A-Za-z0-9_-]{16,64})$/;
const MEDIA_URL_GLOBAL = /\/api\/media\/([A-Za-z0-9_-]{16,64})/g;

const ANON_MEDIA_DB = 'aura-notes-media';

interface StoredMediaRecord {
  blob: Blob;
  type: string;
  size: number;
}

let mediaStore = createStore(ANON_MEDIA_DB, 'media');
let namespaceUserId: string | null = null;

const memoryMedia = new Map<string, Map<string, StoredMediaRecord>>();
const objectUrlCache = new Map<string, string>();
const uploadedByNamespace = new Map<string, Set<string>>();
const pendingDownloads = new Map<string, Promise<string | null>>();

function hasIndexedDB(): boolean {
  return typeof window !== 'undefined' && typeof indexedDB !== 'undefined';
}

function namespaceKey(): string {
  return namespaceUserId ? `user:${namespaceUserId}` : 'anonymous';
}

function hashString(value: string): string {
  let hash = 0;
  for (let i = 0; i < value.length; i += 1) {
    hash = (hash * 31 + value.charCodeAt(i)) | 0;
  }
  return (hash >>> 0).toString(36);
}

function memoryBucket(): Map<string, StoredMediaRecord> {
  const key = namespaceKey();
  let bucket = memoryMedia.get(key);
  if (!bucket) {
    bucket = new Map();
    memoryMedia.set(key, bucket);
  }
  return bucket;
}

function uploadedSet(): Set<string> {
  const key = namespaceKey();
  let setForUser = uploadedByNamespace.get(key);
  if (!setForUser) {
    setForUser = new Set();
    uploadedByNamespace.set(key, setForUser);
  }
  return setForUser;
}

export function mediaUrlFor(id: string): string {
  return `${MEDIA_URL_PREFIX}${id}`;
}

export function extractMediaId(url: string | null | undefined): string | null {
  if (!url) return null;
  const match = MEDIA_URL_PATTERN.exec(url.trim());
  return match ? match[1] : null;
}

export function isMediaUrl(url: string | null | undefined): boolean {
  return extractMediaId(url) !== null;
}

/**
 * Aligns the local media IndexedDB store with the active storage namespace
 * (signed-out device namespace vs. signed-in account namespace).
 */
export function setMediaNamespace(userId: string | null): void {
  const next = typeof userId === 'string' && userId.trim() ? userId.trim() : null;
  if (next === namespaceUserId) return;
  namespaceUserId = next;

  if (!next) {
    mediaStore = createStore(ANON_MEDIA_DB, 'media');
    return;
  }

  const safeId = next.replace(/[^A-Za-z0-9_-]/g, '_').slice(0, 80);
  const tag = `${safeId}-${hashString(next)}`;
  mediaStore = createStore(`aura-notes-user-${tag}-media`, 'media');
}

export function __resetMediaForTests(): void {
  if (typeof URL !== 'undefined' && typeof URL.revokeObjectURL === 'function') {
    for (const url of objectUrlCache.values()) {
      try {
        URL.revokeObjectURL(url);
      } catch {
        // Ignore in test environments.
      }
    }
  }
  objectUrlCache.clear();
  memoryMedia.clear();
  uploadedByNamespace.clear();
  pendingDownloads.clear();
  namespaceUserId = null;
  mediaStore = createStore(ANON_MEDIA_DB, 'media');
}

async function readBlobBytes(blob: Blob): Promise<ArrayBuffer> {
  if (typeof blob.arrayBuffer === 'function') {
    return blob.arrayBuffer();
  }
  return new Promise<ArrayBuffer>((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(reader.result as ArrayBuffer);
    reader.onerror = () => reject(reader.error ?? new Error('Could not read media bytes.'));
    reader.readAsArrayBuffer(blob);
  });
}

function bytesToHex(bytes: Uint8Array, maxBytes = 16): string {
  const len = Math.min(bytes.length, maxBytes);
  let out = '';
  for (let i = 0; i < len; i += 1) {
    out += bytes[i].toString(16).padStart(2, '0');
  }
  return out;
}

function fallbackHashHex(bytes: Uint8Array): string {
  let h1 = 0x811c9dc5;
  let h2 = 0x9e3779b9;
  let h3 = 0x85ebca6b;
  let h4 = 0xc2b2ae35;
  for (let i = 0; i < bytes.length; i += 1) {
    const b = bytes[i];
    h1 = Math.imul(h1 ^ b, 0x01000193) >>> 0;
    h2 = Math.imul(h2 ^ (b + i), 0x85ebca6b) >>> 0;
    h3 = Math.imul(h3 ^ (b ^ (i & 0xff)), 0xc2b2ae35) >>> 0;
    h4 = Math.imul(h4 ^ ((b << 3) | (b >>> 5)), 0x27d4eb2f) >>> 0;
  }
  return [h1, h2, h3, h4].map((v) => v.toString(16).padStart(8, '0')).join('');
}

export async function computeMediaId(blob: Blob): Promise<string> {
  const buffer = await readBlobBytes(blob);
  if (typeof crypto !== 'undefined' && crypto.subtle && typeof crypto.subtle.digest === 'function') {
    try {
      const digest = await crypto.subtle.digest('SHA-256', buffer);
      return bytesToHex(new Uint8Array(digest), 16);
    } catch {
      // Fall through to deterministic JS hash when SubtleCrypto is unavailable.
    }
  }
  return fallbackHashHex(new Uint8Array(buffer));
}

function cacheObjectUrl(id: string, blob: Blob): string {
  const cacheKey = `${namespaceKey()}::${id}`;
  const existing = objectUrlCache.get(cacheKey);
  if (existing) return existing;
  if (typeof URL !== 'undefined' && typeof URL.createObjectURL === 'function') {
    const url = URL.createObjectURL(blob);
    objectUrlCache.set(cacheKey, url);
    return url;
  }
  return mediaUrlFor(id);
}

/**
 * Stores a binary media Blob in the local IndexedDB media store (deduplicated
 * by content hash) and returns its canonical `/api/media/:id` URL along with
 * an immediate `blob:` URL for rendering offline or signed-out.
 */
export async function saveLocalMedia(
  blob: Blob
): Promise<{ id: string; url: string; objectUrl: string }> {
  const id = await computeMediaId(blob);
  const record: StoredMediaRecord = {
    blob,
    type: blob.type || 'application/octet-stream',
    size: blob.size,
  };

  if (hasIndexedDB()) {
    try {
      const existing = await get<StoredMediaRecord>(id, mediaStore);
      if (!existing) {
        await set(id, record, mediaStore);
      }
    } catch {
      memoryBucket().set(id, record);
    }
  } else {
    if (!memoryBucket().has(id)) {
      memoryBucket().set(id, record);
    }
  }

  return {
    id,
    url: mediaUrlFor(id),
    objectUrl: cacheObjectUrl(id, blob),
  };
}

export async function getLocalMedia(id: string): Promise<Blob | null> {
  if (!MEDIA_ID_PATTERN.test(id)) return null;

  const mem = memoryBucket().get(id);
  if (mem?.blob) return mem.blob;

  if (hasIndexedDB()) {
    try {
      const record = await get<StoredMediaRecord | Blob>(id, mediaStore);
      if (!record) return null;
      return record instanceof Blob ? record : record.blob ?? null;
    } catch {
      return null;
    }
  }
  return null;
}

/**
 * Resolves a media ID to a renderable `blob:` URL: checks in-memory cache,
 * then local IndexedDB, and finally downloads from `/api/media/:id` (caching
 * the result in IndexedDB for future offline access).
 */
export async function getMediaObjectUrl(id: string): Promise<string | null> {
  if (!MEDIA_ID_PATTERN.test(id)) return null;

  const cacheKey = `${namespaceKey()}::${id}`;
  const cached = objectUrlCache.get(cacheKey);
  if (cached) return cached;

  const localBlob = await getLocalMedia(id);
  if (localBlob) {
    return cacheObjectUrl(id, localBlob);
  }

  if (typeof fetch !== 'function') return null;
  if (typeof navigator !== 'undefined' && navigator.onLine === false) return null;

  const inflight = pendingDownloads.get(cacheKey);
  if (inflight) return inflight;

  const owner = namespaceUserId;
  const task = (async () => {
    try {
      const response = await fetch(mediaUrlFor(id), {
        credentials: 'same-origin',
        headers: owner ? { 'X-Aura-Account': owner } : undefined,
      });
      if (!response.ok) return null;
      const blob = await response.blob();
      if (!blob.size) return null;
      const record: StoredMediaRecord = {
        blob,
        type: blob.type || response.headers.get('content-type') || 'application/octet-stream',
        size: blob.size,
      };
      if (hasIndexedDB()) {
        try {
          await set(id, record, mediaStore);
        } catch {
          memoryBucket().set(id, record);
        }
      } else {
        memoryBucket().set(id, record);
      }
      uploadedSet().add(id);
      return cacheObjectUrl(id, blob);
    } catch {
      return null;
    } finally {
      pendingDownloads.delete(cacheKey);
    }
  })();

  pendingDownloads.set(cacheKey, task);
  return task;
}

/**
 * Uploads one local media Blob to `/api/media/:id` as raw binary (no base64,
 * no JSON wrapper). Skips if already uploaded in this session or already
 * present on the server.
 */
export async function uploadMediaBlob(id: string, blob: Blob): Promise<void> {
  if (!MEDIA_ID_PATTERN.test(id)) return;
  const uploaded = uploadedSet();
  if (uploaded.has(id)) return;

  const owner = namespaceUserId;
  const baseHeaders: Record<string, string> = owner ? { 'X-Aura-Account': owner } : {};

  // Fast existence check so we avoid re-uploading large blobs across reloads.
  try {
    const head = await fetch(mediaUrlFor(id), {
      method: 'HEAD',
      credentials: 'same-origin',
      headers: baseHeaders,
    });
    if (head.ok) {
      uploaded.add(id);
      return;
    }
  } catch {
    // Fall through to PUT (or let PUT report the network error).
  }

  const response = await fetch(mediaUrlFor(id), {
    method: 'PUT',
    credentials: 'same-origin',
    headers: {
      ...baseHeaders,
      'Content-Type': blob.type || 'application/octet-stream',
    },
    body: blob,
  });

  if (!response.ok) {
    let message = `Media upload failed (HTTP ${response.status})`;
    try {
      const body = (await response.json()) as { error?: string };
      if (body?.error) message = body.error;
    } catch {
      // Ignore non-JSON error body.
    }
    throw new Error(message);
  }

  uploaded.add(id);
}

/**
 * Best-effort background upload when signed in and online; if offline or
 * signed out, the blob stays safely in IndexedDB and will be uploaded during
 * the next account sync.
 */
export function uploadMediaInBackground(id: string, blob: Blob): void {
  if (!namespaceUserId) return;
  if (typeof navigator !== 'undefined' && navigator.onLine === false) return;
  if (typeof fetch !== 'function') return;
  void uploadMediaBlob(id, blob).catch(() => undefined);
}

function collectMediaIdsFromText(text: string | undefined, target: Set<string>): void {
  if (!text || !text.includes(MEDIA_URL_PREFIX)) return;
  MEDIA_URL_GLOBAL.lastIndex = 0;
  let match: RegExpExecArray | null;
  while ((match = MEDIA_URL_GLOBAL.exec(text)) !== null) {
    target.add(match[1]);
  }
}

/**
 * Extracts all unique `/api/media/:id` references from a note's primary page
 * and any extra pages (HTML content + PDF page backgrounds).
 */
export function extractNoteMediaIds(note: Note): string[] {
  const ids = new Set<string>();
  collectMediaIdsFromText(note.content, ids);
  const primaryPdfId = extractMediaId(note.pdfImage);
  if (primaryPdfId) ids.add(primaryPdfId);
  if (Array.isArray(note.extraPages)) {
    for (const page of note.extraPages) {
      collectMediaIdsFromText(page.content, ids);
      const pagePdfId = extractMediaId(page.pdfImage);
      if (pagePdfId) ids.add(pagePdfId);
    }
  }
  return Array.from(ids);
}

/**
 * Ensures every local media blob referenced by `note` has been uploaded to R2
 * before the note JSON itself is pushed to `/api/notes/:id`.
 */
export async function ensureNoteMediaUploaded(note: Note): Promise<void> {
  const ids = extractNoteMediaIds(note);
  if (!ids.length) return;

  for (const id of ids) {
    if (uploadedSet().has(id)) continue;
    const blob = await getLocalMedia(id);
    if (!blob) continue; // Already remote-only (from another device) or missing locally.
    await uploadMediaBlob(id, blob);
  }
}
