import { createPortal } from 'react-dom';
import { useCallback, useId, useLayoutEffect, useRef, useState, type FormEvent, type ReactNode, type RefObject } from 'react';
import {
  AlignJustify, ArrowRight, ChevronDown, ChevronRight, ChevronUp, Circle, Ellipsis, FileText, Grid3x3, Image, Infinity as InfinityIcon,
  Maximize2, Pencil, Plus, RectangleHorizontal, RectangleVertical, ScanLine, Spline, Square, Table2, Type, X, ZoomIn, ZoomOut,
} from 'lucide-react';
import type { ArrowKind, InkBackground, PageLayout } from '../types/note';
import { INK_BACKGROUNDS, PAGE_COLORS } from '../utils/inkBackground';
import { FormatToolbar } from './FormatToolbar';
import type { TextEditorRef } from './TextEditor';

const TABS = ['Home', 'Insert', 'Page Layout', 'Draw'] as const;
type StandardTab = typeof TABS[number];
export interface RibbonSelection {
  tab: 'Picture Tools' | 'Table Tools' | 'Text Box Tools' | 'Ink Tools' | 'Selection Tools' | 'Arrow Tools';
  target: HTMLElement | string;
  tools: ReactNode;
}
type RibbonTab = StandardTab | RibbonSelection['tab'];

const BACKGROUND_ICONS = { none: Square, ruled: AlignJustify, grid: Grid3x3, dotted: Circle };
const PAGE_LAYOUTS = [
  { value: 'portrait', label: 'Portrait', Icon: RectangleVertical },
  { value: 'landscape', label: 'Landscape', Icon: RectangleHorizontal },
  { value: 'canvas', label: 'Canvas', Icon: InfinityIcon },
] as const;

interface NoteRibbonProps {
  editor: RefObject<TextEditorRef | null>;
  isPhone?: boolean;
  isTablet?: boolean;
  tabletTabs?: HTMLElement | null;
  enableText: () => void;
  onFocusText: () => void;
  onFinishText: () => void;
  onStartDrawing: () => void;
  onFitWidth: () => void;
  onZoom?: (direction: 'in' | 'out') => void;
  onInsertTextBox: () => void;
  onInsertTable: (rows: number, columns: number) => void;
  onInsertPicture: (file: File) => void;
  onScanDocument?: () => void;
  /** Active arrow tool, if any: the next page drag draws that arrow. */
  arrowMode?: ArrowKind | null;
  onArrowMode: (kind: ArrowKind) => void;
  textActive: boolean;
  drawRequest: number;
  drawingTools: ReactNode;
  fixedPaper?: boolean;
  orientation: PageLayout;
  background: InkBackground;
  /** Surface colour of the note sheet or the endless canvas. */
  pageColor?: string;
  onOrientationChange: (layout: PageLayout) => void;
  onBackgroundChange: (background: InkBackground) => void;
  onPageColorChange: (color?: string) => void;
  selection?: RibbonSelection;
  keyboardOpen?: boolean;
  textEditing?: boolean;
  viewport?: RefObject<HTMLDivElement | null>;
}

export function NoteRibbon({
  editor, isPhone = false, isTablet = false, tabletTabs, enableText, onFocusText, onFinishText, onStartDrawing, onFitWidth, onZoom,
  onInsertTextBox, onInsertTable, onInsertPicture, onScanDocument, arrowMode, onArrowMode, textActive, drawRequest, drawingTools,
  fixedPaper, orientation, background, pageColor, onOrientationChange, onBackgroundChange, onPageColorChange,
  selection, keyboardOpen = false, textEditing = false, viewport,
}: NoteRibbonProps) {
  const id = useId();
  const [standardTab, setStandardTab] = useState<StandardTab>(isTablet ? 'Draw' : 'Insert');
  const target = selection?.target;
  const [previousTarget, setPreviousTarget] = useState(target);
  const [previousEditing, setPreviousEditing] = useState(textEditing);
  const [previousDrawRequest, setPreviousDrawRequest] = useState(drawRequest);
  const [tabOverride, setTabOverride] = useState<RibbonTab>();
  const [phonePanel, setPhonePanel] = useState<'tools' | 'more'>();
  const [phoneToolsOpen, setPhoneToolsOpen] = useState(false);
  if (target !== previousTarget || textEditing !== previousEditing || drawRequest !== previousDrawRequest) {
    setPreviousTarget(target);
    setPreviousEditing(textEditing);
    setPreviousDrawRequest(drawRequest);
    if (drawRequest !== previousDrawRequest) {
      setStandardTab('Draw');
      if (isPhone && phoneToolsOpen) setPhonePanel('tools');
    }
    setTabOverride(undefined);
  }
  const modes: readonly StandardTab[] = isTablet ? ['Draw', 'Home', 'Insert', 'Page Layout'] : TABS;
  const tabs: readonly RibbonTab[] = selection ? [...modes, selection.tab] : modes;
  const showHeader = !isPhone || phonePanel === 'more';
  const typingOnPhone = isPhone && keyboardOpen && textEditing;
  const quickFormat = typingOnPhone && !showHeader;
  const tab = quickFormat ? 'Home' : tabOverride ?? (textEditing ? 'Home' : selection?.tab ?? standardTab);
  const showPanel = !isPhone || quickFormat ||
    ((phoneToolsOpen || typingOnPhone) && (!!phonePanel || tab === selection?.tab));
  const activeTab = useRef<HTMLButtonElement>(null);
  const tabListRef = useRef<HTMLDivElement>(null);
  const [lensRect, setLensRect] = useState<{ left: number; width: number }>({ left: 0, width: 0 });
  const updateLens = useCallback(() => {
    const button = activeTab.current;
    if (!isTablet || !button) {
      setLensRect({ left: 0, width: 0 });
      return;
    }
    setLensRect({ left: button.offsetLeft, width: button.offsetWidth });
  }, [isTablet]);
  useLayoutEffect(() => {
    if (activeTab.current) {
      const button = activeTab.current;
      const list = button.parentElement!;
      if (button.offsetLeft < list.scrollLeft) list.scrollLeft = button.offsetLeft;
      else if (button.offsetLeft + button.offsetWidth > list.scrollLeft + list.clientWidth) {
        list.scrollLeft = button.offsetLeft + button.offsetWidth - list.clientWidth;
      }
    }
    updateLens();
  }, [tab, showHeader, tabletTabs, selection?.tab, updateLens]);
  useLayoutEffect(() => {
    if (!isTablet || !tabListRef.current || typeof ResizeObserver === 'undefined') return;
    const observer = new ResizeObserver(() => updateLens());
    observer.observe(tabListRef.current);
    return () => observer.disconnect();
  }, [isTablet, tabletTabs, updateLens]);
  const [preferCompact, setPreferCompact] = useState(true);
  const compact = isPhone || keyboardOpen || preferCompact;
  const [moreFormat, setMoreFormat] = useState(false);
  const formatArea = useRef<HTMLDivElement>(null);
  useLayoutEffect(() => {
    if (!moreFormat) return;
    if (!isTablet || tab !== 'Home') {
      setMoreFormat(false);
      return;
    }
    const dismiss = (event: PointerEvent) => {
      if (!formatArea.current?.contains(event.target as Node)) setMoreFormat(false);
    };
    document.addEventListener('pointerdown', dismiss, true);
    return () => document.removeEventListener('pointerdown', dismiss, true);
  }, [moreFormat, tab, isTablet]);
  const [showTable, setShowTable] = useState(false);
  const [message, setMessage] = useState('');
  const pictureInput = useRef<HTMLInputElement>(null);
  const pdfInput = useRef<HTMLInputElement>(null);
  const insertTrigger = useRef<HTMLButtonElement>(null);
  const insertHeading = useRef<HTMLHeadingElement>(null);
  const phoneToolsTrigger = useRef<HTMLButtonElement>(null);
  const insertOpen = isPhone && phoneToolsOpen && phonePanel === 'tools' && tab === 'Insert';

  const collapsePhoneTools = useCallback(() => {
    setPhoneToolsOpen(false);
    setPhonePanel(undefined);
    setShowTable(false);
  }, []);

  useLayoutEffect(() => {
    const canvasViewport = viewport?.current;
    if (!isPhone || !phoneToolsOpen || !canvasViewport) return;
    canvasViewport.addEventListener('pointerdown', collapsePhoneTools, true);
    return () => canvasViewport.removeEventListener('pointerdown', collapsePhoneTools, true);
  }, [collapsePhoneTools, isPhone, phoneToolsOpen, viewport]);

  useLayoutEffect(() => {
    if (insertOpen) insertHeading.current?.focus({ preventScroll: true });
  }, [insertOpen]);

  const closeInsert = (restoreFocus = false) => {
    if (!isPhone) return;
    setPhonePanel(undefined);
    setShowTable(false);
    if (restoreFocus) insertTrigger.current?.focus();
  };

  const edit = async (action: (editor: TextEditorRef) => void | Promise<void>) => {
    setMessage('');
    enableText();
    try {
      if (editor.current) await action(editor.current);
    } catch (error) {
      setMessage(error instanceof Error ? error.message : 'Could not edit the note.');
    }
  };

  const addTable = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const values = new FormData(event.currentTarget);
    setShowTable(false);
    closeInsert();
    onInsertTable(Number(values.get('rows')), Number(values.get('columns')));
  };

  const selectTab = (next: RibbonTab) => {
    if (isTablet && next === 'Draw') onStartDrawing();
    if (isTablet && next === 'Home') onFocusText();
    const standard = TABS.find((name) => name === next);
    if (standard) setStandardTab(standard);
    setTabOverride(next);
    setShowTable(false);
  };

  const togglePhoneTools = (next: 'Draw' | 'Insert') => {
    if (phonePanel === 'tools' && tab === next) {
      setPhonePanel(undefined);
      setShowTable(false);
      return;
    }
    setPhonePanel('tools');
    selectTab(next);
    if (next === 'Draw') onStartDrawing();
  };

  const phoneMoreButton = (
    <button type="button" className="phone-editor-action" aria-expanded={showHeader}
      aria-label={typingOnPhone ? 'More formatting' : 'More tools'} onMouseDown={(event) => event.preventDefault()}
      onClick={() => {
        setPhonePanel(phonePanel === 'more' ? undefined : 'more');
        if (typingOnPhone) selectTab('Home');
        else setShowTable(false);
      }}><Ellipsis size={20} /> {!typingOnPhone && 'More'}</button>
  );
  const phoneDoneButton = (
    <button type="button" className="phone-editor-action phone-done" onMouseDown={(event) => event.preventDefault()}
      onClick={() => {
        setPhonePanel(undefined);
        onFinishText();
      }}>Done</button>
  );

  const modeLabel = (name: RibbonTab) => {
    if (!isTablet) return name;
    if (name === 'Home') return 'Type';
    if (name === 'Page Layout') return 'Paper';
    return name.replace(' Tools', '');
  };
  const modeTabs = (
        <div ref={tabListRef} className="ribbon-tabs" role="tablist" aria-label="Ribbon tabs">
          {isTablet && lensRect.width > 0 && (
            <span
              className="ribbon-tab-lens"
              aria-hidden="true"
              style={{ width: `${lensRect.width}px`, transform: `translateX(${lensRect.left}px)` }}
            />
          )}
          {tabs.map((name, index) => (
            <button key={name} type="button" role="tab" id={`${id}-tab-${index}`}
              ref={name === tab ? activeTab : undefined}
              className={name === selection?.tab ? 'ribbon-context-tab' : undefined}
              aria-selected={name === tab} aria-controls={`${id}-panel`} tabIndex={name === tab ? 0 : -1}
              onMouseDown={(event) => event.preventDefault()} onClick={() => selectTab(name)}
              onKeyDown={(event) => {
                let next = index;
                if (event.key === 'ArrowRight') next = (index + 1) % tabs.length;
                else if (event.key === 'ArrowLeft') next = (index + tabs.length - 1) % tabs.length;
                else if (event.key === 'Home') next = 0;
                else if (event.key === 'End') next = tabs.length - 1;
                else return;
                event.preventDefault();
                selectTab(tabs[next]);
                document.getElementById(`${id}-tab-${next}`)?.focus();
              }}>
              {modeLabel(name)}
            </button>
          ))}
        </div>
  );

  return (
    <section data-tablet={isTablet || undefined} className={`note-ribbon ${isPhone ? 'phone-ribbon' : 'workspace-ribbon'}`} data-compact={compact}
      data-keyboard-open={keyboardOpen} aria-label="Note ribbon" onKeyDown={(event) => {
        if (event.key !== 'Escape' || !isPhone || !phoneToolsOpen || typingOnPhone || event.defaultPrevented) return;
        event.preventDefault();
        collapsePhoneTools();
        phoneToolsTrigger.current?.focus();
      }}>
      <div className={isPhone ? 'phone-ribbon-panel' : 'contents'}>
      {isTablet && tabletTabs && createPortal(modeTabs, tabletTabs)}
      {showHeader && !isTablet && <div className="ribbon-header">
        {modeTabs}
        <div className="ribbon-header-tools">
          {isPhone && !typingOnPhone && <div className="phone-zoom-actions" role="group" aria-label="Page zoom">
            <button type="button" className="phone-editor-action" aria-label="Zoom out" onClick={() => onZoom?.('out')}>
              <ZoomOut size={16} aria-hidden="true" />
            </button>
            <button type="button" className="phone-editor-action" aria-label="Zoom in" onClick={() => onZoom?.('in')}>
              <ZoomIn size={16} aria-hidden="true" />
            </button>
            <button type="button" className="phone-editor-action" onClick={onFitWidth}>
              <Maximize2 size={16} aria-hidden="true" /> {orientation === 'canvas' ? 'Fit content' : 'Fit page'}
            </button>
          </div>}
          {!isPhone && <button type="button" className="ribbon-command"
            aria-label="Text tool" title="Text tool" aria-pressed={textActive}
            onMouseDown={(event) => event.preventDefault()} onClick={onFocusText}>
            <Type size={16} />
          </button>}
          {!isPhone && !keyboardOpen && <button type="button" className="ribbon-command ribbon-toggle"
            onMouseDown={(event) => event.preventDefault()} onClick={() => setPreferCompact(!preferCompact)}
            title={compact ? 'Expand ribbon' : 'Switch to compact ribbon'}
            aria-label={compact ? 'Expand ribbon' : 'Switch to compact ribbon'}>
            {compact ? <ChevronDown size={16} /> : <ChevronUp size={16} />}
          </button>}
        </div>
      </div>}

      {showPanel && <div role={showHeader ? 'tabpanel' : 'region'} id={`${id}-panel`} aria-labelledby={showHeader ? `${id}-tab-${tabs.indexOf(tab)}` : undefined}
        aria-label={showHeader ? undefined : tab}
        className={`ribbon-panel${insertOpen ? ' phone-insert-panel' : ''}`} onKeyDown={(event) => {
          if (event.key !== 'Escape') return;
          if (insertOpen || showTable) {
            event.preventDefault();
            if (showTable) setShowTable(false);
            else closeInsert(true);
          }
        }}>
        {tab === 'Home' && isTablet && (
          <div className="tablet-format" ref={formatArea} onKeyDown={event => {
            if (event.key === 'Escape') setMoreFormat(false);
          }}>
            <FormatToolbar compact quickActions={
              <button type="button" className="ribbon-command" aria-expanded={moreFormat}
                onMouseDown={event => event.preventDefault()} onClick={() => setMoreFormat(!moreFormat)}>
                More <ChevronDown size={14} />
              </button>}
              tablet onApplyFormat={(command, value) => void edit(current => current.applyFormat(command, value))} />
            {moreFormat && <div className="tablet-format-options">
              <FormatToolbar compact onApplyFormat={(command, value) => void edit(current => current.applyFormat(command, value))} />
            </div>}
          </div>
        )}
        {tab === 'Home' && !isTablet && (
          <FormatToolbar compact={compact} quickActions={quickFormat ? <>{phoneMoreButton}{phoneDoneButton}</> : undefined}
            onApplyFormat={(command, value) =>
            void edit((current) => current.applyFormat(command, value))} />
        )}
        {tab === 'Insert' && (
          <>
          {insertOpen && <header className="phone-panel-heading">
            <h2 ref={insertHeading} tabIndex={-1}>Insert</h2>
            <button type="button" className="phone-editor-action" aria-label="Close insert tools"
              onClick={() => closeInsert(true)}><X size={18} aria-hidden="true" /></button>
          </header>}
          <div className="ribbon-groups">
            <div className="ribbon-group">
              <div className="ribbon-row">
                <button type="button" className="ribbon-command ribbon-large-command"
                  onMouseDown={(event) => event.preventDefault()} onClick={() => {
                    setShowTable(false);
                    setMessage('');
                    closeInsert();
                    onInsertTextBox();
                  }}>
                  <Type size={21} /> Text Box
                </button>
                <button type="button" className="ribbon-command ribbon-large-command" aria-expanded={showTable}
                  onMouseDown={(event) => event.preventDefault()} onClick={() => setShowTable(!showTable)}>
                  <Table2 size={21} /> Table
                </button>
              </div>
              {!compact && <span className="ribbon-group-label">Objects</span>}
            </div>
            <div className="ribbon-group">
              <div className="ribbon-row">
                <button type="button" className="ribbon-command ribbon-large-command"
                  onMouseDown={(event) => event.preventDefault()} onClick={() => pictureInput.current?.click()}>
                  <Image size={21} /> Picture
                </button>
                {onScanDocument && (
                  <button type="button" className="ribbon-command ribbon-large-command"
                    onMouseDown={(event) => event.preventDefault()} onClick={() => {
                      closeInsert();
                      onScanDocument();
                    }}>
                    <ScanLine size={21} /> Scan
                  </button>
                )}
                <button type="button" className="ribbon-command ribbon-large-command"
                  onMouseDown={(event) => event.preventDefault()} onClick={() => pdfInput.current?.click()}>
                  <FileText size={21} /> PDF
                </button>
              </div>
              {!compact && <span className="ribbon-group-label">Files</span>}
            </div>
            <div className="ribbon-group">
              <div className="ribbon-row">
                <button type="button" className="ribbon-command ribbon-large-command"
                  aria-pressed={arrowMode === 'straight'} title="Straight arrow: drag between elements"
                  onMouseDown={(event) => event.preventDefault()} onClick={() => { onArrowMode('straight'); closeInsert(true); }}>
                  <ArrowRight size={21} /> Straight arrow
                </button>
                <button type="button" className="ribbon-command ribbon-large-command"
                  aria-pressed={arrowMode === 'curved'} title="Curved arrow: drag a bend to reshape it"
                  onMouseDown={(event) => event.preventDefault()} onClick={() => { onArrowMode('curved'); closeInsert(true); }}>
                  <Spline size={21} /> Curved arrow
                </button>
              </div>
              {!compact && <span className="ribbon-group-label">Arrows</span>}
            </div>
            {showTable && (
              <form className="ribbon-popover ribbon-table-form" onSubmit={addTable}>
                <label>Rows<input autoFocus={!isPhone} name="rows" type="number" min="1" max="20" defaultValue="3" required /></label>
                <label>Columns<input name="columns" type="number" min="1" max="10" defaultValue="3" required /></label>
                <button type="submit">Insert table</button>
              </form>
            )}
          </div>
          </>
        )}
        {tab === 'Page Layout' && fixedPaper && (
          <div className="ribbon-groups items-center px-4 text-sm">PDF pages keep their original layout.</div>
        )}
        {tab === 'Page Layout' && !fixedPaper && (
          <div className="ribbon-groups">
            <div className="ribbon-group">
              <div className="ribbon-row">
                {PAGE_LAYOUTS.map(({ value, label, Icon }) => (
                  <button type="button" key={value} className="ribbon-command ribbon-large-command"
                    aria-pressed={orientation === value} onClick={() => onOrientationChange(value)}>
                    <Icon size={21} /> {label}
                  </button>
                ))}
              </div>
              {!compact && <span className="ribbon-group-label">Page layout</span>}
            </div>
            <div className="ribbon-group">
              {compact && (
                <span className="ribbon-group-label ribbon-group-label-inline" aria-hidden="true">
                  {orientation === 'canvas' ? 'Canvas' : 'Page'}
                </span>
              )}
              <div className="ribbon-row">
                {PAGE_COLORS.map(({ value, label: colorLabel }) => {
                  const label = !value && orientation !== 'canvas' ? 'Paper (default)' : colorLabel;
                  const space = orientation === 'canvas' ? 'Canvas' : 'Page';
                  return (
                    <button type="button" key={label} className="ribbon-command canvas-color"
                      aria-label={`${space} color: ${label}`} title={label}
                      aria-pressed={(pageColor ?? undefined) === value}
                      onClick={() => onPageColorChange(value)}>
                      <span className={`canvas-swatch${value ? '' : orientation === 'canvas' ? ' canvas-swatch-desk' : ' canvas-swatch-paper'}`}
                        style={value ? { backgroundColor: value } : undefined} />
                    </button>
                  );
                })}
              </div>
              {!compact && <span className="ribbon-group-label">{orientation === 'canvas' ? 'Canvas color' : 'Page color'}</span>}
            </div>
            <div className="ribbon-group">
              <div className="ribbon-row">
                {INK_BACKGROUNDS.map(({ id, label }) => {
                  const Icon = BACKGROUND_ICONS[id];
                  return (
                    <button type="button" key={id} className="ribbon-command ribbon-large-command"
                      aria-pressed={background === id} onClick={() => onBackgroundChange(id)}>
                      <Icon size={21} /> {label}
                    </button>
                  );
                })}
              </div>
              {!compact && <span className="ribbon-group-label">Background</span>}
            </div>
          </div>
        )}
        {tab === 'Draw' && drawingTools}
        {tab === selection?.tab && selection.tools}
      </div>}
      </div>

      {isPhone && !quickFormat && (
        <div className="phone-tool-capsule" data-expanded={phoneToolsOpen || typingOnPhone}>
          <div id={`${id}-phone-tools`} className="phone-editor-tools" role="group" aria-label="Editor tools"
            inert={!phoneToolsOpen && !typingOnPhone}>
            {typingOnPhone ? <>{phoneMoreButton}{phoneDoneButton}</> : <>
            <button type="button" className="phone-editor-action" aria-pressed={textEditing} onMouseDown={(event) => event.preventDefault()}
              onClick={() => {
                setPhonePanel(undefined);
                selectTab('Home');
                onFocusText();
              }}><Type size={19} /> Type</button>
            <button type="button" className="phone-editor-action" aria-expanded={showPanel && tab === 'Draw'}
              data-active={!textActive && !arrowMode}
              onClick={() => togglePhoneTools('Draw')}><Pencil size={18} /> Draw</button>
            <button ref={insertTrigger} type="button" className="phone-editor-action" aria-expanded={showPanel && tab === 'Insert'}
              data-active={!!arrowMode}
              aria-controls={showPanel && tab === 'Insert' ? `${id}-panel` : undefined}
              onMouseDown={(event) => event.preventDefault()} onClick={() => togglePhoneTools('Insert')}><Plus size={21} /> Insert</button>
            {phoneMoreButton}
            </>}
          </div>
          {!typingOnPhone && <button ref={phoneToolsTrigger} type="button" className="phone-editor-action phone-capsule-trigger"
            aria-label={phoneToolsOpen ? 'Collapse editor tools' : 'Expand editor tools'}
            aria-expanded={phoneToolsOpen} aria-controls={`${id}-phone-tools`}
            onMouseDown={(event) => event.preventDefault()}
            onClick={() => {
              if (phoneToolsOpen) collapsePhoneTools();
              else setPhoneToolsOpen(true);
            }}><ChevronRight size={22} aria-hidden="true" /></button>}
        </div>
      )}

      <input hidden ref={pictureInput} type="file" accept="image/png,image/jpeg,image/gif,image/webp,image/avif,image/bmp"
        onChange={(event) => {
          const file = event.currentTarget.files?.[0];
          event.currentTarget.value = '';
          if (file) { closeInsert(); onInsertPicture(file); }
        }} />
      <input hidden ref={pdfInput} type="file" accept=".pdf,application/pdf"
        onChange={(event) => {
          const file = event.currentTarget.files?.[0];
          event.currentTarget.value = '';
          if (file) { closeInsert(); void edit((current) => current.insertPdf(file)); }
        }} />
      {message && <div className="ribbon-message" role="alert">{message}</div>}
    </section>
  );
}
