import type { Note } from '../types/note';

export interface NoteTreeItem {
  note: Note;
  depth: number;
  hasChildren: boolean;
  childCount: number;
  isExpanded: boolean;
  parentTitle?: string;
}

export interface BuildNoteTreeOptions {
  /** When true (e.g. search or tag filter), return a flat list with parent breadcrumbs. */
  flat?: boolean;
  /** Optional full note list used to look up parent titles when filtered. */
  allNotes?: readonly Note[];
}

function compareNotes(a: Note, b: Note): number {
  return Number(!!b.pinned) - Number(!!a.pinned) || b.updatedAt - a.updatedAt;
}

/**
 * Returns the IDs of every strict descendant of `rootId` (cycle-safe).
 */
export function getDescendantIds(notes: readonly Note[], rootId: string): Set<string> {
  const childrenByParent = new Map<string, string[]>();
  for (const note of notes) {
    if (!note.parentId || note.parentId === note.id) continue;
    const list = childrenByParent.get(note.parentId);
    if (list) list.push(note.id);
    else childrenByParent.set(note.parentId, [note.id]);
  }

  const descendants = new Set<string>();
  const stack = [...(childrenByParent.get(rootId) ?? [])];
  while (stack.length > 0) {
    const id = stack.pop()!;
    if (id === rootId || descendants.has(id)) continue;
    descendants.add(id);
    const next = childrenByParent.get(id);
    if (next) stack.push(...next);
  }
  return descendants;
}

/**
 * Walks `parentId` up to the root and returns ancestor IDs (nearest parent first, cycle-safe).
 */
export function getAncestorIds(notes: readonly Note[], noteId: string): string[] {
  const byId = new Map(notes.map((note) => [note.id, note]));
  const ancestors: string[] = [];
  const visited = new Set<string>([noteId]);
  let current = byId.get(noteId)?.parentId;

  while (current && !visited.has(current)) {
    const parent = byId.get(current);
    if (!parent) break;
    visited.add(current);
    ancestors.push(current);
    current = parent.parentId;
  }
  return ancestors;
}

/**
 * Validates moving `noteId` under `targetParentId` (or to top level when undefined).
 */
export function canMoveNoteUnder(
  notes: readonly Note[],
  noteId: string,
  targetParentId?: string
): boolean {
  const note = notes.find((entry) => entry.id === noteId);
  if (!note) return false;

  const normalizedTarget = targetParentId?.trim() || undefined;
  const currentParent = note.parentId?.trim() || undefined;
  if (normalizedTarget === currentParent) return false;

  if (!normalizedTarget) return true;
  if (normalizedTarget === noteId) return false;
  if (!notes.some((entry) => entry.id === normalizedTarget)) return false;

  const descendants = getDescendantIds(notes, noteId);
  return !descendants.has(normalizedTarget);
}

/**
 * Builds an ordered list of tree rows from `notes`, respecting `collapsedIds`.
 * Orphans (missing parent) and notes trapped in cycles are promoted to root so no note is hidden.
 */
export function buildNoteTree(
  notes: readonly Note[],
  collapsedIds: ReadonlySet<string>,
  options: BuildNoteTreeOptions = {}
): NoteTreeItem[] {
  const fullById = new Map((options.allNotes ?? notes).map((note) => [note.id, note]));

  if (options.flat) {
    return [...notes].sort(compareNotes).map((note) => {
      const parent = note.parentId ? fullById.get(note.parentId) : undefined;
      return {
        note,
        depth: 0,
        hasChildren: false,
        childCount: 0,
        isExpanded: false,
        ...(parent && parent.id !== note.id ? { parentTitle: parent.title || 'Untitled Note' } : {}),
      };
    });
  }

  const byId = new Map(notes.map((note) => [note.id, note]));
  const childrenByParent = new Map<string, Note[]>();
  const roots: Note[] = [];

  for (const note of notes) {
    const parentId = note.parentId;
    if (parentId && parentId !== note.id && byId.has(parentId)) {
      const siblings = childrenByParent.get(parentId);
      if (siblings) siblings.push(note);
      else childrenByParent.set(parentId, [note]);
    } else {
      roots.push(note);
    }
  }

  for (const siblings of childrenByParent.values()) siblings.sort(compareNotes);
  roots.sort(compareNotes);

  const items: NoteTreeItem[] = [];
  const emitted = new Set<string>();
  const reachable = new Set<string>();

  const markReachable = (id: string) => {
    if (reachable.has(id)) return;
    reachable.add(id);
    for (const child of childrenByParent.get(id) ?? []) markReachable(child.id);
  };

  const countDescendants = (id: string, seen: Set<string>): number => {
    const children = childrenByParent.get(id) ?? [];
    let total = 0;
    for (const child of children) {
      if (seen.has(child.id)) continue;
      seen.add(child.id);
      total += 1 + countDescendants(child.id, seen);
    }
    return total;
  };

  const visit = (note: Note, depth: number) => {
    if (emitted.has(note.id)) return;
    emitted.add(note.id);
    markReachable(note.id);
    const children = childrenByParent.get(note.id) ?? [];
    const hasChildren = children.length > 0;
    const isExpanded = hasChildren && !collapsedIds.has(note.id);
    const childCount = hasChildren ? countDescendants(note.id, new Set([note.id])) : 0;
    const parent = note.parentId ? fullById.get(note.parentId) : undefined;
    items.push({
      note,
      depth,
      hasChildren,
      childCount,
      isExpanded,
      ...(parent && parent.id !== note.id ? { parentTitle: parent.title || 'Untitled Note' } : {}),
    });
    if (isExpanded) {
      for (const child of children) visit(child, depth + 1);
    }
  };

  for (const root of roots) visit(root, 0);

  // Any remaining unreachable notes were part of a disconnected cycle; surface them at root.
  const leftovers = notes.filter((note) => !reachable.has(note.id)).sort(compareNotes);
  for (const note of leftovers) visit(note, 0);

  return items;
}
