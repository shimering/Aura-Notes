export interface StrokePoint {
  x: number;
  y: number;
  pressure: number;
  time: number;
}

export type PenTool = 'pen' | 'fountain' | 'highlighter' | 'eraser' | 'text' | 'select';

/** Tools that paint ink; the others act on the page or on existing objects. */
export type WritingTool = 'pen' | 'fountain' | 'highlighter';

/** How the Select tool gathers objects: a rectangle, a circle, or a freehand lasso. */
export type SelectMode = 'rect' | 'ellipse' | 'lasso';

/**
 * Ink can sit above the note's text (default) or behind it. Strokes are drawn
 * on two layers so a drawing can pass behind typed text, like OneNote.
 */
export type StrokeLayer = 'front' | 'back';

/**
 * Object erasing removes whole vector strokes.
 * Pixel erasing splits strokes and only removes the part under the eraser.
 */
export type EraserMode = 'object' | 'pixel';

export type InkBackground = 'none' | 'ruled' | 'grid' | 'dotted';

/** Straight connector or a curved one whose bend can be dragged. */
export type ArrowSide = 'left' | 'right' | 'top' | 'bottom';

export interface ArrowAnchor {
  objectId: string;
  /** Optional for arrows saved before edge locking. */
  side?: ArrowSide;
}

export type ArrowKind = 'straight' | 'curved';

/**
 * A map-chart arrow. Positions are page coordinates; when an anchor names a
 * page object, that end is resolved onto the object's surface at render time
 * so the arrow stays attached while the object moves.
 */
export interface NoteArrow {
  id: string;
  kind: ArrowKind;
  start: { x: number; y: number };
  end: { x: number; y: number };
  /** Bezier control point; only used by curved arrows. */
  bend?: { x: number; y: number };
  color: string;
  width: number;
  /** Object the tail is attached to. */
  startAnchor?: ArrowAnchor;
  /** Object the arrowhead points at. */
  endAnchor?: ArrowAnchor;
}

/**
 * Shape of the note surface. Portrait and landscape are fixed A4 sheets;
 * canvas is an endless workspace that grows as content is added. Portrait is
 * the default for existing notes that predate page layouts.
 */
export type PageLayout = 'portrait' | 'landscape' | 'canvas';

export interface Stroke {
  id: string;
  points: StrokePoint[];
  color: string;
  width: number;
  tool: PenTool;
  opacity?: number;
  /** Strokes with the same group ID move together as a drawing. */
  groupId?: string;
  /** Which side of the note text this stroke is drawn on. Defaults to 'front'. */
  layer?: StrokeLayer;
}

/**
 * Page placement of the note's typed text block. The block starts at the
 * page's top-left and can be moved, scaled and rotated like a drawn object.
 * `rotation` is in radians.
 */
export interface TextBlockLayout {
  x: number;
  y: number;
  scale: number;
  rotation: number;
}

export interface NotePageData {
  content: string; // rich text HTML / block content
  inkStrokes: Stroke[]; // vector ink strokes for S Pen / Apple Pencil
  inkPreviewUrl?: string; // cached low-res thumbnail
  inkBackground?: InkBackground; // ruled / grid / dotted page style
  /** Page surface colour. Undefined keeps the default paper (A4) or desk (canvas). */
  pageColor?: string;
  /** A4 page orientation. Defaults to portrait. */
  pageLayout?: PageLayout;
  /** Legacy placement of the HTML layer, inherited by individual page objects. */
  textLayout?: TextBlockLayout;
  /** Object keys in paint order, from back to front. */
  layerOrder?: string[];
  /** Map-chart arrows drawn over the text objects. */
  arrows?: NoteArrow[];
  pdfImage?: string;
  pdfText?: string;
  bookmarked?: boolean;
  recognizedText?: string; // OCR'd handwriting, included in search
}

export interface NotePage extends NotePageData {
  id: string;
}

export interface Note extends NotePageData {
  id: string;
  title: string;
  /** Parent note or folder ID for hierarchical nesting. Undefined means top-level. */
  parentId?: string;
  /** When true, this entry is a folder grouping child notes/subfolders rather than a writable note. */
  isFolder?: boolean;
  linkedNoteIds?: string[];
  isTemplate?: boolean;
  firstPageId?: string;
  extraPages?: NotePage[];
  tags: string[];
  color: string; // card accent color
  pinned?: boolean;
  createdAt: number;
  updatedAt: number;
}

export interface RecognitionResult {
  text: string;
  confidence: number;
  bbox?: {
    x0: number;
    y0: number;
    x1: number;
    y1: number;
  };
}
