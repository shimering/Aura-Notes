import type { StrokePoint } from '../types/note';

export const defaultWriting = {
  smoothing: false,
  pressure: true,
  shapes: false,
  enclosed: false,
};
export type WritingOptions = typeof defaultWriting;

export function loadWriting(): WritingOptions {
  const options = { ...defaultWriting };
  try {
    const saved = JSON.parse(localStorage.getItem('aura.writing') || '{}');
    for (const key of Object.keys(options) as (keyof WritingOptions)[]) {
      if (typeof saved?.[key] === 'boolean') options[key] = saved[key];
    }
  } catch { /* Storage can be unavailable in private browsing. */ }
  return options;
}

const distance = (a: StrokePoint, b: StrokePoint) => Math.hypot(a.x - b.x, a.y - b.y);

// Split a closed path at the strongest bends, stopping after four corners.
// Starting at an extreme point also handles strokes begun halfway along an edge.
function polygon(points: StrokePoint[], length: number, tolerance: number) {
  const farthest = (from: StrokePoint) => points.reduce((best, p) =>
    distance(from, p) > distance(from, best) ? p : best);
  const start = points.indexOf(farthest(farthest(points[0])));
  const loop = [...points.slice(start), ...points.slice(0, start + 1)];
  const corners = [0, loop.length - 1];
  while (corners.length <= 5) {
    let largest = tolerance, insert = 0, split = 0;
    for (let j = 1; j < corners.length; j++) {
      const a = loop[corners[j - 1]], b = loop[corners[j]];
      const span = distance(a, b);
      for (let i = corners[j - 1] + 1; i < corners[j]; i++) {
        const p = loop[i];
        const deviation = span ? Math.abs((p.x-a.x)*(b.y-a.y)-(p.y-a.y)*(b.x-a.x))/span : distance(a,p);
        if (deviation > largest) {
          largest = deviation;
          insert = j;
          split = i;
        }
      }
    }
    if (!insert) break;
    corners.splice(insert, 0, split);
  }
  const vertices = corners.slice(0, -1).map(i => loop[i]);
  const n = vertices.length;
  if (n !== 3 && n !== 4) return;
  let perimeter = 0;
  for (let i = 0; i < n; i++) {
    const a = vertices[i], b = vertices[(i+1)%n], c = vertices[(i+2)%n];
    const edge = distance(a,b);
    if (edge < 4*tolerance) return;
    perimeter += edge;
    const cosine = ((a.x-b.x)*(c.x-b.x)+(a.y-b.y)*(c.y-b.y))/(edge*distance(b,c));
    if (Math.abs(cosine) > (n === 4 ? .38 : .93)) return;
  }
  if (Math.abs(length/perimeter - 1) > .22) return;
  if (n === 4) {
    // Project onto perpendicular axes, retaining deliberately rotated boxes.
    const [a,b,c,d] = vertices;
    const angle = Math.atan2(b.y-a.y+c.y-d.y, b.x-a.x+c.x-d.x);
    const axis = Math.round(angle/(Math.PI/2))*Math.PI/2;
    const theta = Math.abs(angle-axis) < .1 ? axis : angle;
    const x = Math.cos(theta), y = Math.sin(theta);
    const u = vertices.map(p => p.x*x+p.y*y);
    const v = vertices.map(p => p.y*x-p.x*y);
    for (let i = 0; i < 4; i++) {
      const along = (u[i]+u[3-i])/2, across = (v[i]+v[i^1])/2;
      vertices[i] = { ...vertices[i], x: along*x-across*y, y: along*y+across*x };
    }
  }
  // Repeated vertices keep the midpoint BÃ©zier renderer from rounding corners.
  const path = [vertices[0], ...vertices.slice(1).flatMap(p => [p,p]), vertices[0]];
  return path;
}

// Give slow and fast parts of the stroke equal weight per unit of distance.
// Filter only this temporary path. A missed match keeps the original ink.
function sample(points: StrokePoint[], count: number) {
  const lengths = [0];
  for (let i = 1; i < points.length; i++) {
    lengths.push(lengths[i-1] + distance(points[i-1], points[i]));
  }
  const total = lengths[lengths.length-1];
  let j = 1;
  const path = Array.from({length: count}, (_, i) => {
    const target = total*i/(count-1);
    while (j < points.length-1 && lengths[j] < target) j++;
    const a = points[j-1], b = points[j];
    const t = (target-lengths[j-1])/(lengths[j]-lengths[j-1] || 1);
    return {...a, x:a.x+(b.x-a.x)*t, y:a.y+(b.y-a.y)*t};
  });
  return path.map((p,i) => {
    if (!i || i === count-1) return p;
    const a = path[i-1], b = path[i+1];
    return {...p, x:(a.x+2*p.x+b.x)/4, y:(a.y+2*p.y+b.y)/4};
  });
}

function pathLength(path: StrokePoint[]) {
  return path.reduce((sum,p,i) => i ? sum+distance(path[i-1],p) : 0, 0);
}

// Estimate the oval's axes from evenly spaced points, including the closing
// gap. Ignore isolated spikes when measuring its width and height.
function oval(path: StrokePoint[], first: StrokePoint, last: StrokePoint) {
  const ring = sample([...path,path[0]], 97).slice(0,-1);
  const meanX = ring.reduce((sum,p) => sum+p.x,0)/ring.length;
  const meanY = ring.reduce((sum,p) => sum+p.y,0)/ring.length;
  let cross = 0, difference = 0;
  for (const p of ring) {
    const x = p.x-meanX, y = p.y-meanY;
    cross += 2*x*y;
    difference += x*x-y*y;
  }
  const tilt = Math.atan2(cross,difference)/2;
  const c = Math.cos(tilt), s = Math.sin(tilt);
  const u = (p: StrokePoint) => c*p.x+s*p.y;
  const v = (p: StrokePoint) => c*p.y-s*p.x;
  const bounds = (values: number[]) => {
    values.sort((a,b)=>a-b);
    const low = values[2], high = values[values.length-3];
    return [(high+low)/2, (high-low)/2];
  };
  const [cx,rx] = bounds(ring.map(u)), [cy,ry] = bounds(ring.map(v));
  if (Math.min(rx,ry) < 10) return;
  let error = 0, rotation = 0;
  const angle = (p: StrokePoint) => Math.atan2((v(p)-cy)/ry,(u(p)-cx)/rx);
  const start = angle(first);
  let previous = start;
  for (const p of path) {
    const delta = Math.hypot((u(p)-cx)/rx,(v(p)-cy)/ry)-1;
    if (Math.abs(delta) > .36) return;
    error += delta*delta;
    const current = angle(p);
    rotation += Math.atan2(Math.sin(current-previous), Math.cos(current-previous));
    previous = current;
  }
  if (error/path.length > .011 || Math.abs(Math.abs(rotation)-2*Math.PI) > .95) return;
  const round = Math.abs(rx-ry) < .13*Math.max(rx,ry);
  const a = round ? (rx+ry)/2 : rx, b = round ? a : ry;
  return Array.from({length:65}, (_,i) => {
    const theta = start+Math.sign(rotation)*2*Math.PI*i/64;
    const x = cx+a*Math.cos(theta), y = cy+b*Math.sin(theta);
    return {x:c*x-s*y, y:s*x+c*y, pressure:first.pressure,
      time:first.time+(last.time-first.time)*i/64};
  });
}

function recognize(points: StrokePoint[]) {
  const first = points[0], last = points[points.length-1];
  const span = distance(first,last);
  if (span >= 36) {
    const line = sample(points,24);
    const limit = Math.min(12, Math.max(3,span*.065));
    if (pathLength(line) < span*1.12 && line.every(p =>
      Math.abs((p.x-first.x)*(last.y-first.y)-(p.y-first.y)*(last.x-first.x)) <= span*limit
    )) return [first,last];
  }
  if (points.length < 4) return;
  const path = points.length < 12 ? points : sample(points,65);
  const xs = path.map(p=>p.x), ys = path.map(p=>p.y);
  const width = Math.max(...xs)-Math.min(...xs), height = Math.max(...ys)-Math.min(...ys);
  const size = Math.min(width,height);
  const length = pathLength(path);
  if (size < 24 || span > Math.min(length*.14, Math.hypot(width,height)*.29)) return;
  const tolerance = Math.max(3,Math.min(18,size*.10));
  let corners = polygon(path,length,tolerance);
  if (!corners) {
    const ellipse = points.length >= 8 && oval(path,first,last);
    if (ellipse) corners = ellipse;
    // A gap across a corner can leave two small bends in place of one.
    // Only merge them after excluding an oval.
    else corners = polygon(path,length,tolerance*1.4);
  }
  if (corners) {
    // Initial contact can be nearly weightless on a pressure-sensitive pen.
    const pressure = points.reduce((sum,p) => sum+p.pressure,0)/points.length;
    return corners.map((p,i) => ({...p, pressure,
      time:first.time+(last.time-first.time)*i/(corners.length-1)}));
  }
}

// Keep the live path incremental. Only refine the finished stroke on lift.
export function refineInk(points: StrokePoint[], options: WritingOptions) {
  if (points.length < 3) return points;
  if (options.shapes) {
    const shape = recognize(points);
    if (shape) return shape;
  }
  if (!options.smoothing) return points;
  return points.map((p, i) => {
    const a = points[i-1], b = points[i+1];
    if (!a || !b || (p.x-a.x)*(b.x-p.x)+(p.y-a.y)*(b.y-p.y) <= 0) return p;
    const dx = (a.x+b.x-2*p.x)/4, dy = (a.y+b.y-2*p.y)/4;
    const scale = Math.max(1, Math.hypot(dx, dy)/1.5);
    return { ...p, x: p.x+dx/scale, y: p.y+dy/scale };
  });
}
