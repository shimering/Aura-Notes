import { useMemo, useState } from 'react';
import { AlignCenter, AlignJustify, AlignLeft, AlignRight, PaintBucket, Eraser } from 'lucide-react';
import { alignment, colorHex, combine } from '../utils/selectionFormat';
import { cellName, type cellRange } from '../utils/noteTable';

type Cell = HTMLTableCellElement;
type Props = {
  cell: Cell;
  range: ReturnType<typeof cellRange>;
  onSave: () => void;
};

const alignments = [
  ['left', AlignLeft], ['center', AlignCenter], ['right', AlignRight], ['justify', AlignJustify],
] as const;

function readCells(cell: Cell, range: Props['range']) {
  let shared: { fill: string; horizontal: string; vertical: string } | undefined;
  let border: { color: string; width: string; line: string } | undefined;
  for (const target of range?.cells.keys() ?? [cell]) {
    const css = getComputedStyle(target);
    const paragraph = target.querySelector('p,div');
    shared = combine(shared, {
      fill: colorHex(css.backgroundColor),
      horizontal: alignment(paragraph ? getComputedStyle(paragraph) : css),
      vertical: css.verticalAlign || 'middle',
    });
    for (const side of ['top','right','bottom','left']) {
      const edge = 'border-' + side;
      border = combine(border, {
        color: colorHex(css.getPropertyValue(edge + '-color')) || '#94a3b8',
        line: css.getPropertyValue(edge + '-style') || 'solid',
        width: css.getPropertyValue(edge + '-width').replace('px', '') || '1',
      });
    }
  }
  return { ...shared!, ...border! };
}

export function TableCellFormat(props: Props) {
  const { cell, range } = props;
  // Reuse the range snapshot while dragging the canvas. Saves rebuild the range.
  const snapshot = useMemo(() => range && readCells(cell, range), [cell, range]);
  const format = snapshot ?? readCells(cell, null);
  return <CellControls key={(range?.label ?? cellName(cell)) + JSON.stringify(format)} {...props} format={format} />;
}

function CellControls({ cell, range, onSave, format }: Props & { format: ReturnType<typeof readCells> }) {
  const [fill, setFill] = useState(format.fill);
  const [color, setColor] = useState(format.color);
  const absent = ['hidden', 'none'].includes(format.line);
  const [width, setWidth] = useState(absent ? '1' : format.width);
  const [line, setLine] = useState(absent ? 'solid' : format.line);
  const [placement, setPlacement] = useState(absent ? 'none' : 'all');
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
        if (edges === 'none' || line !== 'mixed') target.style.setProperty(key + '-style', edges === 'none' ? 'hidden' : line);
        if (edges === 'none' || width !== 'mixed') target.style.setProperty(key + '-width', edges === 'none' ? '0px' : width + 'px');
        if (color !== 'mixed') target.style.setProperty(key + '-color', color);
      }
    });
  }

  return (
    <div className="cell-format" role="group" aria-label="Cell formatting">
      <input type="color" aria-label="Cell background color" title={fill === 'mixed' ? 'Mixed fills' : fill || 'No fill'}
        data-swatch={fill || 'none'} value={fill && fill !== 'mixed' ? fill : '#ffffff'} onChange={event => setFill(event.target.value)} />
      <button type="button" title="Apply background color" disabled={!fill || fill === 'mixed'} onClick={() => apply(target => { target.style.backgroundColor = fill; })}>
        <PaintBucket size={16} /> Fill
      </button>
      <button type="button" aria-label="Clear fill" title="Clear fill"
        onClick={() => apply(target => target.style.removeProperty('background-color'))}><Eraser size={16} /></button>
      <div className="cell-align" role="group" aria-label="Text alignment">
        {alignments.map(([value, Icon]) => (
          <button key={value} type="button" aria-label={'Align ' + value} title={'Align ' + value}
            aria-pressed={format.horizontal === value} onClick={() => align(value)}><Icon size={16} /></button>
        ))}
      </div>
      <select aria-label="Vertical alignment" value={format.vertical} onChange={event => {
        const value = event.target.value;
        apply(target => { target.style.verticalAlign = value; });
      }}>
        <option value="mixed" disabled>Mixed</option>
        {!['top', 'middle', 'bottom', 'mixed'].includes(format.vertical) && <option disabled>{format.vertical}</option>}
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
        <input type="color" aria-label="Border color" title="Border color" data-swatch={color} value={color === 'mixed' ? '#94a3b8' : color} onChange={event => setColor(event.target.value)} />
        <select aria-label="Border style" value={line} onChange={event => setLine(event.target.value)}>
          {!['solid','dashed','dotted','double'].includes(line) && <option disabled value={line}>{line}</option>}
          <option value="solid">Solid</option>
          <option value="dashed">Dashed</option>
          <option value="dotted">Dotted</option>
          <option value="double">Double</option>
        </select>
        <select aria-label="Border width" value={width} onChange={event => setWidth(event.target.value)}>
          {!/^[1-6]$/.test(width) && <option disabled value={width}>{width === 'mixed' ? 'Mixed' : width + ' px'}</option>}
          {[1, 2, 3, 4, 5, 6].map(size => <option key={size} value={size}>{size} px</option>)}
        </select>
      </>}
      <button type="button" onClick={borders}>Apply borders</button>
    </div>
  );
}
