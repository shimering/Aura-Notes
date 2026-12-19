import type { Stroke } from '../types/note';
import { getStrokesBounds } from './inkSelection';
import { renderStroke } from './inkSmoothing';

export type LayerItem = { keys: string[]; selected: boolean; rank: number };

// Each selected run crosses exactly one unselected neighbour. Work from
// the destination end so nothing moves twice, even for disjoint selections.
export function stepLayers(items: LayerItem[], direction: 'front' | 'back') {
  const stack = [...items].sort((a, b) => a.rank - b.rank);
  const step = direction === 'front' ? 1 : -1;
  let moved = false;
  for (let i = step === 1 ? stack.length - 2 : 1; i >= 0 && i < stack.length; i -= step) {
    if (stack[i].selected && !stack[i + step].selected) {
      [stack[i], stack[i + step]] = [stack[i + step], stack[i]];
      moved = true;
    }
  }
  return moved ? stack.flatMap(item => item.keys) : null;
}

// The paper is an isolated stacking context. Leave the existing default
// layers and all selection controls above the saved stack for new objects.
export function layerRanks(order?: string[]) {
  const ranks = new Map<string, number>();
  if (Array.isArray(order)) order.forEach((key, i) => ranks.set(key, i - order.length - 20));
  return ranks;
}

export function inkRank(stroke: Stroke, ranks: ReadonlyMap<string, number>) {
  const key = 'ink:' + stroke.id;
  // A partial erase produces new fragments of the same drawing.
  const saved = ranks.get(key) ?? (key.includes('~e') ? ranks.get(key.split('~e')[0]) : undefined);
  return saved ?? (stroke.layer === 'back' ? -10 : 30);
}

export function elementRank(element: HTMLElement, ranks: ReadonlyMap<string, number>) {
  return ranks.get('object:' + element.dataset.noteId) ??
    (element.dataset.pictureLayer === 'front' ? 37 : element.dataset.pictureLayer === 'back' ? -11 : 0);
}

// Separate ink only where an HTML object or arrow lies between two strokes.
// Reuse cropped bitmaps instead of allocating a full tablet page per layer.
export function paintOrderedInk(host: HTMLElement, strokes: Stroke[], ranks: Map<string, number>,
  scale: number, display: (stroke: Stroke) => Stroke) {
  const runs: { z: number; strokes: Stroke[] }[] = [];
  const byRank = new Map<number, Stroke[]>();
  for (const stroke of strokes) {
    const rank = inkRank(stroke, ranks);
    const batch = byRank.get(rank);
    if (batch) batch.push(stroke);
    else byRank.set(rank, [stroke]);
  }
  let run: typeof runs[number] | undefined;
  for (const [key, z] of ranks) {
    if (!key.startsWith('ink:')) { run = undefined; continue; }
    const batch = byRank.get(z);
    if (!batch) continue;
    if (!run) {
      run = { z, strokes: [] };
      runs.push(run);
    }
    run.strokes.push(...batch);
  }
  let used = 0;
  for (const batch of runs) {
    const bounds = getStrokesBounds(batch.strokes);
    if (!bounds) continue;
    const pad = batch.strokes.reduce((max, stroke) => Math.max(max, stroke.width * 2), 4);
    const x = Math.floor(bounds.x - pad), y = Math.floor(bounds.y - pad);
    const w = Math.ceil(bounds.width + 2 * pad + 1), h = Math.ceil(bounds.height + 2 * pad + 1);
    const density = Math.min(scale, 4096 / w, 4096 / h, Math.sqrt(16_000_000 / runs.length / w / h));
    const canvas = (host.children[used++] as HTMLCanvasElement) ?? document.createElement('canvas');
    if (!canvas.parentNode) host.append(canvas);
    canvas.width = Math.ceil(w * density);
    canvas.height = Math.ceil(h * density);
    Object.assign(canvas.style, { position: 'absolute', zIndex: String(batch.z),
      left: x + 'px', top: y + 'px', width: canvas.width / density + 'px', height: canvas.height / density + 'px' });
    const ctx = canvas.getContext('2d');
    if (!ctx) continue;
    ctx.translate(-x * density, -y * density);
    for (const stroke of batch.strokes) renderStroke(ctx, display(stroke), density);
  }
  while (host.children.length > used) host.lastElementChild?.remove();
}
