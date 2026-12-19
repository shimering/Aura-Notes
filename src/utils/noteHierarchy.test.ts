import { describe, expect, it } from 'vitest';
import type { Note } from '../types/note';
import {
  buildNoteTree,
  canMoveNoteUnder,
  getAncestorIds,
  getDescendantIds,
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
});
