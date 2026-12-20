import type { PointerEvent } from 'react';
import { columnName, resizeGroup, type TableRange } from '../utils/noteTable';
import { offsetWithin } from '../utils/pageObjects';
import type { TextBlockLayout } from '../types/note';

export type TableResizeAxis = 'column' | 'row';

interface TableResizeHandlesProps {
  table: HTMLTableElement;
  range: TableRange | null;
  box: HTMLElement;
  placement: TextBlockLayout;
  zoom: number;
  onStart: (event: PointerEvent, index: number, axis: TableResizeAxis) => void;
  onStep: (index: number, axis: TableResizeAxis, delta: number) => void;
}

export function TableResizeHandles({ table, range, box, placement, zoom, onStart, onStep }: TableResizeHandlesProps) {
  const rows = Array.from(table.rows);
  const columns = Array.from(table.querySelectorAll<HTMLTableColElement>(':scope > colgroup > col'));
  const edge = offsetWithin(table, box);
  let boundary = edge.x;
  const handle = (target: HTMLTableColElement | HTMLTableRowElement, axis: TableResizeAxis, index: number) => {
    const isColumn = axis === 'column';
    if (isColumn) boundary += target.offsetWidth || parseFloat(target.style.width) || 0;
    const left = isColumn ? boundary : edge.x + table.offsetWidth;
    const top = isColumn ? edge.y + table.offsetHeight : offsetWithin(target, box).y + target.offsetHeight;
    const group = resizeGroup(range, axis, index);
    const label = isColumn ? `Resize column ${columnName(index)}` : `Resize row ${index + 1}`;
    return (
      <button key={`${axis}-${index}`} type="button" className={`table-resize-handle table-resize-${axis}`}
        data-group={group.count > 1 || undefined} title={group.count > 1 ? `Resize ${group.count} ${axis}s` : label} aria-label={label}
        style={{ left, top, scale: 1 / (zoom * placement.scale), transformOrigin: 'top left' }}
        onPointerDown={(event) => onStart(event, index, axis)}
        onKeyDown={(event) => {
          const direction = event.key === (isColumn ? 'ArrowRight' : 'ArrowDown') ? 1
            : event.key === (isColumn ? 'ArrowLeft' : 'ArrowUp') ? -1 : 0;
          if (!direction) return;
          event.preventDefault();
          event.stopPropagation();
          onStep(index, axis, direction * (event.shiftKey ? 10 : 1));
        }}>
        <span />
      </button>
    );
  };

  return (
    <div className="absolute inset-0 z-[41] origin-top-left pointer-events-none" data-ink-ui="selection"
      style={{ transform: `translate(${placement.x}px, ${placement.y}px) rotate(${placement.rotation}rad) scale(${placement.scale})` }}>
      {columns.map((column, index) => handle(column, 'column', index))}
      {rows.map((row, index) => handle(row, 'row', index))}
    </div>
  );
}
