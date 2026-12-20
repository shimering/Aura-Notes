import type { PointerEvent } from 'react';
import { Move, Equal } from 'lucide-react';
import { columnName, type GridPosition, type TableRange } from '../utils/noteTable';
import { offsetWithin } from '../utils/pageObjects';
import type { TextBlockLayout } from '../types/note';

export function tableTracks(table: HTMLTableElement, box: HTMLElement) {
  const edge = offsetWithin(table, box);
  const x = [edge.x], y = [edge.y];
  for (const col of table.querySelectorAll<HTMLTableColElement>(':scope > colgroup > col')) {
    x.push(x[x.length - 1] + (col.offsetWidth || parseFloat(col.style.width) || 112));
  }
  for (const row of Array.from(table.rows)) {
    y.push(y[y.length - 1] + (row.offsetHeight || parseFloat(row.style.height) || 32));
  }
  return { x, y };
}

type Axis = 'row' | 'column';
export type CountPreview = { axis: Axis; count: number; edge: number };

interface Props {
  axis: Axis | null;
  points: number | null;
  onResize: (event: PointerEvent, index: number, axis: Axis) => void;
  onStep: (index: number, axis: Axis, delta: number) => void;
  preview: CountPreview | null;
  onCountDrag: (event: PointerEvent, axis: Axis) => void;
  onCountChange: (axis: Axis, count: number, size: number) => void;
  selection: TableRange;
  box: HTMLElement;
  placement: TextBlockLayout;
  zoom: number;
  onSelect: (a: GridPosition, b: GridPosition, whole?: boolean, axis?: Axis) => void;
  onHeader: (event: PointerEvent, axis: Axis, index: number) => void;
  onMove: (event: PointerEvent) => void;
  onDrag: (event: PointerEvent, anchor: GridPosition) => void;
}

export function TableTouchControls({ axis, points, onResize, onStep, selection, box, placement, zoom, onSelect, onHeader, onMove, onDrag, preview, onCountDrag, onCountChange }: Props) {
  const { table, top, bottom, left, right } = selection;
  const { x, y } = tableTracks(table, box);
  const cols = x.length - 1, rows = y.length - 1;
  if (!cols || !rows || right > cols || bottom > rows) return null;
  const unit = 1 / (placement.scale * zoom);
  const size = 26 * unit, gap = 5 * unit;
  const above = placement.y * zoom > 36;
  const rtl = table.dir === 'rtl' || /^[^a-zA-Z\u0590-\u08ff]*[\u0590-\u08ff]/.test(table.textContent ?? '');
  const onRight = rtl || placement.x * zoom < 36;
  const headerY = above ? y[0] - size - gap : y[rows] + 46 * unit;
  const headerX = onRight ? x[cols] + 46 * unit : x[0] - size - gap;
  const countHandle = (axis: Axis) => {
    const row = axis === 'row';
    const edges = row ? y : x;
    const total = edges.length - 1;
    const active = preview?.axis === axis ? preview : null;
    const end = edges[total];
    const edge = active?.edge ?? end;
    const label = 'Add or remove ' + axis + 's';
    const step = (amount: number) => onCountChange(axis, total + amount,
      Math.min(1200, Math.max(24, end - edges[total - 1])));
    return <>
      {active && <div className="table-count-preview" data-removing={active.count < total}
        style={{ left: row ? x[0] : Math.min(edge, end), top: row ? Math.min(edge, end) : y[0],
          width: row ? x[cols] - x[0] : Math.abs(edge - end),
          height: row ? Math.abs(edge - end) : y[rows] - y[0] }} />}
      <button type="button" className="table-count-handle" data-axis={axis}
        aria-label={label} title={label + ' — tap to add one or drag to change the count'}
        style={{ left: row ? headerX + size / 2 : edge + 20 * unit,
          top: row ? edge + 20 * unit : headerY + size / 2, width: 36 * unit, height: 36 * unit }}
        onPointerDown={event => onCountDrag(event, axis)}
        onClick={event => { if (event.detail === 0) step(1); }}
        onKeyDown={event => {
          const direction = event.key === (row ? 'ArrowDown' : 'ArrowRight') ? 1
            : event.key === (row ? 'ArrowUp' : 'ArrowLeft') ? -1 : 0;
          if (!direction) return;
          event.preventDefault();
          event.stopPropagation();
          step(direction);
        }}>
        <Equal size={18 * unit} />
        {active && <span role="status">{active.count} {axis}{active.count === 1 ? '' : 's'}</span>}
      </button>
    </>;
  };
  const resizeGrip = (kind: Axis) => {
    const row = kind === 'row';
    const index = (row ? bottom : right) - 1;
    const label = row ? 'Resize row ' + (index + 1) : 'Resize column ' + columnName(index);
    return <button type="button" className="axis-resize-grip" data-axis={kind} title={label} aria-label={label}
      style={{ left: row ? headerX : x[right] - 16 * unit, top: row ? y[bottom] - 14 * unit : headerY,
        width: row ? size : 16 * unit, height: row ? 14 * unit : size }}
      onPointerDown={event => onResize(event, index, kind)}
      onKeyDown={event => {
        const direction = event.key === (row ? 'ArrowDown' : 'ArrowRight') ? 1
          : event.key === (row ? 'ArrowUp' : 'ArrowLeft') ? -1 : 0;
        if (!direction) return;
        event.preventDefault();
        event.stopPropagation();
        onStep(index, kind, direction * (event.shiftKey ? 10 : 1));
      }}>
      <Equal size={13 * unit} />
      {points !== null && <span role="status" data-right={onRight}>{points} pt</span>}
    </button>;
  };
  const selectAll = () => onSelect({ row: 0, column: 0 }, { row: rows - 1, column: cols - 1 }, true);
  const dot = (name: string, cx: number, cy: number, anchor: GridPosition) => (
    <button className="cell-range-dot" type="button" aria-label={name} title="Drag to select cells"
      style={{ left: cx, top: cy, width: 30 * unit, height: 30 * unit }}
      onPointerDown={event => onDrag(event, anchor)}><span /></button>
  );
  return (
    <div className="table-touch-controls" data-ink-ui="selection"
      style={{ transform: `translate(${placement.x}px, ${placement.y}px) rotate(${placement.rotation}rad) scale(${placement.scale})`,
        fontSize: 12 * unit, '--grid-unit': unit + 'px' } as React.CSSProperties}>
      {x.slice(0, -1).map((pos, i) => (
        <button key={'c' + i} type="button" className="table-axis" aria-label={'Select column ' + columnName(i)}
          data-selected={axis === 'column' && i >= left && i < right}
          data-active={i >= left && i < right} style={{ top: headerY, left: pos, width: x[i+1] - pos, height: size }}
          onPointerDown={event => onHeader(event, 'column', i)}
          onContextMenu={event => event.preventDefault()}
          onClick={event => { if (event.detail === 0) onSelect({ row: 0, column: i }, { row: rows - 1, column: i }, false, 'column'); }}>{columnName(i)}</button>
      ))}
      {y.slice(0, -1).map((pos, i) => (
        <button key={'r' + i} type="button" className="table-axis" aria-label={'Select row ' + (i+1)}
          data-selected={axis === 'row' && i >= top && i < bottom}
          data-active={i >= top && i < bottom} style={{ left: headerX, top: pos, height: y[i+1] - pos, width: size }}
          onPointerDown={event => onHeader(event, 'row', i)}
          onContextMenu={event => event.preventDefault()}
          onClick={event => { if (event.detail === 0) onSelect({ row: i, column: 0 }, { row: i, column: cols - 1 }, false, 'row'); }}>{i+1}</button>
      ))}
      <button type="button" className="table-move-grip" aria-label="Move table" title="Drag to move or tap to select the table"
        style={{ left: headerX + size / 2, top: headerY + size / 2, width: 38 * unit, height: 38 * unit }}
        onPointerDown={onMove} onClick={event => { if (event.detail === 0) selectAll(); }}>
        <Move size={17 * unit} />
      </button>
      {countHandle('row')}
      {countHandle('column')}
      <div className="cell-selection-frame" style={{ left: x[left], top: y[top], width: x[right] - x[left], height: y[bottom] - y[top] }} />
      {axis && resizeGrip(axis)}
      {dot('Extend selection top right', axis === 'row' ? (x[left] + x[right]) / 2 : x[right],
        axis === 'column' ? (y[top] + y[bottom]) / 2 : y[top], { row: bottom - 1, column: left })}
      {dot('Extend selection bottom left', axis === 'row' ? (x[left] + x[right]) / 2 : x[left],
        axis === 'column' ? (y[top] + y[bottom]) / 2 : y[bottom], { row: top, column: right - 1 })}
    </div>
  );
}
