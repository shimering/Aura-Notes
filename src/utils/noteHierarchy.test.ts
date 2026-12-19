import { describe, expect, it } from 'vitest';
import type { Note } from '../types/note';
import {
  buildNoteTree,
  canMoveNoteUnder,
  countNotesInFolder,
  getAncestorIds,
  getColumnItems,
  getDescendantIds,
  resolveFolderPath,
} from './noteHierarchy';

function makeNote(id: string, overrides: Partial<Note> = {}): Note {
  return {
    id,
    title: id,
    content: '',
    inkStrokes: [],
    tags: [],
    color: '',
    createdAt: 1000,
    updatedAt: 1000,
    ...overrides,
  };
}

describe('noteHierarchy', () => {
  it('builds a nested tree sorted by pinned then updatedAt', () => {
    const notes = [
      makeNote('root-old', { updatedAt: 100 }),
      makeNote('root-new', { updatedAt: 300 }),
      makeNote('root-pinned', { updatedAt: 50, pinned: true }),
      makeNote('child-b', { parentId: 'root-new', updatedAt: 200 }),
      makeNote('child-a', { parentId: 'root-new', updatedAt: 400 }),
      makeNote('grandchild', { parentId: 'child-a', updatedAt: 500 }),
    ];

    const tree = buildNoteTree(notes, new Set());
    expect(tree.map((item) => [item.note.id, item.depth, item.hasChildren, item.childCount])).toEqual([
      ['root-pinned', 0, false, 0],
      ['root-new', 0, true, 3],
      ['child-a', 1, true, 1],
      ['grandchild', 2, false, 0],
      ['child-b', 1, false, 0],
      ['root-old', 0, false, 0],
    ]);
  });

  it('hides descendants when a parent is collapsed and keeps total childCount', () => {
    const notes = [
      makeNote('parent', { updatedAt: 200 }),
      makeNote('child', { parentId: 'parent', updatedAt: 300 }),
      makeNote('grandchild', { parentId: 'child', updatedAt: 400 }),
    ];

    const tree = buildNoteTree(notes, new Set(['parent']));
    expect(tree).toHaveLength(1);
    expect(tree[0]).toMatchObject({
      hasChildren: true,
      isExpanded: false,
      childCount: 2,
      depth: 0,
    });
  });

  it('promotes orphans and recovers cleanly from cycles', () => {
    const notes = [
      makeNote('orphan', { parentId: 'missing', updatedAt: 300 }),
      makeNote('cycle-a', { parentId: 'cycle-b', updatedAt: 200 }),
      makeNote('cycle-b', { parentId: 'cycle-a', updatedAt: 100 }),
      makeNote('self', { parentId: 'self', updatedAt: 50 }),
    ];

    const tree = buildNoteTree(notes, new Set());
    expect(tree.map((item) => item.note.id).sort()).toEqual(['cycle-a', 'cycle-b', 'orphan', 'self']);
    expect(getDescendantIds(notes, 'cycle-a')).toEqual(new Set(['cycle-b']));
    expect(getAncestorIds(notes, 'cycle-a')).toEqual(['cycle-b']);
  });

  it('validates moves to prevent self-nesting, cycles, missing targets, and no-ops', () => {
    const notes = [
      makeNote('a'),
      makeNote('b', { parentId: 'a' }),
      makeNote('c', { parentId: 'b' }),
      makeNote('d'),
    ];

    expect(canMoveNoteUnder(notes, 'a', 'a')).toBe(false);
    expect(canMoveNoteUnder(notes, 'a', 'b')).toBe(false);
    expect(canMoveNoteUnder(notes, 'a', 'c')).toBe(false);
    expect(canMoveNoteUnder(notes, 'b', 'a')).toBe(false);
    expect(canMoveNoteUnder(notes, 'a', undefined)).toBe(false);
    expect(canMoveNoteUnder(notes, 'd', 'missing')).toBe(false);
    expect(canMoveNoteUnder(notes, 'missing', 'd')).toBe(false);

    expect(canMoveNoteUnder(notes, 'd', 'a')).toBe(true);
    expect(canMoveNoteUnder(notes, 'c', 'd')).toBe(true);
    expect(canMoveNoteUnder(notes, 'b', undefined)).toBe(true);
  });

  it('returns flat filtered items with parentTitle breadcrumbs', () => {
    const parent = makeNote('parent', { title: 'Project Plan', updatedAt: 100 });
    const child = makeNote('child', { title: 'Tasks', parentId: 'parent', updatedAt: 200 });

    const flat = buildNoteTree([child], new Set(['parent']), { flat: true, allNotes: [parent, child] });
    expect(flat).toHaveLength(1);
    expect(flat[0]).toMatchObject({
      depth: 0,
      hasChildren: false,
      parentTitle: 'Project Plan',
    });
  });

  it('counts only non-folder notes recursively inside a folder and is cycle-safe', () => {
    const notes = [
      makeNote('f-root', { isFolder: true }),
      makeNote('f-empty', { isFolder: true }),
      makeNote('f-sub', { isFolder: true, parentId: 'f-root' }),
      makeNote('n1', { parentId: 'f-root' }),
      makeNote('n2', { parentId: 'f-sub' }),
      makeNote('n3', { parentId: 'f-sub' }),
      makeNote('c1', { isFolder: true, parentId: 'c2' }),
      makeNote('c2', { isFolder: true, parentId: 'c1' }),
      makeNote('cn', { parentId: 'c1' }),
    ];

    expect(countNotesInFolder(notes, 'f-root')).toBe(3);
    expect(countNotesInFolder(notes, 'f-sub')).toBe(2);
    expect(countNotesInFolder(notes, 'f-empty')).toBe(0);
    expect(countNotesInFolder(notes, 'c1')).toBe(1);
  });

  it('returns sorted Miller-column items and recovers orphans and cycles at root', () => {
    const notes = [
      makeNote('note-old', { updatedAt: 10 }),
      makeNote('note-new', { updatedAt: 90 }),
      makeNote('folder-a', { isFolder: true, updatedAt: 20 }),
      makeNote('folder-pinned', { isFolder: true, pinned: true, updatedAt: 5 }),
      makeNote('note-pinned', { pinned: true, updatedAt: 100 }),
      makeNote('orphan', { parentId: 'missing', updatedAt: 50 }),
      makeNote('child', { parentId: 'folder-a', updatedAt: 60 }),
      makeNote('sub-folder', { isFolder: true, parentId: 'folder-a', updatedAt: 10 }),
      makeNote('cycle-a', { isFolder: true, parentId: 'cycle-b', updatedAt: 30 }),
      makeNote('cycle-b', { isFolder: true, parentId: 'cycle-a', updatedAt: 25 }),
    ];

    const rootIds = getColumnItems(notes).map((n) => n.id);
    expect(rootIds).toEqual([
      'folder-pinned',
      'note-pinned',
      'cycle-a',
      'cycle-b',
      'folder-a',
      'note-new',
      'orphan',
      'note-old',
    ]);
    expect(getColumnItems(notes, 'folder-a').map((n) => n.id)).toEqual(['sub-folder', 'child']);
  });

  it('validates open folder column paths to the longest valid prefix', () => {
    const notes = [
      makeNote('f1', { isFolder: true }),
      makeNote('f2', { isFolder: true, parentId: 'f1' }),
      makeNote('f-other', { isFolder: true }),
      makeNote('n1', { parentId: 'f2' }),
    ];

    expect(resolveFolderPath(notes, ['f1', 'f2'])).toEqual(['f1', 'f2']);
    expect(resolveFolderPath(notes, ['f1', 'f2', 'n1'])).toEqual(['f1', 'f2']);
    expect(resolveFolderPath(notes, ['f1', 'f-other'])).toEqual(['f1']);
    expect(resolveFolderPath(notes, ['f2'])).toEqual([]);
    expect(resolveFolderPath(notes, ['missing', 'f2'])).toEqual([]);
    expect(resolveFolderPath(notes, ['f1', 'f1'])).toEqual(['f1']);
  });
});
