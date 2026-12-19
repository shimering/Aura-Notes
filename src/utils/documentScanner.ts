/**
 * Client-side document scanner utilities:
 * - Automatic 4-corner document edge detection (grayscale → blur → Sobel → convex hull → max-area quad)
 * - Exact 3×3 perspective homography via Gaussian elimination with partial pivoting
 * - Bilinear-interpolated inverse warp
 * - Document scan filters (Document, Original, Grayscale, B&W)
 */

export interface Point {
  x: number;
  y: number;
}

/** Corners ordered clockwise: [topLeft, topRight, bottomRight, bottomLeft]. */
export type Quad = [Point, Point, Point, Point];

export type ScanFilter = 'document' | 'original' | 'grayscale' | 'bw';

export const DEFAULT_SCAN_MAX_DIMENSION = 3072;

/**
 * Sorts 4 corner points into [topLeft, topRight, bottomRight, bottomLeft].
 */
export function orderQuadCorners(points: Point[]): Quad {
  if (points.length !== 4) {
    throw new Error('orderQuadCorners requires exactly 4 points.');
  }
  const bySum = [...points].sort((a, b) => a.x + a.y - (b.x + b.y));
  const tl = bySum[0];
  const br = bySum[3];

  const remaining = bySum.slice(1, 3);
  const byDiff = remaining.sort((a, b) => a.y - a.x - (b.y - b.x));
  const tr = byDiff[0];
  const bl = byDiff[1];

  return [
    { x: tl.x, y: tl.y },
    { x: tr.x, y: tr.y },
    { x: br.x, y: br.y },
    { x: bl.x, y: bl.y },
  ];
}

/**
 * Returns a clean inset rectangle fallback when no document boundary is detected.
 */
export function defaultDocumentQuad(width: number, height: number, inset = 0.08): Quad {
  const dx = Math.round(width * inset);
  const dy = Math.round(height * inset);
  return [
    { x: dx, y: dy },
    { x: width - dx, y: dy },
    { x: width - dx, y: height - dy },
    { x: dx, y: height - dy },
  ];
}

function dist(a: Point, b: Point): number {
  return Math.hypot(b.x - a.x, b.y - a.y);
}

function cross(o: Point, a: Point, b: Point): number {
  return (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x);
}

function polygonArea(pts: Point[]): number {
  let sum = 0;
  for (let i = 0; i < pts.length; i++) {
    const a = pts[i];
    const b = pts[(i + 1) % pts.length];
    sum += a.x * b.y - b.x * a.y;
  }
  return Math.abs(sum) * 0.5;
}

function interiorAngleDeg(prev: Point, curr: Point, next: Point): number {
  const v1x = prev.x - curr.x;
  const v1y = prev.y - curr.y;
  const v2x = next.x - curr.x;
  const v2y = next.y - curr.y;
  const len = Math.hypot(v1x, v1y) * Math.hypot(v2x, v2y);
  if (len === 0) return 0;
  const cos = Math.max(-1, Math.min(1, (v1x * v2x + v1y * v2y) / len));
  return (Math.acos(cos) * 180) / Math.PI;
}

function isValidDocumentQuad(quad: Quad, width: number, height: number): boolean {
  const frameArea = width * height;
  if (frameArea <= 0) return false;
  const area = polygonArea(quad);
  if (area < frameArea * 0.08 || area > frameArea * 0.96) return false;

  // Check convexity (all cross products same non-zero sign)
  let sign = 0;
  for (let i = 0; i < 4; i++) {
    const c = cross(quad[i], quad[(i + 1) % 4], quad[(i + 2) % 4]);
    if (Math.abs(c) < 1e-3) return false;
    const s = Math.sign(c);
    if (sign === 0) sign = s;
    else if (s !== sign) return false;
  }

  // Check interior angles are reasonable for a photographed document
  for (let i = 0; i < 4; i++) {
    const angle = interiorAngleDeg(quad[(i + 3) % 4], quad[i], quad[(i + 1) % 4]);
    if (angle < 40 || angle > 140) return false;
  }

  return true;
}

/**
 * Andrew's monotone chain 2D convex hull.
 */
function convexHull(points: Point[]): Point[] {
  if (points.length <= 3) return [...points];
  const sorted = [...points].sort((a, b) => (a.x === b.x ? a.y - b.y : a.x - b.x));

  const lower: Point[] = [];
  for (const p of sorted) {
    while (lower.length >= 2 && cross(lower[lower.length - 2], lower[lower.length - 1], p) <= 0) {
      lower.pop();
    }
    lower.push(p);
  }

  const upper: Point[] = [];
  for (let i = sorted.length - 1; i >= 0; i--) {
    const p = sorted[i];
    while (upper.length >= 2 && cross(upper[upper.length - 2], upper[upper.length - 1], p) <= 0) {
      upper.pop();
    }
    upper.push(p);
  }

  lower.pop();
  upper.pop();
  return lower.concat(upper);
}

/**
 * Reduces a convex hull down to at most `maxPoints` vertices while keeping shape.
 */
function simplifyHull(hull: Point[], maxPoints: number): Point[] {
  if (hull.length <= maxPoints) return hull;
  const pts = [...hull];
  while (pts.length > maxPoints) {
    // Drop the vertex whose removal loses the least triangle area.
    let minArea = Infinity;
    let removeIdx = 0;
    for (let i = 0; i < pts.length; i++) {
      const prev = pts[(i + pts.length - 1) % pts.length];
      const curr = pts[i];
      const next = pts[(i + 1) % pts.length];
      const triArea = Math.abs(cross(prev, curr, next)) * 0.5;
      if (triArea < minArea) {
        minArea = triArea;
        removeIdx = i;
      }
    }
    pts.splice(removeIdx, 1);
  }
  return pts;
}

/**
 * Finds the 4 vertices on a convex hull that form the maximum-area quadrilateral.
 */
function maxAreaQuadFromHull(hull: Point[]): Quad | null {
  const n = hull.length;
  if (n < 4) return null;
  if (n === 4) return orderQuadCorners(hull);

  const reduced = simplifyHull(hull, 24);
  const m = reduced.length;
  if (m < 4) return null;

  let bestArea = -1;
  let best: [Point, Point, Point, Point] | null = null;

  // For m <= 24, checking all C(m, 4) combinations is fast (~10k max) and exact.
  for (let a = 0; a < m - 3; a++) {
    const pa = reduced[a];
    for (let b = a + 1; b < m - 2; b++) {
      const pb = reduced[b];
      for (let c = b + 1; c < m - 1; c++) {
        const pc = reduced[c];
        const abcArea = Math.abs(cross(pa, pb, pc));
        for (let d = c + 1; d < m; d++) {
          const pd = reduced[d];
          const area = abcArea + Math.abs(cross(pa, pc, pd));
          if (area > bestArea) {
            bestArea = area;
            best = [pa, pb, pc, pd];
          }
        }
      }
    }
  }

  return best ? orderQuadCorners(best) : null;
}

function boxBlur3x3(src: Float32Array, dst: Float32Array, w: number, h: number): void {
  for (let y = 0; y < h; y++) {
    const y0 = y > 0 ? y - 1 : 0;
    const y2 = y < h - 1 ? y + 1 : h - 1;
    const r0 = y0 * w;
    const r1 = y * w;
    const r2 = y2 * w;
    for (let x = 0; x < w; x++) {
      const x0 = x > 0 ? x - 1 : 0;
      const x2 = x < w - 1 ? x + 1 : w - 1;
      dst[r1 + x] =
        (src[r0 + x0] + src[r0 + x] + src[r0 + x2] +
          src[r1 + x0] + src[r1 + x] + src[r1 + x2] +
          src[r2 + x0] + src[r2 + x] + src[r2 + x2]) / 9;
    }
  }
}

function otsuThreshold(hist: Uint32Array, total: number): number {
  if (total <= 0) return 0;
  let sumAll = 0;
  for (let i = 0; i < 256; i++) sumAll += i * hist[i];

  let sumB = 0;
  let wB = 0;
  let maxVar = -1;
  let best = 0;

  for (let t = 0; t < 256; t++) {
    wB += hist[t];
    if (wB === 0) continue;
    const wF = total - wB;
    if (wF === 0) break;
    sumB += t * hist[t];
    const mB = sumB / wB;
    const mF = (sumAll - sumB) / wF;
    const between = wB * wF * (mB - mF) * (mB - mF);
    if (between > maxVar) {
      maxVar = between;
      best = t;
    }
  }
  return best;
}

function quadFromPoints(points: Point[]): Quad | null {
  if (points.length < 16) return null;
  const stride = Math.max(1, Math.floor(points.length / 2000));
  const sampled = stride === 1 ? points : points.filter((_, idx) => idx % stride === 0);
  const hull = convexHull(sampled);
  return maxAreaQuadFromHull(hull);
}

/**
 * Scores a candidate quad by how strongly its 4 sides sit on Sobel image edges.
 */
function scoreQuadEdgeAlignment(quad: Quad, mag: Float32Array, w: number, h: number): number {
  const samplesPerEdge = 24;
  let total = 0;
  let count = 0;

  for (let e = 0; e < 4; e++) {
    const a = quad[e];
    const b = quad[(e + 1) % 4];
    for (let s = 0; s < samplesPerEdge; s++) {
      const t = (s + 0.5) / samplesPerEdge;
      const px = Math.round(a.x + (b.x - a.x) * t);
      const py = Math.round(a.y + (b.y - a.y) * t);
      let localMax = 0;
      for (let dy = -2; dy <= 2; dy++) {
        const yy = py + dy;
        if (yy < 0 || yy >= h) continue;
        const row = yy * w;
        for (let dx = -2; dx <= 2; dx++) {
          const xx = px + dx;
          if (xx < 0 || xx >= w) continue;
          const v = mag[row + xx];
          if (v > localMax) localMax = v;
        }
      }
      total += localMax;
      count++;
    }
  }

  return count > 0 ? total / count : 0;
}

/**
 * Candidate 1: largest border-contrasting foreground region (4-connected BFS).
 * Locks onto a bright or differently colored document even on heavily textured backgrounds.
 */
function findBorderContrastCandidate(
  rBlur: Float32Array,
  gBlur: Float32Array,
  bBlur: Float32Array,
  w: number,
  h: number
): Quad | null {
  const count = w * h;
  const ring = Math.max(2, Math.round(Math.min(w, h) * 0.06));
  let bgR = 0;
  let bgG = 0;
  let bgB = 0;
  let bgCount = 0;

  for (let y = 0; y < h; y++) {
    const onY = y < ring || y >= h - ring;
    for (let x = 0; x < w; x++) {
      if (!onY && x >= ring && x < w - ring) continue;
      const i = y * w + x;
      bgR += rBlur[i];
      bgG += gBlur[i];
      bgB += bBlur[i];
      bgCount++;
    }
  }

  if (bgCount === 0) return null;
  bgR /= bgCount;
  bgG /= bgCount;
  bgB /= bgCount;

  const diff = new Float32Array(count);
  const hist = new Uint32Array(256);
  for (let i = 0; i < count; i++) {
    const d = Math.hypot(rBlur[i] - bgR, gBlur[i] - bgG, bBlur[i] - bgB);
    diff[i] = d;
    const bin = Math.min(255, Math.round(d));
    hist[bin]++;
  }

  const threshold = Math.max(28, otsuThreshold(hist, count));
  const mask = new Uint8Array(count);
  for (let i = 0; i < count; i++) {
    if (diff[i] >= threshold) mask[i] = 1;
  }

  const visited = new Uint8Array(count);
  const queue = new Int32Array(count);
  const framePerimeter = Math.max(1, 2 * (w + h) - 4);
  const minArea = count * 0.08;
  const maxArea = count * 0.92;

  let bestArea = 0;
  let bestSeed = -1;

  for (let start = 0; start < count; start++) {
    if (!mask[start] || visited[start]) continue;
    let head = 0;
    let tail = 0;
    queue[tail++] = start;
    visited[start] = 1;
    let area = 0;
    let borderTouches = 0;

    while (head < tail) {
      const idx = queue[head++];
      area++;
      const x = idx % w;
      const y = (idx - x) / w;
      if (x === 0 || x === w - 1 || y === 0 || y === h - 1) borderTouches++;

      if (x > 0 && mask[idx - 1] && !visited[idx - 1]) {
        visited[idx - 1] = 1;
        queue[tail++] = idx - 1;
      }
      if (x < w - 1 && mask[idx + 1] && !visited[idx + 1]) {
        visited[idx + 1] = 1;
        queue[tail++] = idx + 1;
      }
      if (y > 0 && mask[idx - w] && !visited[idx - w]) {
        visited[idx - w] = 1;
        queue[tail++] = idx - w;
      }
      if (y < h - 1 && mask[idx + w] && !visited[idx + w]) {
        visited[idx + w] = 1;
        queue[tail++] = idx + w;
      }
    }

    if (area >= minArea && area <= maxArea && borderTouches < framePerimeter * 0.6 && area > bestArea) {
      bestArea = area;
      bestSeed = start;
    }
  }

  if (bestSeed < 0) return null;

  // Re-walk only the winning component to collect its boundary pixels cleanly.
  const compVisited = new Uint8Array(count);
  let head = 0;
  let tail = 0;
  queue[tail++] = bestSeed;
  compVisited[bestSeed] = 1;
  const boundary: Point[] = [];

  while (head < tail) {
    const idx = queue[head++];
    const x = idx % w;
    const y = (idx - x) / w;

    const isBoundary =
      x === 0 || x === w - 1 || y === 0 || y === h - 1 ||
      !mask[idx - 1] || !mask[idx + 1] || !mask[idx - w] || !mask[idx + w];
    if (isBoundary) boundary.push({ x, y });

    if (x > 0 && mask[idx - 1] && !compVisited[idx - 1]) {
      compVisited[idx - 1] = 1;
      queue[tail++] = idx - 1;
    }
    if (x < w - 1 && mask[idx + 1] && !compVisited[idx + 1]) {
      compVisited[idx + 1] = 1;
      queue[tail++] = idx + 1;
    }
    if (y > 0 && mask[idx - w] && !compVisited[idx - w]) {
      compVisited[idx - w] = 1;
      queue[tail++] = idx - w;
    }
    if (y < h - 1 && mask[idx + w] && !compVisited[idx + w]) {
      compVisited[idx + w] = 1;
      queue[tail++] = idx + w;
    }
  }

  return quadFromPoints(boundary);
}

/**
 * Candidate 2: largest strong-edge connected component after 1px dilation (8-connected BFS).
 * Fallback when document and background share a similar color.
 */
function findEdgeComponentCandidate(
  mag: Float32Array,
  threshold: number,
  w: number,
  h: number
): Quad | null {
  const count = w * h;
  const raw = new Uint8Array(count);
  for (let y = 2; y < h - 2; y++) {
    for (let x = 2; x < w - 2; x++) {
      const i = y * w + x;
      if (mag[i] >= threshold) raw[i] = 1;
    }
  }

  // Dilate by 1px (3×3) to bridge small gaps along a document border.
  const dilated = new Uint8Array(count);
  for (let y = 1; y < h - 1; y++) {
    for (let x = 1; x < w - 1; x++) {
      const i = y * w + x;
      if (raw[i]) {
        dilated[i - w - 1] = 1; dilated[i - w] = 1; dilated[i - w + 1] = 1;
        dilated[i - 1] = 1;     dilated[i] = 1;     dilated[i + 1] = 1;
        dilated[i + w - 1] = 1; dilated[i + w] = 1; dilated[i + w + 1] = 1;
      }
    }
  }

  const visited = new Uint8Array(count);
  const queue = new Int32Array(count);
  let bestBboxArea = 0;
  let bestSeed = -1;

  for (let start = 0; start < count; start++) {
    if (!dilated[start] || visited[start]) continue;
    let head = 0;
    let tail = 0;
    queue[tail++] = start;
    visited[start] = 1;
    let minX = w;
    let maxX = 0;
    let minY = h;
    let maxY = 0;

    while (head < tail) {
      const idx = queue[head++];
      const x = idx % w;
      const y = (idx - x) / w;
      if (x < minX) minX = x;
      if (x > maxX) maxX = x;
      if (y < minY) minY = y;
      if (y > maxY) maxY = y;

      for (let dy = -1; dy <= 1; dy++) {
        const ny = y + dy;
        if (ny < 0 || ny >= h) continue;
        const row = ny * w;
        for (let dx = -1; dx <= 1; dx++) {
          if (dx === 0 && dy === 0) continue;
          const nx = x + dx;
          if (nx < 0 || nx >= w) continue;
          const ni = row + nx;
          if (dilated[ni] && !visited[ni]) {
            visited[ni] = 1;
            queue[tail++] = ni;
          }
        }
      }
    }

    const bboxArea = (maxX - minX + 1) * (maxY - minY + 1);
    if (bboxArea > bestBboxArea && bboxArea >= count * 0.08) {
      bestBboxArea = bboxArea;
      bestSeed = start;
    }
  }

  if (bestSeed < 0) return null;

  const compVisited = new Uint8Array(count);
  let head = 0;
  let tail = 0;
  queue[tail++] = bestSeed;
  compVisited[bestSeed] = 1;
  const points: Point[] = [];

  while (head < tail) {
    const idx = queue[head++];
    const x = idx % w;
    const y = (idx - x) / w;
    points.push({ x, y });

    for (let dy = -1; dy <= 1; dy++) {
      const ny = y + dy;
      if (ny < 0 || ny >= h) continue;
      const row = ny * w;
      for (let dx = -1; dx <= 1; dx++) {
        if (dx === 0 && dy === 0) continue;
        const nx = x + dx;
        if (nx < 0 || nx >= w) continue;
        const ni = row + nx;
        if (dilated[ni] && !compVisited[ni]) {
          compVisited[ni] = 1;
          queue[tail++] = ni;
        }
      }
    }
  }

  return quadFromPoints(points);
}

/**
 * Detects a document's 4 corners from an ImageData frame.
 * Runs cleanly on small analysis frames (e.g. 240–400px wide) as well as full images.
 */
export function detectDocumentQuad(imageData: ImageData): { quad: Quad; detected: boolean } {
  const { width, height, data } = imageData;
  if (width < 16 || height < 16) {
    return { quad: defaultDocumentQuad(width, height), detected: false };
  }

  // Work at a compact internal resolution for speed and texture suppression.
  const maxWork = 240;
  const scale = Math.max(width, height) > maxWork ? maxWork / Math.max(width, height) : 1;
  const w = Math.max(16, Math.round(width * scale));
  const h = Math.max(16, Math.round(height * scale));
  const count = w * h;

  const rRaw = new Float32Array(count);
  const gRaw = new Float32Array(count);
  const bRaw = new Float32Array(count);
  for (let y = 0; y < h; y++) {
    const sy = Math.min(height - 1, Math.floor(y / scale));
    const rowOffset = sy * width;
    for (let x = 0; x < w; x++) {
      const sx = Math.min(width - 1, Math.floor(x / scale));
      const idx = (rowOffset + sx) * 4;
      const out = y * w + x;
      rRaw[out] = data[idx];
      gRaw[out] = data[idx + 1];
      bRaw[out] = data[idx + 2];
    }
  }

  // 2-pass 3×3 box blur on each RGB channel suppresses fine background texture.
  const tmp = new Float32Array(count);
  const rBlur = new Float32Array(count);
  const gBlur = new Float32Array(count);
  const bBlur = new Float32Array(count);
  boxBlur3x3(rRaw, tmp, w, h);
  boxBlur3x3(tmp, rBlur, w, h);
  boxBlur3x3(gRaw, tmp, w, h);
  boxBlur3x3(tmp, gBlur, w, h);
  boxBlur3x3(bRaw, tmp, w, h);
  boxBlur3x3(tmp, bBlur, w, h);

  const gray = new Float32Array(count);
  for (let i = 0; i < count; i++) {
    gray[i] = 0.299 * rBlur[i] + 0.587 * gBlur[i] + 0.114 * bBlur[i];
  }

  // Sobel gradient magnitude (ignore 2px outer border).
  const mag = new Float32Array(count);
  let sum = 0;
  let sumSq = 0;
  let samples = 0;
  for (let y = 2; y < h - 2; y++) {
    for (let x = 2; x < w - 2; x++) {
      const i = y * w + x;
      const gx =
        -gray[i - w - 1] +
        gray[i - w + 1] -
        2 * gray[i - 1] +
        2 * gray[i + 1] -
        gray[i + w - 1] +
        gray[i + w + 1];
      const gy =
        -gray[i - w - 1] -
        2 * gray[i - w] -
        gray[i - w + 1] +
        gray[i + w - 1] +
        2 * gray[i + w] +
        gray[i + w + 1];
      const g = Math.hypot(gx, gy);
      mag[i] = g;
      sum += g;
      sumSq += g * g;
      samples++;
    }
  }

  if (samples === 0) {
    return { quad: defaultDocumentQuad(width, height), detected: false };
  }

  const mean = sum / samples;
  const variance = Math.max(0, sumSq / samples - mean * mean);
  const stddev = Math.sqrt(variance);
  const edgeThreshold = Math.max(40, mean + 2.2 * stddev);

  const c1Raw = findBorderContrastCandidate(rBlur, gBlur, bBlur, w, h);
  const c1 = c1Raw && isValidDocumentQuad(c1Raw, w, h) ? c1Raw : null;

  const c2Raw = findEdgeComponentCandidate(mag, edgeThreshold, w, h);
  const c2 = c2Raw && isValidDocumentQuad(c2Raw, w, h) ? c2Raw : null;

  let workQuad: Quad | null = null;
  if (c1 && c2) {
    const score1 = scoreQuadEdgeAlignment(c1, mag, w, h);
    const score2 = scoreQuadEdgeAlignment(c2, mag, w, h);
    // Slight preference for the solid foreground region when alignment scores are close.
    workQuad = score1 * 1.1 >= score2 ? c1 : c2;
  } else {
    workQuad = c1 ?? c2;
  }

  if (!workQuad) {
    return { quad: defaultDocumentQuad(width, height), detected: false };
  }

  const quad: Quad = [
    { x: Math.round(workQuad[0].x / scale), y: Math.round(workQuad[0].y / scale) },
    { x: Math.round(workQuad[1].x / scale), y: Math.round(workQuad[1].y / scale) },
    { x: Math.round(workQuad[2].x / scale), y: Math.round(workQuad[2].y / scale) },
    { x: Math.round(workQuad[3].x / scale), y: Math.round(workQuad[3].y / scale) },
  ];

  // Clamp coordinates into image bounds.
  for (const pt of quad) {
    pt.x = Math.max(0, Math.min(width, pt.x));
    pt.y = Math.max(0, Math.min(height, pt.y));
  }

  if (!isValidDocumentQuad(quad, width, height)) {
    return { quad: defaultDocumentQuad(width, height), detected: false };
  }

  return { quad, detected: true };
}

/**
 * Solves an 8×8 linear system Ax = b via Gaussian elimination with partial pivoting.
 */
function solve8x8(matrix: number[][], rhs: number[]): number[] {
  const n = 8;
  const a = matrix.map((row, i) => [...row, rhs[i]]);

  for (let col = 0; col < n; col++) {
    let pivotRow = col;
    let pivotAbs = Math.abs(a[col][col]);
    for (let row = col + 1; row < n; row++) {
      const val = Math.abs(a[row][col]);
      if (val > pivotAbs) {
        pivotAbs = val;
        pivotRow = row;
      }
    }
    if (pivotAbs < 1e-12) {
      throw new Error('Degenerate quadrilateral: cannot compute homography.');
    }
    if (pivotRow !== col) {
      const tmp = a[col];
      a[col] = a[pivotRow];
      a[pivotRow] = tmp;
    }

    const pivot = a[col][col];
    for (let j = col; j <= n; j++) {
      a[col][j] /= pivot;
    }

    for (let row = 0; row < n; row++) {
      if (row === col) continue;
      const factor = a[row][col];
      if (factor === 0) continue;
      for (let j = col; j <= n; j++) {
        a[row][j] -= factor * a[col][j];
      }
    }
  }

  return a.map((row) => row[n]);
}

/**
 * Computes the 3×3 homography matrix (row-major length 9) mapping `src` quad → `dst` quad.
 */
export function computeHomography(src: Quad, dst: Quad): number[] {
  const a: number[][] = [];
  const b: number[] = [];

  for (let i = 0; i < 4; i++) {
    const { x, y } = src[i];
    const { x: u, y: v } = dst[i];
    a.push([x, y, 1, 0, 0, 0, -u * x, -u * y]);
    b.push(u);
    a.push([0, 0, 0, x, y, 1, -v * x, -v * y]);
    b.push(v);
  }

  const h = solve8x8(a, b);
  return [...h, 1];
}

/**
 * Applies a scan filter in-place to RGBA pixel data.
 */
export function applyScanFilter(data: Uint8ClampedArray, filter: ScanFilter): void {
  if (filter === 'original') return;

  const pixelCount = data.length / 4;
  if (pixelCount === 0) return;

  // Build luminance histogram to find adaptive black/white points.
  const hist = new Uint32Array(256);
  for (let i = 0; i < data.length; i += 4) {
    const lum = Math.round(0.299 * data[i] + 0.587 * data[i + 1] + 0.114 * data[i + 2]);
    hist[lum]++;
  }

  const findPercentile = (fraction: number): number => {
    const target = pixelCount * fraction;
    let acc = 0;
    for (let v = 0; v < 256; v++) {
      acc += hist[v];
      if (acc >= target) return v;
    }
    return 255;
  };

  if (filter === 'grayscale') {
    const low = findPercentile(0.02);
    const high = Math.max(low + 20, findPercentile(0.95));
    const span = high - low;
    for (let i = 0; i < data.length; i += 4) {
      const lum = 0.299 * data[i] + 0.587 * data[i + 1] + 0.114 * data[i + 2];
      const out = Math.max(0, Math.min(255, Math.round(((lum - low) / span) * 255)));
      data[i] = out;
      data[i + 1] = out;
      data[i + 2] = out;
    }
    return;
  }

  if (filter === 'bw') {
    const low = findPercentile(0.05);
    const high = findPercentile(0.82);
    const threshold = Math.max(60, Math.min(210, Math.round(low * 0.35 + high * 0.65)));
    for (let i = 0; i < data.length; i += 4) {
      const lum = 0.299 * data[i] + 0.587 * data[i + 1] + 0.114 * data[i + 2];
      const out = lum >= threshold ? 255 : 18;
      data[i] = out;
      data[i + 1] = out;
      data[i + 2] = out;
    }
    return;
  }

  // 'document': stretch paper white-point upward and boost contrast while keeping ink colors.
  const low = findPercentile(0.02);
  const high = Math.max(low + 32, findPercentile(0.88));
  const span = high - low;
  for (let i = 0; i < data.length; i += 4) {
    let r = ((data[i] - low) / span) * 255;
    let g = ((data[i + 1] - low) / span) * 255;
    let b = ((data[i + 2] - low) / span) * 255;

    // Gentle S-curve contrast boost around midtones.
    r = r > 228 ? 255 : r;
    g = g > 228 ? 255 : g;
    b = b > 228 ? 255 : b;

    const avg = (r + g + b) / 3;
    const sat = 1.12;
    data[i] = Math.max(0, Math.min(255, Math.round(avg + (r - avg) * sat)));
    data[i + 1] = Math.max(0, Math.min(255, Math.round(avg + (g - avg) * sat)));
    data[i + 2] = Math.max(0, Math.min(255, Math.round(avg + (b - avg) * sat)));
  }
}

/**
 * Perspective-warps `source` using `quad` into a flat rectangle and applies `filter`.
 */
export function warpDocument(
  source: HTMLCanvasElement | HTMLImageElement | ImageBitmap,
  srcWidth: number,
  srcHeight: number,
  quad: Quad,
  filter: ScanFilter,
  maxDimension: number = DEFAULT_SCAN_MAX_DIMENSION
): HTMLCanvasElement {
  const ordered = orderQuadCorners(quad);
  const [tl, tr, br, bl] = ordered;

  // Read source pixels via an offscreen canvas (capped only if extraordinarily large).
  const srcScale = Math.max(srcWidth, srcHeight) > maxDimension ? maxDimension / Math.max(srcWidth, srcHeight) : 1;
  const sw = Math.max(1, Math.round(srcWidth * srcScale));
  const sh = Math.max(1, Math.round(srcHeight * srcScale));

  const srcCanvas = document.createElement('canvas');
  srcCanvas.width = sw;
  srcCanvas.height = sh;
  const srcCtx = srcCanvas.getContext('2d');
  if (!srcCtx) {
    throw new Error('Could not initialize canvas context for document scanning.');
  }
  srcCtx.drawImage(source, 0, 0, sw, sh);
  const srcImage = srcCtx.getImageData(0, 0, sw, sh);
  const srcData = srcImage.data;

  const scaledQuad: Quad = [
    { x: tl.x * srcScale, y: tl.y * srcScale },
    { x: tr.x * srcScale, y: tr.y * srcScale },
    { x: br.x * srcScale, y: br.y * srcScale },
    { x: bl.x * srcScale, y: bl.y * srcScale },
  ];

  // Compute flat output dimensions from the longest opposite edges.
  let outW = Math.max(1, Math.round(Math.max(dist(tl, tr), dist(bl, br))));
  let outH = Math.max(1, Math.round(Math.max(dist(tl, bl), dist(tr, br))));
  if (Math.max(outW, outH) > maxDimension) {
    const outScale = maxDimension / Math.max(outW, outH);
    outW = Math.max(1, Math.round(outW * outScale));
    outH = Math.max(1, Math.round(outH * outScale));
  }

  const outCanvas = document.createElement('canvas');
  outCanvas.width = outW;
  outCanvas.height = outH;
  const outCtx = outCanvas.getContext('2d');
  if (!outCtx) {
    throw new Error('Could not initialize output canvas for document scanning.');
  }

  const dstRect: Quad = [
    { x: 0, y: 0 },
    { x: outW - 1, y: 0 },
    { x: outW - 1, y: outH - 1 },
    { x: 0, y: outH - 1 },
  ];

  // Inverse homography maps destination pixel (x, y) → source pixel (sx, sy).
  const H = computeHomography(dstRect, scaledQuad);
  const [h0, h1, h2, h3, h4, h5, h6, h7, h8] = H;

  const outImage = outCtx.createImageData(outW, outH);
  const outData = outImage.data;

  for (let y = 0; y < outH; y++) {
    const rowBase = y * outW * 4;
    for (let x = 0; x < outW; x++) {
      const denom = h6 * x + h7 * y + h8;
      const sx = (h0 * x + h1 * y + h2) / denom;
      const sy = (h3 * x + h4 * y + h5) / denom;

      const x0 = Math.max(0, Math.min(sw - 1, Math.floor(sx)));
      const y0 = Math.max(0, Math.min(sh - 1, Math.floor(sy)));
      const x1 = Math.min(sw - 1, x0 + 1);
      const y1 = Math.min(sh - 1, y0 + 1);

      const fx = Math.max(0, Math.min(1, sx - x0));
      const fy = Math.max(0, Math.min(1, sy - y0));
      const w00 = (1 - fx) * (1 - fy);
      const w10 = fx * (1 - fy);
      const w01 = (1 - fx) * fy;
      const w11 = fx * fy;

      const i00 = (y0 * sw + x0) * 4;
      const i10 = (y0 * sw + x1) * 4;
      const i01 = (y1 * sw + x0) * 4;
      const i11 = (y1 * sw + x1) * 4;

      const dstIdx = rowBase + x * 4;
      outData[dstIdx] = Math.round(srcData[i00] * w00 + srcData[i10] * w10 + srcData[i01] * w01 + srcData[i11] * w11);
      outData[dstIdx + 1] = Math.round(
        srcData[i00 + 1] * w00 + srcData[i10 + 1] * w10 + srcData[i01 + 1] * w01 + srcData[i11 + 1] * w11
      );
      outData[dstIdx + 2] = Math.round(
        srcData[i00 + 2] * w00 + srcData[i10 + 2] * w10 + srcData[i01 + 2] * w01 + srcData[i11 + 2] * w11
      );
      outData[dstIdx + 3] = 255;
    }
  }

  applyScanFilter(outData, filter);
  outCtx.putImageData(outImage, 0, 0);
  return outCanvas;
}

/**
 * Exports a canvas to a File object.
 */
export function canvasToImageFile(
  canvas: HTMLCanvasElement,
  baseName: string = 'scanned-document',
  mimeType: 'image/jpeg' | 'image/png' = 'image/jpeg',
  quality: number = 0.92
): Promise<File> {
  return new Promise((resolve, reject) => {
    canvas.toBlob(
      (blob) => {
        if (!blob) {
          reject(new Error('Could not export the scanned image.'));
          return;
        }
        const finalType = blob.type || mimeType;
        const ext = finalType === 'image/png' ? '.png' : '.jpg';
        const cleanBase = baseName.replace(/\.[a-z0-9]+$/i, '').replace(/[^\w.-]+/g, '-') || 'scanned-document';
        resolve(new File([blob], `${cleanBase}${ext}`, { type: finalType }));
      },
      mimeType,
      quality
    );
  });
}
