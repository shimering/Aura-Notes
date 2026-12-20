import React, { useRef, useEffect, useLayoutEffect, useState, useCallback, useMemo, useImperativeHandle, forwardRef } from 'react';
import { flushSync } from 'react-dom';
import { loadWriting, refineInk } from '../utils/writing';
import { Stroke, StrokePoint, PenTool, InkBackground, EraserMode, SelectMode, TextBlockLayout, PageLayout, NoteArrow, ArrowKind } from '../types/note';
import { renderStroke, renderStrokeSegments, eraseStrokesNearPoint, eraseStrokesPartial } from '../utils/inkSmoothing';
import { elementRank, inkRank, layerRanks, paintOrderedInk, stepLayers, type LayerItem } from '../utils/pageLayers';
import { InkHistory } from '../utils/inkHistory';
import { isLightInk } from '../utils/inkBackground';
import {
  applyInkTransform,
  Bounds,
  composeTextBlockLayout,
  getStrokesBounds,
  hitTestStroke,
  IDENTITY_INK_TRANSFORM,
  IDENTITY_TEXT_BLOCK_LAYOUT,
  InkTransform,
  isIdentityTextBlockLayout,
  isIdentityTransform,
  MarqueeGeometry,
  marqueeSelectsTextBlock,
  Point,
  pointInBounds,
  selectStrokeIds,
  transformTextBlockPoint,
  transformBounds,
  transformPoint,
  unionBounds
} from '../utils/inkSelection';
import { SelectionOverlay, TextWidthHandle, ResizeCorner } from './SelectionOverlay';
import { MoveDiagonal2, Zap } from 'lucide-react';
import { isSpenHardwareKeyEvent } from '../utils/spenDetection';
import { createSpenGesture } from '../utils/spenGesture';
import { PenToolbar } from './PenToolbar';
import { NoteRibbon, type RibbonSelection } from './NoteRibbon';
import type { InsertionPosition, TextEditorRef } from './TextEditor';
import {
  boxPlacement, boxSelector, measureBox, measurePicture, offsetWithin, pageBoxPlacement,
  pointInTextLayer, snapObjectMove, transformBox, transformPicture,
} from '../utils/pageObjects';
import { acceptsImageDrag, droppedPictures } from '../utils/droppedPictures';
import { clipboardTable } from '../utils/clipboardTable';
import { TableTouchControls, tableTracks, type CountPreview } from './TableTouchControls';
import { tableGrid, changeTableShape, resizeGroup, setTableCount, moveCells, moveDestination, selectionCorners, type GridPosition } from '../utils/noteTable';
import { cellRange, mergeCells, unmergeCell, dimensionSize, dimensionTarget, pasteTableAt, setTableDimension, tableBoxSelector } from '../utils/noteTable';
import { TableResizeHandles, type TableResizeAxis } from './TableResizeHandles';
import { CellActionMenu } from './CellActionMenu';
import { TableToolbar } from './TableToolbar';
import { useTabletTools } from './TabletTools';
import { SPenQuickMenu } from './SPenQuickMenu';
import { DocumentScannerModal } from './DocumentScannerModal';
import { imageElementToFile, saveImageFile, shareImageFile } from '../utils/imageExport';
import { extractMediaId, getMediaObjectUrl } from '../services/mediaService';
import { NoteArrowLayer } from './NoteArrowLayer';
import {
  ARROW_SNAP_DISTANCE,
  arrowControlPoint,
  arrowGeometry,
  snapArrowPoint,
  withArrowKind,
  type ArrowTarget,
} from '../utils/noteArrows';
import {
  CANVAS_MAX_BITMAP_SIZE,
  CANVAS_SCREEN_SIZE,
  CANVAS_TEXT_INSET,
  clampPageZoom,
  getCanvasSize,
  getFitWidthZoom,
  getPageSize,
  isCanvasLayout,
  PAGE_ZOOM_STEP,
  type PageSize
} from '../utils/pageLayout';
import {
  Eraser,
  Sparkles,
  ClipboardCopy,
  ClipboardPaste,
  Download,
  Share2,
  Trash2,
  ZoomIn,
  ZoomOut,
  Maximize2,
  RotateCw, Pencil, Image, BringToFront, SendToBack, MoveRight, Spline,
  type LucideIcon
} from 'lucide-react';

export interface InkCanvasRef {
  getCanvasElement: () => HTMLCanvasElement | null;
  exportImageData: () => ImageData | null;
  exportDataUrl: () => string;
  undo: () => void;
  redo: () => void;
  clear: () => void;
}

interface InkCanvasProps {
  noteId: string;
  keyboardOpen?: boolean;
  editingBox?: HTMLElement | null;
  strokes: Stroke[];
  onChangeStrokes: (strokes: Stroke[]) => void;
  onInkActivity?: () => void;
  onScribbleToText: () => void;
  /** Asks the page to focus the text caret (Text tool, finger tap). */
  onRequestTextFocus?: () => void;
  /** Reports the active tool so the host can reflect it in the text sheet. */
  onToolChange?: (tool: PenTool) => void;
  isPhone?: boolean;
  isTablet?: boolean;
  tabletTabs?: HTMLElement | null;
  /** The note's typed text, drawn between the back and front ink layers. */
  textLayer?: React.ReactNode;
  textEditor?: React.RefObject<TextEditorRef | null>;
  background?: InkBackground;
  onChangeBackground?: (background: InkBackground) => void;
  /** Page surface colour; undefined keeps the default paper (A4) or desk (canvas). */
  pdfImage?: string;
  pageColor?: string;
  onPageColorChange?: (color?: string) => void;
  /** A4 orientation of the note sheet. */
  pageLayout?: PageLayout;
  onChangePageLayout?: (layout: PageLayout) => void;
  /** Placement inherited from notes created before independent objects. */
  textLayout?: TextBlockLayout;
  /** Map-chart arrows drawn over this page's objects. */
  layerOrder?: string[];
  onChangeLayerOrder?: (order: string[]) => void;
  arrows?: NoteArrow[];
  onChangeArrows?: (arrows: NoteArrow[]) => void;
  defaultTool?: PenTool;
  defaultColor?: string;
  defaultWidth?: number;
  defaultEraserWidth?: number;
  defaultEraserMode?: EraserMode;
  defaultStylusOnly?: boolean;
  onChangeStylusOnly?: (stylusOnly: boolean) => void;
  /** Hold time (Settings) before the S Pen button arms the eraser. */
  spenHoldEraseMs?: number;
  /** Whether a double-press of the S Pen button opens the quick palette (Settings). */
  spenDoublePressOpensMenu?: boolean;
}

// Global AudioContext Singleton (prevents hardware exhaustion & browser crash)
let sharedAudioCtx: AudioContext | null = null;

function playToggleAudioFeedback(isEraser: boolean) {
  try {
    if (typeof window === 'undefined') return;
    const AudioContextClass = window.AudioContext || (window as any).webkitAudioContext;
    if (!AudioContextClass) return;
    if (!sharedAudioCtx || sharedAudioCtx.state === 'closed') {
      sharedAudioCtx = new AudioContextClass();
    }
    if (sharedAudioCtx.state === 'suspended') {
      sharedAudioCtx.resume().catch(() => {});
    }

    const osc = sharedAudioCtx.createOscillator();
    const gain = sharedAudioCtx.createGain();
    osc.connect(gain);
    gain.connect(sharedAudioCtx.destination);

    // Eraser is a lower descending tone, Pen is a bright ascending chime
    const startFreq = isEraser ? 360 : 720;
    const endFreq = isEraser ? 200 : 980;
    osc.type = 'sine';
    osc.frequency.setValueAtTime(startFreq, sharedAudioCtx.currentTime);
    osc.frequency.exponentialRampToValueAtTime(endFreq, sharedAudioCtx.currentTime + 0.07);

    gain.gain.setValueAtTime(0.08, sharedAudioCtx.currentTime);
    gain.gain.exponentialRampToValueAtTime(0.001, sharedAudioCtx.currentTime + 0.07);

    osc.start();
    osc.stop(sharedAudioCtx.currentTime + 0.07);
  } catch {}
}

const INK_UI_CONTROL_SELECTOR = 'button, [role="button"], input, label, select';

const SPEN_HOLD_ERASE_MS = 250;

const SELECTION_TAP_SLOP = 7;

type TransformKind = 'move' | 'resize' | 'rotate' | 'width';

/** One captured S Pen sample for on-device diagnostics. */
type SpenLogEntry = {
  t: number;
  kind: string;
  pointerType?: string;
  buttons?: number;
  button?: number;
  pressure?: number;
  contact?: boolean;
  tool: 'pen' | 'eraser';
  note?: string;
};

/** Value payload for a new log sample (timestamp, tool and kind are added). */
type SpenLogSample = Omit<SpenLogEntry, 't' | 'kind' | 'tool'>;

const OBJECT_HOLD_MS = 480;
/** Hold a touch this long to select a text box, picture, table, ink or arrow. */
const OBJECT_SELECT_HOLD_MS = 1000;
const TEXT_DOUBLE_TAP_MS = 350;
const SNAP_DISTANCE = 10;

type ObjectHit = {
  key: string | HTMLElement;
  depth?: number;
  ids: string[];
  bounds: Bounds;
  box?: HTMLElement;
  picture?: HTMLImageElement;
  cell?: HTMLTableCellElement | null;
};

type TouchTap = { pointer: number; client: Point; run: () => void; hold?: number };

type PasteMenu = { point: Point; client: Point; noteId: string; useSystemPaste?: boolean };

function inkObjectKey(stroke: Stroke) {
  return stroke.groupId ? `drawing:${stroke.groupId}` : `stroke:${stroke.id}`;
}

function inkObjects(strokes: Stroke[]) {
  const objects = new Map<string, Stroke[]>();
  for (const stroke of strokes) {
    const key = inkObjectKey(stroke);
    const group = objects.get(key);
    if (group) group.push(stroke);
    else objects.set(key, [stroke]);
  }
  return objects;
}

function tableCellAt(box: HTMLElement, client: Point, fallback = true) {
  return Array.from(box.querySelectorAll<HTMLTableCellElement>('td, th')).find((cell) => {
    const rect = cell.getBoundingClientRect();
    return pointInBounds(client, rect);
  }) ?? (fallback ? box.querySelector<HTMLTableCellElement>('td, th') : null);
}

function ribbonButton(label: string, Icon: LucideIcon, action: () => void) {
  return (
    <button type="button" className="ribbon-command" onMouseDown={(event) => event.preventDefault()} onClick={action}>
      <Icon size={16} /> {label}
    </button>
  );
}

const SPEN_LOG_LIMIT = 300;
const SPEN_LOG_RENDER_LIMIT = 60;

/**
 * True while interacting with ink UI (toolbar, eraser popover, S Pen menu).
 * S Pen button handling must not arm/disarm the eraser or swallow taps there.
 */
function isInkUiTarget(target: EventTarget | null): boolean {
  return (
    typeof Element !== 'undefined' &&
    target instanceof Element &&
    !!target.closest('[data-ink-ui]:not([data-ink-ui=page-viewport])')
  );
}

function findInkUiControl(target: EventTarget | null): HTMLElement | null {
  if (typeof Element === 'undefined' || !(target instanceof Element)) return null;
  const control = target.closest<HTMLElement>(INK_UI_CONTROL_SELECTOR);
  if (!control) return null;
  if (control instanceof HTMLButtonElement && control.disabled) return null;
  return control;
}

export const InkCanvas = forwardRef<InkCanvasRef, InkCanvasProps>(({
  noteId,
  keyboardOpen,
  editingBox,
  strokes,
  onChangeStrokes,
  onInkActivity,
  onScribbleToText,
  onRequestTextFocus,
  onToolChange,
  isPhone = false,
  isTablet = false,
  tabletTabs,
  textLayer,
  textEditor,
  background = 'none',
  onChangeBackground,
  pdfImage,
  pageColor,
  onPageColorChange,
  pageLayout = 'portrait',
  onChangePageLayout,
  textLayout,
  layerOrder, onChangeLayerOrder,
  arrows = [],
  onChangeArrows,
  defaultTool = 'fountain',
  defaultColor,
  defaultWidth = 4,
  defaultEraserWidth = 24,
  defaultEraserMode = 'object',
  defaultStylusOnly = true,
  onChangeStylusOnly,
  spenHoldEraseMs = SPEN_HOLD_ERASE_MS,
  spenDoublePressOpensMenu = true
}, ref) => {
  const canvasRef = useRef<HTMLCanvasElement>(null);
  // Ink assigned to the note's back layer is painted on this canvas, behind the text.
  const layers = useMemo(() => layerRanks(layerOrder), [layerOrder]);
  const orderedInkRef = useRef<HTMLDivElement>(null);
  const backCanvasRef = useRef<HTMLCanvasElement>(null);
  const containerRef = useRef<HTMLDivElement>(null);
  const scrollRef = useRef<HTMLDivElement>(null);

  // ---- Page sheet: A4 size, orientation and zoom -------------------------
  const pageSize = useMemo(() => getPageSize(pageLayout), [pageLayout]);
  const isCanvas = isCanvasLayout(pageLayout);
  const [canvasObjectEdges, setCanvasObjectEdges] = useState<Point>({ x: 0, y: 0 });
  const inkBounds = useMemo(() => isCanvas ? getStrokesBounds(strokes) : null, [isCanvas, strokes]);
  const canvasSize: PageSize = getCanvasSize(
    Math.max(canvasObjectEdges.x, inkBounds ? inkBounds.x + inkBounds.width : 0),
    Math.max(canvasObjectEdges.y, inkBounds ? inkBounds.y + inkBounds.height : 0),
  );
  const [resolvedPdfImage, setResolvedPdfImage] = useState<string | undefined>(pdfImage);

  useEffect(() => {
    const mediaId = extractMediaId(pdfImage);
    if (!mediaId) {
      setResolvedPdfImage(pdfImage);
      return;
    }
    let cancelled = false;
    setResolvedPdfImage(pdfImage);
    void getMediaObjectUrl(mediaId).then((objectUrl) => {
      if (!cancelled && objectUrl) setResolvedPdfImage(objectUrl);
    });
    return () => {
      cancelled = true;
    };
  }, [pdfImage]);

  const sheetWidth = isCanvas ? canvasSize.width : pageSize.width;
  /** Measured A4 height, including text that flows beyond the minimum. */
  const [pageHeight, setPageHeight] = useState<number>(pageSize.height);
  const sheetHeight = isCanvas ? canvasSize.height : Math.max(pageHeight, pageSize.height);
  const [zoom, setZoom] = useState<number>(1);
  const zoomRef = useRef<number>(1);
  /** Device-pixel scale of the bitmap currently backing the canvases. */
  const renderScaleRef = useRef<number>(
    typeof window === 'undefined' ? 1 : window.devicePixelRatio || 1
  );
  /** Focal point captured before a zoom change, applied after React paints. */
  const zoomAnchorRef = useRef<{
    clientX: number;
    clientY: number;
    pageX: number;
    pageY: number;
  } | null>(null);
  /** Open two-finger gesture and its starting geometry. */
  const isPinchingRef = useRef<boolean>(false);
  /** Number of fingers currently touching the page viewport. */
  const touchCountRef = useRef<number>(0);

  // Detect dark mode for initial ink color
  const isDarkMode = typeof document !== 'undefined' && document.documentElement.classList.contains('dark');

  const [selectedTool, setSelectedTool] = useState<PenTool>(isTablet ? defaultTool : 'text');
  const [drawRequest, setDrawRequest] = useState(0);
  const [penColor, setPenColor] = useState<string>(defaultColor || (isDarkMode ? '#ffffff' : '#1e293b'));
  /** A tinted sheet stays pastel for dark ink and deepens for light ink. */
  const tintTone: 'light' | 'dark' | undefined = pageColor ? (isLightInk(penColor) ? 'dark' : 'light') : undefined;
  const [writing, setWriting] = useState(loadWriting);
  const penDot = useRef(false);
  const [penWidth, setPenWidth] = useState<number>(defaultWidth);
  const [eraserWidth, setEraserWidth] = useState<number>(defaultEraserWidth);
  const [eraserMode, setEraserMode] = useState<EraserMode>(defaultEraserMode);
  const [isStylusOnly, setIsStylusOnly] = useState<boolean>(defaultStylusOnly);
  const isStylusOnlyRef = useRef<boolean>(isStylusOnly);
  isStylusOnlyRef.current = isStylusOnly;
  const activeTouchDrawPointerRef = useRef<number | null>(null);

  // ---- Select tool: marquee, selection frame, live transform ---------------
  const [selectMode, setSelectMode] = useState<SelectMode>('rect');
  const selectModeRef = useRef<SelectMode>('rect');
  const [selectedIds, setSelectedIds] = useState<string[]>([]);
  const selectedIdsRef = useRef<string[]>([]);
  const [selectedPictures, setSelectedPictures] = useState<HTMLImageElement[]>([]);
  const selectedPicturesRef = useRef<HTMLImageElement[]>([]);
  const [pictureError, setPictureError] = useState('');
  const [scannerOpen, setScannerOpen] = useState(false);
  const scannerTriggerRef = useRef<HTMLElement | null>(null);
  const closeScanner = useCallback(() => {
    setScannerOpen(false);
    const trigger = scannerTriggerRef.current;
    scannerTriggerRef.current = null;
    if (trigger && typeof trigger.focus === 'function') {
      requestAnimationFrame(() => trigger.focus());
    }
  }, []);
  const saveSelectedPicture = useCallback(async (image: HTMLImageElement) => {
    setPictureError('');
    try {
      const file = await imageElementToFile(image);
      saveImageFile(file);
    } catch (error) {
      setPictureError(error instanceof Error ? error.message : 'Could not save the image.');
    }
  }, []);
  const shareSelectedPicture = useCallback(async (image: HTMLImageElement) => {
    setPictureError('');
    try {
      const file = await imageElementToFile(image);
      await shareImageFile(file, image.alt || 'Aura Notes image');
    } catch (error) {
      setPictureError(error instanceof Error ? error.message : 'Could not share the image.');
    }
  }, []);
  const selectionPointerRef = useRef<number | null>(null);
  const selectionStartClient = useRef<Point | null>(null);
  const selectionDragged = useRef(false);
  const [selectedBoxes, setSelectedBoxes] = useState<HTMLElement[]>([]);
  const [selectedTextBox, setSelectedTextBox] = useState<HTMLElement | null>(null);
  const lastTextTap = useRef<{ box: HTMLElement | null; client: Point; time: number } | null>(null);
  const canvasPointerType = useRef('');
  const selectedBoxesRef = useRef<HTMLElement[]>([]);
  const [tableCell, setTableCell] = useState<HTMLTableCellElement | null>(null);
  const [cellMenu, setCellMenu] = useState<(Point & { panel?: boolean }) | null>(null);
  const [axisSelection, setAxisSelection] = useState<TableResizeAxis | null>(null);
  const [resizePoints, setResizePoints] = useState<number | null>(null);
  const [countPreview, setCountPreview] = useState<CountPreview | null>(null);
  const [wholeTable, setWholeTable] = useState(false);
  const [cellEnd, setCellEnd] = useState<HTMLTableCellElement | null>(null);
  // Explicit Select cells keeps the first corner pinned. A direct handle
  // selection collapses normally on the next tap.
  const extendCells = useRef(false);
  const cellDrag = useRef<{ pointer: number; start: HTMLTableCellElement; moved: boolean } | null>(null);
  const [editActions, setEditActions] = useState(false);
  const [marquee, setMarquee] = useState<MarqueeGeometry | null>(null);
  const marqueeRef = useRef<MarqueeGeometry | null>(null);
  const [liveTransform, setLiveTransform] = useState<InkTransform | null>(null);
  const liveTransformRef = useRef<InkTransform | null>(null);
  const transformDragRef = useRef(false);
  // Arrow editing lives in its own layer, so it reports its drag here to keep
  // one finger moving the arrow from also panning the desk underneath it.
  const arrowDragRef = useRef(false);
  const setArrowDragging = useCallback((dragging: boolean) => {
    arrowDragRef.current = dragging;
  }, []);
  const transformingObjects = useRef(new Set<HTMLElement>());
  const transformingHover = useRef(false);
  const transformCleanupRef = useRef<(() => void) | null>(null);
  const selectionBoundsRef = useRef<Bounds | null>(null);
  const textLayerRef = useRef<HTMLDivElement>(null);
  const textBlockLayout = textLayout ?? IDENTITY_TEXT_BLOCK_LAYOUT;
  const textBlockLayoutRef = useRef(textBlockLayout);
  textBlockLayoutRef.current = textBlockLayout;
  const [objectSizeVersion, setObjectSizeVersion] = useState(0);
  const replacementInput = useRef<HTMLInputElement>(null);
  const stopPanMomentum = useRef<(() => void) | null>(null);
  const [hoveredObject, setHoveredObject] = useState<ObjectHit | null>(null);
  const hoveredObjectRef = useRef<ObjectHit | null>(null);
  const setHover = useCallback((object: ObjectHit | null) => {
    if (hoveredObjectRef.current?.key === object?.key) return;
    hoveredObjectRef.current = object;
    setHoveredObject(object);
  }, []);
  const touchTap = useRef<TouchTap | null>(null);
  const [insertionPoint, setInsertionPoint] = useState<Point | null>(null);
  // ---- Arrow tool: draft drawing, selection and object snapping ------------
  const [arrowMode, setArrowMode] = useState<ArrowKind | null>(null);
  const arrowModeRef = useRef<ArrowKind | null>(null);
  const [selectedArrowId, setSelectedArrowId] = useState<string | null>(null);
  const [arrowDraft, setArrowDraft] = useState<NoteArrow | null>(null);
  const arrowDraftRef = useRef<NoteArrow | null>(null);
  const arrowsRef = useRef<NoteArrow[]>(arrows);
  arrowsRef.current = arrows;
  /** Object ids handed out while snapping, flushed to the page on commit. */
  const arrowObjectIds = useRef(new Set<string>());
  const [pasteMenu, setPasteMenu] = useState<PasteMenu | null>(null);
  const pasteMenuRef = useRef(pasteMenu);
  pasteMenuRef.current = pasteMenu;
  const pasteOverlay = useRef<HTMLDivElement>(null);
  const pasteButton = useRef<HTMLButtonElement>(null);
  const pasteTarget = useRef<HTMLDivElement>(null);
  const pastePending = useRef<PasteMenu | null>(null);
  const clearTouchTap = useCallback(() => {
    window.clearTimeout(touchTap.current?.hold);
    touchTap.current = null;
  }, []);

  const getEditor = useCallback(() =>
    textLayerRef.current?.querySelector<HTMLElement>('[data-note-editor]') ?? null, []);

  const controlledTextBox = editingBox?.matches('[contenteditable="true"]') && getEditor()?.contains(editingBox) &&
    !editingBox.matches(tableBoxSelector) ? editingBox :
      !editingBox && selectedTextBox && getEditor()?.contains(selectedTextBox) ? selectedTextBox : null;

  useLayoutEffect(() => {
    const editor = getEditor();
    if (!editor) return;
    for (const child of editor.children) {
      if (!(child instanceof HTMLElement) || !child.dataset.noteId) continue;
      const z = layers.get('object:' + child.dataset.noteId);
      const value = z === undefined ? '' : String(z);
      if (child.style.zIndex !== value) child.style.zIndex = value;
    }
  }, [getEditor, layers, textLayer, noteId]);

  const getTextBoxes = useCallback(() => Array.from(
    getEditor()?.querySelectorAll<HTMLElement>(`:scope > ${boxSelector}`) ?? [],
  ), [getEditor]);

  const getPictures = useCallback((images?: HTMLImageElement[]) => {
    const editor = getEditor();
    const layer = textLayerRef.current;
    if (!editor || !layer) return [];
    return (images ?? Array.from(editor.querySelectorAll('img')))
      .filter((image) => editor.contains(image) && image.offsetWidth > 0 && image.offsetHeight > 0)
      .map((image) => measurePicture(image, editor, layer, textBlockLayoutRef.current));
  }, [getEditor]);

  /** Gives a page object a stable id so an arrow can stay attached to it. */
  const ensureArrowObjectId = useCallback((element: HTMLElement) => {
    let id = element.dataset.noteId;
    if (!id) {
      id = `obj-${crypto.randomUUID()}`;
      element.dataset.noteId = id;
      arrowObjectIds.current.add(id);
      setObjectSizeVersion((version) => version + 1);
    }
    return id;
  }, []);

  /** Measure in each object's own coordinates so anchors follow even during rotation. */
  const measureArrowTargets = useCallback((assignIds = false): ArrowTarget[] => {
    const editor = getEditor();
    const layer = textLayerRef.current;
    if (!editor || !layer) return [];
    const targets: ArrowTarget[] = [];
    const add = (element: HTMLElement, placement: TextBlockLayout, offset: Point = { x: 0, y: 0 }) => {
      const { offsetWidth: width, offsetHeight: height } = element;
      if (!width || !height) return;
      const id = element.dataset.noteId || (assignIds ? ensureArrowObjectId(element) : undefined);
      if (id) targets.push({ id, placement, bounds: { ...offset, width, height } });
    };
    for (const child of Array.from(editor.children)) {
      if (!(child instanceof HTMLElement) ||
        (!(child instanceof HTMLImageElement) && !child.matches(boxSelector))) continue;
      const base = pageBoxPlacement(child, layer, textBlockLayoutRef.current);
      const transform = liveTransformRef.current;
      const placement = transform && transformingObjects.current.has(child)
        ? composeTextBlockLayout(base, transform) : base;
      for (const attachment of child.querySelectorAll<HTMLAnchorElement>('a[download]')) {
        add(attachment, placement, offsetWithin(attachment, child));
      }
      add(child, placement);
    }
    return targets;
  }, [ensureArrowObjectId, getEditor]);

  // Re-measured after a page edit so attached arrows follow their objects.
  const arrowTargets = useMemo(
    () => measureArrowTargets(),
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [measureArrowTargets, arrows.length, objectSizeVersion, pageHeight, noteId, textLayout, zoom],
  );

  const snapArrowObjects = useCallback(
    (point: Point) => snapArrowPoint(point, measureArrowTargets(true), ARROW_SNAP_DISTANCE),
    [measureArrowTargets],
  );

  const setSelection = useCallback((
    ids: string[], boxes: HTMLElement[] = [], pictures: HTMLImageElement[] = [],
  ) => {
    setSelectedTextBox(null);
    lastTextTap.current = null;
    setHover(null);
    selectedPicturesRef.current = pictures;
    setSelectedPictures(pictures);
    selectedIdsRef.current = ids;
    selectedBoxesRef.current = boxes;
    setSelectedIds(ids);
    setSelectedBoxes(boxes);
    setEditActions(false);
    extendCells.current = false;
    setWholeTable(false);
    setCellMenu(null);
    setAxisSelection(null);
    setTableCell(null);
    setCellEnd(null);
    cellDrag.current = null;
  }, [setHover]);

  const selectObject = (object: ObjectHit) => {
    setSelectedArrowId(null);
    setSelection(object.ids, object.box ? [object.box] : [], object.picture ? [object.picture] : []);
    selectionBoundsRef.current = object.bounds;
    if (object.cell) setTableCell(object.cell);
  };

  useEffect(() => {
    const trackCell = () => {
      const anchor = window.getSelection()?.anchorNode;
      const element = anchor instanceof Element ? anchor : anchor?.parentElement;
      const cell = element?.closest<HTMLTableCellElement>('td[contenteditable="true"], th[contenteditable="true"]');
      if (cell && getEditor()?.contains(cell)) setTableCell(cell);
    };
    document.addEventListener('selectionchange', trackCell);
    return () => document.removeEventListener('selectionchange', trackCell);
  }, [getEditor]);

  useEffect(() => {
    if (!tableCell) return;
    tableCell.dataset.currentCell = 'true';
    return () => { delete tableCell.dataset.currentCell; };
  }, [tableCell]);

  // Momentary S Pen Eraser State: active while pressing button, DEACTIVATES ON RELEASE
  const [isSpenEraserArmed, setIsSpenEraserArmed] = useState<boolean>(false);
  const isSpenEraserArmedRef = useRef<boolean>(false);
  const selectedToolRef = useRef<PenTool>(selectedTool);
  const lastWritingToolRef = useRef<PenTool>(
    defaultTool === 'text' || defaultTool === 'select' || defaultTool === 'eraser' ? 'fountain' : defaultTool,
  );
  const selectionNoteId = useRef(noteId);
  const isEraserDrawingRef = useRef<boolean>(false);
  // A drag that has produced real pressure proves this device reports pressure,
  // so a run of zero-pressure samples afterwards means the tip is in the air
  // even if the browser never delivered pointerup (it can drop stylus events
  // while the side button is held). Pressure-less pens never set this.
  const dragSawPressureRef = useRef<boolean>(false);
  const zeroPressureSamplesRef = useRef<number>(0);
  const lastPenClientPosRef = useRef<{ x: number; y: number } | null>(null);
  const spenTipDownRef = useRef(false);
  // iPadOS exposes Pencil contact separately from force. Hover and a light
  // stroke can both report zero force, so track the actual pointer lifetime.
  const pencilPointer = useRef<number | null>(null);
  const isAppleTablet = /iPad/.test(navigator.userAgent) ||
    (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);
  const lastInkUiClickRef = useRef<{ control: HTMLElement; time: number } | null>(null);

  // Effective tool: If S Pen eraser is armed, tool is 'eraser', else selectedTool
  const activeTool: PenTool = isSpenEraserArmed ? 'eraser' : selectedTool;

  useEffect(() => {
    selectedToolRef.current = selectedTool;
    if (selectedTool !== 'eraser' && selectedTool !== 'text' && selectedTool !== 'select') {
      lastWritingToolRef.current = selectedTool;
    }
  }, [selectedTool]);

  useEffect(() => {
    selectModeRef.current = selectMode;
  }, [selectMode]);

  useEffect(() => {
    if (selectionNoteId.current !== noteId && scrollRef.current) {
      scrollRef.current.scrollTop = 0;
      scrollRef.current.scrollLeft = 0;
    }
    selectionNoteId.current = noteId;
    clearTouchTap();
    setPasteMenu(null);
    setInsertionPoint(null);
    transformCleanupRef.current?.();
    stopPanMomentum.current?.();
    setSelection([]);
    selectionPointerRef.current = null;
    marqueeRef.current = null;
    setMarquee(null);
    setPictureError('');
    arrowModeRef.current = null;
    arrowDraftRef.current = null;
    setArrowMode(null);
    setArrowDraft(null);
    setSelectedArrowId(null);
  }, [noteId, setSelection, clearTouchTap]);

  useLayoutEffect(() => {
    onToolChange?.(activeTool);
  }, [activeTool, onToolChange]);

  useEffect(() => () => {
    transformCleanupRef.current?.();
    clearTouchTap();
  }, [clearTouchTap]);

  // Undo, erasing or sync can remove selected strokes: drop them from the frame.
  useEffect(() => {
    const ids = selectedIdsRef.current;
    if (ids.length === 0) return;
    const alive = new Set(strokes.map((stroke) => stroke.id));
    const next = ids.filter((id) => alive.has(id));
    if (next.length !== ids.length) setSelection(next, selectedBoxesRef.current, selectedPicturesRef.current);
  }, [strokes, setSelection]);

  useEffect(() => {
    const editor = getEditor();
    if (!editor || (!selectedBoxes.length && !selectedPictures.length && !controlledTextBox && !tableCell && !arrows.length)) return;
    const remeasure = () => {
      const boxes = selectedBoxesRef.current.filter((box) => editor.contains(box));
      const pictures = selectedPicturesRef.current.filter((image) => editor.contains(image));
      if (boxes.length !== selectedBoxesRef.current.length || pictures.length !== selectedPicturesRef.current.length) {
        setSelection(selectedIdsRef.current, boxes, pictures);
      }
      setTableCell((cell) => cell && !editor.contains(cell) ? null : cell);
      setObjectSizeVersion((version) => version + 1);
    };
    const observer = typeof ResizeObserver === 'undefined' ? null : new ResizeObserver(remeasure);
    const editingTable = tableCell?.closest(tableBoxSelector);
    const objects = new Set([...selectedBoxes, ...selectedPictures]);
    if (editingTable instanceof HTMLElement) objects.add(editingTable);
    if (controlledTextBox) objects.add(controlledTextBox);
    const observeObjects = () => {
      observer?.disconnect();
      if (arrows.length) {
        for (const element of editor.querySelectorAll('[data-note-id]')) observer?.observe(element);
      }
      objects.forEach((object) => observer?.observe(object));
    };
    observeObjects();
    const mutations = new MutationObserver(() => {
      observeObjects();
      remeasure();
    });
    mutations.observe(editor, { childList: true, subtree: true, characterData: true });
    editor.addEventListener('load', remeasure, true);
    return () => {
      observer?.disconnect();
      mutations.disconnect();
      editor.removeEventListener('load', remeasure, true);
    };
  }, [arrows.length, controlledTextBox, getEditor, selectedBoxes, selectedPictures, setSelection, tableCell]);

  const range = useMemo(() => tableCell && cellEnd ? cellRange(tableCell, cellEnd) : null,
    [tableCell, cellEnd, objectSizeVersion]);
  const activeCells = useMemo(() => range ?? (tableCell && cellRange(tableCell, tableCell)),
    [range, tableCell, objectSizeVersion]);
  useLayoutEffect(() => {
    if (!range) {
      extendCells.current = false;
      if (cellEnd) setCellEnd(null);
      return;
    }
    for (const cell of range.cells.keys()) cell.dataset.rangeCell = 'true';
    return () => {
      for (const cell of range.cells.keys()) delete cell.dataset.rangeCell;
    };
  }, [range, cellEnd]);

  const previousDefaultTool = useRef(defaultTool);
  useEffect(() => {
    if (previousDefaultTool.current === defaultTool) return;
    previousDefaultTool.current = defaultTool;
    if (defaultTool !== 'text' && defaultTool !== 'select' && defaultTool !== 'eraser') {
      lastWritingToolRef.current = defaultTool;
    }
    if (selectedToolRef.current !== 'text') setSelectedTool(defaultTool);
  }, [defaultTool]);

  useEffect(() => {
    if (defaultColor) setPenColor(defaultColor);
  }, [defaultColor]);

  useEffect(() => {
    if (typeof defaultWidth === 'number' && defaultWidth > 0) {
      setPenWidth(defaultWidth);
    }
  }, [defaultWidth]);

  useEffect(() => {
    if (typeof defaultEraserWidth === 'number' && defaultEraserWidth > 0) {
      setEraserWidth(defaultEraserWidth);
    }
  }, [defaultEraserWidth]);

  useEffect(() => {
    setEraserMode(defaultEraserMode);
  }, [defaultEraserMode]);

  useEffect(() => {
    setIsStylusOnly(defaultStylusOnly);
  }, [defaultStylusOnly]);

  // S Pen gesture tuning comes from Settings. Mirrored into refs so the
  // window-level pointer handlers always read the current value.
  const spenHoldEraseMsRef = useRef<number>(spenHoldEraseMs);
  const spenDoublePressOpensMenuRef = useRef<boolean>(spenDoublePressOpensMenu);

  useEffect(() => {
    spenHoldEraseMsRef.current = Math.max(0, Math.min(2000, spenHoldEraseMs));
  }, [spenHoldEraseMs]);

  useEffect(() => {
    spenDoublePressOpensMenuRef.current = spenDoublePressOpensMenu;
  }, [spenDoublePressOpensMenu]);

  const [isQuickMenuOpen, setIsQuickMenuOpen] = useState<boolean>(false);
  const [quickMenuPos, setQuickMenuPos] = useState<{ x: number; y: number } | null>(null);

  const lastStylusActiveTimeRef = useRef<number>(0);

  // On-device S Pen diagnostic log: a ring buffer of raw button/pressure
  // samples so hardware quirks can be captured and shared off the tablet.
  const [isSpenLogOpen, setIsSpenLogOpen] = useState<boolean>(false);
  const isSpenLogOpenRef = useRef<boolean>(false);
  const spenLogRef = useRef<SpenLogEntry[]>([]);
  const [spenLogVersion, setSpenLogVersion] = useState<number>(0);
  const [spenLogCopied, setSpenLogCopied] = useState<boolean>(false);
  const lastSpenLogRenderRef = useRef<number>(0);
  const lastLoggedMoveRef = useRef<{ time: number; buttons: number; contact: boolean }>({
    time: 0,
    buttons: -1,
    contact: false
  });

  const logSpenSample = useCallback((kind: string, sample: SpenLogSample = {}) => {
    const log = spenLogRef.current;
    log.push({
      t: Date.now(),
      kind,
      tool: isSpenEraserArmedRef.current ? 'eraser' : 'pen',
      ...sample
    });
    if (log.length > SPEN_LOG_LIMIT) {
      log.splice(0, log.length - SPEN_LOG_LIMIT);
    }

    // Only repaint the panel while it is visible, and at most ~8 times a second,
    // so 120Hz stylus sampling never re-renders the ink canvas.
    if (isSpenLogOpenRef.current) {
      const now = Date.now();
      if (now - lastSpenLogRenderRef.current >= 120) {
        lastSpenLogRenderRef.current = now;
        setSpenLogVersion((v) => v + 1);
      }
    }
  }, []);

  const formatSpenLog = useCallback(() => {
    const header = [
      'Aura Notes — S Pen diagnostic log',
      `captured: ${new Date().toISOString()}`,
      `samples: ${spenLogRef.current.length} (newest last)`,
      `devicePixelRatio: ${window.devicePixelRatio}`,
      `userAgent: ${navigator.userAgent}`,
      '',
      'time                     kind         tool   type  buttons button pressure contact note'
    ].join('\n');

    const rows = spenLogRef.current.map((e) => {
      const time = new Date(e.t).toISOString();
      return [
        time,
        e.kind.padEnd(12),
        e.tool.padEnd(6),
        (e.pointerType ?? '-').padEnd(5),
        String(e.buttons ?? '-').padEnd(7),
        String(e.button ?? '-').padEnd(6),
        (e.pressure !== undefined ? e.pressure.toFixed(3) : '-').padEnd(8),
        (e.contact ? '1' : '0').padEnd(7),
        e.note ?? ''
      ].join(' ');
    });

    return [header, ...rows].join('\n');
  }, []);

  const clearSpenLog = useCallback(() => {
    spenLogRef.current = [];
    setSpenLogVersion((v) => v + 1);
  }, []);

  const copySpenLog = useCallback(async () => {
    const text = formatSpenLog();
    try {
      await navigator.clipboard.writeText(text);
    } catch {
      const area = document.createElement('textarea');
      area.value = text;
      area.style.position = 'fixed';
      area.style.opacity = '0';
      document.body.appendChild(area);
      area.select();
      try {
        document.execCommand('copy');
      } catch {}
      area.remove();
    }
    setSpenLogCopied(true);
    window.setTimeout(() => setSpenLogCopied(false), 1500);
  }, [formatSpenLog]);

  const downloadSpenLog = useCallback(() => {
    const blob = new Blob([formatSpenLog()], { type: 'text/plain' });
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = `aura-spen-log-${new Date().toISOString().replace(/[:.]/g, '-')}.txt`;
    document.body.appendChild(link);
    link.click();
    link.remove();
    window.setTimeout(() => URL.revokeObjectURL(url), 1000);
  }, [formatSpenLog]);

  // History for Undo/Redo (snapshots of committed stroke arrays, persisted to the note)
  const historyRef = useRef<InkHistory>(new InkHistory(100));
  const [canUndo, setCanUndo] = useState<boolean>(false);
  const [canRedo, setCanRedo] = useState<boolean>(false);

  // Authoritative stroke list for rendering. Mirrors the note prop, but lets an
  // eraser drag preview changes locally and commit a single undoable step on lift.
  const strokesRef = useRef<Stroke[]>(strokes);
  const previewStrokesRef = useRef<Stroke[] | null>(null);
  const currentStrokeRef = useRef<Stroke | null>(null);
  const isStylusActiveRef = useRef<boolean>(false);

  const syncHistoryFlags = useCallback(() => {
    setCanUndo(historyRef.current.canUndo);
    setCanRedo(historyRef.current.canRedo);
  }, []);

  /**
   * S Pen barrel taps arrive as contextmenu/auxclick on Android. When they land
   * on ink UI, replay them as a normal click so mode/size controls stay usable
   * while the S Pen button is held down.
   */
  const clickInkUiControl = useCallback((target: EventTarget | null) => {
    const control = findInkUiControl(target);
    if (!control) return;

    const now = Date.now();
    const last = lastInkUiClickRef.current;
    if (last && last.control === control && now - last.time < 400) return;

    lastInkUiClickRef.current = { control, time: now };
    control.click();
  }, []);

  // OCR needs ink from every depth, without the interleaved pictures and text.
  const inkSnapshot = (forRecognition=false) => {
    const canvas = canvasRef.current;
    if (!canvas || (!forRecognition && !layers.size)) return canvas;
    const copy = document.createElement('canvas');
    copy.width = canvas.width;
    copy.height = canvas.height;
    const ctx = copy.getContext('2d');
    copy.dataset.inkScale = String(renderScaleRef.current || 1);
    if (ctx) for (const stroke of strokesRef.current) renderStroke(ctx,
      forRecognition ? { ...stroke, color:'#000000' } : displayStroke(stroke), renderScaleRef.current || 1);
    return copy;
  };

  // Expose methods for OCR engine
  useImperativeHandle(ref, () => ({
    getCanvasElement: () => inkSnapshot(true),
    exportImageData: () => {
      const canvas = inkSnapshot();
      if (!canvas) return null;
      const ctx = canvas.getContext('2d');
      if (!ctx) return null;
      return ctx.getImageData(0, 0, canvas.width, canvas.height);
    },
    exportDataUrl: () => {
      const canvas = inkSnapshot();
      return canvas ? canvas.toDataURL('image/png') : '';
    },
    undo: () => handleUndo(),
    redo: () => handleRedo(),
    clear: () => handleClear()
  }));

  // Sync externally-provided strokes (note switch, OCR clear, cloud merge)
  useEffect(() => {
    if (strokesRef.current === strokes) return;
    strokesRef.current = strokes;
    if (!isEraserDrawingRef.current && !currentStrokeRef.current) {
      previewStrokesRef.current = null;
    }
    redraw();
  }, [strokes]);

  // Reset undo history when switching notes
  useEffect(() => {
    historyRef.current.reset();
    previewStrokesRef.current = null;
    currentStrokeRef.current = null;
    strokesRef.current = strokes;
    syncHistoryFlags();
    redraw();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [noteId]);

  const inkFrame = useRef<number | null>(null);
  const nextSegment = useRef(0);
  const cancelInkFrame = useCallback(() => {
    if (inkFrame.current !== null) cancelAnimationFrame(inkFrame.current);
    inkFrame.current = null;
  }, []);
  useLayoutEffect(() => cancelInkFrame, [cancelInkFrame, noteId]);

  // Keep saved ink portable between themes. Only lift dark colors for the
  // default dark sheet, leaving custom paper and highlighter colors alone.
  const darkSheet = isTablet && isDarkMode && !pageColor;
  const displayStroke = useCallback((stroke: Stroke): Stroke => {
    if (!darkSheet || stroke.tool === 'highlighter' || isLightInk(stroke.color)) return stroke;
    const hex = stroke.color.slice(1);
    if (hex.length !== 6) return stroke;
    const rgb = [0, 2, 4].map(i => parseInt(hex.slice(i, i + 2), 16));
    const amount = Math.max(0, 1 - Math.max(...rgb) / 180);
    const channels = rgb.map(c => Math.round(c + (255 - c) * (0.35 + 0.5 * amount)));
    return { ...stroke, color: 'rgb(' + channels.join(',') + ')' };
  }, [darkSheet]);

  const paintInk = useCallback((finish: boolean) => {
    const stroke = currentStrokeRef.current;
    const ctx = canvasRef.current?.getContext('2d');
    if (!stroke || !ctx) return;
    nextSegment.current = renderStrokeSegments(ctx, displayStroke(stroke), renderScaleRef.current || 1,
      nextSegment.current, finish);
  }, [displayStroke]);

  // Rebuild the ink layers only when existing ink or page geometry changes.
  const redraw = useCallback(() => {
    cancelInkFrame();
    nextSegment.current = 0;
    const canvas = canvasRef.current;
    const backCanvas = backCanvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext('2d');
    if (!ctx) return;
    const backCtx = backCanvas ? backCanvas.getContext('2d') : null;

    const scale = renderScaleRef.current || 1;
    ctx.clearRect(0, 0, canvas.width, canvas.height);
    if (backCanvas && backCtx) {
      backCtx.clearRect(0, 0, backCanvas.width, backCanvas.height);
    }

    const visibleStrokes = previewStrokesRef.current ?? strokesRef.current;
    const ordered: Stroke[] = [];
    for (const stroke of visibleStrokes) {
      if (layers.size && inkRank(stroke, layers) < -20) {
        ordered.push(stroke);
        continue;
      }
      if ((stroke.layer ?? 'front') === 'back' && backCtx) {
        renderStroke(backCtx, displayStroke(stroke), scale);
      } else {
        renderStroke(ctx, displayStroke(stroke), scale);
      }
    }

    if (orderedInkRef.current && (ordered.length || orderedInkRef.current.childElementCount)) {
      paintOrderedInk(orderedInkRef.current, ordered, layers, scale, displayStroke);
    }
    paintInk(false);
  }, [cancelInkFrame, paintInk, displayStroke, layers]);

  /**
   * Atomically commits a stroke change: records an undo snapshot, updates the
   * local authoritative list, pushes it to the note, and repaints.
   */
  const commitStrokes = useCallback((next: Stroke[], alreadyPainted = false) => {
    const previous = strokesRef.current;
    if (previous === next) {
      redraw();
      return;
    }
    historyRef.current.commit(previous, next);
    strokesRef.current = next;
    previewStrokesRef.current = null;
    syncHistoryFlags();
    onChangeStrokes(next);
    if (!alreadyPainted) redraw();
  }, [onChangeStrokes, redraw, syncHistoryFlags]);

  /**
   * Commits the eraser drag's live preview as one undoable step and ends the
   * drag. Used when the S Pen button is released before the tip lifts.
   */
  const finishEraserDragPreview = useCallback(() => {
    isEraserDrawingRef.current = false;
    const preview = previewStrokesRef.current;
    if (preview && preview !== strokesRef.current) {
      commitStrokes(preview);
    } else {
      previewStrokesRef.current = null;
      redraw();
    }
  }, [commitStrokes, redraw]);

  /**
   * Commits whichever drag is open — an eraser preview or an ink stroke — as a
   * single undoable step and clears the drag state. No-op when nothing is open.
   */
  const commitActiveDrag = useCallback(() => {
    dragSawPressureRef.current = false;
    zeroPressureSamplesRef.current = 0;

    if (isEraserDrawingRef.current) {
      finishEraserDragPreview();
      return;
    }

    const stroke = currentStrokeRef.current;
    if (!stroke) return;
    cancelInkFrame();
    // A quick letter may end before the requested frame runs.
    const keep = stroke.points.length > 1 || isAppleTablet || penDot.current;
    const points = keep && stroke.tool !== 'highlighter' ? refineInk(stroke.points, writing) : stroke.points;
    const unchanged = points === stroke.points;
    if (keep && unchanged) paintInk(true);
    currentStrokeRef.current = null;
    nextSegment.current = 0;
    if (keep) {
      commitStrokes([...strokesRef.current, unchanged ? stroke : { ...stroke, points }], unchanged);
    }
  }, [commitStrokes, finishEraserDragPreview, cancelInkFrame, paintInk, isAppleTablet, writing]);

  /**
   * Drops whatever drag is open without committing it. A second finger landing
   * on the page means the user is pinching, not inking, so the few points the
   * first finger painted are discarded rather than saved as a stray stroke.
   */
  const abortActiveCanvasDrag = useCallback(() => {
    selectionPointerRef.current = null;
    activeTouchDrawPointerRef.current = null;
    clearTouchTap();
    currentStrokeRef.current = null;
    isEraserDrawingRef.current = false;
    previewStrokesRef.current = null;
    if (transformDragRef.current) transformCleanupRef.current?.();
    if (marqueeRef.current) {
      marqueeRef.current = null;
      setMarquee(null);
    }
    redraw();
  }, [clearTouchTap, redraw]);

  const handleUndo = useCallback(() => {
    if (currentStrokeRef.current || isEraserDrawingRef.current) return;
    const previous = historyRef.current.undo(strokesRef.current);
    if (!previous) return;
    strokesRef.current = previous;
    previewStrokesRef.current = null;
    syncHistoryFlags();
    onChangeStrokes(previous);
    redraw();
  }, [onChangeStrokes, redraw, syncHistoryFlags]);

  const handleRedo = useCallback(() => {
    if (currentStrokeRef.current || isEraserDrawingRef.current) return;
    const next = historyRef.current.redo(strokesRef.current);
    if (!next) return;
    strokesRef.current = next;
    previewStrokesRef.current = null;
    syncHistoryFlags();
    onChangeStrokes(next);
    redraw();
  }, [onChangeStrokes, redraw, syncHistoryFlags]);

  // Handle canvas resize and high-DPI scaling using ResizeObserver
  const resizeCanvas = useCallback(() => {
    const canvas = canvasRef.current;
    const container = containerRef.current;
    if (!canvas || !container) return;

    // Offset sizes are the page's layout pixels, untouched by the CSS zoom
    // transform, so ink coordinates stay stable at every zoom level.
    const width = container.offsetWidth;
    const height = container.offsetHeight;
    if (width === 0 || height === 0) return;

    const dpr = window.devicePixelRatio || 1;
    // Render the sheet a little sharper than the screen while zoomed in, but
    // cap the bitmap so canvases cannot exhaust tablet memory. The endless
    // canvas is larger than A4, so it also caps each bitmap side.
    const desired = Math.min(3, dpr * zoomRef.current);
    const scale = isCanvas
      ? Math.max(0.2, Math.min(desired, CANVAS_MAX_BITMAP_SIZE / Math.max(1, width),
        CANVAS_MAX_BITMAP_SIZE / Math.max(1, height)))
      : Math.max(1, desired);
    if (renderScaleRef.current === scale && canvas.width === Math.floor(width * scale) &&
      canvas.height === Math.floor(height * scale) && canvas.style.width === `${width}px` &&
      canvas.style.height === `${height}px`) return;
    renderScaleRef.current = scale;

    canvas.width = Math.floor(width * scale);
    canvas.height = Math.floor(height * scale);
    canvas.style.width = `${width}px`;
    canvas.style.height = `${height}px`;

    const backCanvas = backCanvasRef.current;
    if (backCanvas) {
      backCanvas.width = canvas.width;
      backCanvas.height = canvas.height;
      backCanvas.style.width = `${width}px`;
      backCanvas.style.height = `${height}px`;
    }

    if (!isCanvas) setPageHeight((current) => (current === height ? current : height));

    redraw();
  }, [isCanvas, redraw]);

  // Keep the page canvases matched to the sheet as the note grows.
  useEffect(() => {
    resizeCanvas();
    if (!containerRef.current) return;

    const ro = new ResizeObserver(() => resizeCanvas());
    ro.observe(containerRef.current);

    // A4 text flows into the paper's height. Canvas content is observed separately.
    const mo = isCanvas ? null : new MutationObserver(() => resizeCanvas());
    mo?.observe(containerRef.current, { childList: true, subtree: true, characterData: true });

    window.addEventListener('resize', resizeCanvas);
    return () => {
      ro.disconnect();
      mo?.disconnect();
      window.removeEventListener('resize', resizeCanvas);
    };
  }, [isCanvas, resizeCanvas]);

  useEffect(() => {
    redraw();
  }, [redraw]);

  // Measure actual content in page coordinates, independently of the canvas size.
  const measureCanvasObjects = useCallback(() => {
    const page = containerRef.current;
    const layer = textLayerRef.current;
    if (!page || !layer) return;
    const origin = page.getBoundingClientRect();
    const scale = zoomRef.current;
    const editor = getEditor();
    let right = 0;
    let bottom = 0;
    const includeElement = (element: Element) => {
      const rect = element.getBoundingClientRect();
      if (!rect.width || !rect.height) return;
      right = Math.max(right, (rect.right - origin.left) / scale);
      bottom = Math.max(bottom, (rect.bottom - origin.top) / scale);
    };
    if (editor) {
      Array.from(editor.children).forEach(includeElement);
      editor.querySelectorAll('img, table').forEach(includeElement);
    } else {
      includeElement(layer);
    }

    if (arrowsRef.current.length) {
      const targets = measureArrowTargets();
      for (const arrow of arrowsRef.current) {
        const { start, control, lineEnd, head } = arrowGeometry(arrow, targets);
        const pad = arrow.width / 2;
        right = Math.max(right, Math.max(start.x, control.x, lineEnd.x, ...head.map(({ x }) => x)) + pad);
        bottom = Math.max(bottom, Math.max(start.y, control.y, lineEnd.y, ...head.map(({ y }) => y)) + pad);
      }
    }

    // Ignore fractional differences from the browser's zoom transform.
    const x = Math.round(right * 64) / 64;
    const y = Math.round(bottom * 64) / 64;
    setCanvasObjectEdges((previous) => previous.x === x && previous.y === y ? previous : { x, y });
  }, [getEditor, measureArrowTargets]);

  useLayoutEffect(() => {
    if (isCanvas) measureCanvasObjects();
  }, [isCanvas, measureCanvasObjects, noteId, arrows, textLayout, zoom]);

  useLayoutEffect(() => {
    const layer = textLayerRef.current;
    if (!isCanvas || !layer) return;
    const resize = new ResizeObserver(measureCanvasObjects);
    resize.observe(layer);

    // Positioned objects can change without affecting the text layer's size.
    const mutations = new MutationObserver(measureCanvasObjects);
    mutations.observe(layer, { attributes: true, childList: true, subtree: true, characterData: true });
    layer.addEventListener('load', measureCanvasObjects, true);
    return () => {
      resize.disconnect();
      mutations.disconnect();
      layer.removeEventListener('load', measureCanvasObjects, true);
    };
  }, [isCanvas, measureCanvasObjects]);

  useLayoutEffect(() => {
    const scroll = scrollRef.current;
    if (!isCanvas || !scroll) return;
    zoomAnchorRef.current = null;
    zoomRef.current = 1;
    setZoom(1);
    scroll.scrollLeft = 0;
    scroll.scrollTop = 0;
  }, [isCanvas, noteId]);

  // ---- Page zoom ---------------------------------------------------------
  /**
   * Changes the sheet zoom while keeping `focal` (a client point) over the same
   * page spot. The actual scroll correction runs in a layout effect below,
   * after the new transform has been applied.
   */
  const applyZoom = useCallback((nextZoom: number, focal?: Point, target = focal) => {
    const clamped = clampPageZoom(nextZoom, pageLayout);
    const page = containerRef.current;
    const current = zoomRef.current || 1;

    if (focal && target && page) {
      const rect = page.getBoundingClientRect();
      zoomAnchorRef.current = {
        clientX: target.x,
        clientY: target.y,
        pageX: (focal.x - rect.left) / current,
        pageY: (focal.y - rect.top) / current
      };
    }

    if (Math.abs(clamped - current) < 0.001) {
      zoomAnchorRef.current = null;
      return;
    }

    zoomRef.current = clamped;
    setZoom(clamped);
  }, [pageLayout]);

  // Keep the focal page point under the user's fingers after the transform.
  useLayoutEffect(() => {
    const anchor = zoomAnchorRef.current;
    zoomAnchorRef.current = null;
    const page = containerRef.current;
    const scroll = scrollRef.current;
    if (!anchor || !page || !scroll) return;

    const rect = page.getBoundingClientRect();
    scroll.scrollLeft += rect.left + anchor.pageX * zoom - anchor.clientX;
    scroll.scrollTop += rect.top + anchor.pageY * zoom - anchor.clientY;
  }, [zoom]);

  // Re-render the ink bitmap at the settled zoom level. During the pinch the
  // existing bitmap is simply scaled by CSS, which keeps the gesture smooth.
  useEffect(() => {
    const timer = window.setTimeout(() => resizeCanvas(), 140);
    return () => window.clearTimeout(timer);
  }, [zoom, resizeCanvas]);

  /** Opens small screens at a readable width instead of a cropped A4 sheet. */
  const initialFitDoneRef = useRef(false);
  useLayoutEffect(() => {
    if (initialFitDoneRef.current) return;
    initialFitDoneRef.current = true;
    // The endless canvas opens at 100% on its origin instead of fitting A4 width.
    if (isCanvas) return;
    const scroll = scrollRef.current;
    if (!scroll) return;
    const fit = getFitWidthZoom(scroll.clientWidth, pageSize.width, 24);
    if (fit < 1) applyZoom(fit);
    // The opening fit is intentionally computed once, from the first layout.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // Keep an automatically fitted tablet page in view across rotation, split
  // view and side docking. Leave a deliberately zoomed page alone.
  useLayoutEffect(() => {
    const scroll = scrollRef.current;
    if (!isTablet || !scroll || isCanvas) return;
    let previousWidth = scroll.clientWidth;
    const fit = (width: number) => getFitWidthZoom(width, pageSize.width, 24);
    const observer = new ResizeObserver(() => {
      const width = scroll.clientWidth;
      if (!width || width === previousWidth) return;
      const before = fit(previousWidth);
      previousWidth = width;
      if (Math.abs(zoomRef.current - Math.min(1, before)) < 0.002) {
        applyZoom(Math.min(1, fit(width)));
      } else if (Math.abs(zoomRef.current - before) < 0.002) {
        applyZoom(fit(width));
      }
    });
    observer.observe(scroll);
    return () => observer.disconnect();
  }, [applyZoom, isCanvas, isTablet, pageSize.width]);

  const zoomBy = useCallback(
    (factor: number) => {
      const scroll = scrollRef.current;
      if (!scroll) return;
      const rect = scroll.getBoundingClientRect();
      applyZoom(zoomRef.current * factor, {
        x: rect.left + rect.width / 2,
        y: rect.top + rect.height / 2
      });
    },
    [applyZoom]
  );

  const fitPageWidth = useCallback(() => {
    const scroll = scrollRef.current;
    if (!scroll) return;
    const rect = scroll.getBoundingClientRect();
    const focus = { x: rect.left + rect.width / 2, y: rect.top + rect.height / 2 };

    if (isCanvas) {
      applyZoom(Math.min(1, rect.width / sheetWidth, rect.height / sheetHeight), focus);
      return;
    }

    applyZoom(getFitWidthZoom(rect.width, pageSize.width, 24), focus);
  }, [applyZoom, isCanvas, pageSize.width, sheetHeight, sheetWidth]);

  const resetZoom = useCallback(() => {
    const scroll = scrollRef.current;
    if (!scroll) return;
    const rect = scroll.getBoundingClientRect();
    applyZoom(1, {
      x: rect.left + rect.width / 2,
      y: rect.top + rect.height / 2
    });
  }, [applyZoom]);

  /**
   * Two-finger pinch on the page viewport (paper or desk), plus trackpad pinch
   * (reported as Ctrl + wheel). A plain mouse wheel zooms the endless canvas;
   * its scrollbars handle panning.
   */
  useEffect(() => {
    const node = scrollRef.current;
    if (!node) return;

    type Gesture = {
      ids: [number, number];
      focal: Point;
      startDistance: number;
      startZoom: number;
      zooming: boolean;
    };
    let gesture: Gesture | null = null;
    let single: {
      id: number; start: Point; last: Point; scrolling: boolean;
      time: number; velocity: Point; editing: boolean;
    } | null = null;
    let coastFrame = 0;
    const stopCoast = () => {
      cancelAnimationFrame(coastFrame);
      coastFrame = 0;
    };
    stopPanMomentum.current = stopCoast;

    const coast = (velocity: Point) => {
      let { x, y } = velocity;
      let left = node.scrollLeft;
      let top = node.scrollTop;
      let previousTime = performance.now();
      const step = (time: number) => {
        if (isStylusActiveRef.current || spenTipDownRef.current) return;
        const elapsed = Math.min(32, Math.max(0, time - previousTime));
        previousTime = time;
        const decay = Math.exp(-elapsed / 180);
        const distanceFactor = 180 * (1 - decay);
        left += x * distanceFactor;
        top += y * distanceFactor;
        const maxLeft = node.scrollWidth - node.clientWidth;
        const maxTop = node.scrollHeight - node.clientHeight;
        x = left <= 0 || left >= maxLeft ? 0 : x * decay;
        y = top <= 0 || top >= maxTop ? 0 : y * decay;
        left = Math.max(0, Math.min(maxLeft, left));
        top = Math.max(0, Math.min(maxTop, top));
        node.scrollTo(left, top);
        if (Math.hypot(x, y) >= 0.025) coastFrame = requestAnimationFrame(step);
      };
      if (Math.hypot(x, y) >= 0.06) coastFrame = requestAnimationFrame(step);
    };

    const touchesInViewport = (event: TouchEvent) =>
      Array.from(event.touches).filter((touch) =>
        (touch as Touch & { touchType?: string }).touchType !== 'stylus' && node.contains(touch.target as Node));

    const geometry = (first: Touch, second: Touch) => ({
      focal: { x: (first.clientX + second.clientX) / 2, y: (first.clientY + second.clientY) / 2 },
      distance: Math.max(1, Math.hypot(second.clientX - first.clientX, second.clientY - first.clientY))
    });
    const pan = (from: Point, to: Point) => {
      node.scrollLeft -= to.x - from.x;
      node.scrollTop -= to.y - from.y;
    };
    const updateGesture = (touches: Touch[]) => {
      touchCountRef.current = touches.length;
      if (touches.length < 2 || isStylusActiveRef.current || spenTipDownRef.current) return;
      if (gesture?.ids.every((id) => touches.some((touch) => touch.identifier === id))) return;
      const [first, second] = touches;
      const { focal, distance } = geometry(first, second);
      if (!isPinchingRef.current) abortActiveCanvasDrag();
      isPinchingRef.current = true;
      single = null;
      gesture = {
        ids: [first.identifier, second.identifier],
        focal,
        startDistance: distance,
        startZoom: zoomRef.current,
        zooming: false
      };
    };

    const onTouchStart = (event: TouchEvent) => {
      stopCoast();
      if (pencilPointer.current !== null && isStylusActiveRef.current && event.cancelable) {
        event.preventDefault();
      }
      const touches = touchesInViewport(event);
      updateGesture(touches);
      if (isPinchingRef.current) {
        event.preventDefault();
      } else if (touches.length === 1 && !cellDrag.current && !transformDragRef.current && !arrowDragRef.current &&
        !isStylusActiveRef.current && !spenTipDownRef.current &&
        !findInkUiControl(event.target)) {
        const [touch] = touches;
        const editing = event.target instanceof Element && !!event.target.closest('[contenteditable="true"]');
        const fingerDrawTool = !isStylusOnlyRef.current &&
          selectedToolRef.current !== 'text' &&
          selectedToolRef.current !== 'select' &&
          !arrowModeRef.current;
        if (fingerDrawTool && !editing) {
          single = null;
          if (event.cancelable) event.preventDefault();
        } else {
          const point = { x: touch.clientX, y: touch.clientY };
          single = { id: touch.identifier, start: point, last: point, scrolling: false,
            editing,
            time: performance.now(), velocity: { x: 0, y: 0 } };
        }
      }
    };

    const onTouchMove = (event: TouchEvent) => {
      const touches = touchesInViewport(event);
      updateGesture(touches);
      if (!isPinchingRef.current) {
        if (transformDragRef.current || cellDrag.current) {
          event.preventDefault();
          return;
        }
        // Moving an arrow owns the finger: the desk must not pan with it.
        if (arrowDragRef.current) {
          single = null;
          event.preventDefault();
          return;
        }
        if (activeTouchDrawPointerRef.current !== null && !single) {
          if (event.cancelable) event.preventDefault();
          return;
        }
        if (!single || isStylusActiveRef.current || spenTipDownRef.current) return;
        // Let the system move a caret or selection after a deliberate press.
        if (single.editing && !single.scrolling && performance.now() - single.time > 260) return;
        const touch = touches.find(({ identifier }) => identifier === single?.id);
        if (!touch) return;
        const point = { x: touch.clientX, y: touch.clientY };
        if (!single.scrolling && Math.hypot(point.x - single.start.x, point.y - single.start.y) < SELECTION_TAP_SLOP) return;
        event.preventDefault();
        clearTouchTap();
        const now = performance.now();
        const elapsed = Math.max(8, now - single.time);
        const left = node.scrollLeft;
        const top = node.scrollTop;
        pan(single.last, point);
        const weight = single.scrolling && elapsed < 85 ? 0.65 : 1;
        const speed = (distance: number, previous: number) =>
          distance === 0 ? 0 : Math.max(-3, Math.min(3, previous * (1 - weight) + weight * distance / elapsed));
        single.velocity = {
          x: speed(node.scrollLeft - left, single.velocity.x),
          y: speed(node.scrollTop - top, single.velocity.y),
        };
        single.scrolling = true;
        single.time = now;
        single.last = point;
        return;
      }

      event.preventDefault();
      if (!gesture || touches.length < 2 || isStylusActiveRef.current || spenTipDownRef.current) return;
      const first = touches.find(({ identifier }) => identifier === gesture?.ids[0]);
      const second = touches.find(({ identifier }) => identifier === gesture?.ids[1]);
      if (!first || !second) return;
      const { focal, distance } = geometry(first, second);

      // Allow a little finger-spacing drift during a pan before starting zoom.
      if (!gesture.zooming && Math.abs(distance - gesture.startDistance) >= Math.max(12, gesture.startDistance * 0.08)) {
        gesture.zooming = true;
        gesture.startDistance = distance;
        gesture.startZoom = zoomRef.current;
      }
      const before = zoomRef.current;
      if (gesture.zooming) {
        applyZoom(gesture.startZoom * distance / gesture.startDistance, gesture.focal, focal);
      }
      if (zoomRef.current === before) pan(gesture.focal, focal);
      gesture.focal = focal;
    };

    const onTouchEnd = (event: TouchEvent) => {
      const touches = touchesInViewport(event);
      updateGesture(touches);
      if (single && !touches.some(({ identifier }) => identifier === single?.id)) {
        const idle = performance.now() - single.time;
        if (event.type === 'touchend' && touches.length === 0 && single.scrolling && idle < 90) {
          const factor = Math.exp(-idle / 75);
          coast({ x: single.velocity.x * factor, y: single.velocity.y * factor });
        }
        single = null;
      }
      if (touches.length < 2) gesture = null;
      // Suppress finger actions until both fingers lift. A pen can still write.
      if (touches.length === 0) isPinchingRef.current = false;
    };

    // Desktop pinch arrives as a ctrl/meta wheel gesture from the trackpad.
    // On the endless canvas a plain wheel zooms around the pointer as well,
    // because its scrollbars are the panning surface.
    const onWheel = (event: WheelEvent) => {
      stopCoast();
      const pinch = event.ctrlKey || event.metaKey;
      if (!pinch && !isCanvas) return;
      event.preventDefault();
      const delta = event.deltaMode === 1 ? event.deltaY * 16 : event.deltaY;
      const factor = Math.exp(-delta * (pinch ? 0.0025 : 0.0015));
      applyZoom(zoomRef.current * factor, { x: event.clientX, y: event.clientY });
    };

    node.addEventListener('touchstart', onTouchStart, { passive: false });
    node.addEventListener('touchmove', onTouchMove, { passive: false });
    node.addEventListener('touchend', onTouchEnd, { passive: false });
    node.addEventListener('touchcancel', onTouchEnd, { passive: false });
    node.addEventListener('wheel', onWheel, { passive: false });
    node.addEventListener('pointerdown', stopCoast, true);

    return () => {
      node.removeEventListener('touchstart', onTouchStart);
      node.removeEventListener('touchmove', onTouchMove);
      node.removeEventListener('touchend', onTouchEnd);
      node.removeEventListener('touchcancel', onTouchEnd);
      node.removeEventListener('wheel', onWheel);
      node.removeEventListener('pointerdown', stopCoast, true);
      stopCoast();
      stopPanMomentum.current = null;
    };
  }, [abortActiveCanvasDrag, applyZoom, clearTouchTap, isCanvas]);

  /**
   * Rotates the sheet. Ink drawn on a wider page is scaled down so switching
   * between landscape and portrait never hides strokes off the right edge.
   * The endless canvas never shrinks ink, so entering it keeps everything.
   */
  const changePageLayout = useCallback(
    (next: PageLayout) => {
      if (next === pageLayout) return;

      if (next !== 'canvas') {
        const nextSize = getPageSize(next);
        const bounds = getStrokesBounds(strokesRef.current);
        const contentRight = bounds ? bounds.x + bounds.width : 0;
        if (contentRight > nextSize.width) {
          const factor = nextSize.width / contentRight;
          commitStrokes(
            strokesRef.current.map((stroke) => ({
              ...stroke,
              points: stroke.points.map((point) => ({
                ...point,
                x: point.x * factor,
                y: point.y * factor
              }))
            }))
          );
          setSelection([]);
        }
      }

      // Switching to or from the endless workspace returns to a familiar scale.
      if (next === 'canvas' || pageLayout === 'canvas') {
        zoomRef.current = 1;
        setZoom(1);
      }

      onChangePageLayout?.(next);
    },
    [commitStrokes, onChangePageLayout, pageLayout, setSelection]
  );

  // Fit legacy ink (drawn before notes had a fixed A4 sheet) onto the page the
  // first time it is opened, so old strokes are not left off the right edge.
  const normalizedNoteRef = useRef<string | null>(null);
  useEffect(() => {
    if (normalizedNoteRef.current === noteId) return;
    normalizedNoteRef.current = noteId;
    if (isCanvas) return;
    const bounds = getStrokesBounds(strokesRef.current);
    const contentRight = bounds ? bounds.x + bounds.width : 0;
    if (contentRight <= pageSize.width) return;
    const factor = pageSize.width / contentRight;
    commitStrokes(
      strokesRef.current.map((stroke) => ({
        ...stroke,
        points: stroke.points.map((point) => ({
          ...point,
          x: point.x * factor,
          y: point.y * factor
        }))
      }))
    );
  }, [noteId, pageSize.width, isCanvas, commitStrokes]);

  /**
   * Converts a client point to page CSS pixels. The sheet is CSS-scaled for
   * zoom, so the bitmap-to-client ratio is undone here; ink always stores
   * coordinates in the page's own coordinate space.
   */
  const getPagePointFromClient = useCallback((clientX: number, clientY: number): Point => {
    const canvas = canvasRef.current;
    if (!canvas) return { x: 0, y: 0 };
    const rect = canvas.getBoundingClientRect();
    const scaleX = rect.width ? canvas.offsetWidth / rect.width : 1;
    const scaleY = rect.height ? canvas.offsetHeight / rect.height : 1;
    return {
      x: (clientX - rect.left) * scaleX,
      y: (clientY - rect.top) * scaleY
    };
  }, []);

  // Extract pointer coordinates relative to canvas
  const getCanvasPoint = (e: React.PointerEvent): StrokePoint => {
    const point = getPagePointFromClient(e.clientX, e.clientY);
    const { x, y } = point;

    let pressure = e.pressure;
    if (pressure === 0 && e.pointerType === 'pen') {
      pressure = 0.5;
    } else if (pressure === 0) {
      pressure = 0.5;
    }

    return {
      x,
      y,
      pressure,
      time: Date.now()
    };
  };

  const openQuickMenu = useCallback((position: { x: number; y: number } | null) => {
    setQuickMenuPos(position);
    setIsQuickMenuOpen(true);
  }, []);

  // Saving a drag can rerender the note while the side button is still held.
  // Keep the gesture listener alive and call the latest drag callbacks.
  const toggleSpenTool = useRef(() => {});
  const spenDragActions = useRef({ commitActiveDrag, finishEraserDragPreview });
  useLayoutEffect(() => {
    spenDragActions.current = { commitActiveDrag, finishEraserDragPreview };
  }, [commitActiveDrag, finishEraserDragPreview]);

  useEffect(() => {
    let active = true;
    const gesture = createSpenGesture({
      holdMs: () => spenHoldEraseMsRef.current,
      onEraser: (armed) => {
        if (!active) return;
        isSpenEraserArmedRef.current = armed;
        setIsSpenEraserArmed(armed);
        if (!armed && isEraserDrawingRef.current && selectedToolRef.current !== 'eraser') {
          spenDragActions.current.finishEraserDragPreview();
        }
        playToggleAudioFeedback(armed);
        logSpenSample('tool', { note: armed ? 'Hold: eraser' : 'Release: selected tool' });
      },
      onHoverClick: () => {
        if (active) toggleSpenTool.current();
      },
      onDoublePress: () => {
        if (!spenDoublePressOpensMenuRef.current) return;
        logSpenSample('menu', { note: 'Double press: quick palette' });
        openQuickMenu(lastPenClientPosRef.current);
      }
    });

    const onPointer = (e: PointerEvent) => {
      if (e.pointerType !== 'pen') return;
      const kind = e.type === 'pointerdown' ? 'down' : e.type === 'pointerup' ? 'up' : e.type === 'pointercancel' ? 'cancel' : 'move';
      const onControl = isInkUiTarget(e.target);
      lastStylusActiveTimeRef.current = Date.now();
      lastPenClientPosRef.current = { x: e.clientX, y: e.clientY };
      if (isAppleTablet) {
        if (kind === 'down' && !onControl && e.button === 0) pencilPointer.current = e.pointerId;
        if ((kind === 'up' || kind === 'cancel') && pencilPointer.current === e.pointerId) {
          pencilPointer.current = null;
        }
        spenTipDownRef.current = pencilPointer.current === e.pointerId;
      } else {
        gesture.pointer(kind, e, !onControl);
        spenTipDownRef.current = gesture.tipDown;
      }
      const contact = spenTipDownRef.current;
      const last = lastLoggedMoveRef.current;
      const now = Date.now();
      if (kind !== 'move' || e.buttons !== last.buttons || contact !== last.contact || now - last.time >= 60) {
        lastLoggedMoveRef.current = { time: now, buttons: e.buttons, contact };
        logSpenSample(kind, { pointerType: e.pointerType, buttons: e.buttons, button: e.button, pressure: e.pressure, contact });
      }
    };

    // Compatibility mouse events can be emitted on an ordinary tip touch.
    // They may act on controls but must never change the side-button state.
    const onCompatibilityClick = (e: MouseEvent) => {
      const isPen = (e as PointerEvent).pointerType === 'pen';
      const recentPen = Date.now() - lastStylusActiveTimeRef.current < 400;
      if (!isPen && !recentPen) return;
      if (isSpenEraserArmedRef.current && !isInkUiTarget(e.target)) {
        e.preventDefault();
        e.stopPropagation();
        return;
      }
      if (isInkUiTarget(e.target)) {
        e.preventDefault();
        clickInkUiControl(e.target);
      }
    };

    const onKey = (e: KeyboardEvent) => {
      if (!isSpenHardwareKeyEvent(e)) return;
      e.preventDefault();
      e.stopPropagation();
      logSpenSample(e.type, { note: e.code || String(e.keyCode) });
      if (e.type === 'keyup') gesture.keyUp();
      else if (!e.repeat) gesture.keyDown();
    };

    const reset = () => {
      gesture.reset();
      pencilPointer.current = null;
      spenTipDownRef.current = false;
      if (isStylusActiveRef.current) {
        spenDragActions.current.commitActiveDrag();
        isStylusActiveRef.current = false;
      }
    };
    const pointerEvents = ['pointermove', 'pointerdown', 'pointerup', 'pointercancel'] as const;
    pointerEvents.forEach((type) => window.addEventListener(type, onPointer, true));
    window.addEventListener('contextmenu', onCompatibilityClick, true);
    window.addEventListener('auxclick', onCompatibilityClick, true);
    window.addEventListener('keydown', onKey, true);
    window.addEventListener('keyup', onKey, true);
    window.addEventListener('blur', reset);
    return () => {
      active = false;
      gesture.reset();
      isSpenEraserArmedRef.current = false;
      pointerEvents.forEach((type) => window.removeEventListener(type, onPointer, true));
      window.removeEventListener('contextmenu', onCompatibilityClick, true);
      window.removeEventListener('auxclick', onCompatibilityClick, true);
      window.removeEventListener('keydown', onKey, true);
      window.removeEventListener('keyup', onKey, true);
      window.removeEventListener('blur', reset);
    };
  }, [clickInkUiControl, logSpenSample, openQuickMenu, isAppleTablet]);

  /**
   * Applies the currently selected eraser mode at a canvas point.
   * Object mode removes whole strokes; pixel mode only removes the covered part.
   */
  const eraseAtPoint = (strokeList: Stroke[], x: number, y: number) => {
    return eraserMode === 'pixel'
      ? eraseStrokesPartial(strokeList, x, y, eraserWidth)
      : eraseStrokesNearPoint(strokeList, x, y, eraserWidth);
  };

  /** Builds a new ink stroke from the current pen settings. */
  const buildInkStroke = (startPoint: StrokePoint): Stroke => {
    const tool = selectedToolRef.current === 'eraser' ? lastWritingToolRef.current : selectedToolRef.current;
    return {
      id: `stroke-${Date.now()}-${Math.random().toString(36).substr(2, 6)}`,
      points: [writing.pressure || tool === 'highlighter' ? startPoint : { ...startPoint, pressure: 0.5 }],
      color: penColor,
      width: penWidth,
      tool,
      opacity: tool === 'highlighter' ? 0.4 : 1.0
    };
  };

  // ---- Select tool: marquee, transforms and layering ---------------------

  const getPagePoint = useCallback(
    (clientX: number, clientY: number): Point => getPagePointFromClient(clientX, clientY),
    [getPagePointFromClient]
  );

  const deleteSelection = useCallback(() => {
    const ids = new Set(selectedIdsRef.current);
    const boxes = selectedBoxesRef.current;
    const pictures = selectedPicturesRef.current;
    if (boxes.length && !window.confirm('Delete the selected text boxes or tables?')) return;
    if (boxes.length || pictures.length) {
      [...boxes, ...pictures].forEach((object) => object.remove());
      textEditor?.current?.savePageObjects();
    }
    setSelection([]);
    if (ids.size > 0) commitStrokes(strokesRef.current.filter((stroke) => !ids.has(stroke.id)));
  }, [commitStrokes, setSelection, textEditor]);

  const changeInkGroup = (ungroup: boolean) => {
    const ids = new Set(selectedIdsRef.current);
    const groupId = ungroup ? undefined : crypto.randomUUID();
    commitStrokes(strokesRef.current.map((stroke) => ids.has(stroke.id) ? { ...stroke, groupId } : stroke));
  };

  const updateSelectedInk = (change: Partial<Pick<Stroke, 'color' | 'width'>>) => {
    const ids = new Set(selectedIdsRef.current);
    commitStrokes(strokesRef.current.map((stroke) => ids.has(stroke.id) ? { ...stroke, ...change } : stroke));
  };

  const orderSelection = (direction: 'front' | 'back') => {
    const items: LayerItem[] = [];
    const selected = new Set<HTMLElement>(selectedArrowId ? [] : [...selectedPicturesRef.current, ...selectedBoxesRef.current]);
    const ids = new Set(selectedArrowId ? [] : selectedIdsRef.current);
    for (const child of getEditor()?.children ?? []) {
      if (!(child instanceof HTMLElement) || !(child instanceof HTMLImageElement || child.matches(boxSelector))) continue;
      items.push({ keys: ['object:' + ensureArrowObjectId(child)], selected: selected.has(child),
        rank: elementRank(child, layers) });
    }
    for (const group of inkObjects(strokesRef.current).values()) {
      items.push({ keys: group.map(stroke => 'ink:' + stroke.id), selected: group.some(stroke => ids.has(stroke.id)),
        rank: inkRank(group[0], layers) });
    }
    for (const arrow of arrowsRef.current) {
      const key = 'arrow:' + arrow.id;
      items.push({ keys: [key], selected: arrow.id === selectedArrowId, rank: layers.get(key) ?? 35 });
    }
    const next = stepLayers(items, direction);
    if (!next) return;
    if (arrowObjectIds.current.size) {
      textEditor?.current?.savePageObjects();
      arrowObjectIds.current.clear();
    }
    onChangeLayerOrder?.(next);
  };
  const bringSelectionToFront = () => orderSelection('front');
  const sendSelectionToBack = () => orderSelection('back');

  /**
   * Starts a move, resize or rotate of the selected objects. The strokes are
   * previewed locally while the drag runs and committed as one undo step on
   * release, exactly like an eraser drag.
   */
  const beginTransform = useCallback((
    kind: TransformKind, corner: ResizeCorner | null, e: React.PointerEvent,
    click?: { tap: () => void }, object?: ObjectHit,
  ) => {
    const editor = getEditor();
    const layer = textLayerRef.current;
    const baseLayout = textBlockLayoutRef.current;
    const bounds = object?.bounds ?? selectionBoundsRef.current;
    if (!bounds || transformDragRef.current || e.button !== 0) return;
    e.preventDefault();
    e.stopPropagation();

    const startClient = { x: e.clientX, y: e.clientY };
    const start = getPagePoint(startClient.x, startClient.y);
    const startZoom = zoomRef.current;
    const baseStrokes = strokesRef.current;
    const ids = new Set(object ? object.ids : selectedIdsRef.current);
    transformDragRef.current = true;
    transformingHover.current = !!object;
    const pictures = getPictures(object ? (object.picture ? [object.picture] : []) : selectedPicturesRef.current);
    const selectedElements = object ? (object.box ? [object.box] : []) : selectedBoxesRef.current;
    transformingObjects.current = new Set([...selectedElements, ...pictures.map(({ image }) => image)]);
    const editorOffset = editor && layer ? offsetWithin(editor, layer) : { x: 0, y: 0 };
    const boxes = layer ? selectedElements.map((box) => ({
      box, placement: boxPlacement(box, layer), pagePlacement: pageBoxPlacement(box, layer, baseLayout),
      width: box.offsetWidth, previousWidth: box.style.width,
    })) : [];
    const resizeBox = kind === 'width' ? boxes[0] : null;
    const getNeighbors = () => [
      ...Array.from(inkObjects(baseStrokes).values(), (group) =>
        group.some((stroke) => ids.has(stroke.id)) ? null : getStrokesBounds(group)),
      ...getPictures().filter(({ image }) => !pictures.some((picture) => picture.image === image)).map(({ bounds }) => bounds),
      ...(layer ? getTextBoxes().filter((box) => !boxes.some((moving) => moving.box === box))
        .map((box) => measureBox(box, layer, baseLayout)) : []),
    ].filter((box): box is Bounds => !!box);
    let neighbors: Bounds[] | undefined;
    const pointerId = e.pointerId;
    // Keep the pointer captured as the controls follow the box.
    const textControl = !!e.currentTarget.closest('[data-ink-ui="text-tools"]');
    const movingText = kind === 'move' && (textControl || e.currentTarget.matches('.table-move-grip'));
    const dragGrip = resizeBox || textControl ? e.currentTarget : null;
    if (dragGrip) {
      try { dragGrip.setPointerCapture(pointerId); } catch { /* Window listeners still track the drag. */ }
    }
    const center = { x: bounds.x + bounds.width / 2, y: bounds.y + bounds.height / 2 };
    const anchor = {
      x: corner === 'nw' || corner === 'sw' ? bounds.x + bounds.width : bounds.x,
      y: corner === 'nw' || corner === 'ne' ? bounds.y + bounds.height : bounds.y,
    };
    const scaleAxis = { x: start.x - anchor.x, y: start.y - anchor.y };
    const axisLengthSquared = scaleAxis.x ** 2 + scaleAxis.y ** 2;
    const minScale = Math.min(1, Math.max(0.05, ...boxes.map(({ placement }) => (textControl ? 0.3 : 0.05) / placement.scale)));
    const paperLimit = textControl && !isCanvas && containerRef.current?.clientWidth
      ? (containerRef.current.clientWidth - bounds.x) / bounds.width : 20;
    const maxScale = Math.max(1, Math.min(paperLimit, ...boxes.map(({ placement }) => (textControl ? 4 : 20) / placement.scale)));
    let moved = false;

    const computeTransform = (point: Point): InkTransform => {
      if (kind === 'move') {
        const delta = snapObjectMove(bounds, { x: point.x - start.x, y: point.y - start.y },
          neighbors ??= getNeighbors(), SNAP_DISTANCE / zoomRef.current);
        if (movingText) {
          const paper = containerRef.current;
          if (paper?.clientWidth && !isCanvas) {
            delta.x = Math.max(-bounds.x, Math.min(delta.x, paper.clientWidth - bounds.x - bounds.width));
          } else delta.x = Math.max(-bounds.x, delta.x);
          delta.y = Math.max(-bounds.y, delta.y);
        }
        return { ...IDENTITY_INK_TRANSFORM, translateX: delta.x, translateY: delta.y };
      }
      if (kind === 'rotate') {
        const startAngle = Math.atan2(start.y - center.y, start.x - center.x);
        const angle = Math.atan2(point.y - center.y, point.x - center.x);
        return { ...IDENTITY_INK_TRANSFORM, originX: center.x, originY: center.y, rotation: angle - startAngle };
      }
      const projected = ((point.x - anchor.x) * scaleAxis.x + (point.y - anchor.y) * scaleAxis.y);
      const scale = axisLengthSquared < 1 ? 1 : Math.min(maxScale, Math.max(minScale, projected / axisLengthSquared));
      return { ...IDENTITY_INK_TRANSFORM, originX: anchor.x, originY: anchor.y, scale };
    };

    const onMove = (event: PointerEvent) => {
      if (event.pointerId !== pointerId || isPinchingRef.current) return;
      const dx = event.clientX - startClient.x;
      const dy = event.clientY - startClient.y;
      if (!moved && Math.hypot(dx, dy) < 5) return;
      event.preventDefault();
      const point = { x: start.x + dx / startZoom, y: start.y + dy / startZoom };
      moved = true;
      lastTextTap.current = null;
      if (resizeBox) {
        const { box, pagePlacement, width } = resizeBox;
        const local = pointInTextLayer(point, pagePlacement);
        const localStart = pointInTextLayer(start, pagePlacement);
        const limit = isCanvas ? 8192 : Math.floor(((editor?.clientWidth ?? 8192) - box.offsetLeft) / (Number(box.style.scale) || 1));
        const nextWidth = Math.max(48, Math.min(8192, Math.max(width, limit), Math.round(width + local.x - localStart.x)));
        box.style.width = `${nextWidth}px`;
        setObjectSizeVersion((version) => version + 1);
        return;
      }
      const transform = computeTransform(point);
      if (ids.size) previewStrokesRef.current = applyInkTransform(baseStrokes, ids, transform);
      pictures.forEach((picture) => transformPicture(picture, baseLayout, transform, false));
      boxes.forEach(({ box, placement, width }) =>
        transformBox(box, placement, editorOffset, width, baseLayout, transform, false));
      liveTransformRef.current = transform;
      setLiveTransform(transform);
      // Re-measure while the element moves so attached arrows track it live.
      if (boxes.length || pictures.length) setObjectSizeVersion((version) => version + 1);
      redraw();
    };

    const finish = (commit: boolean) => {
      window.removeEventListener('pointermove', onMove);
      window.removeEventListener('pointerup', onUp);
      window.removeEventListener('pointercancel', onCancel);
      transformCleanupRef.current = null;
      transformDragRef.current = false;
      transformingObjects.current.clear();
      transformingHover.current = false;

      if (dragGrip?.hasPointerCapture?.(pointerId)) dragGrip.releasePointerCapture(pointerId);
      if (resizeBox) {
        const { box, previousWidth } = resizeBox;
        if (commit && moved && editor?.contains(box)) textEditor?.current?.savePageObjects();
        else box.style.width = previousWidth;
        setObjectSizeVersion((version) => version + 1);
        return;
      }

      const transform = liveTransformRef.current;
      const preview = previewStrokesRef.current;
      liveTransformRef.current = null;
      previewStrokesRef.current = null;
      setLiveTransform(null);
      for (const object of [...boxes.map(({ box }) => box), ...pictures.map(({ image }) => image)]) {
        object.style.translate = '';
        object.style.transform = '';
      }

      if (commit && transform && !isIdentityTransform(transform)) {
        const livePictures = pictures.filter(({ image }) => editor?.contains(image));
        const liveBoxes = boxes.filter(({ box }) => editor?.contains(box));
        livePictures.forEach((picture) => transformPicture(picture, baseLayout, transform, true));
        liveBoxes.forEach(({ box, placement, width }) =>
          transformBox(box, placement, editorOffset, width, baseLayout, transform, true));
        if (livePictures.length || liveBoxes.length) {
          textEditor?.current?.savePageObjects();
          setObjectSizeVersion((version) => version + 1);
        }
        if (preview && ids.size && strokesRef.current === baseStrokes) commitStrokes(preview);
        else redraw();
      } else {
        if (boxes.length || pictures.length) setObjectSizeVersion((version) => version + 1);
        redraw();
      }
      if (commit && !moved) click?.tap();
    };

    const onUp = (event: PointerEvent) => {
      if (event.pointerId !== pointerId) return;
      if (moved) onMove(event);
      finish(true);
    };
    const onCancel = (event: PointerEvent) => { if (event.pointerId === pointerId) finish(false); };
    window.addEventListener('pointermove', onMove);
    window.addEventListener('pointerup', onUp);
    window.addEventListener('pointercancel', onCancel);
    transformCleanupRef.current = () => finish(false);
  }, [commitStrokes, getEditor, getPagePoint, getPictures, getTextBoxes, isCanvas, redraw, textEditor]);

  const enableText = () => {
    if (selectedToolRef.current === 'text') return;
    flushSync(() => {
      setSelection([]);
      selectedToolRef.current = 'text';
      setSelectedTool('text');
    });
  };

  const editSelectedText = (box = selectedBoxesRef.current[0], cell = tableCell) => {
    if (!box) return;
    setInsertionPoint(null);
    enableText();
    setSelection([]);
    setTableCell(cell);
    textEditor?.current?.editBox(box, cell ?? undefined);
  };

  const placePictures = async (files: File[], point: InsertionPosition, pageId = noteId, reveal = false) => {
    if (selectionNoteId.current !== pageId) return;
    setPictureError('');
    try {
      const images = await textEditor?.current?.dropPictures(files, pointInEditor(point));
      if (selectionNoteId.current !== pageId || !images?.length || !images.every((image) => getEditor()?.contains(image))) return;
      textEditor?.current?.finishEditing();
      setInsertionPoint((current) => current === insertionPoint ? null : current);
      setSelection([], [], images);
      if (reveal) images[0].scrollIntoView?.({ block: 'nearest', inline: 'nearest' });
    } catch (error) {
      if (selectionNoteId.current === pageId) setPictureError(error instanceof Error ? error.message : 'Could not add the pictures.');
    }
  };

  const allowPictureDrop = (event: React.DragEvent) => {
    if (!acceptsImageDrag(event.dataTransfer)) return;
    event.preventDefault();
    event.dataTransfer.dropEffect = 'copy';
  };

  const handlePictureDrop = async (e: React.DragEvent) => {
    e.preventDefault();
    const point = getPagePoint(e.clientX, e.clientY);
    try {
      const files = await droppedPictures(e.dataTransfer);
      await placePictures(files, point, noteId);
    } catch (error) {
      if (selectionNoteId.current === noteId) setPictureError(error instanceof Error ? error.message : 'Could not add the pictures.');
    }
  };

  const pointInEditor = (point: InsertionPosition): InsertionPosition => {
    const editor = getEditor();
    const layer = textLayerRef.current;
    if (!editor || !layer) return point;
    const local = pointInTextLayer(point, textBlockLayoutRef.current);
    const offset = offsetWithin(editor, layer);
    return { ...point, x: local.x - offset.x, y: local.y - offset.y };
  };

  const getInsertionPosition = (): InsertionPosition => {
    if (insertionPoint) return insertionPoint;
    if (isCanvas) {
      const scroll = scrollRef.current;
      const page = containerRef.current;
      if (scroll && page) {
        const viewport = scroll.getBoundingClientRect();
        const paper = page.getBoundingClientRect();
        const point = getPagePoint(
          (Math.max(paper.left, viewport.left) + Math.min(paper.right, viewport.right)) / 2,
          (Math.max(paper.top, viewport.top) + Math.min(paper.bottom, viewport.bottom)) / 2,
        );
        return {
          ...point,
          centered: true,
        };
      }
    }
    return {
      x: pageSize.width / 2,
      y: Math.max(pageHeight, pageSize.height) / 2,
      centered: true,
    };
  };

  const insertTextBoxAt = (point: InsertionPosition) => {
    setSelection([]);
    enableText();
    textEditor?.current?.insertTextBox(pointInEditor(point));
    setInsertionPoint(null);
  };
  const insertTextBox = () => insertTextBoxAt(getInsertionPosition());

  const focusText = () => {
    if (selectedTextBox && getEditor()?.contains(selectedTextBox)) {
      editSelectedText(selectedTextBox, null);
      return;
    }
    if (insertionPoint) {
      insertTextBox();
      return;
    }
    enableText();
    textEditor?.current?.focusEditor();
    if (!textEditor?.current) onRequestTextFocus?.();
  };

  /** Arms the arrow tool from the Insert tab; the next drag draws one arrow. */
  const toggleArrowMode = (kind: ArrowKind) => {
    const next = arrowModeRef.current === kind ? null : kind;
    arrowModeRef.current = next;
    setArrowMode(next);
    setSelectedArrowId(null);
    setSelection([]);
    setInsertionPoint(null);
    if (next) textEditor?.current?.finishEditing();
  };

  const beginArrowDraft = (event: React.PointerEvent, point: Point) => {
    const kind = arrowModeRef.current;
    if (!kind) return;
    event.preventDefault();
    try {
      event.currentTarget.setPointerCapture(event.pointerId);
    } catch {
      // A synthetic pointer may have no active capture.
    }
    const start = snapArrowObjects(point);
    const arrow: NoteArrow = {
      id: `arrow-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`,
      kind,
      start: start.point,
      end: start.point,
      color: penColor,
      width: Math.max(2, penWidth),
      startAnchor: start.anchor,
      ...(kind === 'curved' ? { bend: arrowControlPoint(start.point, start.point) } : {}),
    };
    arrowDraftRef.current = arrow;
    setArrowDraft(arrow);
    setSelection([]);
    setSelectedArrowId(null);
    setInsertionPoint(null);
  };

  const updateArrowDraft = (point: Point) => {
    const draft = arrowDraftRef.current;
    if (!draft) return;
    const end = snapArrowObjects(point);
    const next: NoteArrow = {
      ...draft,
      end: end.point,
      endAnchor: end.anchor,
      ...(draft.kind === 'curved' ? { bend: arrowControlPoint(draft.start, end.point) } : {}),
    };
    arrowDraftRef.current = next;
    setArrowDraft(next);
  };

  const finishArrowDraft = (commit: boolean) => {
    const draft = arrowDraftRef.current;
    arrowDraftRef.current = null;
    setArrowDraft(null);
    if (!draft) return;
    if (!commit || Math.hypot(draft.end.x - draft.start.x, draft.end.y - draft.start.y) < 12) return;
    // One arrow per activation, then back to the previous tool.
    arrowModeRef.current = null;
    setArrowMode(null);
    const next = [...arrowsRef.current, draft];
    arrowsRef.current = next;
    onChangeArrows?.(next);
    setSelectedArrowId(draft.id);
    if (arrowObjectIds.current.size) {
      arrowObjectIds.current.clear();
      // Persist the ids handed out while snapping so the attachment survives a reload.
      textEditor?.current?.savePageObjects();
    }
  };

  useEffect(() => {
    const onKey = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        setCellEnd(null);
        cellDrag.current = null;
        if (arrowDraftRef.current) {
          arrowDraftRef.current = null;
          setArrowDraft(null);
        }
        if (arrowModeRef.current) {
          arrowModeRef.current = null;
          setArrowMode(null);
        }
        setSelectedArrowId(null);
        return;
      }
      const target = event.target as HTMLElement | null;
      if (target?.isContentEditable || target?.tagName === 'INPUT' || target?.tagName === 'TEXTAREA') return;
      if ((event.key === 'Delete' || event.key === 'Backspace') && selectedArrowId) {
        event.preventDefault();
        onChangeArrows?.(arrowsRef.current.filter((arrow) => arrow.id !== selectedArrowId));
        setSelectedArrowId(null);
      }
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [onChangeArrows, selectedArrowId]);

  const insertTable = (rows: number, columns: number, imported?: HTMLTableElement, point = getInsertionPosition()) => {
    const box = textEditor?.current?.insertTable(rows, columns, pointInEditor(point), imported);
    if (!box) return;
    setInsertionPoint(null);
    setSelection([], [box]);
    setTableCell(box.querySelector<HTMLTableCellElement>('td, th'));
    box.scrollIntoView?.({ block: 'nearest', inline: 'nearest' });
  };

  const hitRank = (hit: ObjectHit) => {
    if (hit.key instanceof HTMLElement) return elementRank(hit.key, layers);
    return hit.depth ?? 0;
  };

  const pickObjects = (point: Point, client: Point, tolerance: number): ObjectHit[] => {
    const strokes = strokesRef.current;
    const drawings = inkObjects(strokes);
    const hits: ObjectHit[] = [];
    const nearby: ObjectHit[] = [];
    const seen = new Set<string>();
    const pickInk = (back: boolean) => {
      for (let i = strokes.length - 1; i >= 0; i--) {
        const stroke = strokes[i];
        if ((stroke.layer === 'back') !== back) continue;
        const key = inkObjectKey(stroke);
        if (seen.has(key) || !hitTestStroke([stroke], point, tolerance)) continue;
        const group = drawings.get(key)!;
        const bounds = getStrokesBounds(group);
        if (!bounds) continue;
        seen.add(key);
        hits.push({ key, depth: inkRank(group[0], layers), ids: group.map(({ id }) => id), bounds });
      }
    };
    pickInk(false);
    const layer = textLayerRef.current;
    const editor = getEditor();
    if (layer && editor) {
      const layout = textBlockLayoutRef.current;
      for (const child of Array.from(editor.children).reverse()) {
        if (!(child instanceof HTMLElement)) continue;
        const picture = child instanceof HTMLImageElement ? child : undefined;
        const box = child.matches(boxSelector) ? child : undefined;
        if (!box && !picture) continue;
        const placement = pageBoxPlacement(child, layer, layout);
        const local = pointInTextLayer(point, placement);
        const { offsetWidth: width, offsetHeight: height } = child;
        if (!width || !height) continue;
        const exact = pointInBounds(local, { x: 0, y: 0, width, height });
        const padding = tolerance / placement.scale;
        if (!exact && !pointInBounds(local, { x: -padding, y: -padding, width: width + 2 * padding, height: height + 2 * padding })) continue;
        (exact ? hits : nearby).push({
          key: child, ids: [], box, picture, bounds: measureBox(child, layer, layout),
          cell: box?.matches(tableBoxSelector) ? tableCellAt(box, client) : null,
        });
      }
    }
    pickInk(true);
    // Preserve reverse document order for ties, matching CSS paint order.
    return (hits.length ? hits : nearby).sort((a, b) => hitRank(b) - hitRank(a));
  };

  const isSelectedObject = ({ box, picture, ids }: ObjectHit) =>
    (box && selectedBoxesRef.current.includes(box)) ||
    (picture && selectedPicturesRef.current.includes(picture)) ||
    (ids.length > 0 && ids.every((id) => selectedIdsRef.current.includes(id)));

  const beginObjectMove = (e: React.PointerEvent, hit: ObjectHit | undefined) => {
    setInsertionPoint(null);
    const selected = hit && isSelectedObject(hit);
    const mouse = e.pointerType === 'mouse';
    if (mouse && hit?.cell && selected && selectedBoxesRef.current.length === 1) {
      e.preventDefault();
      selectObject(hit);
      return;
    }
    if (hit && !selected && mouse) setHover(hit);
    // A finger selects with a one-second press (see handleTouchDown); pressing
    // or dragging never changes the selection on its own.
    beginTransform('move', null, e, {
      tap: () => {
        if (mouse && hit && !selected && !selectedArrowId) selectObject(hit);
      },
    }, mouse && !selected ? hit : undefined);
  };

  const handleHover = (e: React.PointerEvent) => {
    if (transformDragRef.current || e.buttons || pasteMenu || arrowModeRef.current) return;
    const target = e.target as Element;
    if (target.closest('[data-ink-ui="selection"], [data-ink-ui="text-width"], [data-ink-ui="text-tools"], .table-resize-handle')) return;
    if (target.closest('[contenteditable="true"]')) {
      setHover(null);
      return;
    }
    const client = { x: e.clientX, y: e.clientY };
    const point = getPagePoint(client.x, client.y);
    const hit = pickObjects(point, client, 4 / zoomRef.current)[0];
    setHover(hit && !isSelectedObject(hit) ? hit : null);
  };

  const startMarquee = (e: React.PointerEvent, point: Point, client: Point) => {
    setSelection([]);
    const geometry: MarqueeGeometry = { mode: selectModeRef.current, start: point, end: point, points: [point] };
    selectionPointerRef.current = e.pointerId;
    selectionStartClient.current = client;
    selectionDragged.current = false;
    marqueeRef.current = geometry;
  };

  const updateMarquee = (point: Point) => {
    const current = marqueeRef.current;
    if (!current) return;

    const next: MarqueeGeometry = { ...current, end: point };
    if (current.mode === 'lasso') {
      const points = current.points ?? [current.start];
      const last = points[points.length - 1];
      next.points =
        Math.hypot(point.x - last.x, point.y - last.y) >= 2 ? [...points, point] : points;
    }
    marqueeRef.current = next;
    setMarquee(next);
  };

  const selectionTravel = (clientX: number, clientY: number) => {
    const start = selectionStartClient.current;
    return start ? Math.hypot(clientX - start.x, clientY - start.y) : 0;
  };

  const finalizeSelection = (clientX: number, clientY: number) => {
    const geometry = marqueeRef.current;
    selectionPointerRef.current = null;
    marqueeRef.current = null;
    setMarquee(null);
    if (!geometry) return;

    const isTap = !selectionDragged.current && selectionTravel(clientX, clientY) < SELECTION_TAP_SLOP;
    if (isTap) {
      setInsertionPoint(geometry.start);
      return;
    }

    const strokes = strokesRef.current;
    const ids = new Set(selectStrokeIds(strokes, geometry, writing.enclosed));
    const groups = new Set(strokes.filter((stroke) => ids.has(stroke.id)).map(inkObjectKey));
    const layer = textLayerRef.current;
    const boxes = layer ? getTextBoxes().filter((box) =>
      marqueeSelectsTextBlock(geometry, measureBox(box, layer, textBlockLayoutRef.current))) : [];
    const pictures = getPictures().filter(({ bounds }) => marqueeSelectsTextBlock(geometry, bounds));
    if (groups.size || boxes.length || pictures.length) setInsertionPoint(null);
    setSelection(strokes.filter((stroke) => groups.has(inkObjectKey(stroke))).map(({ id }) => id),
      boxes, pictures.map(({ image }) => image));
    if (boxes.length === 1 && boxes[0].matches(tableBoxSelector)) {
      setTableCell(boxes[0].querySelector<HTMLTableCellElement>('td, th'));
    }
  };

  const openPasteMenu = (point: Point, client: Point) => {
    clearTouchTap();
    setPictureError('');
    setHover(null);
    setPasteMenu({ point, client, noteId });
  };

  useEffect(() => {
    if (!pasteMenu) return;
    const control = pasteMenu.useSystemPaste ? pasteTarget.current : pasteButton.current;
    if (document.activeElement !== control) control?.focus({ preventScroll: true });
    const closeOutside = (event: PointerEvent) => {
      if (!(event.target instanceof Node) || !pasteOverlay.current?.contains(event.target)) setPasteMenu(null);
    };
    const closeOnEscape = (event: KeyboardEvent) => {
      if (event.key === 'Escape') setPasteMenu(null);
    };
    const closeOnScroll = () => {
      if (!pasteMenu.useSystemPaste) setPasteMenu(null);
    };
    const viewport = scrollRef.current;
    window.addEventListener('pointerdown', closeOutside, true);
    window.addEventListener('keydown', closeOnEscape);
    viewport?.addEventListener('scroll', closeOnScroll);
    return () => {
      window.removeEventListener('pointerdown', closeOutside, true);
      window.removeEventListener('keydown', closeOnEscape);
      viewport?.removeEventListener('scroll', closeOnScroll);
    };
  }, [pasteMenu]);

  useEffect(() => {
    const onPaste = (event: ClipboardEvent) => {
      const target = event.target;
      if (event.defaultPrevented || !event.clipboardData || !textEditor?.current || pasteMenu ||
          !(target instanceof Element) || target.closest('input,textarea,[contenteditable=true]') ||
          (target !== document.body && !scrollRef.current?.contains(target))) return;
      const table = clipboardTable(event.clipboardData.getData('text/html'), event.clipboardData.getData('text/plain'));
      if (!table) return;
      event.preventDefault();
      if (tableCell && getEditor()?.contains(tableCell)) {
        setCellEnd(null);
        const first = pasteTableAt(tableCell, table);
        if (first) {
          setTableCell(first);
          saveObjects();
          return;
        }
      }
      insertTable(0, 0, table);
    };
    window.addEventListener('paste', onPaste);
    return () => window.removeEventListener('paste', onPaste);
  });

  const handleCanvasPaste = (event: React.ClipboardEvent) => {
    if (!pasteMenu) return;
    event.preventDefault();
    const data = event.clipboardData;
    const table = clipboardTable(data.getData?.('text/html') ?? '', data.getData?.('text/plain') ?? '');
    if (table) {
      setPasteMenu(null);
      insertTable(0, 0, table, pasteMenu.point);
      return;
    }
    const { files, items } = data;
    const images = Array.from(files).filter((file) => file.type.startsWith('image/'));
    if (!images.length) {
      for (const item of Array.from(items)) {
        if (item.kind !== 'file' || !item.type.startsWith('image/')) continue;
        const file = item.getAsFile();
        if (file) images.push(file);
      }
    }
    if (!images.length) {
      setPictureError('Copy a table or image before pasting.');
      return;
    }
    setPasteMenu(null);
    void placePictures(images, pasteMenu.point, pasteMenu.noteId);
  };

  const pasteFromClipboard = async () => {
    if (!pasteMenu || pastePending.current === pasteMenu) return;
    const systemPaste = { ...pasteMenu, useSystemPaste: true };
    const touchWebKit = navigator.maxTouchPoints > 0 && window.CSS?.supports('-webkit-touch-callout', 'none');
    if (touchWebKit) {
      // WebKit's system Paste prompt needs the focused editor and the original tap.
      flushSync(() => setPasteMenu(systemPaste));
      pasteTarget.current?.focus({ preventScroll: true });
      try {
        document.execCommand?.('paste');
      } catch {
        // The editable field also accepts Paste from the system menu.
      }
      return;
    }
    if (!navigator.clipboard?.read) {
      setPasteMenu(systemPaste);
      return;
    }
    const { point, noteId: pageId } = pasteMenu;
    pastePending.current = pasteMenu;
    try {
      const items = await navigator.clipboard.read();
      for (const item of items) {
        const read = async (type: string) => item.types.includes(type) ? (await item.getType(type)).text() : '';
        const table = clipboardTable(await read('text/html'), await read('text/plain'));
        if (pasteMenuRef.current !== pasteMenu || selectionNoteId.current !== pageId) return;
        if (table) {
          setPasteMenu(null);
          insertTable(0, 0, table, point);
          return;
        }
      }
      const files: File[] = [];
      for (const item of items) {
        const type = item.types.find((mime) => /^image\/(png|jpeg|gif|webp|avif|bmp)$/i.test(mime));
        if (type) files.push(new File([await item.getType(type)], 'Clipboard image', { type }));
      }
      if (pasteMenuRef.current !== pasteMenu || selectionNoteId.current !== pageId) return;
      if (!files.length) {
        setPictureError('Copy a table or image before pasting.');
        return;
      }
      setPasteMenu(null);
      await placePictures(files, point, pageId);
    } catch {
      setPasteMenu((current) => current === pasteMenu ? systemPaste : current);
    } finally {
      if (pastePending.current === pasteMenu) pastePending.current = null;
    }
  };

  const handleContextMenu = (e: React.MouseEvent) => {
    const target = e.target as Element;
    if (isInkUiTarget(target) || target.closest('[contenteditable="true"]')) return;
    e.preventDefault();
    const client = { x: e.clientX, y: e.clientY };
    const point = getPagePoint(client.x, client.y);
    if ((e.nativeEvent as PointerEvent).pointerType === 'pen') return;
    const hits = pickObjects(point, client, 4 / zoomRef.current);
    if (hits[0]?.cell && activeCells?.cells.has(hits[0].cell)) setCellMenu(client);
    else if (textEditor && !hits.length) openPasteMenu(point, client);
  };

  const placeCaret = (box: HTMLElement, { x, y }: Point) => {
    const pos = document.caretPositionFromPoint?.(x, y);
    const range = pos ? null : document.caretRangeFromPoint?.(x, y);
    const node = pos?.offsetNode ?? range?.startContainer;
    if (node && box.contains(node)) window.getSelection()?.collapse(node, pos?.offset ?? range?.startOffset ?? 0);
  };

  const editAtTap = (box: HTMLElement, client: Point, cell: HTMLTableCellElement | null = null) => {
    if (!getEditor()?.contains(box) || isPinchingRef.current) return;
    const before = box.getBoundingClientRect();
    flushSync(() => { setSelectedTextBox(null); });
    editSelectedText(box, cell);
    // Switching ribbons can shift the paper. Preserve the tap relative to the box.
    const after = box.getBoundingClientRect();
    placeCaret(cell ?? box, { x: client.x + after.left - before.left, y: client.y + after.top - before.top });
  };

  const registerTextTap = (box: HTMLElement | null, client: Point, pressedAt: number) => {
    const now = performance.now();
    const previous = lastTextTap.current;
    lastTextTap.current = null;
    if (now - pressedAt > TEXT_DOUBLE_TAP_MS) return null;
    if (previous?.box === box && now - previous.time <= TEXT_DOUBLE_TAP_MS &&
      Math.hypot(client.x - previous.client.x, client.y - previous.client.y) <= 24) return true;
    return { box, client, time: now };
  };

  const handleTextBoxTap = (box: HTMLElement, client: Point, pressedAt: number) => {
    if (!getEditor()?.contains(box)) return;
    const tap = registerTextTap(box, client, pressedAt);
    if (tap === null) return;
    if (tap === true) {
      editAtTap(box, client);
      return;
    }
    textEditor?.current?.finishEditing();
    textEditor?.current?.savePageObjects();
    setInsertionPoint(null);
    setSelectedArrowId(null);
    setSelection([]);
    setSelectedTextBox(box);
    lastTextTap.current = tap;
  };

  const handleTouchDown = (e: React.PointerEvent, point: Point, client: Point, target: Element) => {
    const editor = getEditor();
    const editing = editor?.querySelector('[contenteditable="true"]');
    const activeBox = editing?.closest<HTMLElement>(boxSelector);
    const editingBox = activeBox && target.closest(boxSelector) === activeBox ? activeBox : null;
    const cell = target.closest<HTMLTableCellElement>('td, th');
    const hits = editingBox ? [] : pickObjects(point, client, 10 / zoomRef.current);
    const hit = hits.find(isSelectedObject) ?? hits[0];
    // Text remains reachable through highlights. Select mode targets the ink itself.
    const tappedBox = hits.find(item => item.picture || item.box)?.box;
    const textHit = tappedBox && !tappedBox.matches(tableBoxSelector) &&
      selectedToolRef.current !== 'select' && !selectedBoxesRef.current.includes(tappedBox) ? tappedBox : null;
    if (textHit) {
      clearTouchTap();
      e.preventDefault();
      const pressedAt = performance.now();
      touchTap.current = {
        pointer: e.pointerId, client,
        run: () => handleTextBoxTap(textHit, client, pressedAt),
      };
      return;
    }
    setSelectedTextBox(null);
    // Blank paper also participates in double-tap recognition.
    if ((hit && !hit.cell) || editingBox) lastTextTap.current = null;
    if (hit && (!editing || hit.cell)) {
      const pressedAt = performance.now();
      const tapObject = () => {
        const tap = hit.cell ? registerTextTap(hit.cell, client, pressedAt) : null;
        if (tap === true && hit.box && hit.cell) {
          editAtTap(hit.box, client, hit.cell);
          return;
        }
        if (editing) textEditor?.current?.finishEditing();
        setInsertionPoint(null);
        selectObject(hit);
        if (tap && tap !== true) lastTextTap.current = tap;
      };
      if (isSelectedObject(hit) && !hit.cell) {
        beginObjectMove(e, hit);
        return;
      }
      clearTouchTap();
      e.preventDefault();
      touchTap.current = {
        pointer: e.pointerId, client, run: tapObject,
        hold: window.setTimeout(() => {
          if (touchTap.current?.pointer !== e.pointerId) return;
          clearTouchTap();
          if (hit.cell && activeCells?.cells.has(hit.cell)) {
            beginCellGesture(e.pointerId, client);
          } else {
            tapObject();
            if (hit.cell) setCellMenu(client);
          }
        }, hit.cell ? 450 : OBJECT_SELECT_HOLD_MS),
      };
      return;
    }

    clearTouchTap();
    const pressedAt = performance.now();
    const tap: TouchTap = {
      pointer: e.pointerId, client, run: () => {
        // A tap inside the box being edited leaves the caret where it lands.
        if (editingBox) {
          if (cell && !cell.isContentEditable) textEditor?.current?.editBox(editingBox, cell);
          if (!cell && performance.now() - pressedAt < 350 && editingBox.matches('[contenteditable="true"]')) {
            editingBox.focus({ preventScroll: true });
            placeCaret(editingBox, client);
          }
          return;
        }
        if (editing) {
          textEditor?.current?.finishEditing();
          textEditor?.current?.savePageObjects();
        }
        if (hit) {
          setInsertionPoint(null);
        } else {
          const tap = registerTextTap(null, client, pressedAt);
          if (tap === true && textEditor?.current) {
            insertTextBoxAt(point);
            return;
          }
          setSelectedArrowId(null);
          setSelection([]);
          setInsertionPoint(point);
          if (tap && tap !== true) lastTextTap.current = tap;
        }
      },
    };
    if (!editingBox) {
      e.preventDefault();
      if (textEditor && !hit) tap.hold = window.setTimeout(() => openPasteMenu(point, client), OBJECT_HOLD_MS);
    }
    touchTap.current = tap;
  };

  const rangeTarget = (e: React.PointerEvent) => {
    const table = tableCell?.closest('table');
    if (!table) return null;
    const direct = (e.target as Element).closest<HTMLTableCellElement>('td, th');
    return direct && table.contains(direct) ? direct : tableCellAt(table, { x: e.clientX, y: e.clientY }, false);
  };

  const handlePointerDown = (e: React.PointerEvent) => {
    canvasPointerType.current = e.pointerType;
    const pen = e.pointerType === 'pen';
    // With the barrel held, Android can report tip contact as a move
    // (button -1) or a secondary/eraser down. Still require real contact.
    const heldEraser = pen && isSpenEraserArmedRef.current;
    if (e.button !== 0 && !heldEraser) return;
    if ((!pen && isPinchingRef.current) || transformDragRef.current || selectionPointerRef.current !== null) return;
    if (pen && !spenTipDownRef.current) return;
    const target = e.target as Element;
    if (isInkUiTarget(target)) return;
    if (tableCell && ((range && extendCells.current) || e.shiftKey) && e.isPrimary && e.button === 0) {
      const cell = rangeTarget(e);
      if (cell && !(range && range.cells.size > 1 && range.cells.has(cell) && e.pointerType === 'touch')) {
        e.preventDefault();
        clearTouchTap();
        textEditor?.current?.finishEditing();
        cellDrag.current = { pointer: e.pointerId, start: cell, moved: false };
        setCellEnd(cell);
        e.currentTarget.setPointerCapture?.(e.pointerId);
        return;
      }
      if (!cell) setCellEnd(null);
    }
    if (!pen && !arrowModeRef.current && target.closest('a[href]')) return;

    const client = { x: e.clientX, y: e.clientY };
    const point = getPagePoint(client.x, client.y);
    if (arrowModeRef.current) {
      beginArrowDraft(e, point);
      return;
    }
    const canFingerDraw = !isStylusOnlyRef.current &&
      selectedToolRef.current !== 'text' &&
      selectedToolRef.current !== 'select' &&
      !arrowModeRef.current;
    const fingerDraw = e.pointerType === 'touch' && canFingerDraw &&
      e.isPrimary && touchCountRef.current < 2 && !isPinchingRef.current &&
      !isStylusActiveRef.current && !spenTipDownRef.current &&
      !target.closest('[contenteditable="true"]');
    if (e.pointerType === 'touch' && !fingerDraw) {
      if (e.isPrimary && touchCountRef.current < 2 && !isStylusActiveRef.current && !spenTipDownRef.current) {
        handleTouchDown(e, point, client, target);
      }
      return;
    }
    if (fingerDraw) activeTouchDrawPointerRef.current = e.pointerId;
    setSelectedTextBox(null);

    if (pen && selectedToolRef.current === 'text') {
      textEditor?.current?.finishEditing();
      selectedToolRef.current = lastWritingToolRef.current;
      setSelectedTool(lastWritingToolRef.current);
      setDrawRequest((request) => request + 1);
    }
    if (!pen && !fingerDraw && selectedToolRef.current === 'text') {
      if (target.closest('[contenteditable="true"]')) return;
      const cell = target.closest<HTMLTableCellElement>('td, th');
      const table = cell?.closest<HTMLElement>(tableBoxSelector);
      if (cell && table?.querySelector('[contenteditable="true"]')) {
        textEditor?.current?.editBox(table, cell);
        setTableCell(cell);
        return;
      }
      textEditor?.current?.finishEditing();
    }

    const inkPointer = pen || fingerDraw;
    const selecting = !isSpenEraserArmedRef.current &&
      (selectedToolRef.current === 'select' || selectedToolRef.current === 'text');
    const hits = selecting || !inkPointer ? pickObjects(point, client, 6 / zoomRef.current) : [];
    const hit = hits.find(isSelectedObject) ?? hits[0];
    const withinFrame = selectionBoundsRef.current && pointInBounds(point, selectionBoundsRef.current);
    if (!hit && !withinFrame) setSelectedArrowId(null);
    if (!selecting && !hit && isStylusOnly && e.pointerType === 'touch') return;

    try {
      e.currentTarget.setPointerCapture(e.pointerId);
    } catch {
      // A synthetic pointer may have no active capture.
    }

    if (hit || ((selecting || !inkPointer) && withinFrame)) {
      beginObjectMove(e, hit);
      return;
    }
    if (selecting) {
      e.preventDefault();
      startMarquee(e, point, client);
      return;
    }

    dragSawPressureRef.current = false;
    zeroPressureSamplesRef.current = 0;
    setInsertionPoint(null);
    if (pen) isStylusActiveRef.current = true;
    if (selectedIdsRef.current.length || selectedPicturesRef.current.length || selectedBoxesRef.current.length) setSelection([]);

    const isEraserNow = isSpenEraserArmedRef.current || selectedToolRef.current === 'eraser';
    const startPoint = getCanvasPoint(e);
    if ((pen && isAppleTablet) || fingerDraw) e.preventDefault();
    onInkActivity?.();

    if (isEraserNow) {
      isEraserDrawingRef.current = true;
      previewStrokesRef.current = strokesRef.current;
      // Instant erase preview: object mode deletes strokes, pixel mode clips them
      const { remaining, hasErased } = eraseAtPoint(strokesRef.current, startPoint.x, startPoint.y);
      if (hasErased) {
        previewStrokesRef.current = remaining;
        redraw();
      }
    } else {
      isEraserDrawingRef.current = false;
      nextSegment.current = 0;
      penDot.current = pen && e.pressure > 0;
      currentStrokeRef.current = buildInkStroke(startPoint);
    }
  };

  // Pointer Move (coalesced 120Hz events loop)
  const handlePointerMove = (e: React.PointerEvent) => {
    const drag = cellDrag.current;
    if (drag?.pointer === e.pointerId) {
      if (isPinchingRef.current) return;
      const cell = rangeTarget(e);
      if (cell && (drag.moved || cell !== drag.start)) {
        if (!drag.moved && !e.shiftKey) setTableCell(drag.start);
        drag.moved = true;
        setCellEnd(cell);
      }
      return;
    }
    if (arrowDraftRef.current) {
      updateArrowDraft(getPagePoint(e.clientX, e.clientY));
      return;
    }
    if (e.pointerType === 'touch' && activeTouchDrawPointerRef.current !== e.pointerId) {
      const tap = touchTap.current;
      if (tap?.pointer === e.pointerId && Math.hypot(e.clientX - tap.client.x, e.clientY - tap.client.y) >= SELECTION_TAP_SLOP) {
        clearTouchTap();
        lastTextTap.current = null;
      }
      return;
    }
    if (e.pointerType === 'touch' && (isPinchingRef.current || touchCountRef.current >= 2)) {
      abortActiveCanvasDrag();
      return;
    }
    if (isPinchingRef.current && e.pointerType !== 'pen') return;
    if (selectionPointerRef.current === e.pointerId) {
      if (selectionTravel(e.clientX, e.clientY) >= SELECTION_TAP_SLOP) selectionDragged.current = true;
      if (selectionDragged.current) {
        updateMarquee(getPagePoint(e.clientX, e.clientY));
      }
      return;
    }
    if (e.pointerType === 'mouse' && !e.buttons) handleHover(e);
    if (transformDragRef.current || activeTool === 'select' || activeTool === 'text') return;
    if (isStylusOnly && e.pointerType === 'touch') return;

    if (e.pointerType === 'pen' && !spenTipDownRef.current) {
      if (isStylusActiveRef.current) handlePointerUp(e);
      return;
    }
    if (e.pointerType === 'pen' && spenTipDownRef.current && !isStylusActiveRef.current) {
      handlePointerDown(e);
      return;
    }

    const canvas = canvasRef.current;
    if (!canvas) return;

    const nativeEvent = e.nativeEvent as PointerEvent;

    // Don't add points when a pressure-sensitive pen briefly reports zero.
    // Such a sample must never extend a stroke or erase: if the browser dropped
    // the pointerup (Chromium does while the side button is held), the drag is
    // still open and hovering used to keep carving ink away. Close it after a
    // second sample so one odd reading cannot split a stroke; pens that never
    // report pressure keep the old behaviour.
    if (e.pointerType === 'pen' && !isAppleTablet && nativeEvent.pressure === 0 && dragSawPressureRef.current) {
      zeroPressureSamplesRef.current += 1;
      if (zeroPressureSamplesRef.current >= 2) {
        commitActiveDrag();
        isStylusActiveRef.current = false;
      }
      return;
    }
    if (e.pointerType === 'pen' && nativeEvent.pressure > 0) {
      dragSawPressureRef.current = true;
      zeroPressureSamplesRef.current = 0;
    }

    const rawEvents = nativeEvent.getCoalescedEvents?.() ?? [];
    if (currentStrokeRef.current || isEraserDrawingRef.current) onInkActivity?.();
    const coalescedEvents = rawEvents.length > 0 ? rawEvents : [nativeEvent];

    const isEraserNow = isSpenEraserArmedRef.current || selectedToolRef.current === 'eraser';
    if (e.pointerType === 'pen' && isStylusActiveRef.current && spenTipDownRef.current) {
      if (isEraserNow && !isEraserDrawingRef.current) {
        commitActiveDrag();
        isEraserDrawingRef.current = true;
        previewStrokesRef.current = strokesRef.current;
      } else if (!isEraserNow && !currentStrokeRef.current && selectedToolRef.current !== 'text') {
        penDot.current = false;
        currentStrokeRef.current = buildInkStroke(getCanvasPoint(e));
        return;
      }
    }
    // ERASER MODE: preview erasing locally; committed as one undoable step on lift
    if (isEraserNow && isEraserDrawingRef.current) {
      let currentStrokes = previewStrokesRef.current ?? strokesRef.current;
      let anyErased = false;

      for (const ce of coalescedEvents) {
        const point = getPagePointFromClient(ce.clientX, ce.clientY);
        const res = eraseAtPoint(currentStrokes, point.x, point.y);
        if (res.hasErased) {
          currentStrokes = res.remaining;
          anyErased = true;
        }
      }

      if (anyErased) {
        previewStrokesRef.current = currentStrokes;
        redraw();
      }
      return;
    }

    // DRAWING INK MODE: Record coalesced points
    if (!currentStrokeRef.current) return;

    for (const ce of coalescedEvents) {
      let pressure = ce.pressure;
      if (pressure === 0 && ce.pointerType === 'pen') {
        pressure = 0.5;
      } else if (pressure === 0) {
        pressure = 0.5;
      }

      const point = getPagePointFromClient(ce.clientX, ce.clientY);
      currentStrokeRef.current.points.push({
        x: point.x,
        y: point.y,
        pressure: writing.pressure || currentStrokeRef.current.tool === 'highlighter' ? pressure : 0.5,
        time: Date.now()
      });
    }

    if (inkFrame.current === null) {
      inkFrame.current = requestAnimationFrame(() => {
        inkFrame.current = null;
        paintInk(false);
      });
    }
  };

  // End the drag without changing the independent side-button state.
  const handlePointerUp = (e: React.PointerEvent) => {
    if (cellDrag.current?.pointer === e.pointerId) {
      cellDrag.current = null;
      return;
    }
    if (arrowDraftRef.current) {
      finishArrowDraft(true);
      return;
    }
    if (isPinchingRef.current && e.pointerType !== 'pen') return;
    if (e.pointerType === 'touch') {
      if (activeTouchDrawPointerRef.current === e.pointerId) {
        activeTouchDrawPointerRef.current = null;
        commitActiveDrag();
        return;
      }
      const tap = touchTap.current;
      if (tap?.pointer === e.pointerId) {
        clearTouchTap();
        if (Math.hypot(e.clientX - tap.client.x, e.clientY - tap.client.y) < SELECTION_TAP_SLOP) tap.run();
      }
      return;
    }
    if (selectionPointerRef.current === e.pointerId) {
      updateMarquee(getPagePoint(e.clientX, e.clientY));
      finalizeSelection(e.clientX, e.clientY);
      return;
    }
    if (e.pointerType === 'pen' && spenTipDownRef.current) return;
    if (e.pointerType === 'pen') isStylusActiveRef.current = false;
    commitActiveDrag();
  };

  const handlePointerCancel = (e: React.PointerEvent) => {
    if (cellDrag.current?.pointer === e.pointerId) {
      cellDrag.current = null;
      return;
    }
    if (arrowDraftRef.current) {
      arrowDraftRef.current = null;
      setArrowDraft(null);
      return;
    }
    if (touchTap.current?.pointer === e.pointerId) clearTouchTap();
    if (selectionPointerRef.current === e.pointerId) {
      selectionPointerRef.current = null;
      marqueeRef.current = null;
      setMarquee(null);
      return;
    }
    if (e.pointerType === 'touch' && activeTouchDrawPointerRef.current === e.pointerId) {
      activeTouchDrawPointerRef.current = null;
      abortActiveCanvasDrag();
      return;
    }
    if (e.pointerType !== 'touch') handlePointerUp(e);
  };

  const handleDoubleClick = (e: React.MouseEvent) => {
    const target = e.target as Element;
    if (range || canvasPointerType.current === 'touch' || arrowModeRef.current ||
      isInkUiTarget(target) || target.closest('[contenteditable="true"], a[href]')) return;
    const client = { x: e.clientX, y: e.clientY };
    const point = getPagePoint(client.x, client.y);
    const hits = pickObjects(point, client, 0);
    const hit = hits.find(({ box }) => box);
    if (hit?.box) {
      e.preventDefault();
      editSelectedText(hit.box, hit.cell ?? null);
    } else if (hits.length === 0 && textEditor?.current && selectedToolRef.current !== 'select') {
      e.preventDefault();
      insertTextBoxAt(point);
    }
  };

  // History controls
  const handleClear = () => {
    if (strokesRef.current.length === 0) return;
    if (window.confirm('Clear all handwriting strokes from this note?')) {
      currentStrokeRef.current = null;
      previewStrokesRef.current = null;
      commitStrokes([]);
    }
  };

  const tabletTools = useTabletTools();
  const previousTool = useRef({ tool: 'eraser' as PenTool, color: penColor, width: penWidth });
  const handleManualToolSelect = (tool: PenTool) => {
    if (selectedToolRef.current !== tool && selectedToolRef.current !== 'text') {
      previousTool.current = { tool: selectedToolRef.current, color: penColor, width: penWidth };
    }
    setSelectedTool(tool);
    selectedToolRef.current = tool;
    // A pending arrow drag never survives a tool change.
    arrowModeRef.current = null;
    setArrowMode(null);
    setArrowDraft(null);
    arrowDraftRef.current = null;

    if (tool === 'text') {
      setSelection([]);
      focusText();
    } else {
      textEditor?.current?.finishEditing();
    }
    setHover(null);
    if (tool !== 'select') {
      setSelection([]);
      marqueeRef.current = null;
      setMarquee(null);
    }
  };

  useLayoutEffect(() => {
    toggleSpenTool.current = () => {
      if (isStylusActiveRef.current || isSpenEraserArmedRef.current) return;
      const next = selectedToolRef.current === 'eraser' ? lastWritingToolRef.current : 'eraser';
      handleManualToolSelect(next);
      logSpenSample('tool', { note: 'Hover click: ' + next });
    };
  });

  // spenLogVersion is bumped (throttled) by logSpenSample while the panel is
  // open; reading the buffer here on every render keeps the list and the
  // header count in sync, since other state changes repaint this component too.
  void spenLogVersion;
  const spenLogEntries = spenLogRef.current.slice(-SPEN_LOG_RENDER_LIMIT).reverse();

  const selectedIdSet = useMemo(() => new Set(selectedIds), [selectedIds]);
  const selectedDrawings = new Set(strokes.filter((stroke) => selectedIdSet.has(stroke.id)).map(inkObjectKey));
  const hasGroupedInk = strokes.some((stroke) => selectedIdSet.has(stroke.id) && stroke.groupId);
  const selectionBounds = useMemo(() => {
    const layout = textBlockLayout;
    const layer = textLayerRef.current;
    let bounds = getStrokesBounds(strokes.filter((stroke) => selectedIdSet.has(stroke.id)));
    for (const picture of getPictures(selectedPictures)) bounds = unionBounds(bounds, picture.bounds);
    if (layer) for (const box of selectedBoxes) {
      if (layer.contains(box)) bounds = unionBounds(bounds, measureBox(box, layer, layout));
    }
    return bounds;
  }, [strokes, selectedIdSet, selectedBoxes, objectSizeVersion, textBlockLayout, selectedPictures, getPictures]);
  const soleTextBox = selectedBoxes.length === 1 && !selectedIds.length && !selectedPictures.length
    && !selectedBoxes[0].matches(tableBoxSelector) ? selectedBoxes[0] : null;
  const canScale = !selectedBoxes.some((box) => box.matches(tableBoxSelector));
  const selectedTable = (tableCell ?? hoveredObject?.cell)?.closest('table');
  const tableBox = selectedTable?.closest<HTMLElement>(tableBoxSelector);
  const layer = textLayerRef.current;
  const selectedAxis = activeCells && axisSelection && !wholeTable &&
    (axisSelection === 'row' ? activeCells.left === 0 && activeCells.right === activeCells.grid[0].length
      : activeCells.top === 0 && activeCells.bottom === activeCells.grid.length) ? axisSelection : null;
  const tablePlacement = tableBox && layer ? pageBoxPlacement(tableBox, layer, textBlockLayout) : null;
  const tableBounds = tableBox && layer ? measureBox(tableBox, layer, textBlockLayout) : null;
  const tableFrame = tableBounds && liveTransform && tableBox && transformingObjects.current.has(tableBox)
    ? transformBounds(tableBounds, liveTransform) : tableBounds;
  const textWidthHandle = (box: HTMLElement | null, origin: Point = { x: 0, y: 0 }) => {
    if (!box || !layer || box.matches(tableBoxSelector)) return null;
    const placement = pageBoxPlacement(box, layer, textBlockLayout);
    const edge = transformTextBlockPoint({ x: box.offsetWidth, y: box.offsetHeight / 2 }, placement);
    return { x: edge.x - origin.x, y: edge.y - origin.y };
  };
  const widthHandle = selectionBounds && soleTextBox !== controlledTextBox
    ? textWidthHandle(soleTextBox, selectionBounds) : null;
  const editingWidthHandle = textWidthHandle(controlledTextBox);
  const editingBounds = controlledTextBox && layer ? measureBox(controlledTextBox, layer, textBlockLayout) : null;
  const boxFrame = editingBounds && liveTransform ? transformBounds(editingBounds, liveTransform) : editingBounds;
  const wrapGrip = editingWidthHandle && liveTransform ? transformPoint(editingWidthHandle, liveTransform) : editingWidthHandle;
  const hoverElement = hoveredObject?.box ?? hoveredObject?.picture;
  const hoverBounds = hoverElement && layer?.contains(hoverElement)
    ? measureBox(hoverElement, layer, textBlockLayout) : hoverElement ? null : hoveredObject?.bounds ?? null;
  selectionBoundsRef.current = selectionBounds;

  /** Outline for the rubber band currently being dragged. */
  const renderMarquee = (geometry: MarqueeGeometry) => {
    const x = Math.min(geometry.start.x, geometry.end.x);
    const y = Math.min(geometry.start.y, geometry.end.y);
    const width = Math.abs(geometry.end.x - geometry.start.x);
    const height = Math.abs(geometry.end.y - geometry.start.y);
    const common = {
      fill: 'rgba(124, 58, 237, 0.10)',
      stroke: '#7c3aed',
      strokeWidth: 1.5,
      strokeDasharray: '5 4'
    };

    if (geometry.mode === 'lasso') {
      return (
        <polygon
          points={(geometry.points ?? []).map((point) => `${point.x},${point.y}`).join(' ')}
          {...common}
        />
      );
    }
    if (geometry.mode === 'ellipse') {
      return (
        <ellipse
          cx={x + width / 2}
          cy={y + height / 2}
          rx={Math.max(1, width / 2)}
          ry={Math.max(1, height / 2)}
          {...common}
        />
      );
    }
    return <rect x={x} y={y} width={width} height={height} {...common} />;
  };

  const textLayerStyle: React.CSSProperties = {
    ...(isIdentityTextBlockLayout(textBlockLayout) ? {} : {
      transformOrigin: '0 0',
      transform: `translate(${textBlockLayout.x}px, ${textBlockLayout.y}px) rotate(${textBlockLayout.rotation}rad) scale(${textBlockLayout.scale})`
    }),
    // On the endless canvas the text stays in a readable column anchored near
    // the origin, leaving blank workspace around it for ink. The inset is
    // padding rather than margin so page-space measurements (selection frame,
    // hit testing) include it: object offsets are relative to the padding edge.
    ...(isCanvas ? {
      width: CANVAS_SCREEN_SIZE.width,
      paddingTop: CANVAS_TEXT_INSET,
      paddingLeft: CANVAS_TEXT_INSET,
    } : {})
  };

  const saveObjects = () => {
    textEditor?.current?.savePageObjects();
    setObjectSizeVersion((version) => version + 1);
  };

  const selectGrid = (a: GridPosition, b: GridPosition, whole = false, axis: TableResizeAxis | null = null) => {
    if (!activeCells) return;
    const corners = selectionCorners(activeCells.grid, a, b);
    if (!corners?.start || !corners.end) return;
    textEditor?.current?.finishEditing();
    lastTextTap.current = null;
    extendCells.current = false;
    setAxisSelection(axis);
    setWholeTable(whole);
    setTableCell(corners.start);
    setCellEnd(corners.start === corners.end ? null : corners.end);
  };

  // Dragging a blue dot extends a selection. Holding cells lifts them for a
  // move. Both operate in table coordinates even after scaling or rotating.
  const beginCellGesture = (pointer: number, start: Point, anchor?: GridPosition) => {
    if (!activeCells || !tableBox || !tablePlacement || transformDragRef.current || isPinchingRef.current) return;
    const source = activeCells;
    const { x, y } = tableTracks(source.table, tableBox);
    const locate = (client: Point) => {
      const local = pointInTextLayer(getPagePoint(client.x, client.y), tablePlacement);
      const index = (edges: number[], value: number) => {
        const i = edges.findIndex(edge => edge > value);
        return i < 0 ? edges.length - 2 : Math.max(0, i - 1);
      };
      return { row: index(y, local.y), column: index(x, local.x),
        inside: local.x >= x[0] && local.x < x[x.length-1] && local.y >= y[0] && local.y < y[y.length-1] };
    };
    const origin = locate(start);
    clearTouchTap();
    textEditor?.current?.finishEditing();
    lastTextTap.current = null;
    transformDragRef.current = true;
    let preview: ReturnType<typeof moveDestination> = null;
    let dy = 0, dx = 0;
    let last: GridPosition | undefined;
    const clearPreview = () => preview?.targets.forEach(cell => { delete cell.dataset.cellDrop; });
    let lifted = false;
    if (!anchor) setCellMenu(start);
    const move = (event: PointerEvent) => {
      if (event.pointerId !== pointer) return;
      event.preventDefault();
      const pos = locate({ x: event.clientX, y: event.clientY });
      if (anchor) {
        // Let fingers stray off the header without shrinking a whole-axis selection.
        const allRows = source.top === 0 && source.bottom === y.length - 1;
        const allColumns = source.left === 0 && source.right === x.length - 1;
        if (allRows && !allColumns && y.length > 2) pos.row = anchor.row === 0 ? y.length - 2 : 0;
        if (allColumns && !allRows && x.length > 2) pos.column = anchor.column === 0 ? x.length - 2 : 0;
        if (last?.row !== pos.row || last.column !== pos.column) selectGrid(anchor, pos, false, selectedAxis);
        last = pos;
        return;
      }
      if (!lifted) {
        if (Math.hypot(event.clientX - start.x, event.clientY - start.y) < 9) return;
        lifted = true;
        setCellMenu(null);
        source.cells.forEach((_, cell) => { cell.dataset.cellLifted = 'true'; });
      }
      clearPreview();
      dy = pos.row - origin.row;
      dx = pos.column - origin.column;
      preview = pos.inside && (dx || dy) ? moveDestination(source, dy, dx) : null;
      preview?.targets.forEach(cell => { cell.dataset.cellDrop = preview?.occupied ? 'occupied' : 'empty'; });
    };
    const finish = (commit: boolean) => {
      window.removeEventListener('pointermove', move);
      window.removeEventListener('pointerup', up);
      window.removeEventListener('pointercancel', cancel);
      window.removeEventListener('blur', abort);
      transformDragRef.current = false;
      transformCleanupRef.current = null;
      clearPreview();
      source.cells.forEach((_, cell) => { delete cell.dataset.cellLifted; });
      if (!commit) setCellMenu(null);
      if (!commit || !getEditor()?.contains(source.table)) return;
      if (anchor || !preview) return;
      if (preview.occupied && !window.confirm('Replace the contents of the destination cells?')) return;
      if (moveCells(source, dy, dx, true)) {
        selectGrid({ row: source.top + dy, column: source.left + dx },
          { row: source.bottom - 1 + dy, column: source.right - 1 + dx });
        saveObjects();
      }
    };
    const up = (event: PointerEvent) => {
      if (event.pointerId !== pointer) return;
      if (!anchor) move(event);
      finish(true);
    };
    const cancel = (event: PointerEvent) => { if (event.pointerId === pointer) finish(false); };
    const abort = () => finish(false);
    window.addEventListener('pointermove', move);
    window.addEventListener('pointerup', up);
    window.addEventListener('pointercancel', cancel);
    window.addEventListener('blur', abort);
    transformCleanupRef.current = abort;
  };

  const changeCount = (axis: TableResizeAxis, count: number, size: number) => {
    if (!selectedTable || !getEditor()?.contains(selectedTable)) return;
    textEditor?.current?.finishEditing();
    if (!setTableCount(selectedTable, axis, count, size, () =>
      window.confirm(`Remove the selected ${axis}s and their contents?`))) return;
    extendCells.current = false;
    setCellEnd(null);
    setWholeTable(false);
    if (!tableCell || !selectedTable.contains(tableCell)) {
      setTableCell(selectedTable.querySelector<HTMLTableCellElement>('td, th'));
    }
    saveObjects();
  };

  const beginCountDrag = (event: React.PointerEvent, axis: TableResizeAxis) => {
    if (!selectedTable || !tablePlacement || !tableBox || transformDragRef.current ||
        isPinchingRef.current || event.button !== 0 || !event.isPrimary) return;
    event.preventDefault();
    event.stopPropagation();
    clearTouchTap();
    lastTextTap.current = null;
    const tracks = tableTracks(selectedTable, tableBox);
    const vertical = axis === 'row';
    const edges = vertical ? tracks.y : tracks.x;
    const old = edges.length - 1;
    const max = Math.floor(100000 / ((vertical ? tracks.x : tracks.y).length - 1));
    const size = Math.min(1200, Math.max(24, edges[old] - edges[old - 1]));
    const pointer = event.pointerId;
    const origin = { x: event.clientX, y: event.clientY,
      scale: zoomRef.current * tablePlacement.scale, rotation: tablePlacement.rotation };
    let dragged = false;
    let count = old;
    transformDragRef.current = true;
    const move = (next: PointerEvent) => {
      if (next.pointerId !== pointer) return;
      const local = pointInTextLayer({ x: next.clientX, y: next.clientY }, origin);
      const delta = vertical ? local.y : local.x;
      if (!dragged && Math.hypot(local.x, local.y) * origin.scale < 6) return;
      dragged = true;
      // Snap inward to actual row/column boundaries, even for mixed sizes.
      count = old;
      while (count > 1 && edges[old] + delta < (edges[count] + edges[count - 1]) / 2) count--;
      if (delta > 0) count = Math.min(max, old + Math.round(delta / size));
      const edge = count > old ? edges[old] + (count - old) * size : edges[count];
      setCountPreview({ axis, count, edge });
    };
    const finish = (commit: boolean) => {
      window.removeEventListener('pointermove', move);
      window.removeEventListener('pointerup', up);
      window.removeEventListener('pointercancel', cancel);
      window.removeEventListener('blur', abort);
      transformDragRef.current = false;
      transformCleanupRef.current = null;
      setCountPreview(null);
      if (commit && (!dragged || count !== old)) changeCount(axis, dragged ? count : old + 1, size);
    };
    const up = (next: PointerEvent) => {
      if (next.pointerId !== pointer) return;
      move(next);
      finish(true);
    };
    const cancel = (next: PointerEvent) => { if (next.pointerId === pointer) finish(false); };
    const abort = () => finish(false);
    window.addEventListener('pointermove', move);
    window.addEventListener('pointerup', up);
    window.addEventListener('pointercancel', cancel);
    window.addEventListener('blur', abort);
    transformCleanupRef.current = abort;
  };

  const beginHeaderGesture = (event: React.PointerEvent, axis: TableResizeAxis, index: number) => {
    if (!activeCells || !tablePlacement || !tableBox || !event.isPrimary || event.button !== 0 ||
        transformDragRef.current || isPinchingRef.current) return;
    event.preventDefault();
    event.stopPropagation();
    clearTouchTap();
    textEditor?.current?.finishEditing();
    lastTextTap.current = null;
    const { x, y } = tableTracks(activeCells.table, tableBox);
    const row = axis === 'row';
    const edges = row ? y : x;
    const { top, bottom, left, right } = activeCells;
    const inside = row ? left === 0 && right === x.length - 1 && index >= top && index < bottom
      : top === 0 && bottom === y.length - 1 && index >= left && index < right;
    const select = (end: number) => selectGrid(
      { row: row ? index : 0, column: row ? 0 : index },
      { row: row ? end : y.length - 2, column: row ? x.length - 2 : end }, false, axis);
    if (!inside || selectedAxis !== axis) select(index);
    const start = { x: event.clientX, y: event.clientY };
    const pointer = event.pointerId;
    let dragged = false, held = false;
    let last = index;
    transformDragRef.current = true;
    const timer = window.setTimeout(() => {
      held = true;
      setCellMenu(start);
    }, 450);
    const move = (next: PointerEvent) => {
      if (next.pointerId !== pointer || held) return;
      const local = pointInTextLayer({ x: next.clientX, y: next.clientY },
        { ...start, scale: zoomRef.current * tablePlacement.scale, rotation: tablePlacement.rotation });
      const pos = (edges[index] + edges[index + 1]) / 2 + (row ? local.y : local.x);
      const boundary = edges.findIndex(value => value > pos);
      const end = boundary < 0 ? edges.length - 2 : Math.max(0, boundary - 1);
      if (end === last) return;
      window.clearTimeout(timer);
      dragged = true;
      last = end;
      select(end);
    };
    const finish = (commit: boolean) => {
      window.clearTimeout(timer);
      window.removeEventListener('pointermove', move);
      window.removeEventListener('pointerup', up);
      window.removeEventListener('pointercancel', cancel);
      window.removeEventListener('blur', abort);
      transformDragRef.current = false;
      transformCleanupRef.current = null;
      if (commit && !held && !dragged && inside && selectedAxis === axis) setCellMenu(start);
      if (!commit) setCellMenu(null);
    };
    const up = (next: PointerEvent) => {
      if (next.pointerId !== pointer) return;
      move(next);
      finish(true);
    };
    const cancel = (next: PointerEvent) => { if (next.pointerId === pointer) finish(false); };
    const abort = () => finish(false);
    window.addEventListener('pointermove', move);
    window.addEventListener('pointerup', up);
    window.addEventListener('pointercancel', cancel);
    window.addEventListener('blur', abort);
    transformCleanupRef.current = abort;
  };


  const stepTableSize = (index: number, axis: TableResizeAxis, delta: number) => {
    if (!selectedTable) return;
    const size = dimensionSize(selectedTable, index, axis);
    const group = resizeGroup(range, axis, index);
    setTableDimension(selectedTable, group.start, axis, size + delta, group.count);
    saveObjects();
  };

  const beginTableResize = (
    event: React.PointerEvent, index: number, axis: TableResizeAxis,
  ) => {
    if (!selectedTable || !tablePlacement || transformDragRef.current || isPinchingRef.current ||
        event.button !== 0 || !event.isPrimary) return;
    event.preventDefault();
    event.stopPropagation();
    const pointer = event.pointerId;
    const target = dimensionTarget(selectedTable, index, axis);
    if (!target) return;
    setCellMenu(null);
    const group = resizeGroup(range, axis, index);
    const members = Array.from({ length: group.count }, (_, offset) => {
      const node = dimensionTarget(selectedTable, group.start + offset, axis);
      return { node, previous: axis === 'row' ? node.style.height : node.style.width };
    });
    // The grabbed boundary moves by the sum of all changes before it.
    const preceding = index - group.start + 1;
    const span = members.slice(0, preceding).reduce((sum, { node }, i) =>
      sum + ((axis === 'row' ? node.offsetHeight : node.offsetWidth) ||
        dimensionSize(selectedTable, group.start + i, axis)), 0);
    const previousTableWidth = selectedTable.style.width;
    const start = { x: event.clientX, y: event.clientY };
    const scale = zoomRef.current * tablePlacement.scale;
    const { rotation } = tablePlacement;
    let changed = false;
    transformDragRef.current = true;

    const move = (next: PointerEvent) => {
      if (next.pointerId !== pointer) return;
      const { x, y } = pointInTextLayer({ x: next.clientX, y: next.clientY }, { ...start, scale, rotation });
      const delta = axis === 'column' ? x : y;
      if (!changed && Math.abs(delta) < 1) return;
      changed = true;
      setTableDimension(selectedTable, group.start, axis, (span + delta) / preceding, group.count);
      const measured = axis === 'row' ? target.offsetHeight : target.offsetWidth;
      setResizePoints(Math.round((measured || dimensionSize(selectedTable, index, axis)) * 0.75));
      setObjectSizeVersion((version) => version + 1);
    };
    const finish = (commit: boolean) => {
      window.removeEventListener('pointermove', move);
      window.removeEventListener('pointerup', up);
      window.removeEventListener('pointercancel', cancel);
      window.removeEventListener('blur', blur);
      transformCleanupRef.current = null;
      transformDragRef.current = false;
      setResizePoints(null);
      if (!changed) return;
      if (commit && getEditor()?.contains(target)) saveObjects();
      else {
        for (const { node, previous } of members) {
          if (axis === 'row') node.style.height = previous;
          else node.style.width = previous;
        }
        selectedTable.style.width = previousTableWidth;
        setObjectSizeVersion((version) => version + 1);
      }
    };
    const up = (next: PointerEvent) => {
      if (next.pointerId !== pointer) return;
      if (changed) move(next);
      finish(true);
    };
    const cancel = (next: PointerEvent) => { if (next.pointerId === pointer) finish(false); };
    const blur = () => finish(false);
    window.addEventListener('pointermove', move);
    window.addEventListener('pointerup', up);
    window.addEventListener('pointercancel', cancel);
    window.addEventListener('blur', blur);
    transformCleanupRef.current = blur;
  };

  const picture = selectedPictures.length === 1 && !selectedBoxes.length && !selectedIds.length
    ? selectedPictures[0] : null;
  const widthObject = picture ?? soleTextBox;
  const selectedStroke = strokes.find((stroke) => selectedIdSet.has(stroke.id));
  const hasSelection = selectedIds.length > 0 || selectedBoxes.length > 0 || selectedPictures.length > 0;
  const useRibbon = !!textEditor && !!onChangeBackground;
  const pasteViewport = pasteMenu && scrollRef.current?.getBoundingClientRect();
  const pasteMenuWidth = pasteMenu?.useSystemPaste ? 264 : 196;
  const changeSelectedAxis = (action: 'before' | 'after' | 'delete') => {
    if (!activeCells || !selectedAxis || !tableCell) return;
    const { table, top, bottom, left, right, cells } = activeCells;
    const row = selectedAxis === 'row';
    const start = row ? top : left;
    const end = row ? bottom : right;
    const removing = action === 'delete';
    if (removing && [...cells.keys()].some(cell => cell.textContent?.trim() || cell.dataset.cellFormula || cell.querySelector('img,a,hr'))
        && !window.confirm(`Delete the selected ${selectedAxis}${end - start > 1 ? 's' : ''} and their contents?`)) return;
    textEditor?.current?.finishEditing();
    const index = action === 'after' ? end : start;
    const next = changeTableShape(table, tableCell, selectedAxis, removing ? 'remove' : 'add',
      { index, removeCount: end - start });
    setCellMenu(null);
    const grid = tableGrid(table);
    const selected = Math.min(index, (row ? grid.length : grid[0].length) - 1);
    const corners = selectionCorners(grid, { row: row ? selected : 0, column: row ? 0 : selected },
      { row: row ? selected : grid.length - 1, column: row ? grid[0].length - 1 : selected });
    setTableCell(corners?.start ?? next);
    setCellEnd(corners?.end ?? null);
    saveObjects();
  };
  const changeMerge = (merge: boolean) => {
    if (!tableCell) return;
    textEditor?.current?.finishEditing();
    const result = merge && cellEnd ? mergeCells(tableCell, cellEnd) : unmergeCell(tableCell);
    if (!result) return;
    setCellMenu(null);
    setCellEnd(null);
    setWholeTable(false);
    setAxisSelection(null);
    setTableCell(result);
    saveObjects();
  };
  const tableTools = tableCell && selectedTable && (
    <TableToolbar cell={tableCell} range={range}
      onSelectCells={() => {
        textEditor?.current?.finishEditing();
        setWholeTable(false);
        extendCells.current = !range;
        setCellEnd(range ? null : tableCell);
      }}
      onMergeChange={changeMerge}
      onChangeCell={(cell) => {
        setCellEnd(null);
        setTableCell(cell);
        if (cell && tableBox && selectedBoxesRef.current.length === 0) textEditor?.current?.editBox(tableBox, cell);
      }} onSave={saveObjects} />
  );
  const selectedArrow = selectedArrowId ? arrows.find((arrow) => arrow.id === selectedArrowId) ?? null : null;
  const updateArrow = (arrow: NoteArrow) => {
    const next = arrowsRef.current.map((current) => current.id === arrow.id ? arrow : current);
    arrowsRef.current = next;
    onChangeArrows?.(next);
  };
  // An arrow's tools live in the ribbon, away from its curve handle.
  const layerButtons = <>
    {ribbonButton('Move forward one layer', BringToFront, bringSelectionToFront)}
    {ribbonButton('Move backward one layer', SendToBack, sendSelectionToBack)}
  </>;
  const arrowTools: RibbonSelection | undefined = selectedArrow ? {
    tab: 'Arrow Tools', target: selectedArrow.id, tools: <div className="ribbon-selection-tools">
      <button type="button" className="ribbon-command" aria-pressed={selectedArrow.kind === 'straight'}
        onMouseDown={(event) => event.preventDefault()}
        onClick={() => updateArrow(withArrowKind(selectedArrow, 'straight'))}>
        <MoveRight size={16} /> Straight arrow
      </button>
      <button type="button" className="ribbon-command" aria-pressed={selectedArrow.kind === 'curved'}
        onMouseDown={(event) => event.preventDefault()}
        onClick={() => updateArrow(withArrowKind(selectedArrow, 'curved'))}>
        <Spline size={16} /> Curved arrow
      </button>
      <label>Arrow color <input type="color" aria-label="Arrow color"
        value={/^#[0-9a-f]{6}$/i.test(selectedArrow.color) ? selectedArrow.color : '#1e293b'}
        onChange={(event) => updateArrow({ ...selectedArrow, color: event.target.value })} /></label>
      <form onSubmit={(event) => {
        event.preventDefault();
        updateArrow({ ...selectedArrow, width: Number(new FormData(event.currentTarget).get('width')) });
      }}>
        <label>Arrow width <input name="width" type="number" min={1} max={40}
          key={selectedArrow.id} defaultValue={Math.round(selectedArrow.width)} required /></label>
        <button type="submit" className="ribbon-command">Apply arrow width</button>
      </form>
      {layerButtons}
      {ribbonButton('Delete arrow', Trash2, () => {
        onChangeArrows?.(arrowsRef.current.filter((arrow) => arrow.id !== selectedArrow.id));
        setSelectedArrowId(null);
      })}
    </div>,
  } : undefined;

  const objectTools: RibbonSelection | undefined = tableTools && tableBox && !selectedIds.length && !selectedPictures.length && selectedBoxes.length <= 1
    ? {
        tab: 'Table Tools', target: tableBox, tools: <div className="ribbon-context-tools">
          {tableTools}
          {selectedBoxes.length === 1 && <div className="ribbon-selection-tools">
            {layerButtons}
            {ribbonButton('Edit table', Pencil, () => editSelectedText())}
            {ribbonButton('Delete table', Trash2, deleteSelection)}
          </div>}
        </div>,
      }
    : hasSelection ? {
        tab: picture ? 'Picture Tools' : soleTextBox ? 'Text Box Tools'
          : selectedStroke && !selectedBoxes.length && !selectedPictures.length ? 'Ink Tools' : 'Selection Tools',
        target: selectedBoxes[0] ?? selectedPictures[0] ?? selectedIds.join(','),
        tools: <div className="ribbon-selection-tools">
          {tableTools}
          {picture && ribbonButton('Replace picture', Image, () => replacementInput.current?.click())}
          {picture && ribbonButton('Save image', Download, () => void saveSelectedPicture(picture))}
          {picture && ribbonButton('Share image', Share2, () => void shareSelectedPicture(picture))}
          {soleTextBox && ribbonButton('Edit text', Pencil, () => editSelectedText())}
          {soleTextBox && Array.from(soleTextBox.querySelectorAll<HTMLAnchorElement>('a[download]'), (link, index) =>
            <a className="ribbon-command" key={index} href={link.href} download={link.download}>
              <Download size={16} /> {link.download || 'Download PDF'}
            </a>)}
          {widthObject && <form key={widthObject.offsetWidth} onSubmit={(event) => {
              event.preventDefault();
              const width = Number(new FormData(event.currentTarget).get('width'));
              widthObject.style.width = `${width}px`;
              saveObjects();
            }}>
              <label>Width <input name="width" type="number" min={picture ? 1 : 48} max={8192}
                defaultValue={widthObject.offsetWidth || (picture ? 1 : 48)} required /></label>
              <button type="submit" className="ribbon-command">Apply width</button>
            </form>}
          {picture && ribbonButton('Rotate 90°', RotateCw, () => {
            const measured = getPictures([picture])[0];
            if (!measured) return;
            const { x, y, width, height } = measured.bounds;
            transformPicture(measured, textBlockLayout, { ...IDENTITY_INK_TRANSFORM,
              originX: x + width / 2, originY: y + height / 2, rotation: Math.PI / 2 }, true);
            saveObjects();
          })}
          {selectedStroke && <>
            <label>Ink color <input type="color" aria-label="Ink color"
              value={/^#[0-9a-f]{6}$/i.test(selectedStroke.color) ? selectedStroke.color : '#1e293b'}
              onChange={(event) => updateSelectedInk({ color: event.target.value })} /></label>
            <form onSubmit={(event) => {
              event.preventDefault();
              updateSelectedInk({ width: Number(new FormData(event.currentTarget).get('width')) });
            }}>
              <label>Ink width <input name="width" type="number" min={1} max={120}
                key={selectedStroke.id} defaultValue={Math.round(selectedStroke.width)} required /></label>
              <button type="submit" className="ribbon-command">Apply ink width</button>
            </form>
            {selectedDrawings.size > 1 && <button type="button" className="ribbon-command" onClick={() => changeInkGroup(false)}>Group ink</button>}
            {hasGroupedInk && <button type="button" className="ribbon-command" onClick={() => changeInkGroup(true)}>Ungroup ink</button>}
          </>}
          {layerButtons}
          {ribbonButton('Delete selection', Trash2, deleteSelection)}
        </div>,
      } : undefined;

  const selectionTools = arrowTools ?? objectTools;

  const toggleSpenLog = () => {
    const next = !isSpenLogOpenRef.current;
    isSpenLogOpenRef.current = next;
    setIsSpenLogOpen(next);
    setSpenLogVersion((version) => version + 1);
  };

  const drawingTools = (
    <PenToolbar
      tablet={isTablet}
      tools={tabletTools}
      onSwap={() => {
        const previous = previousTool.current;
        handleManualToolSelect(previous.tool);
        if (previous.tool !== 'eraser' && previous.tool !== 'select') {
          setPenColor(previous.color);
          setPenWidth(previous.width);
        }
      }}
      phone={isPhone && !!textEditor && !!onChangeBackground}
      activeTool={activeTool}
      onSelectTool={handleManualToolSelect}
      color={penColor}
      onChangeColor={setPenColor}
      width={penWidth}
      onChangeWidth={setPenWidth}
      eraserWidth={eraserWidth}
      onChangeEraserWidth={setEraserWidth}
      eraserMode={eraserMode}
      onChangeEraserMode={setEraserMode}
      canUndo={canUndo}
      canRedo={canRedo}
      onUndo={handleUndo}
      onRedo={handleRedo}
      onClear={handleClear}
      onScribbleToText={onScribbleToText}
      hasStrokes={strokes.length > 0}
      isStylusOnly={isStylusOnly}
      onToggleStylusOnly={() => {
        const next = !isStylusOnly;
        setIsStylusOnly(next);
        onChangeStylusOnly?.(next);
      }}
      onOpenSPenMenu={() => openQuickMenu(null)}
      onToggleSPenLog={toggleSpenLog}
      lastWritingTool={lastWritingToolRef.current}
      writing={writing}
      onWritingChange={options => {
        setWriting(options);
        try { localStorage.setItem('aura.writing', JSON.stringify(options)); } catch { /* Session only */ }
      }}
      selectMode={selectMode}
      onChangeSelectMode={setSelectMode}
    />
  );

  return (
    <div className="flex flex-col w-full h-full min-h-0 flex-1 relative select-none"
      data-writing-edge={isTablet ? tabletTools.edge : undefined}>
      <input ref={replacementInput} type="file" accept="image/png,image/jpeg,image/gif,image/webp,image/avif,image/bmp"
        hidden onChange={async (event) => {
          const file = event.target.files?.[0];
          event.target.value = '';
          const picture = selectedPicturesRef.current[0];
          if (!file || !picture) return;
          setPictureError('');
          try {
            await textEditor?.current?.replacePicture(picture, file);
          } catch (error) {
            setPictureError(error instanceof Error ? error.message : 'Could not replace the image.');
          }
        }} />
      <div className={`relative z-10 shrink-0 pointer-events-auto ${isPhone && useRibbon ? 'phone-toolbar-shell' : ''}`} data-ink-ui="toolbar-shell">
        {textEditor && onChangeBackground ? (
          <NoteRibbon
            key={isPhone ? noteId : undefined}
            editor={textEditor}
            isPhone={isPhone}
            isTablet={isTablet}
            tabletTabs={tabletTabs}
            textActive={activeTool === 'text'}
            enableText={enableText}
            onFocusText={() => {
              if (isPhone && arrowMode) toggleArrowMode(arrowMode);
              focusText();
            }}
            onFinishText={() => textEditor.current?.finishEditing()}
            onStartDrawing={() => {
              if (activeTool === 'text' || activeTool === 'select' || arrowMode) handleManualToolSelect(lastWritingToolRef.current);
            }}
            viewport={scrollRef}
            onFitWidth={fitPageWidth}
            onZoom={(direction) => zoomBy(direction === 'in' ? 1 + PAGE_ZOOM_STEP : 1 / (1 + PAGE_ZOOM_STEP))}
            onInsertTextBox={insertTextBox}
            onInsertTable={insertTable}
            onInsertPicture={(file) => {
              enableText();
              void placePictures([file], getInsertionPosition(), noteId, true);
            }}
            onScanDocument={() => {
              scannerTriggerRef.current = document.activeElement as HTMLElement | null;
              setScannerOpen(true);
            }}
            arrowMode={arrowMode}
            onArrowMode={toggleArrowMode}
            drawingTools={drawingTools}
            drawRequest={drawRequest}
            fixedPaper={!!pdfImage}
            orientation={pageLayout}
            background={background}
            pageColor={pageColor}
            onOrientationChange={changePageLayout}
            onBackgroundChange={onChangeBackground}
            onPageColorChange={(color) => onPageColorChange?.(color)}
            selection={selectionTools}
            keyboardOpen={keyboardOpen}
            textEditing={!!editingBox}
          />
        ) : (
          <div className="flex justify-center items-center gap-2 px-4 py-2">{drawingTools}</div>
        )}
        {!useRibbon && tableTools}
        {pictureError && <p role="alert" className="px-4 py-1 text-sm text-rose-600 dark:text-rose-400">{pictureError}</p>}
      </div>

      {/* The note page: an A4 sheet floating on the desk. Ruling, back ink,
          typed text and front ink all live on the one paper surface. */}
      <div className="relative flex-1 min-h-0 z-0">
        <div
          ref={scrollRef}
          className="note-desk absolute inset-0 overflow-auto"
          data-ink-ui="page-viewport"
          onPointerDownCapture={event => {
            const target = event.target as Element;
            if (isInkUiTarget(target) || !event.isPrimary) return;
            if (editingBox && !editingBox.matches(tableBoxSelector) && !editingBox.contains(target)) {
              textEditor?.current?.finishEditing();
              textEditor?.current?.savePageObjects();
            }
            if (!containerRef.current?.contains(target)) setSelectedTextBox(null);
          }}
          onScroll={() => {
            if (!transformDragRef.current) setHover(null);
          }}
        >
          <div className="note-desk-inner py-4 sm:py-8" data-layout={pageLayout}
            style={{ minWidth: `calc(${sheetWidth * zoom}px + 2 * var(--note-desk-gutter))` }}>
            <div
              className={`relative mx-auto ${isCanvas ? 'overflow-clip' : ''}`}
              style={{
                width: `${sheetWidth * zoom}px`,
                height: `${sheetHeight * zoom}px`
              }}
            >
              {/* Scale from a zero-sized box so the scroll area follows the visible paper. */}
              <div
                className="note-paper-scale absolute left-0 top-0 size-0"
                style={{ transform: `scale(${zoom})` }}
              >
                <div
                  ref={containerRef}
                  onPointerDown={handlePointerDown}
                  onPointerMove={handlePointerMove}
                  onPointerUp={handlePointerUp}
                  onPointerCancel={handlePointerCancel}
                  onContextMenu={handleContextMenu}
                  onDoubleClick={handleDoubleClick}
                  onPointerLeave={(event) => {
                    if (event.pointerType === 'mouse' && !transformDragRef.current) setHover(null);
                    if (activeTool !== 'select' && event.pointerType !== 'touch') handlePointerCancel(event);
                  }}
                  onDragEnter={allowPictureDrop}
                  onDragOver={allowPictureDrop}
                  onDrop={(event) => void handlePictureDrop(event)}
                  className="note-paper relative"
                  data-layout={pageLayout}
                  data-background={background}
                  data-page-color={pageColor ? '' : undefined}
                  data-page-tone={tintTone}
                  style={{
                    width: `${sheetWidth}px`,
                    cursor: activeTool === 'text' || activeTool === 'select' ? undefined : 'crosshair',
                    ...(isCanvas ? { height: `${sheetHeight}px` } : { minHeight: `${pageSize.height}px` }),
                    ...(pageColor ? { '--page-color': pageColor } as React.CSSProperties : {})
                  }}
                >
                  {resolvedPdfImage && <img src={resolvedPdfImage} alt="" draggable={false} className="absolute top-0 left-0 w-full pointer-events-none"
                    style={{height: pageSize.height, objectFit:'contain', zIndex:-20}} />}
                  <div ref={orderedInkRef} className="contents pointer-events-none" aria-hidden="true" />
                  <canvas
                    ref={backCanvasRef}
                    aria-hidden="true"
                    className="absolute inset-0 -z-10 block pointer-events-none"
                  />

                  {/* Existing notes retain their default depth until the first layer move. */}
                  {(arrows.length > 0 || arrowDraft) && <NoteArrowLayer
                    arrows={arrows}
                    layers={layers}
                    isCovered={(id, client) => {
                      const hit = pickObjects(getPagePoint(client.x, client.y), client, 0)[0];
                      return !!hit && hitRank(hit) > (layers.get('arrow:' + id) ?? 35);
                    }}
                    targets={arrowTargets}
                    draft={arrowDraft}
                    selectedId={selectedArrowId}
                    pageWidth={sheetWidth}
                    pageHeight={sheetHeight}
                    zoom={zoom}
                    toPage={(x, y) => getPagePoint(x, y)}
                    snap={(point) => snapArrowObjects(point)}
                    onSelect={(id) => {
                      if (id) setSelection([]);
                      setSelectedArrowId(id);
                    }}
                    onChange={(arrow) => onChangeArrows?.(
                      arrowsRef.current.map((current) => current.id === arrow.id ? arrow : current))}
                    onObjectsChanged={() => textEditor?.current?.savePageObjects()}
                    onDragChange={setArrowDragging}
                  />}

                  <div
                    ref={textLayerRef}
                    className={`relative ${activeTool === 'text' ? '' : 'pointer-events-none'}`}
                    style={textLayerStyle}
                    data-arrow-mode={arrowMode ? '' : undefined}
                  >
                    {textLayer}
                  </div>

                  <canvas
                    ref={canvasRef}
                    className="ink-canvas pointer-events-none absolute inset-0 z-30 block"
                  />

                  {arrowMode && (
                    <div
                      data-ink-ui="arrow-hint"
                      className="pointer-events-none absolute left-1/2 top-3 z-[45] flex -translate-x-1/2 items-center gap-2 whitespace-nowrap rounded-xl glass-panel px-3 py-1.5 text-[11px] font-medium text-ink-light shadow-floating dark:text-ink-dark"
                    >
                      {arrowMode === 'curved' ? <Spline className="h-3.5 w-3.5 text-violet-600" /> : <MoveRight className="h-3.5 w-3.5 text-violet-600" />}
                      Drag from one element to another — ends snap to boxes, tables and pictures · Esc to cancel
                    </div>
                  )}

                  {marquee && (
                    <svg className="absolute inset-0 z-40 w-full h-full pointer-events-none" aria-hidden="true">
                      {renderMarquee(marquee)}
                    </svg>
                  )}

                  {hoveredObject && hoverBounds && (!controlledTextBox || hoveredObject.box !== controlledTextBox) && (
                    <SelectionOverlay
                      bounds={hoverBounds}
                      transform={transformingHover.current ? liveTransform : null}
                      hovering
                      count={0}
                      onStartResize={hoverElement?.matches(tableBoxSelector) ? undefined
                        : (corner, event) => beginTransform('resize', corner, event, undefined, { ...hoveredObject, bounds: hoverBounds })}
                      widthHandle={hoveredObject.box === controlledTextBox ? null : textWidthHandle(hoveredObject.box ?? null, hoverBounds)}
                      onStartWidth={(event) => beginTransform('width', null, event, undefined, { ...hoveredObject, bounds: hoverBounds })}
                      onStartRotate={(event) => beginTransform('rotate', null, event, undefined, { ...hoveredObject, bounds: hoverBounds })}
                    />
                  )}
                  {selectionBounds && (wholeTable || !tableCell || selectedBoxes.length !== 1 ||
                    selectedPictures.length > 0 || selectedIds.length > 0) && (
                    <SelectionOverlay
                      zoom={zoom}
                      bounds={selectionBounds}
                      transform={transformingHover.current ? null : liveTransform}
                      count={selectedDrawings.size}
                      boxCount={selectedBoxes.length}
                      tableSelected={selectedBoxes.length === 1 && selectedBoxes[0].matches(tableBoxSelector)}
                      pictureCount={selectedPictures.length}
                      onEditText={selectedBoxes.length === 1 ? () => editSelectedText() : undefined}
                      onStartResize={canScale ? (corner, e) => beginTransform('resize', corner, e) : undefined}
                      widthHandle={widthHandle}
                      onStartWidth={(event) => beginTransform('width', null, event)}
                      onGroup={selectedDrawings.size > 1 ? () => changeInkGroup(false) : undefined}
                      onUngroup={hasGroupedInk ? () => changeInkGroup(true) : undefined}
                      onReplacePicture={!useRibbon && editActions && selectedPictures.length === 1 ? () => replacementInput.current?.click() : undefined}
                      onSavePicture={!useRibbon && editActions && selectedPictures.length === 1 ? () => void saveSelectedPicture(selectedPictures[0]) : undefined}
                      onSharePicture={!useRibbon && editActions && selectedPictures.length === 1 ? () => void shareSelectedPicture(selectedPictures[0]) : undefined}
                      onInkColor={!useRibbon && editActions && selectedIds.length ? (color) => updateSelectedInk({ color }) : undefined}
                      onInkWidth={!useRibbon && editActions && selectedIds.length ? (width) => updateSelectedInk({ width }) : undefined}
                      inkColor={selectedStroke?.color}
                      inkWidth={selectedStroke?.width}
                      onStartRotate={(e) => beginTransform('rotate', null, e)}
                      onBringToFront={bringSelectionToFront}
                      onSendToBack={sendSelectionToBack}
                      onDelete={deleteSelection}
                    />
                  )}
                  {controlledTextBox && wrapGrip && editingBounds && boxFrame && <>
                    {!editingBox && <div aria-hidden="true" data-ink-ui="text-tools"
                      className="absolute z-40 cursor-grab active:cursor-grabbing touch-none rounded-md border border-violet-500"
                      onPointerDown={event => {
                        if (!event.isPrimary || isPinchingRef.current) return;
                        clearTouchTap();
                        const client = { x: event.clientX, y: event.clientY };
                        const pressedAt = performance.now();
                        beginTransform('move', null, event, {
                          tap: () => handleTextBoxTap(controlledTextBox, client, pressedAt),
                        }, { key: controlledTextBox, ids: [], box: controlledTextBox, bounds: editingBounds });
                      }}
                      style={{ left: boxFrame.x, top: boxFrame.y, width: boxFrame.width, height: boxFrame.height }} />}
                    <TextWidthHandle zoom={zoom}
                      point={{ x: wrapGrip.x, y: wrapGrip.y - Math.max(0, 32 / zoom - boxFrame.height / 2) }}
                      onPointerDown={event => beginTransform('width', null, event, undefined, {
                        key: controlledTextBox, ids: [], box: controlledTextBox, bounds: editingBounds,
                      })} />
                    <button type="button" className="text-scale-knob" data-ink-ui="text-tools"
                      aria-label="Scale text box" title="Drag to scale the text box"
                      style={{ left: boxFrame.x + boxFrame.width, top: boxFrame.y + boxFrame.height + 10 / zoom,
                        transform: 'translate(-50%, -50%) scale(' + 1 / zoom + ')' }}
                      onPointerDown={event => beginTransform('resize', 'se', event, undefined, {
                        key: controlledTextBox, ids: [], box: controlledTextBox, bounds: editingBounds,
                      })}><MoveDiagonal2 /></button>
                  </>}
                  {tableBox && tableBounds && tableFrame && (
                    <button type="button" className="text-scale-knob" data-ink-ui="text-tools"
                      aria-label="Scale table" title="Drag to resize the whole table"
                      style={{ left: tableFrame.x + tableFrame.width + 18 / zoom,
                        top: tableFrame.y + tableFrame.height + 18 / zoom,
                        transform: 'translate(-50%, -50%) scale(' + 1 / zoom + ')' }}
                      onPointerDown={event => {
                        if (!event.isPrimary || isPinchingRef.current) return;
                        const single = selectedBoxes.length === 1 && selectedBoxes[0] === tableBox &&
                          !selectedPictures.length && !selectedIds.length && selectionBounds;
                        beginTransform('resize', 'se', event, undefined, single ? undefined : {
                          key: tableBox, ids: [], box: tableBox, bounds: tableBounds,
                        });
                      }}><MoveDiagonal2 /></button>
                  )}
                  {activeCells && tableBox && tablePlacement && tableBounds && !liveTransform &&
                    !selectedIds.length && !selectedPictures.length && selectedBoxes.length <= 1 && (
                    <TableTouchControls selection={activeCells} box={tableBox} placement={tablePlacement} zoom={zoom}
                      axis={selectedAxis} points={resizePoints} onResize={beginTableResize} onStep={stepTableSize}
                      preview={countPreview} onCountDrag={beginCountDrag} onCountChange={changeCount}
                      onHeader={beginHeaderGesture} onSelect={selectGrid}
                      onDrag={(event, anchor) => {
                        if (!event.isPrimary || event.button !== 0) return;
                        event.preventDefault();
                        event.stopPropagation();
                        beginCellGesture(event.pointerId, { x: event.clientX, y: event.clientY }, anchor);
                      }}
                      onMove={event => {
                        if (!event.isPrimary || event.button !== 0 || isPinchingRef.current) return;
                        clearTouchTap();
                        textEditor?.current?.finishEditing();
                        setSelection([], [tableBox]);
                        setTableCell(tableCell);
                        setWholeTable(true);
                        beginTransform('move', null, event, { tap: () => {
                          selectGrid({ row: 0, column: 0 }, { row: activeCells.grid.length - 1,
                            column: Math.max(...activeCells.grid.map(line => line.length)) - 1 }, true);
                        } }, { key: tableBox, ids: [], box: tableBox, bounds: tableBounds });
                      }}
                    />
                  )}
                  {!isTablet && !selectedAxis && selectedTable && tableBox && tablePlacement && !liveTransform && (
                    <TableResizeHandles range={range} table={selectedTable} box={tableBox} placement={tablePlacement} zoom={zoom}
                      onStart={beginTableResize}
                      onStep={stepTableSize} />
                  )}
                </div>
              </div>
            </div>
          </div>
        </div>

        {selectedAxis && activeCells && (
          <button type="button" className="table-action-trigger" data-ink-ui="cell-actions"
            aria-expanded={!!cellMenu?.panel} aria-label={selectedAxis === 'row' ? 'Row actions' : 'Column actions'}
            onClick={() => setCellMenu(cellMenu?.panel ? null : { x: 0, y: 0, panel: true })}>
            <Zap size={16} fill="currentColor" />{selectedAxis === 'row' ? 'Row' : 'Column'}
          </button>
        )}
        {cellMenu && activeCells && (
          <CellActionMenu key={cellMenu.panel ? 'panel' : 'compact'} axis={selectedAxis} panel={!!cellMenu.panel}
            changeAxis={changeSelectedAxis} selectCells={() => {
              setCellMenu(null);
              setAxisSelection(null);
              setWholeTable(false);
              extendCells.current = true;
              setCellEnd(tableCell);
            }}
            range={activeCells} point={cellMenu} close={() => setCellMenu(null)}
            merge={changeMerge} save={cell => {
              if (cell) {
                setAxisSelection(null);
                setTableCell(cell);
                setCellEnd(null);
                setWholeTable(false);
              }
              setCellMenu(null);
              saveObjects();
            }} />
        )}
        {pasteMenu && pasteViewport && (
          <div
            ref={pasteOverlay}
            className="absolute z-50"
            style={{
              left: Math.max(4, Math.min(pasteMenu.client.x - pasteViewport.left, pasteViewport.width - pasteMenuWidth - 4)),
              top: Math.max(4, Math.min(pasteMenu.client.y - pasteViewport.top + 10, pasteViewport.height - 60)),
            }}
          >
            {pasteMenu.useSystemPaste ? (
              <div
                ref={pasteTarget}
                role="textbox"
                aria-label="Paste image or table here"
                contentEditable
                inputMode="none"
                spellCheck={false}
                className="canvas-paste-target rounded-lg border border-violet-400 bg-surface-light px-3 py-2 text-sm text-ink-light shadow-floating outline-none focus:ring-2 focus:ring-violet-400 dark:bg-surface-dark dark:text-ink-dark"
                style={{ width: Math.min(pasteMenuWidth, Math.max(0, pasteViewport.width - 8)) }}
                data-placeholder={navigator.maxTouchPoints > 0 ? 'Touch and hold here, then tap Paste' : 'Press Ctrl+V or ⌘V here'}
                onBeforeInput={(event) => event.preventDefault()}
                onPaste={handleCanvasPaste}
              />
            ) : (
              <button
                ref={pasteButton}
                type="button"
                className="flex items-center gap-2 rounded-lg border border-surface-subtle-light bg-surface-light px-3 py-2 text-sm text-ink-light shadow-floating dark:border-surface-subtle-dark dark:bg-surface-dark dark:text-ink-dark"
                data-ink-ui="paste-image"
                onClick={() => void pasteFromClipboard()}
                onPaste={handleCanvasPaste}
              >
                <ClipboardPaste size={16} /> Paste image or table
              </button>
            )}
          </div>
        )}

        {/* Overlays that stay put while the page scrolls. */}
        <div className="pointer-events-none absolute inset-0 z-40">
        {((!isPhone && !isTablet) || isSpenLogOpen) && <div className="pointer-events-auto absolute bottom-4 left-4 z-10 flex flex-col items-start gap-1" data-ink-ui="stylus-status">
          <button
            type="button"
            onClick={toggleSpenLog}
            aria-label={isSpenLogOpen ? 'Close S Pen log' : 'Open S Pen log'}
            title="S Pen sample log — button, pressure and tool changes, copyable for bug reports"
            className="flex items-center gap-1.5 px-2.5 py-1.5 rounded-xl bg-surface-light/80 dark:bg-surface-dark/80 backdrop-blur-md border border-surface-subtle-light dark:border-surface-subtle-dark text-[11px] font-medium text-ink-muted-light dark:text-ink-muted-dark shadow-subtle hover:text-ink-light dark:hover:text-ink-dark transition"
          >
            <ClipboardCopy className="w-3 h-3" />
            <span>Log{spenLogRef.current.length > 0 ? ` · ${spenLogRef.current.length}` : ''}</span>
          </button>

          {isSpenLogOpen && (
            <div
              data-ink-ui="spen-log"
              className="w-[22rem] max-w-[85vw] rounded-xl glass-panel backdrop-blur-md border border-surface-subtle-light dark:border-surface-subtle-dark shadow-floating text-[10px] text-ink-light dark:text-ink-dark"
            >
              <div className="flex items-center justify-between gap-2 px-2.5 py-2 border-b border-surface-subtle-light dark:border-surface-subtle-dark">
                <span className="font-semibold uppercase tracking-wider text-ink-muted-light dark:text-ink-muted-dark">
                  S Pen log · {spenLogRef.current.length}/{SPEN_LOG_LIMIT}
                </span>
                <div className="flex items-center gap-1">
                  <button
                    type="button"
                    onClick={copySpenLog}
                    title="Copy log to clipboard"
                    className="flex items-center gap-1 px-2 py-1 rounded-lg bg-surface-subtle-light dark:bg-surface-subtle-dark hover:text-violet-600 dark:hover:text-violet-400 transition active:scale-95"
                  >
                    <ClipboardCopy className="w-3 h-3" />
                    <span>{spenLogCopied ? 'Copied' : 'Copy'}</span>
                  </button>
                  <button
                    type="button"
                    onClick={downloadSpenLog}
                    title="Download log as .txt"
                    className="flex items-center gap-1 px-2 py-1 rounded-lg bg-surface-subtle-light dark:bg-surface-subtle-dark hover:text-violet-600 dark:hover:text-violet-400 transition active:scale-95"
                  >
                    <Download className="w-3 h-3" />
                    <span>Save</span>
                  </button>
                  <button
                    type="button"
                    onClick={clearSpenLog}
                    title="Clear the log"
                    className="flex items-center gap-1 px-2 py-1 rounded-lg bg-surface-subtle-light dark:bg-surface-subtle-dark hover:text-rose-600 transition active:scale-95"
                  >
                    <Trash2 className="w-3 h-3" />
                    <span>Clear</span>
                  </button>
                </div>
              </div>
              <div className="max-h-48 overflow-y-auto px-2.5 py-2 font-mono space-y-0.5">
                {spenLogEntries.length === 0 ? (
                  <p className="text-ink-muted-light dark:text-ink-muted-dark">
                    No samples yet — write with the S Pen.
                  </p>
                ) : (
                  spenLogEntries.map((entry, i) => (
                    <div key={`${entry.t}-${i}`} className="whitespace-nowrap">
                      <span className="text-ink-muted-light dark:text-ink-muted-dark">
                        {new Date(entry.t).toLocaleTimeString()}
                      </span>{' '}
                      <span className="font-semibold text-violet-600 dark:text-violet-400">{entry.kind}</span>{' '}
                      <span className={entry.tool === 'eraser' ? 'text-rose-500' : 'text-emerald-500'}>{entry.tool}</span>{' '}
                      <span>b={entry.buttons ?? '-'}</span>{' '}
                      <span>p={entry.pressure !== undefined ? entry.pressure.toFixed(2) : '-'}</span>
                      {entry.contact ? <span className="text-emerald-500"> touch</span> : null}
                      {entry.note ? (
                        <span className="text-ink-muted-light dark:text-ink-muted-dark"> {entry.note}</span>
                      ) : null}
                    </div>
                  ))
                )}
              </div>
            </div>
          )}
        </div>}

        {/* Bottom Center: page zoom. Pinch and trackpad pinch do the same. */}
        <div
          className={`lg-capsule pointer-events-auto absolute bottom-4 left-1/2 z-10 ${isPhone ? 'hidden' : 'flex'} -translate-x-1/2 items-center gap-0.5 rounded-full px-1.5 py-1`}
          data-ink-ui="zoom-controls"
        >
          <button
            type="button"
            onClick={() => zoomBy(1 / (1 + PAGE_ZOOM_STEP))}
            title="Zoom out"
            aria-label="Zoom out"
            className="flex h-8 w-8 items-center justify-center rounded-full text-ink-light transition hover:bg-black/5 active:scale-95 dark:text-ink-dark dark:hover:bg-white/10"
          >
            <ZoomOut className="w-4 h-4" />
          </button>
          <button
            type="button"
            onClick={resetZoom}
            title="Actual size (100%)"
            className="min-w-[3.25rem] rounded-full px-2 py-1 text-[11px] font-semibold tabular-nums text-ink-muted-light transition hover:bg-black/5 hover:text-ink-light dark:text-ink-muted-dark dark:hover:bg-white/10 dark:hover:text-ink-dark"
          >
            {Math.round(zoom * 100)}%
          </button>
          <button
            type="button"
            onClick={() => zoomBy(1 + PAGE_ZOOM_STEP)}
            title="Zoom in"
            aria-label="Zoom in"
            className="flex h-8 w-8 items-center justify-center rounded-full text-ink-light transition hover:bg-black/5 active:scale-95 dark:text-ink-dark dark:hover:bg-white/10"
          >
            <ZoomIn className="w-4 h-4" />
          </button>
          <span className="mx-0.5 h-5 w-px bg-black/10 dark:bg-white/15" aria-hidden="true" />
          <button
            type="button"
            onClick={fitPageWidth}
            title={isCanvas ? 'Fit canvas content' : 'Fit page width'}
            aria-label={isCanvas ? 'Fit canvas content' : 'Fit page width'}
            className="flex h-8 w-8 items-center justify-center rounded-full text-ink-light transition hover:bg-black/5 active:scale-95 dark:text-ink-dark dark:hover:bg-white/10"
          >
            <Maximize2 className="w-4 h-4" />
          </button>
        </div>

        {/* Bottom Right: Quick S Pen Floating Trigger Badge */}
        {!isPhone && !isTablet && <div className="pointer-events-auto absolute bottom-4 right-4 z-10 flex items-center gap-2" data-ink-ui="floating-tools">
          <button
            type="button"
            onClick={() => {
              setQuickMenuPos(null);
              setIsQuickMenuOpen(true);
            }}
            aria-label="S Pen quick menu"
            title="S Pen Quick Menu (palette & styles)"
            className="grid h-11 w-11 place-items-center rounded-full bg-gradient-to-tr from-violet-600/95 via-indigo-600/95 to-fuchsia-500/95 text-white shadow-[inset_0_1px_0.5px_rgba(255,255,255,0.45),0_10px_28px_rgba(91,33,182,0.34)] ring-1 ring-white/25 hover:scale-105 active:scale-95 transition"
          >
            <Sparkles className="w-4 h-4" />
          </button>
        </div>}
        </div>
      </div>

      {/* S Pen Quick Menu Palette Modal */}
      <SPenQuickMenu
        isOpen={isQuickMenuOpen}
        onClose={() => setIsQuickMenuOpen(false)}
        position={quickMenuPos}
        activeTool={activeTool}
        onSelectTool={handleManualToolSelect}
        color={penColor}
        onChangeColor={(newColor) => {
          setPenColor(newColor);
        }}
        width={activeTool === 'eraser' ? eraserWidth : penWidth}
        onChangeWidth={(newWidth) => {
          if (activeTool === 'eraser') {
            setEraserWidth(newWidth);
          } else {
            setPenWidth(newWidth);
          }
        }}
        eraserMode={eraserMode}
        onChangeEraserMode={setEraserMode}
      />
      <DocumentScannerModal
        open={scannerOpen}
        onClose={closeScanner}
        onInsert={async (file) => {
          enableText();
          await placePictures([file], getInsertionPosition(), noteId, true);
        }}
      />
    </div>
  );
});

InkCanvas.displayName = 'InkCanvas';
