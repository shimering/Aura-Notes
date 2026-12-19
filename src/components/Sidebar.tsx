import React, { useEffect, useId, useLayoutEffect, useRef, useState } from 'react';
import { Note } from '../types/note';
import { 
  Plus, 
  Search, 
  Pin, 
  Trash2, 
  PenTool as PenIcon, 
  Tag, 
  FileDown,
  Settings,
  X,
  Download,
  Cloud,
  ChevronDown,
  ChevronRight,
  CornerDownRight,
  Ellipsis,
  Sparkles
} from 'lucide-react';
import { NOTE_TEMPLATES } from '../utils/templates';
import { sanitizeNoteHtml } from '../utils/noteHtml';
import { notePages } from '../utils/notePages';
import { buildNoteTree, canMoveNoteUnder, getAncestorIds } from '../utils/noteHierarchy';
import { TagEditor } from './TagEditor';

const COLLAPSED_STORAGE_KEY = 'aura.sidebar.collapsed.v1';

function readCollapsedIds(): Set<string> {
  try {
    const raw = JSON.parse(localStorage.getItem(COLLAPSED_STORAGE_KEY) || '[]');
    if (Array.isArray(raw)) return new Set(raw.filter((id): id is string => typeof id === 'string'));
  } catch { /* Private browsing may block localStorage. */ }
  return new Set();
}

interface SidebarProps {
  notes: Note[];
  activeNoteId: string | null;
  onSelectNote: (id: string) => void;
  onCreateNote: (templateId?: string) => void;
  onDeleteNote: (id: string) => void;
  onTogglePin: (id: string) => void;
  onMoveNote?: (noteId: string, parentId?: string) => void;
  onUpdateTags: (tags: string[], noteId?: string) => void;
  onExport: (noteId?: string) => void;
  onOpenSettings: () => void;
  isSaving: boolean;
  isSyncing: boolean;
  isPhone: boolean;
  isDrawer: boolean;
  isOpen: boolean;
  onToggleOpen: () => void;
  onDownloadApp?: () => void;
  onOpenSync?: () => void;
  syncVaultKey?: string;
  accountSyncActive?: boolean;
  searchInputRef?: React.RefObject<HTMLInputElement | null>;
}

export const Sidebar: React.FC<SidebarProps> = ({
  notes,
  activeNoteId,
  onSelectNote,
  onCreateNote,
  onDeleteNote,
  onTogglePin,
  onMoveNote,
  onUpdateTags,
  onExport,
  onOpenSettings,
  isSaving,
  isSyncing,
  isPhone,
  isDrawer,
  isOpen,
  onToggleOpen,
  onDownloadApp,
  onOpenSync,
  syncVaultKey = '',
  accountSyncActive = false,
  searchInputRef,
}) => {
  const [searchQuery, setSearchQuery] = useState('');
  const [selectedTag, setSelectedTag] = useState<string | null>(null);
  const [isTemplateMenuOpen, setIsTemplateMenuOpen] = useState(false);
  const [tagEditorNoteId, setTagEditorNoteId] = useState<string>();
  const [phoneMoveOpen, setPhoneMoveOpen] = useState(false);
  const [collapsedIds, setCollapsedIds] = useState<Set<string>>(readCollapsedIds);
  const [draggingNoteId, setDraggingNoteId] = useState<string | null>(null);
  const [dropTargetId, setDropTargetId] = useState<string | 'root' | null>(null);
  const [touchGhost, setTouchGhost] = useState<{ title: string; x: number; y: number } | null>(null);
  const templateMenuRef = useRef<HTMLDivElement>(null);
  const listRef = useRef<HTMLDivElement>(null);
  const listPosition = useRef(0);
  const returnToNote = useRef<HTMLButtonElement>(null);
  const closeDrawerRef = useRef<HTMLButtonElement>(null);
  const actionsDialog = useRef<HTMLDialogElement>(null);
  const actionsTitle = useId();
  const [actionsNoteId, setActionsNoteId] = useState<string>();
  const actionsNote = notes.find(({ id }) => id === actionsNoteId);
  const activeNote = notes.find(({ id }) => id === activeNoteId);
  const draggingNote = draggingNoteId ? notes.find(({ id }) => id === draggingNoteId) : undefined;
  const hoverExpandTimer = useRef<ReturnType<typeof setTimeout> | null>(null);
  const hoverExpandId = useRef<string | null>(null);
  const dragIdRef = useRef<string | null>(null);
  const dropTargetRef = useRef<string | 'root' | null>(null);
  const touchHoldRef = useRef<{
    timer: ReturnType<typeof setTimeout> | null;
    noteId: string;
    title: string;
    startX: number;
    startY: number;
    active: boolean;
    pointerId: number;
  } | null>(null);
  const notesRef = useRef(notes);
  notesRef.current = notes;
  const onMoveNoteRef = useRef(onMoveNote);
  onMoveNoteRef.current = onMoveNote;

  const persistCollapsed = (next: Set<string>) => {
    setCollapsedIds(next);
    try {
      localStorage.setItem(COLLAPSED_STORAGE_KEY, JSON.stringify([...next]));
    } catch { /* Private browsing may block localStorage. */ }
  };

  const toggleCollapse = (noteId: string) => {
    const next = new Set(collapsedIds);
    if (next.has(noteId)) next.delete(noteId);
    else next.add(noteId);
    persistCollapsed(next);
  };

  const expandIds = (ids: string[]) => {
    if (ids.length === 0) return;
    setCollapsedIds((prev) => {
      if (ids.every((id) => !prev.has(id))) return prev;
      const next = new Set(prev);
      for (const id of ids) next.delete(id);
      try {
        localStorage.setItem(COLLAPSED_STORAGE_KEY, JSON.stringify([...next]));
      } catch { /* Ignore storage errors. */ }
      return next;
    });
  };

  const clearHoverExpand = () => {
    if (hoverExpandTimer.current) clearTimeout(hoverExpandTimer.current);
    hoverExpandTimer.current = null;
    hoverExpandId.current = null;
  };

  const scheduleHoverExpand = (targetId: string) => {
    if (hoverExpandId.current === targetId) return;
    clearHoverExpand();
    if (!collapsedIds.has(targetId)) return;
    hoverExpandId.current = targetId;
    hoverExpandTimer.current = setTimeout(() => {
      expandIds([targetId]);
      clearHoverExpand();
    }, 500);
  };

  const clearDragState = () => {
    clearHoverExpand();
    dragIdRef.current = null;
    dropTargetRef.current = null;
    setDraggingNoteId(null);
    setDropTargetId(null);
    setTouchGhost(null);
  };

  useEffect(() => {
    if (!activeNoteId) return;
    const ancestors = getAncestorIds(notesRef.current, activeNoteId);
    if (ancestors.length > 0) expandIds(ancestors);
  }, [activeNoteId]);

  useEffect(() => {
    const cleanup = () => {
      if (touchHoldRef.current?.timer) clearTimeout(touchHoldRef.current.timer);
      touchHoldRef.current = null;
      clearHoverExpand();
    };
    return cleanup;
  }, []);

  useLayoutEffect(() => {
    if (isPhone && isOpen && listRef.current) {
      listRef.current.scrollTop = listPosition.current;
      returnToNote.current?.focus({ preventScroll: true });
    }
  }, [isPhone, isOpen]);

  useLayoutEffect(() => {
    if (isDrawer && isOpen) closeDrawerRef.current?.focus({ preventScroll: true });
  }, [isDrawer, isOpen]);

  useEffect(() => {
    if ((!actionsNote || !isPhone || !isOpen) && actionsDialog.current?.open) actionsDialog.current.close();
  }, [actionsNote, isPhone, isOpen]);

  useEffect(() => {
    if (!isTemplateMenuOpen) return;
    const handlePointerDown = (e: MouseEvent) => {
      if (templateMenuRef.current && !templateMenuRef.current.contains(e.target as Node)) {
        setIsTemplateMenuOpen(false);
      }
    };
    document.addEventListener('mousedown', handlePointerDown);
    return () => document.removeEventListener('mousedown', handlePointerDown);
  }, [isTemplateMenuOpen]);

  // Extract all unique tags
  const allTags = Array.from(
    new Set(notes.flatMap((n) => n.tags || []))
  );

  const query = searchQuery.trim().toLowerCase();
  const isFiltering = Boolean(query || selectedTag);
  const filteredNotes = notes.filter((note) => {
    const matchesSearch =
      !query ||
      note.title.toLowerCase().includes(query) ||
      notePages(note).some((page) => page.content.toLowerCase().includes(query) ||
        (page.recognizedText || '').toLowerCase().includes(query));
    const matchesTag = selectedTag ? note.tags?.includes(selectedTag) : true;
    return matchesSearch && matchesTag;
  });
  const treeItems = buildNoteTree(filteredNotes, collapsedIds, {
    flat: isFiltering,
    allNotes: notes,
  });

  const canDragNotes = Boolean(onMoveNote && !isFiltering);

  const validParentsFor = (noteId: string, currentParentId?: string) =>
    notes
      .filter((candidate) => candidate.id === currentParentId || canMoveNoteUnder(notes, noteId, candidate.id))
      .sort((a, b) => (a.title || 'Untitled Note').localeCompare(b.title || 'Untitled Note'));

  const handleRowPointerDown = (
    event: React.PointerEvent<HTMLDivElement>,
    noteId: string,
    title: string
  ) => {
    if (!canDragNotes || !event.isPrimary) return;
    if (event.pointerType !== 'touch' && event.pointerType !== 'pen') return;
    if ((event.target as Element).closest('.note-tree-toggle, .notes-row-actions, .phone-note-meta')) return;

    const startX = event.clientX;
    const startY = event.clientY;
    const pointerId = event.pointerId;

    const cancelHold = () => {
      const hold = touchHoldRef.current;
      if (hold?.timer) clearTimeout(hold.timer);
      touchHoldRef.current = null;
      window.removeEventListener('pointermove', onMove);
      window.removeEventListener('pointerup', onUp);
      window.removeEventListener('pointercancel', onCancel);
    };

    const resolveDropTarget = (x: number, y: number): string | 'root' | null => {
      const stack = typeof document.elementsFromPoint === 'function'
        ? document.elementsFromPoint(x, y)
        : [];
      for (const el of stack) {
        if (el.closest?.('[data-root-drop-zone]')) {
          return canMoveNoteUnder(notesRef.current, noteId, undefined) ? 'root' : null;
        }
        const row = el.closest?.('[data-note-drop-id]') as HTMLElement | null;
        const targetId = row?.dataset.noteDropId;
        if (targetId && targetId !== noteId) {
          return canMoveNoteUnder(notesRef.current, noteId, targetId) ? targetId : null;
        }
      }
      return null;
    };

    const onMove = (moveEvent: PointerEvent) => {
      const hold = touchHoldRef.current;
      if (!hold || moveEvent.pointerId !== hold.pointerId) return;
      if (!hold.active) {
        if (Math.hypot(moveEvent.clientX - hold.startX, moveEvent.clientY - hold.startY) >= 10) {
          cancelHold();
        }
        return;
      }
      if (moveEvent.cancelable) moveEvent.preventDefault();
      setTouchGhost({ title: hold.title, x: moveEvent.clientX, y: moveEvent.clientY });
      const target = resolveDropTarget(moveEvent.clientX, moveEvent.clientY);
      dropTargetRef.current = target;
      setDropTargetId(target);
      if (target && target !== 'root') scheduleHoverExpand(target);
      else clearHoverExpand();
    };

    const onUp = (upEvent: PointerEvent) => {
      const hold = touchHoldRef.current;
      if (!hold || upEvent.pointerId !== hold.pointerId) return;
      const wasActive = hold.active;
      const target = dropTargetRef.current;
      cancelHold();
      if (!wasActive) return;
      clearDragState();
      if (target === 'root') {
        onMoveNoteRef.current?.(noteId, undefined);
      } else if (target) {
        onMoveNoteRef.current?.(noteId, target);
        expandIds([target]);
      }
    };

    const onCancel = (cancelEvent: PointerEvent) => {
      const hold = touchHoldRef.current;
      if (!hold || cancelEvent.pointerId !== hold.pointerId) return;
      const wasActive = hold.active;
      cancelHold();
      if (wasActive) clearDragState();
    };

    cancelHold();
    const timer = setTimeout(() => {
      const hold = touchHoldRef.current;
      if (!hold) return;
      hold.active = true;
      hold.timer = null;
      dragIdRef.current = noteId;
      setDraggingNoteId(noteId);
      setTouchGhost({ title, x: startX, y: startY });
    }, 350);

    touchHoldRef.current = { timer, noteId, title, startX, startY, active: false, pointerId };
    window.addEventListener('pointermove', onMove, { passive: false });
    window.addEventListener('pointerup', onUp);
    window.addEventListener('pointercancel', onCancel);
  };

  const stripHtml = (html: string) => {
    const tmp = document.createElement('div');
    tmp.innerHTML = sanitizeNoteHtml(html);
    return tmp.textContent || tmp.innerText || '';
  };

  const formatDate = (timestamp: number) => {
    const date = new Date(timestamp);
    const now = new Date();
    const isToday = date.toDateString() === now.toDateString();
    if (isToday) {
      return date.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
    }
    return date.toLocaleDateString([], { month: 'short', day: 'numeric' });
  };

  return (
    <>
      {isOpen && isDrawer && (
        <button type="button" aria-label="Close notes list" tabIndex={-1}
          onClick={onToggleOpen}
          className="fixed inset-0 bg-black/20 backdrop-blur-[4px] z-30"
        />
      )}

      <aside
        id="notes-sidebar"
        aria-label="Notes list"
        data-drawer={isDrawer || undefined}
        inert={!isOpen}
        hidden={isPhone && !isOpen}
        onKeyDown={(event) => {
          if (isDrawer && event.key === 'Escape' && !event.defaultPrevented) onToggleOpen();
        }}
        className={`${isDrawer ? 'fixed top-[var(--app-safe-top)]' : 'fixed lg:relative top-[var(--app-safe-top)] lg:top-auto'} bottom-0 left-0 z-40 flex-shrink-0 flex flex-col bg-surface-light dark:bg-surface-dark border-surface-subtle-light dark:border-surface-subtle-dark transition-[width,transform,opacity] duration-200 ease-out motion-reduce:transition-none overflow-hidden ${isPhone ? 'phone-notes' : 'workspace-notes'} ${
          isOpen 
            ? isDrawer
              ? 'w-80 translate-x-0 opacity-100'
              : 'w-80 border-r translate-x-0 opacity-100'
            : isDrawer
              ? 'w-80 -translate-x-[calc(100%+24px)] opacity-0 pointer-events-none'
              : 'w-0 border-r-0 -translate-x-full opacity-0 pointer-events-none'
        }`}
      >
        <div className="w-80 h-full min-h-0 flex flex-col flex-shrink-0 notes-list-frame">
          {/* Sidebar Header */}
        <div className="notes-list-heading p-4 border-b border-surface-subtle-light dark:border-surface-subtle-dark flex items-center justify-between">
          <div className="flex items-center gap-2.5">
            <div className={`w-8 h-8 rounded-xl bg-gradient-to-tr from-violet-600 via-indigo-600 to-pink-500 ${isDrawer ? 'hidden' : 'flex'} items-center justify-center text-white shadow-sm`}>
              <PenIcon className="w-4 h-4" />
            </div>
            <div>
              <h2 className="font-semibold text-base tracking-tight text-ink-light dark:text-ink-dark">
                Aura Notes
              </h2>
              <p className="text-xs text-ink-muted-light dark:text-ink-muted-dark">
                {notes.length} {notes.length === 1 ? 'note' : 'notes'}
              </p>
            </div>
          </div>

          <div className="flex items-center gap-1">
            <div ref={templateMenuRef} className="notes-create relative flex items-center">
              <button
                onClick={() => {
                  setIsTemplateMenuOpen(false);
                  onCreateNote();
                }}
                title="Create New Note"
                aria-label="Create new note"
                className="p-2 pl-2.5 rounded-l-xl bg-violet-600 hover:bg-violet-700 text-white shadow-sm transition active:scale-95 flex items-center gap-1.5"
              >
                <Plus className="w-4 h-4" />
                <span>New note</span>
              </button>
              <button
                type="button"
                onClick={() => setIsTemplateMenuOpen((open) => !open)}
                title="New note from template"
                aria-label={isPhone ? 'Templates' : 'New note from template'}
                aria-haspopup={isPhone ? undefined : 'menu'}
                aria-expanded={isTemplateMenuOpen}
                className="notes-template-trigger min-h-[44px] min-w-[44px] inline-flex items-center justify-center p-2 pr-2.5 rounded-r-xl bg-violet-600 hover:bg-violet-700 text-white shadow-sm transition active:scale-95 border-l border-white/25"
              >
                {isPhone ? 'Templates' : <ChevronDown className="w-3.5 h-3.5" />}
              </button>

              {isTemplateMenuOpen && (
                <div
                  role={isPhone ? 'group' : 'menu'}
                  aria-label="Note templates"
                  onKeyDown={(event) => {
                    if (event.key !== 'Escape') return;
                    event.preventDefault();
                    setIsTemplateMenuOpen(false);
                    templateMenuRef.current?.querySelector<HTMLButtonElement>('.notes-template-trigger')?.focus();
                  }}
                  className="notes-template-menu absolute top-full right-0 mt-2 z-50 w-64 p-1.5 rounded-2xl bg-surface-light dark:bg-surface-dark border border-surface-subtle-light dark:border-surface-subtle-dark shadow-floating animate-in fade-in"
                >
                  <p className="px-2 py-1 text-[10px] uppercase tracking-wider text-ink-muted-light dark:text-ink-muted-dark">
                    New from template
                  </p>
                  {NOTE_TEMPLATES.map((template) => (
                    <button
                      key={template.id}
                      role={isPhone ? undefined : 'menuitem'}
                      onClick={() => {
                        setIsTemplateMenuOpen(false);
                        onCreateNote(template.id);
                      }}
                      className="w-full text-left px-2.5 py-2 rounded-xl hover:bg-surface-subtle-light dark:hover:bg-surface-subtle-dark transition flex items-start gap-2"
                    >
                      <Sparkles className="w-3.5 h-3.5 mt-0.5 flex-shrink-0 text-violet-500" />
                      <span className="min-w-0">
                        <span className="block text-xs font-semibold text-ink-light dark:text-ink-dark">
                          {template.name}
                        </span>
                        <span className="block text-[11px] leading-snug text-ink-muted-light dark:text-ink-muted-dark">
                          {template.description}
                        </span>
                      </span>
                    </button>
                  ))}
                </div>
              )}
            </div>
            {isDrawer && <button ref={closeDrawerRef} type="button"
              onClick={onToggleOpen}
              aria-label="Close notes list"
              className="workspace-notes-toggle workspace-close-notes"
            >
              <X className="w-4 h-4" />
            </button>}
          </div>
        </div>

        {!isPhone && isOpen && activeNote && (
          <details key={activeNote.id}
            className="notes-list-actions mx-3 mb-2 rounded-xl bg-surface-subtle-light/60 dark:bg-surface-subtle-dark/60"
            onToggle={(event) => {
              if (!event.currentTarget.open) setTagEditorNoteId(undefined);
            }}>
            <summary className="cursor-pointer px-3 py-2 text-xs font-semibold">
              Note actions
              {isSaving && <span className="float-right font-normal" role="status">Saving…</span>}
            </summary>
            <div className="space-y-2 px-3 pb-3">
              <div className="flex flex-wrap gap-2">
                <button type="button" className="ribbon-command min-h-[44px]" aria-expanded={tagEditorNoteId === activeNote.id}
                  onMouseDown={(event) => event.stopPropagation()}
                  onClick={() => setTagEditorNoteId(tagEditorNoteId === activeNote.id ? undefined : activeNote.id)}>
                  <Tag size={14} aria-hidden="true" /> Tags
                </button>
                <button type="button" className="ribbon-command min-h-[44px]" onClick={() => onExport()}>
                  <FileDown size={14} aria-hidden="true" /> Export note
                </button>
              </div>
              {tagEditorNoteId === activeNote.id && (
                <TagEditor tags={activeNote.tags ?? []} allTags={allTags} onChange={onUpdateTags}
                  onClose={() => setTagEditorNoteId(undefined)} />
              )}
              {onMoveNote && (
                <label className="block pt-1 text-xs">
                  <span className="block mb-1 font-medium text-ink-muted-light dark:text-ink-muted-dark">
                    Parent note
                  </span>
                  <select
                    aria-label="Parent note"
                    value={activeNote.parentId ?? ''}
                    onChange={(event) => {
                      const nextParent = event.target.value || undefined;
                      onMoveNote(activeNote.id, nextParent);
                      if (nextParent) expandIds([nextParent]);
                    }}
                    className="w-full min-h-[38px] rounded-xl border border-black/10 dark:border-white/15 bg-white/70 dark:bg-white/10 px-2.5 text-xs text-ink-light dark:text-ink-dark"
                  >
                    <option value="">Top level</option>
                    {validParentsFor(activeNote.id, activeNote.parentId).map((candidate) => (
                      <option key={candidate.id} value={candidate.id}>
                        {candidate.title || 'Untitled Note'}
                      </option>
                    ))}
                  </select>
                </label>
              )}
            </div>
          </details>
        )}

        {/* Search Bar */}
        <div className="notes-list-search p-3">
          <div className="relative">
            <Search className="w-4 h-4 absolute left-3 top-1/2 -translate-y-1/2 text-ink-muted-light dark:text-ink-muted-dark" />
            <input
              ref={searchInputRef}
              type="search"
              aria-label="Search notes"
              placeholder="Search notes or scribbles…"
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              className="w-full pl-9 pr-3 py-2 text-sm rounded-full bg-surface-subtle-light dark:bg-surface-subtle-dark border-none outline-none focus:ring-2 focus:ring-violet-500 text-ink-light dark:text-ink-dark placeholder-ink-muted-light dark:placeholder-ink-muted-dark transition"
            />
          </div>

          {/* Tags row */}
          {allTags.length > 0 && (
            <div className="flex items-center gap-1.5 mt-2.5 overflow-x-auto pb-1 no-scrollbar text-xs">
              <button
                type="button"
                aria-pressed={selectedTag === null}
                onClick={() => setSelectedTag(null)}
                className={`min-h-[44px] min-w-[44px] inline-flex items-center justify-center px-3 py-1 rounded-full font-medium transition whitespace-nowrap ${
                  selectedTag === null
                    ? 'bg-violet-100 text-violet-700 ring-1 ring-violet-500/60 dark:bg-violet-900/40 dark:text-violet-300 dark:ring-violet-400/60'
                    : 'text-ink-muted-light dark:text-ink-muted-dark hover:bg-surface-subtle-light dark:hover:bg-surface-subtle-dark'
                }`}
              >
                All
              </button>
              {allTags.map((tag) => (
                <button
                  key={tag}
                  type="button"
                  aria-pressed={selectedTag === tag}
                  onClick={() => setSelectedTag(selectedTag === tag ? null : tag)}
                  className={`min-h-[44px] min-w-[44px] inline-flex items-center justify-center px-3 py-1 rounded-full font-medium transition whitespace-nowrap gap-1 ${
                    selectedTag === tag
                      ? 'bg-violet-100 text-violet-700 ring-1 ring-violet-500/60 dark:bg-violet-900/40 dark:text-violet-300 dark:ring-violet-400/60'
                      : 'text-ink-muted-light dark:text-ink-muted-dark hover:bg-surface-subtle-light dark:hover:bg-surface-subtle-dark'
                  }`}
                >
                  <Tag className="w-3 h-3" aria-hidden="true" />
                  {tag}
                </button>
              ))}
            </div>
          )}
        </div>

        {/* Notes List */}
        <div
          ref={listRef}
          className="notes-list-items min-h-0 flex-1 overflow-y-auto px-2 space-y-1.5 pb-4"
          onDragOver={(event) => {
            if (!canDragNotes || !dragIdRef.current) return;
            if ((event.target as Element).closest('[data-note-drop-id]')) return;
            if (!canMoveNoteUnder(notes, dragIdRef.current, undefined)) return;
            event.preventDefault();
            event.dataTransfer.dropEffect = 'move';
            if (dropTargetRef.current !== 'root') {
              dropTargetRef.current = 'root';
              setDropTargetId('root');
            }
            clearHoverExpand();
          }}
          onDrop={(event) => {
            if (!canDragNotes) return;
            if ((event.target as Element).closest('[data-note-drop-id]')) return;
            const draggedId = event.dataTransfer.getData('application/x-aura-note-id') || dragIdRef.current;
            if (!draggedId) return;
            event.preventDefault();
            if (canMoveNoteUnder(notes, draggedId, undefined)) onMoveNote?.(draggedId, undefined);
            clearDragState();
          }}
        >
          {draggingNote?.parentId && canDragNotes && (
            <div
              data-root-drop-zone="true"
              data-drop-target={dropTargetId === 'root' || undefined}
              className="notes-root-drop-zone"
              onDragOver={(event) => {
                const draggedId = dragIdRef.current;
                if (!draggedId || !canMoveNoteUnder(notes, draggedId, undefined)) return;
                event.preventDefault();
                event.stopPropagation();
                event.dataTransfer.dropEffect = 'move';
                if (dropTargetRef.current !== 'root') {
                  dropTargetRef.current = 'root';
                  setDropTargetId('root');
                }
                clearHoverExpand();
              }}
              onDrop={(event) => {
                const draggedId = event.dataTransfer.getData('application/x-aura-note-id') || dragIdRef.current;
                if (!draggedId) return;
                event.preventDefault();
                event.stopPropagation();
                if (canMoveNoteUnder(notes, draggedId, undefined)) onMoveNote?.(draggedId, undefined);
                clearDragState();
              }}
            >
              Drop here to move to top level
            </div>
          )}
          {treeItems.length === 0 ? (
            <div className="py-12 text-center text-sm text-ink-muted-light dark:text-ink-muted-dark">
              {notes.length ? 'No notes found' : 'No notes yet'}
            </div>
          ) : (
            treeItems.map((item, index) => {
              const { note, depth, hasChildren, childCount, isExpanded, parentTitle } = item;
              const isActive = note.id === activeNoteId;
              const pages = notePages(note);
              const preview = isPhone
                ? pages.map((page) => stripHtml(page.content).trim() || page.recognizedText?.trim()).find(Boolean)
                : stripHtml(note.content).trim();
              const hasInk = pages.some((page) => page.inkStrokes?.length);
              const title = note.title || 'Untitled Note';
              const indentPx = Math.min(depth, 5) * (isPhone ? 16 : 18);
              const rowDragProps = canDragNotes
                ? {
                    draggable: true,
                    'data-note-drop-id': note.id,
                    'data-dragging': draggingNoteId === note.id || undefined,
                    'data-drop-target': dropTargetId === note.id || undefined,
                    onPointerDown: (event: React.PointerEvent<HTMLDivElement>) =>
                      handleRowPointerDown(event, note.id, title),
                    onDragStart: (event: React.DragEvent<HTMLDivElement>) => {
                      dragIdRef.current = note.id;
                      setDraggingNoteId(note.id);
                      event.dataTransfer.setData('application/x-aura-note-id', note.id);
                      event.dataTransfer.setData('text/plain', note.id);
                      event.dataTransfer.effectAllowed = 'move';
                    },
                    onDragOver: (event: React.DragEvent<HTMLDivElement>) => {
                      const draggedId = dragIdRef.current;
                      if (!draggedId || !canMoveNoteUnder(notes, draggedId, note.id)) {
                        event.dataTransfer.dropEffect = 'none';
                        return;
                      }
                      event.preventDefault();
                      event.stopPropagation();
                      event.dataTransfer.dropEffect = 'move';
                      if (dropTargetRef.current !== note.id) {
                        dropTargetRef.current = note.id;
                        setDropTargetId(note.id);
                      }
                      if (hasChildren && !isExpanded) scheduleHoverExpand(note.id);
                    },
                    onDragLeave: (event: React.DragEvent<HTMLDivElement>) => {
                      if (event.currentTarget.contains(event.relatedTarget as Node | null)) return;
                      if (dropTargetRef.current === note.id) {
                        dropTargetRef.current = null;
                        setDropTargetId(null);
                      }
                      if (hoverExpandId.current === note.id) clearHoverExpand();
                    },
                    onDrop: (event: React.DragEvent<HTMLDivElement>) => {
                      const draggedId = event.dataTransfer.getData('application/x-aura-note-id') || dragIdRef.current;
                      if (!draggedId) return;
                      event.preventDefault();
                      event.stopPropagation();
                      if (canMoveNoteUnder(notes, draggedId, note.id)) {
                        onMoveNote?.(draggedId, note.id);
                        expandIds([note.id]);
                      }
                      clearDragState();
                    },
                    onDragEnd: clearDragState,
                  }
                : { 'data-note-drop-id': note.id };

              return (
                <React.Fragment key={note.id}>
                {isPhone && !query && depth === 0 && (index === 0 || (treeItems[index - 1].note.pinned && !note.pinned)) && (
                  <p className="px-3 pt-3 pb-1 text-xs font-semibold text-ink-muted-light dark:text-ink-muted-dark">
                    {note.pinned ? 'Pinned' : 'Recent'}
                  </p>
                )}
                {isPhone ? (
                  <div
                    className={`phone-note-row relative${depth > 0 ? ' note-tree-branch' : ''}`}
                    style={depth > 0 ? { marginInlineStart: `${indentPx}px` } : undefined}
                    data-current={isActive}
                    {...rowDragProps}
                  >
                    {hasChildren && (
                      <button
                        type="button"
                        className="note-tree-toggle relative z-10 flex-shrink-0"
                        aria-expanded={isExpanded}
                        aria-label={`${isExpanded ? 'Collapse' : 'Expand'} sub-notes of ${title}`}
                        onClick={(event) => {
                          event.stopPropagation();
                          toggleCollapse(note.id);
                        }}
                      >
                        {isExpanded ? <ChevronDown size={16} aria-hidden="true" /> : <ChevronRight size={16} aria-hidden="true" />}
                      </button>
                    )}
                    <button type="button" className="phone-note-open" aria-current={isActive ? 'true' : undefined}
                      aria-label={title} onClick={(event) => {
                        listPosition.current = listRef.current?.scrollTop ?? 0;
                        returnToNote.current = event.currentTarget;
                        onSelectNote(note.id);
                      }}>
                      <span className="phone-note-title flex items-center gap-1.5">
                        <span className="truncate">{title}</span>
                        {!isExpanded && childCount > 0 && (
                          <span className="note-child-count" aria-label={`${childCount} sub-notes`}>{childCount}</span>
                        )}
                      </span>
                      <span className="phone-note-preview">{preview || (hasInk ? 'Handwritten note' : 'Empty note')}</span>
                      {isFiltering && parentTitle && (
                        <span className="note-parent-crumb">
                          <CornerDownRight size={11} aria-hidden="true" /> in {parentTitle}
                        </span>
                      )}
                    </button>
                    <div className="phone-note-meta">
                      <button type="button" className="phone-editor-action" aria-label={`Actions for ${title}`}
                        aria-haspopup="dialog" onClick={() => {
                          setActionsNoteId(note.id);
                          setPhoneMoveOpen(false);
                          actionsDialog.current?.showModal();
                        }}><Ellipsis size={20} aria-hidden="true" /></button>
                      <time dateTime={new Date(note.updatedAt).toISOString()}>{formatDate(note.updatedAt)}</time>
                    </div>
                  </div>
                ) : (
                <div
                  style={depth > 0 ? { marginInlineStart: `${indentPx}px` } : undefined}
                  className={`group relative p-3 rounded-2xl cursor-pointer transition-all${depth > 0 ? ' note-tree-branch' : ''} ${
                    isActive
                      ? 'note-row-active shadow-sm ring-1 ring-violet-500/35 dark:ring-violet-400/40'
                      : 'hover:bg-black/[0.04] dark:hover:bg-white/[0.06]'
                  }`}
                  {...rowDragProps}
                >
                  <div className="flex items-start justify-between gap-1.5">
                    {hasChildren && (
                      <button
                        type="button"
                        className="note-tree-toggle relative z-10 flex-shrink-0"
                        aria-expanded={isExpanded}
                        aria-label={`${isExpanded ? 'Collapse' : 'Expand'} sub-notes of ${title}`}
                        onClick={(event) => {
                          event.stopPropagation();
                          toggleCollapse(note.id);
                        }}
                      >
                        {isExpanded ? <ChevronDown size={15} aria-hidden="true" /> : <ChevronRight size={15} aria-hidden="true" />}
                      </button>
                    )}
                    <h3 className="font-medium text-sm text-ink-light dark:text-ink-dark truncate flex-1">
                      <button type="button" aria-current={isActive ? 'true' : undefined}
                        className="min-h-[44px] inline-flex items-center truncate max-w-full text-left after:absolute after:inset-0 after:rounded-2xl focus-visible:outline-none focus-visible:after:ring-2 focus-visible:after:ring-inset focus-visible:after:ring-violet-500"
                        onClick={() => onSelectNote(note.id)}>{note.title || 'Untitled Note'}</button>
                    </h3>
                    <div className="notes-row-actions relative z-10 flex items-center gap-1 opacity-0 group-hover:opacity-100 group-focus-within:opacity-100 transition-opacity">
                      <button
                        type="button"
                        onClick={(e) => {
                          e.stopPropagation();
                          onTogglePin(note.id);
                        }}
                        title={note.pinned ? 'Unpin' : 'Pin to top'}
                        aria-label={note.pinned ? 'Unpin' : 'Pin to top'}
                        className={`min-h-[44px] min-w-[44px] inline-flex items-center justify-center rounded hover:bg-black/5 dark:hover:bg-white/10 ${
                          note.pinned ? 'text-amber-500' : 'text-ink-muted-light dark:text-ink-muted-dark'
                        }`}
                      >
                        <Pin className="w-3.5 h-3.5 fill-current" aria-hidden="true" />
                      </button>
                      <button
                        type="button"
                        onClick={(e) => {
                          e.stopPropagation();
                          if (confirm(`Delete "${note.title}"?`)) {
                            onDeleteNote(note.id);
                          }
                        }}
                        title="Delete note"
                        aria-label="Delete note"
                        className="min-h-[44px] min-w-[44px] inline-flex items-center justify-center rounded text-red-400 hover:text-red-500 hover:bg-black/5 dark:hover:bg-white/10"
                      >
                        <Trash2 className="w-3.5 h-3.5" aria-hidden="true" />
                      </button>
                    </div>
                  </div>

                  <p className="text-xs text-ink-muted-light dark:text-ink-muted-dark line-clamp-2 mt-1 leading-relaxed">
                    {preview || (hasInk ? 'Handwritten note...' : 'Empty note')}
                  </p>

                  {isFiltering && parentTitle && (
                    <p className="note-parent-crumb mt-1">
                      <CornerDownRight size={11} aria-hidden="true" /> in {parentTitle}
                    </p>
                  )}

                  <div className="flex items-center justify-between mt-2 pt-1 text-[11px] text-ink-muted-light dark:text-ink-muted-dark">
                    <span>{formatDate(note.updatedAt)}</span>
                    <div className="flex items-center gap-1.5">
                      {!isExpanded && childCount > 0 && (
                        <span className="note-child-count" aria-label={`${childCount} sub-notes`}>{childCount}</span>
                      )}
                      {hasInk && (
                        <span 
                          title="Contains Apple Pencil / S Pen handwriting" 
                          className="flex items-center gap-0.5 px-1.5 py-0.5 rounded bg-violet-100 text-violet-700 dark:bg-violet-900/30 dark:text-violet-300 font-medium"
                        >
                          <PenIcon className="w-2.5 h-2.5" />
                          Ink
                        </span>
                      )}
                      {note.pinned && (
                        <Pin className="w-3 h-3 text-amber-500 fill-amber-500" />
                      )}
                    </div>
                  </div>
                </div>
                )}
                </React.Fragment>
              );
            })
          )}
        </div>

        {touchGhost && (
          <div
            className="note-drag-ghost"
            aria-hidden="true"
            style={{ left: `${touchGhost.x + 12}px`, top: `${touchGhost.y - 20}px` }}
          >
            {touchGhost.title}
          </div>
        )}

        {isPhone && <dialog ref={actionsDialog} className="phone-pages phone-note-actions" aria-labelledby={actionsTitle}
          onClick={(event) => { if (event.target === event.currentTarget) event.currentTarget.close(); }}
          onClose={() => { setActionsNoteId(undefined); setTagEditorNoteId(undefined); setPhoneMoveOpen(false); }}>
          <div className="phone-pages-content">
            <header>
              <h2 id={actionsTitle}>{actionsNote?.title || 'Note actions'}</h2>
              <button type="button" className="phone-editor-action" aria-label="Close note actions"
                onClick={() => actionsDialog.current?.close()}><X size={20} aria-hidden="true" /></button>
            </header>
            {actionsNote && <div className="phone-note-action-list">
              <button type="button" onClick={() => {
                actionsDialog.current?.close();
                onTogglePin(actionsNote.id);
              }}><Pin size={17} aria-hidden="true" /> {actionsNote.pinned ? 'Unpin note' : 'Pin note'}</button>
              {onMoveNote && (
                <>
                  <button
                    type="button"
                    aria-expanded={phoneMoveOpen}
                    onClick={() => setPhoneMoveOpen((open) => !open)}
                  >
                    <CornerDownRight size={17} aria-hidden="true" /> Move inside…
                  </button>
                  {phoneMoveOpen && (
                    <div className="pl-4 space-y-1 pb-1">
                      {actionsNote.parentId && (
                        <button
                          type="button"
                          className="flex w-full items-center gap-2 min-h-[44px] rounded-xl px-3 text-sm font-medium hover:bg-black/5 dark:hover:bg-white/10"
                          onClick={() => {
                            onMoveNote(actionsNote.id, undefined);
                            actionsDialog.current?.close();
                          }}
                        >
                          Top level
                        </button>
                      )}
                      {validParentsFor(actionsNote.id, actionsNote.parentId)
                        .filter((candidate) => candidate.id !== actionsNote.parentId)
                        .map((candidate) => (
                          <button
                            key={candidate.id}
                            type="button"
                            className="flex w-full items-center gap-2 min-h-[44px] rounded-xl px-3 text-sm text-left truncate hover:bg-black/5 dark:hover:bg-white/10"
                            onClick={() => {
                              onMoveNote(actionsNote.id, candidate.id);
                              expandIds([candidate.id]);
                              actionsDialog.current?.close();
                            }}
                          >
                            <CornerDownRight size={14} className="flex-shrink-0 opacity-60" aria-hidden="true" />
                            <span className="truncate">{candidate.title || 'Untitled Note'}</span>
                          </button>
                        ))}
                    </div>
                  )}
                </>
              )}
              <button type="button" aria-expanded={tagEditorNoteId === actionsNote.id}
                onClick={() => setTagEditorNoteId(tagEditorNoteId === actionsNote.id ? undefined : actionsNote.id)}>
                <Tag size={17} aria-hidden="true" /> Edit tags
              </button>
              {tagEditorNoteId === actionsNote.id && <TagEditor tags={actionsNote.tags ?? []} allTags={allTags}
                dismissOnOutsideClick={false} onChange={(tags) => onUpdateTags(tags, actionsNote.id)}
                onClose={() => setTagEditorNoteId(undefined)} />}
              <button type="button" onClick={() => {
                actionsDialog.current?.close();
                onExport(actionsNote.id);
              }}><FileDown size={17} aria-hidden="true" /> Export note</button>
              <button type="button" className="phone-delete-note" onClick={() => {
                if (!window.confirm(`Delete “${actionsNote.title || 'Untitled Note'}”?`)) return;
                actionsDialog.current?.close();
                onDeleteNote(actionsNote.id);
              }}><Trash2 size={17} aria-hidden="true" /> Delete note</button>
            </div>}
          </div>
        </dialog>}

        {/* App shortcuts */}
        <div className={`notes-list-shortcuts p-3 border-t border-surface-subtle-light dark:border-surface-subtle-dark flex-shrink-0${isPhone ? '' : ' space-y-1.5'}`}>
          <button type="button" onClick={onOpenSettings} aria-label="Open settings"
            className="w-full flex items-center gap-2 px-3 py-2 text-xs font-semibold rounded-xl bg-surface-subtle-light/60 dark:bg-surface-subtle-dark/60 text-ink-light dark:text-ink-dark hover:bg-surface-subtle-light dark:hover:bg-surface-subtle-dark border border-surface-subtle-light dark:border-surface-subtle-dark transition active:scale-95">
            <Settings size={14} />
            <span>Settings</span>
          </button>
          {onOpenSync && (
            <button
              onClick={onOpenSync} aria-label={isSyncing ? 'Syncing notes' : 'Cross-device sync'}
              className="w-full flex items-center justify-between px-3 py-2 text-xs font-semibold rounded-xl bg-surface-subtle-light/60 dark:bg-surface-subtle-dark/60 text-ink-light dark:text-ink-dark hover:bg-surface-subtle-light dark:hover:bg-surface-subtle-dark border border-surface-subtle-light dark:border-surface-subtle-dark transition active:scale-95"
            >
              <div className="flex items-center gap-2">
                <Cloud className={`w-3.5 h-3.5 ${accountSyncActive || syncVaultKey ? 'text-emerald-500' : 'text-violet-500'}`} />
                <span>
                  {isSyncing
                    ? 'Syncing notes…'
                    : accountSyncActive
                    ? 'Account Sync: Active'
                    : syncVaultKey
                      ? 'Cross-Device Sync: Active'
                      : 'Enable Cross-Device Sync'}
                </span>
              </div>
              {(accountSyncActive || syncVaultKey) && (
                <span className="w-2 h-2 rounded-full bg-emerald-500 animate-pulse" />
              )}
            </button>
          )}

          {onDownloadApp && (
            <button
              onClick={onDownloadApp} aria-label="Download app on home screen"
              className="w-full flex items-center justify-center gap-2 px-3 py-2 text-xs font-semibold rounded-xl bg-violet-50 text-violet-700 hover:bg-violet-100 dark:bg-violet-950/40 dark:text-violet-300 dark:hover:bg-violet-900/50 border border-violet-200/50 dark:border-violet-800/40 transition active:scale-95"
            >
              <Download className="w-3.5 h-3.5" />
              <span>Download App on Home Screen</span>
            </button>
          )}
        </div>
      </div>
    </aside>
    </>
  );
};
