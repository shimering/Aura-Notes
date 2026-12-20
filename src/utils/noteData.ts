import type { Note, NotePageData } from '../types/note';
import { sanitizeNoteHtml } from './noteHtml';
import { MEDIA_URL_PATTERN } from '../services/mediaService';

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function isFiniteNumber(value: unknown): value is number {
  return typeof value === 'number' && Number.isFinite(value);
}

function isStroke(value: unknown): boolean {
  return isRecord(value)
    && typeof value.id === 'string'
    && typeof value.color === 'string'
    && isFiniteNumber(value.width) && value.width > 0
    && (value.tool === 'pen' || value.tool === 'fountain' || value.tool === 'highlighter' || value.tool === 'eraser')
    && (value.opacity === undefined || isFiniteNumber(value.opacity))
    && (value.groupId === undefined || typeof value.groupId === 'string')
    && (value.layer === undefined || value.layer === 'front' || value.layer === 'back')
    && Array.isArray(value.points)
    && value.points.every((point: unknown) => isRecord(point) &&
      [point.x, point.y, point.pressure, point.time].every(isFiniteNumber));
}

function isPoint(value: unknown): boolean {
  return isRecord(value) && isFiniteNumber(value.x) && isFiniteNumber(value.y);
}

function isArrow(value: unknown): boolean {
  return isRecord(value)
    && typeof value.id === 'string' && !!value.id.trim()
    && (value.kind === 'straight' || value.kind === 'curved')
    && isPoint(value.start) && isPoint(value.end)
    && (value.bend === undefined || isPoint(value.bend))
    && typeof value.color === 'string'
    && isFiniteNumber(value.width) && value.width > 0
    && [value.startAnchor, value.endAnchor].every((anchor) => anchor === undefined
      || (isRecord(anchor) && typeof anchor.objectId === 'string' && !!anchor.objectId.trim()
        && (anchor.side === undefined || anchor.side === 'left' || anchor.side === 'right'
          || anchor.side === 'top' || anchor.side === 'bottom')));
}

function isPageData(value: Record<string, unknown>): value is Record<string, unknown> & NotePageData {
  return typeof value.content === 'string'
    && Array.isArray(value.inkStrokes) && value.inkStrokes.every(isStroke)
    && (value.pdfImage === undefined || (typeof value.pdfImage === 'string' && (/^data:image\/jpeg;base64,[a-z0-9+/]+={0,2}$/i.test(value.pdfImage) || MEDIA_URL_PATTERN.test(value.pdfImage))))
    && (value.pdfText === undefined || typeof value.pdfText === 'string')
    && (value.bookmarked === undefined || typeof value.bookmarked === 'boolean')
    && (value.linkedNoteIds === undefined || (Array.isArray(value.linkedNoteIds) && value.linkedNoteIds.every(id => typeof id === 'string')))
    && (value.isTemplate === undefined || typeof value.isTemplate === 'boolean')
    && (value.recognizedText === undefined || typeof value.recognizedText === 'string')
    && (value.inkBackground === undefined || value.inkBackground === 'none'
      || value.inkBackground === 'ruled' || value.inkBackground === 'grid' || value.inkBackground === 'dotted')
    && (value.pageColor === undefined
      || (typeof value.pageColor === 'string' && /^#[0-9a-f]{6}$/i.test(value.pageColor)))
    && (value.pageLayout === undefined || value.pageLayout === 'portrait'
      || value.pageLayout === 'landscape' || value.pageLayout === 'canvas')
    && (value.textLayout === undefined || (isRecord(value.textLayout)
      && [value.textLayout.x, value.textLayout.y, value.textLayout.rotation].every(isFiniteNumber)
      && isFiniteNumber(value.textLayout.scale) && value.textLayout.scale > 0))
    && (value.layerOrder === undefined || (Array.isArray(value.layerOrder)
      && value.layerOrder.every(key => typeof key === 'string')))
    && (value.arrows === undefined || (Array.isArray(value.arrows) && value.arrows.every(isArrow)));
}

export function parseNoteData(value: unknown): Note | null {
  if (!isRecord(value) || !isPageData(value)
    || typeof value.id !== 'string' || !value.id.trim()
    || typeof value.title !== 'string'
    || !isFiniteNumber(value.createdAt) || !isFiniteNumber(value.updatedAt)
    || !Array.isArray(value.tags) || !value.tags.every((tag) => typeof tag === 'string')
    || typeof value.color !== 'string'
    || (value.pinned !== undefined && typeof value.pinned !== 'boolean')
    || (value.isFolder !== undefined && typeof value.isFolder !== 'boolean')
    || (value.parentId !== undefined && (typeof value.parentId !== 'string' || !value.parentId.trim()))
    || (value.firstPageId !== undefined && (typeof value.firstPageId !== 'string' || !value.firstPageId.trim()))
    || (value.extraPages !== undefined && !Array.isArray(value.extraPages))) return null;

  const note = { ...value, content: sanitizeNoteHtml(value.content) } as unknown as Note;
  if (note.parentId === note.id) delete note.parentId;
  if (Array.isArray(value.extraPages)) {
    const ids = new Set([note.firstPageId ?? note.id]);
    note.extraPages = [];
    for (const page of value.extraPages as unknown[]) {
      if (!isRecord(page) || !isPageData(page) || typeof page.id !== 'string' || !page.id.trim() || ids.has(page.id)) return null;
      ids.add(page.id);
      note.extraPages.push({ ...page, id: page.id, content: sanitizeNoteHtml(page.content) });
    }
  }
  return note;
}
