
import { useLayoutEffect, useRef, useState } from 'react';
import { TableCellFormat } from './TableCellFormat';
import { type cellRange, cellName, changeTableShape, setCellFormula, setTableDimension, tableDimensions } from '../utils/noteTable';

interface TableToolbarProps {
  cell: HTMLTableCellElement;
  onChangeCell: (cell: HTMLTableCellElement | null) => void;
  range: ReturnType<typeof cellRange>;
  onSelectCells: () => void;
  onMergeChange: (merge: boolean) => void;
  onSave: () => void;
}

export function TableToolbar({ cell, range, onSelectCells, onMergeChange, onChangeCell, onSave }: TableToolbarProps) {
  const [error, setError] = useState('');
  const sizeForm = useRef<HTMLFormElement>(null);
  const formulaForm = useRef<HTMLFormElement>(null);
  useLayoutEffect(() => {
    formulaForm.current?.reset();
    setError('');
  }, [cell]);
  const table = cell.closest('table');
  const { width, height } = table ? tableDimensions(table, cell) : { width: 0, height: 0 };
  useLayoutEffect(() => {
    sizeForm.current?.reset();
  }, [cell, width, height]);
  if (!table) return null;
  const name = cellName(cell);

  const changeShape = (axis: 'row' | 'column', action: 'add' | 'remove') => {
    onChangeCell(changeTableShape(table, cell, axis, action));
    onSave();
  };

  return (
    <div className="table-toolbar" role="group" aria-label="Table tools">
      <span className="font-semibold" aria-label="Selected cell">{range?.label ?? name}</span>
      <button type="button" aria-pressed={!!range} onClick={onSelectCells}>
        {range ? 'Cancel selection' : 'Select cells'}
      </button>
      <button type="button" disabled={!range || range.cells.size < 2 || !!range.error}
        onClick={() => onMergeChange(true)}>Merge cells</button>
      <button type="button" disabled={(cell.rowSpan === 1 && cell.colSpan === 1) || !!(range && range.cells.size > 1)}
        onClick={() => onMergeChange(false)}>Unmerge</button>
      {range && (range.error || range.cells.size === 1) &&
        <span role="status">{range.error || 'Tap the opposite corner or drag across cells.'}</span>}
      <TableCellFormat cell={cell} range={range} onSave={onSave} />
      {!range && <>
        <button type="button" onClick={() => changeShape('row', 'add')}>Add row</button>
        <button type="button" onClick={() => changeShape('row', 'remove')} disabled={table.rows.length <= 1}>Remove row</button>
        <button type="button" onClick={() => changeShape('column', 'add')}>Add column</button>
        <button type="button" onClick={() => changeShape('column', 'remove')} disabled={table.querySelectorAll('col').length <= 1}>Remove column</button>
        <form ref={sizeForm} onSubmit={(event) => {
          event.preventDefault();
          const values = new FormData(event.currentTarget);
          setTableDimension(table, cell, 'column', Number(values.get('width')));
          setTableDimension(table, cell, 'row', Number(values.get('height')));
          onSave();
        }}>
          <label>Column width <input name="width" type="number" min="24" max="1200" required defaultValue={width} /></label>
          <label>Row height <input name="height" type="number" min="24" max="1200" required defaultValue={height} /></label>
          <button type="submit">Apply size</button>
        </form>
        <form ref={formulaForm} onSubmit={(event) => {
          event.preventDefault();
          const value = String(new FormData(event.currentTarget).get('formula') ?? '');
          if (!setCellFormula(table, cell, value)) {
            setError('Use a formula such as =A1+B1 or =A1-B1.');
            return;
          }
          setError('');
          onSave();
        }}>
          <label>Formula <input name="formula" placeholder="=A1+B1" defaultValue={cell.dataset.cellFormula ?? ''} onChange={() => setError('')} /></label>
          <button type="submit">Apply formula</button>
        </form>
        {error && <span role="alert">{error}</span>}
      </>}
    </div>
  );
}
