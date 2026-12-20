import { useState } from 'react';
import { AlignCenter, AlignJustify, AlignLeft, AlignRight, PaintBucket, Eraser } from 'lucide-react';
import type { cellRange } from '../utils/noteTable';

type Cell = HTMLTableCellElement;
type Props = {
  cell: Cell;
  range: ReturnType<typeof cellRange>;
  onSave: () => void;
};

const alignments = [
  ['left', AlignLeft], ['center', AlignCenter], ['right', AlignRight], ['justify', AlignJustify],
] as const;

export function TableCellFormat({ cell, range, onSave }: Props) {
  const [fill, setFill] = useState('#fef08a');
  const [color, setColor] = useState('#475569');
  const [width, setWidth] = useState('1');
  const [line, setLine] = useState('solid');
  const [placement, setPlacement] = useState('all');
  const multiple = !!range && range.cells.size > 1;
  const edges = placement === 'inside' && !multiple ? 'all' : placement;
  const apply = (format: (target: Cell) => void) => {
    if (range) range.cells.forEach((_, target) => format(target));
    else format(cell);
    onSave();
  };

  function align(value: string) {
    apply(target => {
      target.style.textAlign = value;
      // Office paragraphs may override the alignment inherited from the cell.
      for (const child of target.querySelectorAll<HTMLElement>('[align], [style]')) {
        child.removeAttribute('align');
        child.style.removeProperty('text-align');
      }
    });
  }

  function borders() {
    apply(target => {
      const pos = range?.cells.get(target);
      const outside = {
        top: !pos || pos.r === 0,
        left: !pos || pos.c === 0,
        bottom: !pos || !range || pos.r + target.rowSpan === range.bottom - range.top,
        right: !pos || !range || pos.c + target.colSpan === range.right - range.left,
      };
      for (const side of ['top', 'right', 'bottom', 'left'] as const) {
        if (edges === 'outside' && !outside[side]) continue;
        if (edges === 'inside' && outside[side]) continue;
        const key = 'border-' + side;
        target.style.setProperty(key + '-style', edges === 'none' ? 'hidden' : line);
        target.style.setProperty(key + '-width', edges === 'none' ? '0px' : width + 'px');
        target.style.setProperty(key + '-color', color);
      }
    });
  }

  return (
    <div className="cell-format" role="group" aria-label="Cell formatting">
      <input type="color" aria-label="Cell background color" title="Cell background color"
        value={fill} onChange={event => setFill(event.target.value)} />
      <button type="button" title="Apply background color" onClick={() => apply(target => { target.style.backgroundColor = fill; })}>
        <PaintBucket size={16} /> Fill
      </button>
      <button type="button" aria-label="Clear fill" title="Clear fill"
        onClick={() => apply(target => target.style.removeProperty('background-color'))}><Eraser size={16} /></button>
      <div className="cell-align" role="group" aria-label="Text alignment">
        {alignments.map(([value, Icon]) => (
          <button key={value} type="button" aria-label={'Align ' + value} title={'Align ' + value}
            onClick={() => align(value)}><Icon size={16} /></button>
        ))}
      </div>
      <select aria-label="Vertical alignment" value="" onChange={event => {
        const value = event.target.value;
        apply(target => { target.style.verticalAlign = value; });
      }}>
        <option value="" disabled>Vertical</option>
        <option value="top">Top</option>
        <option value="middle">Middle</option>
        <option value="bottom">Bottom</option>
      </select>
      <select aria-label="Border placement" value={edges} onChange={event => setPlacement(event.target.value)}>
        <option value="all">All borders</option>
        <option value="outside">Outside borders</option>
        <option value="inside" disabled={!multiple}>Inside borders</option>
        <option value="none">No borders</option>
      </select>
      {edges !== 'none' && <>
        <input type="color" aria-label="Border color" title="Border color" value={color} onChange={event => setColor(event.target.value)} />
        <select aria-label="Border style" value={line} onChange={event => setLine(event.target.value)}>
          <option value="solid">Solid</option>
          <option value="dashed">Dashed</option>
          <option value="dotted">Dotted</option>
          <option value="double">Double</option>
        </select>
        <select aria-label="Border width" value={width} onChange={event => setWidth(event.target.value)}>
          {[1, 2, 3, 4, 5, 6].map(size => <option key={size} value={size}>{size} px</option>)}
        </select>
      </>}
      <button type="button" onClick={borders}>Apply borders</button>
    </div>
  );
}
