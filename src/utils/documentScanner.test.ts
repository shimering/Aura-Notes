import { describe, expect, it } from 'vitest';
import {
  applyScanFilter,
  computeHomography,
  defaultDocumentQuad,
  detectDocumentQuad,
  orderQuadCorners,
  type Quad,
} from './documentScanner';

function makeImageData(
  width: number,
  height: number,
  fill: (x: number, y: number) => [number, number, number]
): ImageData {
  const data = new Uint8ClampedArray(width * height * 4);
  for (let y = 0; y < height; y++) {
    for (let x = 0; x < width; x++) {
      const [r, g, b] = fill(x, y);
      const i = (y * width + x) * 4;
      data[i] = r;
      data[i + 1] = g;
      data[i + 2] = b;
      data[i + 3] = 255;
    }
  }
  return { width, height, data, colorSpace: 'srgb' } as ImageData;
}

describe('documentScanner', () => {
  describe('orderQuadCorners', () => {
    it('orders shuffled corners into [TL, TR, BR, BL]', () => {
      const shuffled = [
        { x: 200, y: 300 },
        { x: 10, y: 20 },
        { x: 15, y: 290 },
        { x: 210, y: 15 },
      ];
      expect(orderQuadCorners(shuffled)).toEqual([
        { x: 10, y: 20 },
        { x: 210, y: 15 },
        { x: 200, y: 300 },
        { x: 15, y: 290 },
      ]);
    });
  });

  describe('computeHomography', () => {
    it('maps all 4 source corners onto the destination corners', () => {
      const src: Quad = [
        { x: 0, y: 0 },
        { x: 100, y: 0 },
        { x: 100, y: 150 },
        { x: 0, y: 150 },
      ];
      const dst: Quad = [
        { x: 18, y: 24 },
        { x: 210, y: 10 },
        { x: 230, y: 290 },
        { x: 12, y: 270 },
      ];
      const H = computeHomography(src, dst);
      for (let i = 0; i < 4; i++) {
        const { x, y } = src[i];
        const denom = H[6] * x + H[7] * y + H[8];
        const u = (H[0] * x + H[1] * y + H[2]) / denom;
        const v = (H[3] * x + H[4] * y + H[5]) / denom;
        expect(u).toBeCloseTo(dst[i].x, 4);
        expect(v).toBeCloseTo(dst[i].y, 4);
      }
    });
  });

  describe('detectDocumentQuad', () => {
    it('detects a bright rectangular document on a dark background', () => {
      const width = 200;
      const height = 240;
      const left = 35;
      const right = 165;
      const top = 40;
      const bottom = 200;

      const image = makeImageData(width, height, (x, y) => {
        const inside = x >= left && x <= right && y >= top && y <= bottom;
        return inside ? [245, 245, 240] : [25, 28, 34];
      });

      const result = detectDocumentQuad(image);
      expect(result.detected).toBe(true);

      const [tl, tr, br, bl] = result.quad;
      expect(Math.abs(tl.x - left)).toBeLessThanOrEqual(5);
      expect(Math.abs(tl.y - top)).toBeLessThanOrEqual(5);
      expect(Math.abs(tr.x - right)).toBeLessThanOrEqual(5);
      expect(Math.abs(tr.y - top)).toBeLessThanOrEqual(5);
      expect(Math.abs(br.x - right)).toBeLessThanOrEqual(5);
      expect(Math.abs(br.y - bottom)).toBeLessThanOrEqual(5);
      expect(Math.abs(bl.x - left)).toBeLessThanOrEqual(5);
      expect(Math.abs(bl.y - bottom)).toBeLessThanOrEqual(5);
    });

    it('locks onto a white document over a textured background with stray lines', () => {
      const width = 240;
      const height = 180;
      const left = 68;
      const right = 166;
      const top = 74;
      const bottom = 140;

      const image = makeImageData(width, height, (x, y) => {
        if (x >= left && x <= right && y >= top && y <= bottom) {
          return [244, 240, 242];
        }
        // Stray dark/red vertical line near the right edge of the frame (like a bag zip)
        if (x >= 202 && x <= 205 && y >= 25 && y <= 165) {
          return [165, 35, 65];
        }
        // High-contrast ribbed teal background texture
        const rib = (x % 4 === 0 ? 18 : -14) + (y % 6 === 0 ? 10 : -8);
        return [128 + rib, 156 + rib, 152 + rib];
      });

      const result = detectDocumentQuad(image);
      expect(result.detected).toBe(true);

      const [tl, tr, br, bl] = result.quad;
      expect(Math.abs(tl.x - left)).toBeLessThanOrEqual(8);
      expect(Math.abs(tl.y - top)).toBeLessThanOrEqual(8);
      expect(Math.abs(tr.x - right)).toBeLessThanOrEqual(8);
      expect(Math.abs(tr.y - top)).toBeLessThanOrEqual(8);
      expect(Math.abs(br.x - right)).toBeLessThanOrEqual(8);
      expect(Math.abs(br.y - bottom)).toBeLessThanOrEqual(8);
      expect(Math.abs(bl.x - left)).toBeLessThanOrEqual(8);
      expect(Math.abs(bl.y - bottom)).toBeLessThanOrEqual(8);
    });

    it('falls back to the inset default quad on a blank uniform image', () => {
      const image = makeImageData(200, 200, () => [240, 240, 240]);
      const result = detectDocumentQuad(image);
      expect(result.detected).toBe(false);
      expect(result.quad).toEqual(defaultDocumentQuad(200, 200));
    });
  });

  describe('applyScanFilter', () => {
    const samplePixels = () =>
      new Uint8ClampedArray([
        // dark ink pixel
        25, 30, 50, 255,
        // mid gray pixel
        120, 125, 130, 255,
        // colored highlight
        220, 60, 40, 255,
        // dim paper background (repeated to set white point)
        205, 205, 200, 255,
        210, 210, 205, 255,
        212, 210, 206, 255,
        215, 215, 210, 255,
        218, 218, 214, 255,
      ]);

    it('leaves pixels unchanged for original', () => {
      const pixels = samplePixels();
      const copy = new Uint8ClampedArray(pixels);
      applyScanFilter(pixels, 'original');
      expect(Array.from(pixels)).toEqual(Array.from(copy));
    });

    it('lifts dim paper tones toward white for document filter', () => {
      const pixels = samplePixels();
      applyScanFilter(pixels, 'document');
      // Last pixel (dim paper) should become pure white.
      const i = pixels.length - 4;
      expect(pixels[i]).toBe(255);
      expect(pixels[i + 1]).toBe(255);
      expect(pixels[i + 2]).toBe(255);
      // Colored pixel should stay noticeably red.
      expect(pixels[8]).toBeGreaterThan(pixels[9] + 80);
    });

    it('produces neutral RGB channels for grayscale', () => {
      const pixels = samplePixels();
      applyScanFilter(pixels, 'grayscale');
      for (let i = 0; i < pixels.length; i += 4) {
        expect(pixels[i]).toBe(pixels[i + 1]);
        expect(pixels[i + 1]).toBe(pixels[i + 2]);
      }
    });

    it('produces crisp two-tone output for bw', () => {
      const pixels = samplePixels();
      applyScanFilter(pixels, 'bw');
      for (let i = 0; i < pixels.length; i += 4) {
        expect([18, 255]).toContain(pixels[i]);
        expect(pixels[i]).toBe(pixels[i + 1]);
        expect(pixels[i + 1]).toBe(pixels[i + 2]);
      }
    });
  });
});
