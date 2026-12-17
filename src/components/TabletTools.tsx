import { useState, useRef, useEffect, type PointerEvent } from 'react';
import { GripVertical, Check, Star } from 'lucide-react';
import type { PenTool } from '../types/note';

export const edges = ['top', 'bottom', 'left', 'right'] as const;
type Edge = typeof edges[number];
type Favorite = { color: string; tool?: 'fountain' | 'pen' | 'highlighter'; width?: number };
type Preferences = { edge: Edge; glass: boolean; favorites: Favorite[] };
const key = 'aura.tablet.tools.v1';
const defaults: Preferences = { edge: 'top', glass: false,
  favorites: ['#1e293b', '#2563eb', '#dc2626', '#059669'].map(color => ({ color })) };

export function readTabletTools(): Preferences {
  try {
    const value = JSON.parse(localStorage.getItem(key) || 'null');
    if (value && edges.includes(value.edge) && typeof value.glass === 'boolean' &&
      Array.isArray(value.favorites) && value.favorites.length === 4 &&
      value.favorites.every((f: Favorite) => /^#[a-f0-9]{6}$/i.test(f.color) &&
        (!f.tool || (['fountain', 'pen', 'highlighter'].includes(f.tool) &&
          typeof f.width === 'number' && f.width > 0 && f.width <= 100)))) return value;
  } catch { /* Device storage may be unavailable in private browsing. */ }
  return defaults;
}

export function useTabletTools() {
  const [prefs, setPrefs] = useState(readTabletTools);
  const [temporary, setTemporary] = useState(false);
  const update = (changes: Partial<Preferences>) => {
    const next = { ...prefs, ...changes };
    setPrefs(next);
    try {
      localStorage.setItem(key, JSON.stringify(next));
      setTemporary(false);
    } catch { setTemporary(true); }
  };
  return { ...prefs, temporary, update };
}
export type TabletTools = ReturnType<typeof useTabletTools>;

export function DockHandle({ tools, onOpen, onSwap, expanded, triggerRef }: {
  triggerRef: (button: HTMLButtonElement | null) => void;
  tools: TabletTools; onOpen: () => void; onSwap: () => void; expanded: boolean;
}) {
  const start = useRef<{ x: number; y: number } | null>(null);
  const timer = useRef<ReturnType<typeof setTimeout> | null>(null);
  const [target, setTarget] = useState<Edge>();
  useEffect(() => () => { if (timer.current) clearTimeout(timer.current); }, []);
  function destination(e: PointerEvent) {
    if (!start.current || Math.hypot(e.clientX - start.current.x, e.clientY - start.current.y) < 16) return;
    const d = [e.clientY, innerHeight - e.clientY, e.clientX, innerWidth - e.clientX];
    return edges[d.indexOf(Math.min(...d))];
  }
  return <>
    <button ref={triggerRef} type="button" className="dock-grip" aria-label="Position toolbar" aria-expanded={expanded}
      title="Drag to an edge, tap for options or double-tap to switch tools"
      onPointerDown={e => {
        if (!e.isPrimary) return;
        start.current = { x: e.clientX, y: e.clientY };
        e.currentTarget.setPointerCapture(e.pointerId);
      }}
      onPointerMove={e => { if (start.current) setTarget(destination(e)); }}
      onPointerCancel={() => { start.current = null; setTarget(undefined); }}
      onPointerUp={e => {
        if (!e.isPrimary || !start.current) return;
        const edge = destination(e);
        start.current = null;
        setTarget(undefined);
        if (edge) {
          if (timer.current) clearTimeout(timer.current);
          timer.current = null;
          tools.update({ edge });
          return;
        }
        if (timer.current) {
          clearTimeout(timer.current);
          timer.current = null;
          onSwap();
        } else timer.current = setTimeout(() => { timer.current = null; onOpen(); }, 280);
      }}
      onClick={e => { if (e.detail === 0) onOpen(); }}><GripVertical size={19} /></button>
    {target && <div className="dock-target" data-edge={target}>Move to {target}</div>}
  </>;
}

export function FavoriteSwatches({ tools, color, width, active, choose }: {
  tools: TabletTools; color: string; width: number; active: PenTool; choose: (f: Favorite) => void;
}) {
  const exact = tools.favorites.findIndex(f => f.tool === active && f.color === color && f.width === width);
  const current = exact >= 0 ? exact : tools.favorites.findIndex(f => !f.tool && f.color === color);
  return <div className="favorite-inks" role="group" aria-label="Favorite inks">
    {tools.favorites.map((f, i) => {
      const selected = active !== 'eraser' && active !== 'select' && active !== 'text' && current === i;
      const name = 'Favorite ' + (i + 1) + ', ' + (f.tool ? f.tool + ' ' + f.width + ' px, ' : '') + f.color;
      return <button key={i} type="button" aria-pressed={selected} title={name} aria-label={name}
        onClick={() => choose(f)}>
        <span style={{ backgroundColor: f.color }}>{f.tool && <Star size={12} fill="white" />}</span>
        {selected && <Check className="favorite-check" aria-hidden="true" size={14} strokeWidth={3} />}
      </button>;
    })}
  </div>;
}

export function SaveFavorite({ tools, color, width, active }: {
  tools: TabletTools; color: string; width: number; active: PenTool;
}) {
  const [pen, setPen] = useState(true);
  const [saved, setSaved] = useState('');
  const writing = active === 'fountain' || active === 'highlighter' || active === 'pen';
  return <div className="save-favorite">
    <strong>Replace a favorite</strong>
    {writing && <label><input type="checkbox" checked={pen} onChange={e => setPen(e.target.checked)} />
      Include tool and width ({width} px)</label>}
    <div>{tools.favorites.map((f, i) =>
      <button key={i} type="button" aria-label={'Save favorite ' + (i + 1)} onClick={() => {
        const next = tools.favorites.slice();
        next[i] = writing && pen ? { tool: active, width, color } : { color };
        tools.update({ favorites: next });
        setSaved('Favorite ' + (i + 1) + ' updated');
      }}><span style={{ backgroundColor: f.color }} />{i + 1}</button>)}</div>
    <small role="status">{tools.temporary ? 'Available for this session only' : saved}</small>
  </div>;
}

export function DockSettings({ tools }: { tools: TabletTools }) {
  return <div className="dock-settings">
    <strong>Toolbar position</strong>
    <div>{edges.map(edge => <button type="button" key={edge} aria-pressed={tools.edge === edge}
      onClick={() => tools.update({ edge })}>{edge}</button>)}</div>
    <button type="button" aria-pressed={tools.glass} onClick={() => tools.update({ glass: !tools.glass })}>
      Frosted glass {tools.glass && <Check size={16} />}</button>
    <p>Drag the grip to an edge. Double-tap it to switch to the previous tool.</p>
    {tools.temporary && <small>Available for this session only</small>}
  </div>;
}
