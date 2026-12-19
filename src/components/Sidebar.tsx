import React, { useEffect, useId, useLayoutEffect, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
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
  ChevronLeft,
  ChevronRight,
  CornerDownRight,
  Ellipsis,
  Folder,
  FolderOpen,
  Pencil,
  Sparkles,
} from 'lucide-react';
import { NOTE_TEMPLATES } from '../utils/templates';
import { sanitizeNoteHtml } from '../utils/noteHtml';
import { notePages } from '../utils/notePages';
import {
  buildNoteTree,
  canMoveNoteUnder,
  countNotesInFolder,
  getAncestorIds,
  getColumnItems,
  getDescendantIds,
  resolveFolderPath,
} from '../utils/noteHierarchy';
import { TagEditor } from './TagEditor';

interface PendingFolderPrompt {
  draggedId: string;
  targetId: string;
  columnIndex: number;
  initialName: string;
}

interface SidebarProps {
  notes: Note[];
  activeNoteId: string | null;
  onSelectNote: (id: string) => void;
  onCreateNote: (templateId?: string, parentId?: string) => void;
  onDeleteNote: (id: string) => void;
  onTogglePin: (id: string) => void;
  onMoveNote?: (noteId: string, parentId?: string) => void;
  onCreateFolderFromNotes?: (draggedId: string, targetId: string, folderName: string) => string | null;
  onRenameFolder?: (folderId: string, title: string) => void;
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
  onCreateFolderFromNotes,
  onRenameFolder,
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
  const [expandedActionsNoteId, setExpandedActionsNoteId] = useState<string | null>(null);
  const [phoneMoveOpen, setPhoneMoveOpen] = useState(false);
  const [openFolderPath, setOpenFolderPath] = useState<string[]>([]);
  const [pendingFolderPrompt, setPendingFolderPrompt] = useState<PendingFolderPrompt | null>(null);
  const [renamingFolderId, setRenamingFolderId] = useState<string | null>(null);
  const [folderNameInput, setFolderNameInput] = useState('');
  const [draggingNoteId, setDraggingNoteId] = useState<string | null>(null);
  const [dropTargetId, setDropTargetId] = useState<string | null>(null);
  const [dropColumnKey, setDropColumnKey] = useState<string | null>(null);
  const [touchGhost, setTouchGhost] = useState<{ title: string; x: number; y: number } | null>(null);
  const [isCoarsePointer, setIsCoarsePointer] = useState(() =>
    typeof window !== 'undefined' && typeof window.matchMedia === 'function'
      ? window.matchMedia('(pointer: coarse)').matches
      : false
  );

  const templateMenuRef = useRef<HTMLDivElement>(null);
  const actionsTriggerRefs = useRef(new Map<string, HTMLButtonElement | null>());
  const columnsRef = useRef<HTMLDivElement>(null);
  const listRef = useRef<HTMLDivElement>(null);
  const listPosition = useRef(0);
  const returnToNote = useRef<HTMLButtonElement>(null);
  const closeDrawerRef = useRef<HTMLButtonElement>(null);
  const folderInputRef = useRef<HTMLInputElement>(null);
  const actionsDialog = useRef<HTMLDialogElement>(null);
  const actionsTitle = useId();
  const folderDialogTitle = useId();
  const [actionsNoteId, setActionsNoteId] = useState<string>();
  const prevColumnCountRef = useRef(1);

  const notesById = new Map(notes.map((n) => [n.id, n]));
  const actionsNote = notesById.get(actionsNoteId ?? '');
  const activeNote = notes.find((n) => n.id === activeNoteId && !n.isFolder);
  const draggingNote = draggingNoteId ? notesById.get(draggingNoteId) : undefined;
  const renamingFolder = renamingFolderId ? notesById.get(renamingFolderId) : undefined;

  const activeFolderPath = resolveFolderPath(notes, openFolderPath);
  const columns: (string | undefined)[] = [undefined, ...activeFolderPath];
  const writableNoteCount = notes.filter((n) => !n.isFolder).length;

  const dragIdRef = useRef<string | null>(null);
  const dropTargetRef = useRef<string | null>(null);
  const dropColumnRef = useRef<string | null>(null);
  const lastPointerTypeRef = useRef<string | null>(null);
  const suppressClickUntilRef = useRef(0);
  const touchHoldRef = useRef<{
    timer: ReturnType<typeof setTimeout> | null;
    noteId: string;
    title: string;
    startX: number;
    startY: number;
    active: boolean;
    pointerId: number;
  } | null>(null);
  const cancelActiveTouchHoldRef = useRef<(() => void) | null>(null);
  const notesRef = useRef(notes);
  notesRef.current = notes;
  const onMoveNoteRef = useRef(onMoveNote);
  onMoveNoteRef.current = onMoveNote;
  const onCreateFolderRef = useRef(onCreateFolderFromNotes);
  onCreateFolderRef.current = onCreateFolderFromNotes;
  const activeFolderPathRef = useRef(activeFolderPath);
  activeFolderPathRef.current = activeFolderPath;

  const isFolderDialogOpen = Boolean(pendingFolderPrompt || renamingFolder);

  const clearDragState = () => {
    dragIdRef.current = null;
    dropTargetRef.current = null;
    dropColumnRef.current = null;
    setDraggingNoteId(null);
    setDropTargetId(null);
    setDropColumnKey(null);
    setTouchGhost(null);
  };

  // Auto-open ancestor folder columns when switching to a note inside folders.
  useEffect(() => {
    if (!activeNoteId) return;
    const list = notesRef.current;
    const current = list.find((n) => n.id === activeNoteId);
    if (!current || current.isFolder) return;
    const folderAncestors = getAncestorIds(list, activeNoteId)
      .reverse()
      .filter((id) => list.find((n) => n.id === id)?.isFolder);
    if (folderAncestors.length === 0) return;
    setOpenFolderPath((prev) => {
      const resolved = resolveFolderPath(list, prev);
      const alreadyOpen =
        resolved.length >= folderAncestors.length &&
        folderAncestors.every((id, idx) => resolved[idx] === id);
      return alreadyOpen ? prev : folderAncestors;
    });
  }, [activeNoteId]);

  // Smoothly scroll horizontally to reveal newly opened columns on the right.
  useEffect(() => {
    const el = columnsRef.current;
    if (el && columns.length > prevColumnCountRef.current) {
      if (typeof el.scrollTo === 'function') {
        el.scrollTo({ left: el.scrollWidth, behavior: 'smooth' });
      } else {
        el.scrollLeft = el.scrollWidth;
      }
    }
    prevColumnCountRef.current = columns.length;
  }, [columns.length]);

  useEffect(() => {
    if (isFolderDialogOpen) {
      folderInputRef.current?.focus();
      folderInputRef.current?.select();
    }
  }, [isFolderDialogOpen]);

  useEffect(() => {
    if (typeof window === 'undefined' || typeof window.matchMedia !== 'function') return;
    const mql = window.matchMedia('(pointer: coarse)');
    setIsCoarsePointer(mql.matches);
    const onChange = (event: MediaQueryListEvent) => setIsCoarsePointer(event.matches);
    if (typeof mql.addEventListener === 'function') {
      mql.addEventListener('change', onChange);
      return () => mql.removeEventListener('change', onChange);
    }
    if (typeof mql.addListener === 'function') {
      mql.addListener(onChange);
      return () => mql.removeListener(onChange);
    }
  }, []);

  useEffect(() => {
    return () => {
      cancelActiveTouchHoldRef.current?.();
      if (touchHoldRef.current?.timer) clearTimeout(touchHoldRef.current.timer);
      touchHoldRef.current = null;
    };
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
    if ((!actionsNote || !isPhone || !isOpen) && actionsDialog.current?.open) {
      actionsDialog.current.close();
    }
    if (!isOpen || (expandedActionsNoteId && !notes.some((n) => n.id === expandedActionsNoteId))) {
      setExpandedActionsNoteId(null);
    }
  }, [actionsNote, expandedActionsNoteId, isPhone, isOpen, notes]);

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

  // Extract all unique tags from writable notes.
  const allTags = Array.from(
    new Set(notes.filter((n) => !n.isFolder).flatMap((n) => n.tags || []))
  );

  const query = searchQuery.trim().toLowerCase();
  const isFiltering = Boolean(query || selectedTag);
  const filteredNotes = notes.filter((note) => {
    if (note.isFolder) return false;
    const matchesSearch =
      !query ||
      note.title.toLowerCase().includes(query) ||
      notePages(note).some(
        (page) =>
          page.content.toLowerCase().includes(query) ||
          (page.recognizedText || '').toLowerCase().includes(query)
      );
    const matchesTag = selectedTag ? note.tags?.includes(selectedTag) : true;
    return matchesSearch && matchesTag;
  });
  const flatItems = isFiltering
    ? buildNoteTree(filteredNotes, new Set(), { flat: true, allNotes: notes })
    : [];

  const canDragNotes = Boolean((onMoveNote || onCreateFolderFromNotes) && !isFiltering);

  const canCreateFolderFromPair = (
    list: readonly Note[],
    draggedId: string,
    targetId: string
  ): boolean => {
    if (!onCreateFolderRef.current || draggedId === targetId) return false;
    const dragged = list.find((n) => n.id === draggedId);
    const target = list.find((n) => n.id === targetId);
    if (!dragged || !target || target.isFolder) return false;
    return (
      !getDescendantIds(list, draggedId).has(targetId) &&
      !getDescendantIds(list, targetId).has(draggedId)
    );
  };

  const canDropOnRow = (list: readonly Note[], draggedId: string, target: Note): boolean => {
    if (draggedId === target.id) return false;
    if (target.isFolder) return canMoveNoteUnder(list, draggedId, target.id);
    return canCreateFolderFromPair(list, draggedId, target.id);
  };

  const validFoldersFor = (noteId: string, currentParentId?: string) =>
    notes
      .filter(
        (candidate) =>
          candidate.isFolder &&
          (candidate.id === currentParentId || canMoveNoteUnder(notes, noteId, candidate.id))
      )
      .sort((a, b) => (a.title || 'Untitled Folder').localeCompare(b.title || 'Untitled Folder'));

  const openFolderInColumn = (folderId: string, colIndex: number, forceOpen = false) => {
    const current = activeFolderPathRef.current;
    const isAlreadyOpen = current[colIndex] === folderId;
    if (isAlreadyOpen && !forceOpen) {
      setOpenFolderPath(current.slice(0, colIndex));
    } else {
      setOpenFolderPath([...current.slice(0, colIndex), folderId]);
    }
  };

  const openCreateFolderPrompt = (draggedId: string, targetId: string, columnIndex: number) => {
    setRenamingFolderId(null);
    setFolderNameInput('New Folder');
    setPendingFolderPrompt({ draggedId, targetId, columnIndex, initialName: 'New Folder' });
  };

  const openRenameFolderPrompt = (folder: Note) => {
    setPendingFolderPrompt(null);
    setFolderNameInput(folder.title || 'Untitled Folder');
    setRenamingFolderId(folder.id);
  };

  const closeFolderDialog = () => {
    setPendingFolderPrompt(null);
    setRenamingFolderId(null);
    setFolderNameInput('');
  };

  const handleFolderDialogSubmit = (event: React.FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const trimmed = folderNameInput.trim() || 'Untitled Folder';
    if (pendingFolderPrompt) {
      const { draggedId, targetId, columnIndex } = pendingFolderPrompt;
      const newFolderId = onCreateFolderFromNotes?.(draggedId, targetId, trimmed) ?? null;
      closeFolderDialog();
      if (newFolderId) {
        setOpenFolderPath([...activeFolderPath.slice(0, columnIndex), newFolderId]);
      }
    } else if (renamingFolderId) {
      onRenameFolder?.(renamingFolderId, trimmed);
      closeFolderDialog();
    }
  };

  const performDropOnRow = (draggedId: string, target: Note, colIndex: number) => {
    const list = notesRef.current;
    if (target.isFolder) {
      if (canMoveNoteUnder(list, draggedId, target.id)) {
        onMoveNoteRef.current?.(draggedId, target.id);
        openFolderInColumn(target.id, colIndex, true);
      }
    } else if (canCreateFolderFromPair(list, draggedId, target.id)) {
      openCreateFolderPrompt(draggedId, target.id, colIndex);
    }
  };

  const handleRowPointerDown = (
    event: React.PointerEvent<HTMLDivElement>,
    noteId: string,
    title: string
  ) => {
    lastPointerTypeRef.current = event.pointerType;
    if (!canDragNotes || !event.isPrimary) return;

    const rowEl = event.currentTarget;
    // On coarse-pointer devices (e.g. iPad with Magic Keyboard trackpad), only
    // enable native HTML5 draggable for mouse/trackpad pointers so touch/pen
    // long-presses never trigger WebKit's native drag-lift preview.
    if (event.pointerType === 'mouse') {
      rowEl.draggable = true;
      return;
    }
    if (event.pointerType !== 'touch' && event.pointerType !== 'pen') return;
    if ((event.target as Element).closest('.notes-row-actions, .phone-note-meta')) return;

    const previousDraggable = rowEl.draggable;
    rowEl.draggable = false;
    const startX = event.clientX;
    const startY = event.clientY;
    const pointerId = event.pointerId;
    let currentX = startX;
    let currentY = startY;

    const cancelHold = () => {
      const hold = touchHoldRef.current;
      if (hold?.timer) clearTimeout(hold.timer);
      touchHoldRef.current = null;
      cancelActiveTouchHoldRef.current = null;
      lastPointerTypeRef.current = null;
      rowEl.draggable = previousDraggable && !isCoarsePointer;
      window.removeEventListener('pointermove', onMove);
      window.removeEventListener('pointerup', onUp);
      window.removeEventListener('pointercancel', onCancel);
      window.removeEventListener('touchmove', onTouchMove);
      window.removeEventListener('contextmenu', onContextMenu);
      window.removeEventListener('keydown', onKeyDown);
      rowEl.removeEventListener('touchmove', onTouchMove);
    };

    const resolveDropTarget = (
      x: number,
      y: number
    ): { rowId: string | null; colKey: string | null } => {
      const stack = typeof document.elementsFromPoint === 'function'
        ? document.elementsFromPoint(x, y)
        : [];
      for (const el of stack) {
        if (el.closest?.('[data-root-drop-zone]')) {
          return canMoveNoteUnder(notesRef.current, noteId, undefined)
            ? { rowId: null, colKey: 'root' }
            : { rowId: null, colKey: null };
        }
        const row = el.closest?.('[data-note-drop-id]') as HTMLElement | null;
        const targetId = row?.dataset.noteDropId;
        if (targetId && targetId !== noteId) {
          const targetNote = notesRef.current.find((n) => n.id === targetId);
          if (targetNote && canDropOnRow(notesRef.current, noteId, targetNote)) {
            return { rowId: targetId, colKey: null };
          }
          return { rowId: null, colKey: null };
        }
        const zone = el.closest?.('[data-column-drop-zone]') as HTMLElement | null;
        const key = zone?.dataset.columnDropZone;
        if (key) {
          const parentId = key === 'root' ? undefined : key;
          return canMoveNoteUnder(notesRef.current, noteId, parentId)
            ? { rowId: null, colKey: key }
            : { rowId: null, colKey: null };
        }
      }
      return { rowId: null, colKey: null };
    };

    const onTouchMove = (touchEvent: TouchEvent) => {
      const hold = touchHoldRef.current;
      if (!hold || !hold.active) return;
      if (touchEvent.cancelable) touchEvent.preventDefault();
    };

    const onContextMenu = (ctxEvent: MouseEvent) => {
      if (touchHoldRef.current) ctxEvent.preventDefault();
    };

    const onKeyDown = (keyEvent: KeyboardEvent) => {
      if (keyEvent.key !== 'Escape') return;
      const hold = touchHoldRef.current;
      if (!hold?.active) return;
      keyEvent.preventDefault();
      keyEvent.stopPropagation();
      cancelHold();
      clearDragState();
    };

    const onMove = (moveEvent: PointerEvent) => {
      const hold = touchHoldRef.current;
      if (!hold || moveEvent.pointerId !== hold.pointerId) return;
      currentX = moveEvent.clientX;
      currentY = moveEvent.clientY;
      if (!hold.active) {
        if (Math.hypot(currentX - hold.startX, currentY - hold.startY) >= 10) {
          cancelHold();
        }
        return;
      }
      if (moveEvent.cancelable) moveEvent.preventDefault();
      setTouchGhost({ title: hold.title, x: currentX, y: currentY });
      const { rowId, colKey } = resolveDropTarget(currentX, currentY);
      dropTargetRef.current = rowId;
      dropColumnRef.current = colKey;
      setDropTargetId(rowId);
      setDropColumnKey(colKey);
    };

    const onUp = (upEvent: PointerEvent) => {
      const hold = touchHoldRef.current;
      if (!hold || upEvent.pointerId !== hold.pointerId) return;
      const wasActive = hold.active;
      const resolved = wasActive
        ? resolveDropTarget(upEvent.clientX, upEvent.clientY)
        : { rowId: null, colKey: null };
      const { rowId, colKey } = resolved;
      cancelHold();
      if (!wasActive) return;
      suppressClickUntilRef.current = Date.now() + 350;
      clearDragState();
      if (rowId) {
        const target = notesRef.current.find((n) => n.id === rowId);
        if (target) {
          const colIndex = target.parentId
            ? activeFolderPathRef.current.indexOf(target.parentId) + 1
            : 0;
          performDropOnRow(noteId, target, Math.max(0, colIndex));
        }
      } else if (colKey) {
        const parentId = colKey === 'root' ? undefined : colKey;
        if (canMoveNoteUnder(notesRef.current, noteId, parentId)) {
          onMoveNoteRef.current?.(noteId, parentId);
        }
      }
    };

    const onCancel = (cancelEvent: PointerEvent) => {
      const hold = touchHoldRef.current;
      if (!hold || cancelEvent.pointerId !== hold.pointerId) return;
      const wasActive = hold.active;
      cancelHold();
      if (wasActive) clearDragState();
    };

    cancelActiveTouchHoldRef.current?.();
    const timer = setTimeout(() => {
      const hold = touchHoldRef.current;
      if (!hold) return;
      hold.active = true;
      hold.timer = null;
      dragIdRef.current = noteId;
      try {
        rowEl.setPointerCapture(pointerId);
      } catch {
        // Ignore if pointer capture is unavailable (e.g. synthetic test events).
      }
      setDraggingNoteId(noteId);
      setTouchGhost({ title, x: currentX, y: currentY });
    }, 350);

    touchHoldRef.current = { timer, noteId, title, startX, startY, active: false, pointerId };
    cancelActiveTouchHoldRef.current = cancelHold;
    window.addEventListener('pointermove', onMove, { passive: false });
    window.addEventListener('pointerup', onUp);
    window.addEventListener('pointercancel', onCancel);
    window.addEventListener('touchmove', onTouchMove, { passive: false });
    window.addEventListener('contextmenu', onContextMenu);
    window.addEventListener('keydown', onKeyDown);
    rowEl.addEventListener('touchmove', onTouchMove, { passive: false });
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

  const confirmDelete = (note: Note) => {
    const title = note.title || (note.isFolder ? 'Untitled Folder' : 'Untitled Note');
    const message = note.isFolder
      ? `Delete folder "${title}"? Notes inside will be moved up one level.`
      : `Delete "${title}"?`;
    if (window.confirm(message)) onDeleteNote(note.id);
  };

  const renderRow = (
    note: Note,
    options: {
      colIndex: number;
      showParentCrumb?: string;
      showSectionHeading?: string;
    }
  ) => {
    const { colIndex, showParentCrumb, showSectionHeading } = options;
    const isFolder = Boolean(note.isFolder);
    const isActive = !isFolder && note.id === activeNoteId;
    const isFolderOpen = isFolder && activeFolderPath[colIndex] === note.id;
    const folderCount = isFolder ? countNotesInFolder(notes, note.id) : 0;
    const pages = isFolder ? [] : notePages(note);
    const preview = isFolder
      ? ''
      : isPhone
        ? pages.map((page) => stripHtml(page.content).trim() || page.recognizedText?.trim()).find(Boolean)
        : stripHtml(note.content).trim();
    const hasInk = !isFolder && pages.some((page) => page.inkStrokes?.length);
    const title = note.title || (isFolder ? 'Untitled Folder' : 'Untitled Note');

    const rowDragProps = canDragNotes
      ? {
          draggable: !isCoarsePointer && !touchGhost,
          'data-note-drop-id': note.id,
          'data-folder': isFolder ? 'true' : undefined,
          'data-open': isFolderOpen ? 'true' : undefined,
          'data-dragging': draggingNoteId === note.id || undefined,
          'data-drop-target': dropTargetId === note.id || undefined,
          onPointerDown: (event: React.PointerEvent<HTMLDivElement>) =>
            handleRowPointerDown(event, note.id, title),
          onDragStart: (event: React.DragEvent<HTMLDivElement>) => {
            if (
              touchHoldRef.current ||
              lastPointerTypeRef.current === 'touch' ||
              lastPointerTypeRef.current === 'pen'
            ) {
              event.preventDefault();
              return;
            }
            dragIdRef.current = note.id;
            setDraggingNoteId(note.id);
            event.dataTransfer.setData('application/x-aura-note-id', note.id);
            event.dataTransfer.setData('text/plain', note.id);
            event.dataTransfer.effectAllowed = 'move';
          },
          onDragOver: (event: React.DragEvent<HTMLDivElement>) => {
            const draggedId = dragIdRef.current;
            if (!draggedId || !canDropOnRow(notes, draggedId, note)) {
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
            if (dropColumnRef.current !== null) {
              dropColumnRef.current = null;
              setDropColumnKey(null);
            }
          },
          onDragLeave: (event: React.DragEvent<HTMLDivElement>) => {
            if (event.currentTarget.contains(event.relatedTarget as Node | null)) return;
            if (dropTargetRef.current === note.id) {
              dropTargetRef.current = null;
              setDropTargetId(null);
            }
          },
          onDrop: (event: React.DragEvent<HTMLDivElement>) => {
            const draggedId = event.dataTransfer.getData('application/x-aura-note-id') || dragIdRef.current;
            if (!draggedId) return;
            event.preventDefault();
            event.stopPropagation();
            performDropOnRow(draggedId, note, colIndex);
            clearDragState();
          },
          onDragEnd: (event: React.DragEvent<HTMLDivElement>) => {
            if (isCoarsePointer) event.currentTarget.draggable = false;
            lastPointerTypeRef.current = null;
            clearDragState();
          },
        }
      : {
          'data-note-drop-id': note.id,
          'data-folder': isFolder ? 'true' : undefined,
          'data-open': isFolderOpen ? 'true' : undefined,
        };

    const handleActivate = (event: React.MouseEvent<HTMLButtonElement>) => {
      if (suppressClickUntilRef.current > Date.now()) {
        suppressClickUntilRef.current = 0;
        event.preventDefault();
        event.stopPropagation();
        return;
      }
      if (isFolder) {
        openFolderInColumn(note.id, colIndex);
      } else {
        if (isPhone) {
          listPosition.current = listRef.current?.scrollTop ?? 0;
          returnToNote.current = event.currentTarget;
        }
        onSelectNote(note.id);
      }
    };

    return (
      <React.Fragment key={note.id}>
        {showSectionHeading && (
          <p className="px-3 pt-3 pb-1 text-xs font-semibold text-ink-muted-light dark:text-ink-muted-dark">
            {showSectionHeading}
          </p>
        )}
        {isPhone ? (
          <div
            className={`phone-note-row relative${isFolder ? ' folder-row' : ''}`}
            data-current={isActive || undefined}
            {...rowDragProps}
          >
            <button
              type="button"
              className="phone-note-open"
              aria-current={isActive ? 'true' : undefined}
              aria-expanded={isFolder ? isFolderOpen : undefined}
              aria-label={isFolder ? `${title}, folder, ${folderCount} ${folderCount === 1 ? 'note' : 'notes'}` : title}
              onClick={handleActivate}
            >
              <span className="phone-note-title flex items-center gap-2">
                {isFolder && (
                  isFolderOpen
                    ? <FolderOpen size={17} className="flex-shrink-0 text-violet-600 dark:text-violet-300" aria-hidden="true" />
                    : <Folder size={17} className="flex-shrink-0 text-violet-600 dark:text-violet-300" aria-hidden="true" />
                )}
                <span className="truncate">{title}</span>
                {isFolder && (
                  <span
                    className="folder-count-badge ml-auto"
                    aria-label={`${folderCount} ${folderCount === 1 ? 'note' : 'notes'}`}
                  >
                    {folderCount}
                  </span>
                )}
                {isFolder && (
                  <ChevronRight size={15} className="flex-shrink-0 opacity-60" aria-hidden="true" />
                )}
              </span>
              {!isFolder && (
                <span className="phone-note-preview">
                  {preview || (hasInk ? 'Handwritten note' : 'Empty note')}
                </span>
              )}
              {showParentCrumb && (
                <span className="note-parent-crumb">
                  <CornerDownRight size={11} aria-hidden="true" /> in {showParentCrumb}
                </span>
              )}
            </button>
            <div className="phone-note-meta">
              <button
                type="button"
                className="phone-editor-action"
                aria-label={`Actions for ${title}`}
                aria-haspopup="dialog"
                onClick={() => {
                  setActionsNoteId(note.id);
                  setPhoneMoveOpen(false);
                  actionsDialog.current?.showModal();
                }}
              >
                <Ellipsis size={20} aria-hidden="true" />
              </button>
              {!isFolder && (
                <time dateTime={new Date(note.updatedAt).toISOString()}>{formatDate(note.updatedAt)}</time>
              )}
            </div>
          </div>
        ) : (() => {
          const isActionsExpanded = expandedActionsNoteId === note.id;
          const rowActionsId = `note-row-actions-${note.id}`;
          const closeRowActions = (restoreFocus = false) => {
            setExpandedActionsNoteId((current) => (current === note.id ? null : current));
            if (restoreFocus) actionsTriggerRefs.current.get(note.id)?.focus();
          };
          return (
          <div
            onKeyDown={(event) => {
              if (isActionsExpanded && event.key === 'Escape') {
                event.preventDefault();
                event.stopPropagation();
                closeRowActions(true);
              }
            }}
            className={`group relative p-3 rounded-2xl cursor-pointer transition-all ${
              isFolder
                ? `folder-row${isFolderOpen ? ' note-row-active ring-1 ring-violet-500/45 dark:ring-violet-400/50' : ' hover:bg-black/[0.04] dark:hover:bg-white/[0.06]'}`
                : isActive
                  ? 'note-row-active shadow-sm ring-1 ring-violet-500/35 dark:ring-violet-400/40'
                  : 'hover:bg-black/[0.04] dark:hover:bg-white/[0.06]'
            }`}
            {...rowDragProps}
          >
            <div className="flex items-center justify-between gap-1">
              <h3 className="font-medium text-sm text-ink-light dark:text-ink-dark truncate flex-1 min-w-0">
                <button
                  type="button"
                  aria-current={isActive ? 'true' : undefined}
                  aria-expanded={isFolder ? isFolderOpen : undefined}
                  aria-label={isFolder ? `${title}, folder, ${folderCount} ${folderCount === 1 ? 'note' : 'notes'}` : undefined}
                  className="min-h-[44px] w-full inline-flex items-center gap-2 truncate text-left after:absolute after:inset-0 after:rounded-2xl focus-visible:outline-none focus-visible:after:ring-2 focus-visible:after:ring-inset focus-visible:after:ring-violet-500"
                  onClick={handleActivate}
                >
                  {isFolder && (
                    isFolderOpen
                      ? <FolderOpen size={16} className="flex-shrink-0 text-violet-600 dark:text-violet-300" aria-hidden="true" />
                      : <Folder size={16} className="flex-shrink-0 text-violet-600 dark:text-violet-300" aria-hidden="true" />
                  )}
                  <span className="truncate">{title}</span>
                  {isFolder && (
                    <span
                      className="folder-count-badge ml-auto"
                      aria-label={`${folderCount} ${folderCount === 1 ? 'note' : 'notes'}`}
                    >
                      {folderCount}
                    </span>
                  )}
                  {isFolder && (
                    <ChevronRight size={14} className="flex-shrink-0 opacity-60" aria-hidden="true" />
                  )}
                </button>
              </h3>
              <div className={`notes-row-actions relative z-10 flex items-center flex-shrink-0 transition-opacity ${
                isActionsExpanded ? 'opacity-100' : 'opacity-0 group-hover:opacity-100 group-focus-within:opacity-100'
              }`}>
                <button
                  ref={(el) => {
                    if (el) actionsTriggerRefs.current.set(note.id, el);
                    else actionsTriggerRefs.current.delete(note.id);
                  }}
                  type="button"
                  aria-label={`Actions for ${title}`}
                  aria-expanded={isActionsExpanded}
                  aria-controls={isActionsExpanded ? rowActionsId : undefined}
                  title={isActionsExpanded ? 'Hide actions' : 'Show actions'}
                  onClick={(e) => {
                    e.stopPropagation();
                    setExpandedActionsNoteId(isActionsExpanded ? null : note.id);
                  }}
                  className="notes-row-actions-toggle min-h-[44px] min-w-[44px] inline-flex items-center justify-center rounded-xl hover:bg-black/5 dark:hover:bg-white/10 text-ink-muted-light dark:text-ink-muted-dark"
                >
                  {isActionsExpanded
                    ? <X className="w-4 h-4" aria-hidden="true" />
                    : <Ellipsis className="w-4 h-4" aria-hidden="true" />}
                </button>
              </div>
            </div>

            {isActionsExpanded && (
              <div
                id={rowActionsId}
                role="group"
                aria-label={`Actions for ${title}`}
                className="notes-row-actions notes-row-actions-panel relative z-10 flex items-center justify-end gap-1 mt-1 pt-1 border-t border-black/10 dark:border-white/10"
              >
                {isFolder && onRenameFolder && (
                  <button
                    type="button"
                    onClick={(e) => {
                      e.stopPropagation();
                      closeRowActions();
                      openRenameFolderPrompt(note);
                    }}
                    title="Rename folder"
                    aria-label={`Rename folder ${title}`}
                    className="min-h-[44px] min-w-[44px] inline-flex items-center justify-center rounded-xl hover:bg-black/5 dark:hover:bg-white/10 text-ink-muted-light dark:text-ink-muted-dark"
                  >
                    <Pencil className="w-3.5 h-3.5" aria-hidden="true" />
                  </button>
                )}
                <button
                  type="button"
                  onClick={(e) => {
                    e.stopPropagation();
                    closeRowActions();
                    onTogglePin(note.id);
                  }}
                  title={note.pinned ? 'Unpin' : 'Pin to top'}
                  aria-label={note.pinned ? 'Unpin' : 'Pin to top'}
                  aria-pressed={!!note.pinned}
                  className={`min-h-[44px] min-w-[44px] inline-flex items-center justify-center rounded-xl hover:bg-black/5 dark:hover:bg-white/10 ${
                    note.pinned ? 'text-amber-500 ring-1 ring-amber-500/40' : 'text-ink-muted-light dark:text-ink-muted-dark'
                  }`}
                >
                  <Pin className="w-3.5 h-3.5 fill-current" aria-hidden="true" />
                </button>
                <button
                  type="button"
                  onClick={(e) => {
                    e.stopPropagation();
                    closeRowActions();
                    confirmDelete(note);
                  }}
                  title={isFolder ? 'Delete folder' : 'Delete note'}
                  aria-label={isFolder ? 'Delete folder' : 'Delete note'}
                  className="min-h-[44px] min-w-[44px] inline-flex items-center justify-center rounded-xl text-red-400 hover:text-red-500 hover:bg-black/5 dark:hover:bg-white/10"
                >
                  <Trash2 className="w-3.5 h-3.5" aria-hidden="true" />
                </button>
              </div>
            )}

            {!isFolder && (
              <>
                <p className="text-xs text-ink-muted-light dark:text-ink-muted-dark line-clamp-2 mt-1 leading-relaxed">
                  {preview || (hasInk ? 'Handwritten note...' : 'Empty note')}
                </p>

                {showParentCrumb && (
                  <p className="note-parent-crumb mt-1">
                    <CornerDownRight size={11} aria-hidden="true" /> in {showParentCrumb}
                  </p>
                )}

                <div className="flex items-center justify-between mt-2 pt-1 text-[11px] text-ink-muted-light dark:text-ink-muted-dark">
                  <span>{formatDate(note.updatedAt)}</span>
                  <div className="flex items-center gap-1.5">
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
              </>
            )}
          </div>
          );
        })()}
      </React.Fragment>
    );
  };

  const sidebarWidthStyle =
    !isPhone && isOpen && !isFiltering && columns.length > 1
      ? ({
          '--sidebar-columns': columns.length,
          width: isDrawer
            ? `min(${320 + (columns.length - 1) * 248}px, calc(100vw - 20px))`
            : `min(${320 + (columns.length - 1) * 248}px, 78vw)`,
        } as React.CSSProperties)
      : undefined;

  return (
    <>
      {isOpen && isDrawer && (
        <button
          type="button"
          aria-label="Close notes list"
          tabIndex={-1}
          onClick={onToggleOpen}
          className="fixed inset-0 bg-black/20 backdrop-blur-[4px] z-30"
        />
      )}

      <aside
        id="notes-sidebar"
        aria-label="Notes list"
        data-drawer={isDrawer || undefined}
        data-columns={!isFiltering ? columns.length : 1}
        inert={!isOpen}
        hidden={isPhone && !isOpen}
        style={sidebarWidthStyle}
        onKeyDown={(event) => {
          if (isFolderDialogOpen) return;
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
        <div className="w-full h-full min-h-0 flex flex-col flex-shrink-0 notes-list-frame">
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
                  {writableNoteCount} {writableNoteCount === 1 ? 'note' : 'notes'}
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
              {isDrawer && (
                <button
                  ref={closeDrawerRef}
                  type="button"
                  onClick={onToggleOpen}
                  aria-label="Close notes list"
                  className="workspace-notes-toggle workspace-close-notes"
                >
                  <X className="w-4 h-4" />
                </button>
              )}
            </div>
          </div>

          {!isPhone && isOpen && activeNote && (
            <details
              key={activeNote.id}
              className="notes-list-actions mx-3 mb-2 rounded-xl bg-surface-subtle-light/60 dark:bg-surface-subtle-dark/60"
              onToggle={(event) => {
                if (!event.currentTarget.open) setTagEditorNoteId(undefined);
              }}
            >
              <summary className="cursor-pointer px-3 py-2 text-xs font-semibold">
                Note actions
                {isSaving && <span className="float-right font-normal" role="status">Saving…</span>}
              </summary>
              <div className="space-y-2 px-3 pb-3">
                <div className="flex flex-wrap gap-2">
                  <button
                    type="button"
                    className="ribbon-command min-h-[44px]"
                    aria-expanded={tagEditorNoteId === activeNote.id}
                    onMouseDown={(event) => event.stopPropagation()}
                    onClick={() => setTagEditorNoteId(tagEditorNoteId === activeNote.id ? undefined : activeNote.id)}
                  >
                    <Tag size={14} aria-hidden="true" /> Tags
                  </button>
                  <button type="button" className="ribbon-command min-h-[44px]" onClick={() => onExport()}>
                    <FileDown size={14} aria-hidden="true" /> Export note
                  </button>
                </div>
                {tagEditorNoteId === activeNote.id && (
                  <TagEditor
                    tags={activeNote.tags ?? []}
                    allTags={allTags}
                    onChange={onUpdateTags}
                    onClose={() => setTagEditorNoteId(undefined)}
                  />
                )}
                {onMoveNote && (
                  <label className="block pt-1 text-xs">
                    <span className="block mb-1 font-medium text-ink-muted-light dark:text-ink-muted-dark">
                      Folder
                    </span>
                    <select
                      aria-label="Folder"
                      value={activeNote.parentId ?? ''}
                      onChange={(event) => {
                        const nextParent = event.target.value || undefined;
                        onMoveNote(activeNote.id, nextParent);
                      }}
                      className="w-full min-h-[38px] rounded-xl border border-black/10 dark:border-white/15 bg-white/70 dark:bg-white/10 px-2.5 text-xs text-ink-light dark:text-ink-dark"
                    >
                      <option value="">Top level</option>
                      {validFoldersFor(activeNote.id, activeNote.parentId).map((folder) => (
                        <option key={folder.id} value={folder.id}>
                          {folder.title || 'Untitled Folder'}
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

          {/* OneNote-style Miller columns (collapses to a single flat column when filtering) */}
          <div
            ref={columnsRef}
            className="notes-columns"
            data-multi-column={!isFiltering && columns.length > 1 || undefined}
            data-dragging-active={Boolean(touchGhost) || undefined}
          >
            {(isFiltering ? [undefined] : columns).map((parentId, colIndex) => {
              const colKey = parentId ?? 'root';
              const folder = !isFiltering && parentId ? notesById.get(parentId) : undefined;
              const folderTitle = folder?.title || 'Untitled Folder';
              const folderCount = !isFiltering && parentId ? countNotesInFolder(notes, parentId) : 0;
              const items = isFiltering
                ? flatItems.map((entry) => entry.note)
                : getColumnItems(notes, parentId);

              return (
                <section
                  key={colKey}
                  className="notes-column"
                  aria-label={folder ? `Folder ${folderTitle}` : 'All notes'}
                  data-column-index={colIndex}
                  data-column-parent-id={colKey}
                >
                  {folder && (
                    <header className="notes-column-header">
                      <button
                        type="button"
                        className="notes-column-btn"
                        aria-label={`Close ${folderTitle}`}
                        onClick={() => setOpenFolderPath(activeFolderPath.slice(0, colIndex - 1))}
                      >
                        <ChevronLeft size={16} aria-hidden="true" />
                      </button>
                      <div className="min-w-0 flex-1 flex items-center gap-1.5">
                        <span className="truncate font-semibold text-sm">{folderTitle}</span>
                        <span
                          className="folder-count-badge"
                          aria-label={`${folderCount} ${folderCount === 1 ? 'note' : 'notes'}`}
                        >
                          {folderCount}
                        </span>
                      </div>
                      <button
                        type="button"
                        className="notes-column-btn"
                        title={`New note in ${folderTitle}`}
                        aria-label={`New note in ${folderTitle}`}
                        onClick={() => onCreateNote(undefined, folder.id)}
                      >
                        <Plus size={16} aria-hidden="true" />
                      </button>
                    </header>
                  )}

                  <div
                    ref={colIndex === 0 ? listRef : undefined}
                    data-column-drop-zone={!isFiltering ? colKey : undefined}
                    data-drop-target={!isFiltering && dropColumnKey === colKey || undefined}
                    className="notes-list-items min-h-0 flex-1 overflow-y-auto px-2 space-y-1.5 pb-4"
                    onDragOver={(event) => {
                      if (!canDragNotes || !dragIdRef.current) return;
                      if ((event.target as Element).closest('[data-note-drop-id]')) return;
                      if (!canMoveNoteUnder(notes, dragIdRef.current, parentId)) return;
                      event.preventDefault();
                      event.dataTransfer.dropEffect = 'move';
                      if (dropColumnRef.current !== colKey) {
                        dropColumnRef.current = colKey;
                        setDropColumnKey(colKey);
                      }
                      if (dropTargetRef.current !== null) {
                        dropTargetRef.current = null;
                        setDropTargetId(null);
                      }
                    }}
                    onDragLeave={(event) => {
                      if (event.currentTarget.contains(event.relatedTarget as Node | null)) return;
                      if (dropColumnRef.current === colKey) {
                        dropColumnRef.current = null;
                        setDropColumnKey(null);
                      }
                    }}
                    onDrop={(event) => {
                      if (!canDragNotes) return;
                      if ((event.target as Element).closest('[data-note-drop-id]')) return;
                      const draggedId =
                        event.dataTransfer.getData('application/x-aura-note-id') || dragIdRef.current;
                      if (!draggedId) return;
                      event.preventDefault();
                      if (canMoveNoteUnder(notes, draggedId, parentId)) {
                        onMoveNote?.(draggedId, parentId);
                      }
                      clearDragState();
                    }}
                  >
                    {!isFiltering && colIndex === 0 && draggingNote?.parentId && canDragNotes && (
                      <div
                        data-root-drop-zone="true"
                        data-drop-target={dropColumnKey === 'root' || undefined}
                        className="notes-root-drop-zone"
                        onDragOver={(event) => {
                          const draggedId = dragIdRef.current;
                          if (!draggedId || !canMoveNoteUnder(notes, draggedId, undefined)) return;
                          event.preventDefault();
                          event.stopPropagation();
                          event.dataTransfer.dropEffect = 'move';
                          if (dropColumnRef.current !== 'root') {
                            dropColumnRef.current = 'root';
                            setDropColumnKey('root');
                          }
                        }}
                        onDrop={(event) => {
                          const draggedId =
                            event.dataTransfer.getData('application/x-aura-note-id') || dragIdRef.current;
                          if (!draggedId) return;
                          event.preventDefault();
                          event.stopPropagation();
                          if (canMoveNoteUnder(notes, draggedId, undefined)) {
                            onMoveNote?.(draggedId, undefined);
                          }
                          clearDragState();
                        }}
                      >
                        Drop here to move to top level
                      </div>
                    )}

                    {items.length === 0 ? (
                      <div className="py-10 text-center text-xs text-ink-muted-light dark:text-ink-muted-dark">
                        {folder ? 'Drop notes here' : notes.length ? 'No notes found' : 'No notes yet'}
                      </div>
                    ) : (
                      items.map((note, index) => {
                        const showParentCrumb = isFiltering ? flatItems[index]?.parentTitle : undefined;
                        const showSectionHeading =
                          isPhone &&
                          colIndex === 0 &&
                          !query &&
                          (index === 0 || (items[index - 1].pinned && !note.pinned))
                            ? note.pinned
                              ? 'Pinned'
                              : 'Recent'
                            : undefined;
                        return renderRow(note, { colIndex, showParentCrumb, showSectionHeading });
                      })
                    )}
                  </div>
                </section>
              );
            })}
          </div>

          {touchGhost && typeof document !== 'undefined' && createPortal(
            <div
              className="note-drag-ghost"
              aria-hidden="true"
              style={{
                left: `${touchGhost.x}px`,
                top: `${Math.max(48, touchGhost.y)}px`,
              }}
            >
              {touchGhost.title}
            </div>,
            document.body
          )}

          {isFolderDialogOpen && (
            <div
              className="fixed inset-0 z-50 flex items-center justify-center p-4 lg-modal-backdrop"
              onClick={(event) => {
                if (event.target === event.currentTarget) closeFolderDialog();
              }}
              onKeyDown={(event) => {
                if (event.key === 'Escape') {
                  event.stopPropagation();
                  closeFolderDialog();
                }
              }}
            >
              <form
                role="dialog"
                aria-modal="true"
                aria-labelledby={folderDialogTitle}
                onSubmit={handleFolderDialogSubmit}
                className="lg-modal-card w-full max-w-sm rounded-3xl p-5 space-y-4 text-ink-light dark:text-ink-dark"
              >
                <div className="flex items-center gap-2.5">
                  <div className="w-9 h-9 rounded-2xl bg-violet-100 text-violet-700 dark:bg-violet-900/40 dark:text-violet-300 grid place-items-center flex-shrink-0">
                    <Folder size={18} aria-hidden="true" />
                  </div>
                  <div className="min-w-0">
                    <h2 id={folderDialogTitle} className="text-base font-semibold tracking-tight">
                      {pendingFolderPrompt ? 'Create folder' : 'Rename folder'}
                    </h2>
                    <p className="text-xs text-ink-muted-light dark:text-ink-muted-dark">
                      {pendingFolderPrompt
                        ? 'Group these notes together in a new folder.'
                        : 'Enter a new name for this folder.'}
                    </p>
                  </div>
                </div>

                <input
                  ref={folderInputRef}
                  type="text"
                  aria-label="Folder name"
                  placeholder="Folder name"
                  value={folderNameInput}
                  onChange={(event) => setFolderNameInput(event.target.value)}
                  className="w-full min-h-[44px] rounded-2xl border border-black/15 dark:border-white/20 bg-white/80 dark:bg-white/10 px-3.5 text-base text-ink-light dark:text-ink-dark outline-none focus:ring-2 focus:ring-violet-500"
                />

                <div className="flex items-center justify-end gap-2 pt-1">
                  <button
                    type="button"
                    onClick={closeFolderDialog}
                    className="min-h-[44px] px-4 rounded-2xl text-sm font-medium text-ink-muted-light dark:text-ink-muted-dark hover:bg-black/5 dark:hover:bg-white/10"
                  >
                    Cancel
                  </button>
                  <button
                    type="submit"
                    className="min-h-[44px] px-4 rounded-2xl text-sm font-semibold bg-violet-600 hover:bg-violet-700 text-white shadow-sm active:scale-95 transition"
                  >
                    {pendingFolderPrompt ? 'Create Folder' : 'Save'}
                  </button>
                </div>
              </form>
            </div>
          )}

          {isPhone && (
            <dialog
              ref={actionsDialog}
              className="phone-pages phone-note-actions"
              aria-labelledby={actionsTitle}
              onClick={(event) => {
                if (event.target === event.currentTarget) event.currentTarget.close();
              }}
              onClose={() => {
                setActionsNoteId(undefined);
                setTagEditorNoteId(undefined);
                setPhoneMoveOpen(false);
              }}
            >
              <div className="phone-pages-content">
                <header>
                  <h2 id={actionsTitle}>
                    {actionsNote?.title || (actionsNote?.isFolder ? 'Folder actions' : 'Note actions')}
                  </h2>
                  <button
                    type="button"
                    className="phone-editor-action"
                    aria-label="Close note actions"
                    onClick={() => actionsDialog.current?.close()}
                  >
                    <X size={20} aria-hidden="true" />
                  </button>
                </header>
                {actionsNote && (
                  <div className="phone-note-action-list">
                    <button
                      type="button"
                      onClick={() => {
                        actionsDialog.current?.close();
                        onTogglePin(actionsNote.id);
                      }}
                    >
                      <Pin size={17} aria-hidden="true" /> {actionsNote.pinned ? 'Unpin' : 'Pin'}
                    </button>
                    {actionsNote.isFolder && onRenameFolder && (
                      <button
                        type="button"
                        onClick={() => {
                          const target = actionsNote;
                          actionsDialog.current?.close();
                          openRenameFolderPrompt(target);
                        }}
                      >
                        <Pencil size={17} aria-hidden="true" /> Rename folder
                      </button>
                    )}
                    {onMoveNote && (
                      <>
                        <button
                          type="button"
                          aria-expanded={phoneMoveOpen}
                          onClick={() => setPhoneMoveOpen((open) => !open)}
                        >
                          <CornerDownRight size={17} aria-hidden="true" /> Move to folder…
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
                            {validFoldersFor(actionsNote.id, actionsNote.parentId)
                              .filter((candidate) => candidate.id !== actionsNote.parentId)
                              .map((candidate) => (
                                <button
                                  key={candidate.id}
                                  type="button"
                                  className="flex w-full items-center gap-2 min-h-[44px] rounded-xl px-3 text-sm text-left truncate hover:bg-black/5 dark:hover:bg-white/10"
                                  onClick={() => {
                                    onMoveNote(actionsNote.id, candidate.id);
                                    actionsDialog.current?.close();
                                  }}
                                >
                                  <Folder size={14} className="flex-shrink-0 opacity-70" aria-hidden="true" />
                                  <span className="truncate">{candidate.title || 'Untitled Folder'}</span>
                                </button>
                              ))}
                          </div>
                        )}
                      </>
                    )}
                    {!actionsNote.isFolder && (
                      <>
                        <button
                          type="button"
                          aria-expanded={tagEditorNoteId === actionsNote.id}
                          onClick={() =>
                            setTagEditorNoteId(tagEditorNoteId === actionsNote.id ? undefined : actionsNote.id)
                          }
                        >
                          <Tag size={17} aria-hidden="true" /> Edit tags
                        </button>
                        {tagEditorNoteId === actionsNote.id && (
                          <TagEditor
                            tags={actionsNote.tags ?? []}
                            allTags={allTags}
                            dismissOnOutsideClick={false}
                            onChange={(tags) => onUpdateTags(tags, actionsNote.id)}
                            onClose={() => setTagEditorNoteId(undefined)}
                          />
                        )}
                        <button
                          type="button"
                          onClick={() => {
                            actionsDialog.current?.close();
                            onExport(actionsNote.id);
                          }}
                        >
                          <FileDown size={17} aria-hidden="true" /> Export note
                        </button>
                      </>
                    )}
                    <button
                      type="button"
                      className="phone-delete-note"
                      onClick={() => {
                        actionsDialog.current?.close();
                        confirmDelete(actionsNote);
                      }}
                    >
                      <Trash2 size={17} aria-hidden="true" />{' '}
                      {actionsNote.isFolder ? 'Delete folder' : 'Delete note'}
                    </button>
                  </div>
                )}
              </div>
            </dialog>
          )}

          {/* App shortcuts */}
          <div className={`notes-list-shortcuts p-3 border-t border-surface-subtle-light dark:border-surface-subtle-dark flex-shrink-0${isPhone ? '' : ' space-y-1.5'}`}>
            <button
              type="button"
              onClick={onOpenSettings}
              aria-label="Open settings"
              className="w-full flex items-center gap-2 px-3 py-2 text-xs font-semibold rounded-xl bg-surface-subtle-light/60 dark:bg-surface-subtle-dark/60 text-ink-light dark:text-ink-dark hover:bg-surface-subtle-light dark:hover:bg-surface-subtle-dark border border-surface-subtle-light dark:border-surface-subtle-dark transition active:scale-95"
            >
              <Settings size={14} />
              <span>Settings</span>
            </button>
            {onOpenSync && (
              <button
                onClick={onOpenSync}
                aria-label={isSyncing ? 'Syncing notes' : 'Cross-device sync'}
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
                onClick={onDownloadApp}
                aria-label="Download app on home screen"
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
