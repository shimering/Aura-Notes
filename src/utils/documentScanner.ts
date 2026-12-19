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
  if (area < frameArea * 0.12 || area > frameArea * 0.98) return false;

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
    if (angle < 35 || angle > 145) return false;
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

/**
 * Detects a document's 4 corners from an ImageData frame.
 * Runs cleanly on small analysis frames (e.g. 240–400px wide) as well as full images.
 */
export function detectDocumentQuad(imageData: ImageData): { quad: Quad; detected: boolean } {
  const { width, height, data } = imageData;
  if (width < 16 || height < 16) {
    return { quad: defaultDocumentQuad(width, height), detected: false };
  }

  // Work at a reasonable internal resolution for speed and noise suppression.
  const maxWork = 320;
  const scale = Math.max(width, height) > maxWork ? maxWork / Math.max(width, height) : 1;
  const w = Math.max(16, Math.round(width * scale));
  const h = Math.max(16, Math.round(height * scale));
  const count = w * h;

  const gray = new Float32Array(count);
  for (let y = 0; y < h; y++) {
    const sy = Math.min(height - 1, Math.floor(y / scale));
    const rowOffset = sy * width;
    for (let x = 0; x < w; x++) {
      const sx = Math.min(width - 1, Math.floor(x / scale));
      const idx = (rowOffset + sx) * 4;
      gray[y * w + x] = 0.299 * data[idx] + 0.587 * data[idx + 1] + 0.114 * data[idx + 2];
    }
  }

  // 3×3 box blur to suppress paper texture and camera grain.
  const blurred = new Float32Array(count);
  for (let y = 1; y < h - 1; y++) {
    for (let x = 1; x < w - 1; x++) {
      const i = y * w + x;
      blurred[i] =
        (gray[i - w - 1] +
          gray[i - w] +
          gray[i - w + 1] +
          gray[i - 1] +
          gray[i] +
          gray[i + 1] +
          gray[i + w - 1] +
          gray[i + w] +
          gray[i + w + 1]) /
        9;
    }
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
        -blurred[i - w - 1] +
        blurred[i - w + 1] -
        2 * blurred[i - 1] +
        2 * blurred[i + 1] -
        blurred[i + w - 1] +
        blurred[i + w + 1];
      const gy =
        -blurred[i - w - 1] -
        2 * blurred[i - w] -
        blurred[i - w + 1] +
        blurred[i + w - 1] +
        2 * blurred[i + w] +
        blurred[i + w + 1];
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
  const threshold = Math.max(35, mean + 2 * stddev);

  const edgePoints: Point[] = [];
  for (let y = 2; y < h - 2; y++) {
    for (let x = 2; x < w - 2; x++) {
      if (mag[y * w + x] >= threshold) {
        edgePoints.push({ x, y });
      }
    }
  }

  if (edgePoints.length < 16) {
    return { quad: defaultDocumentQuad(width, height), detected: false };
  }

  // Subsample evenly if there are very many edge points to keep hull computation instant.
  const stride = Math.max(1, Math.floor(edgePoints.length / 2000));
  const sampled = stride === 1 ? edgePoints : edgePoints.filter((_, idx) => idx % stride === 0);

  const hull = convexHull(sampled);
  const workQuad = maxAreaQuadFromHull(hull);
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
