// @vitest-environment jsdom
import { describe, expect, it, vi, afterEach } from 'vitest';
import {
  chooseOutputType,
  compressImageFile,
  fitDimensions,
} from './imageCompression';

describe('imageCompression', () => {
  afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  describe('fitDimensions', () => {
    it('does not upscale images already within maxDimension', () => {
      expect(fitDimensions(800, 600, 4096)).toEqual({ width: 800, height: 600, resized: false });
      expect(fitDimensions(4096, 2048, 4096)).toEqual({ width: 4096, height: 2048, resized: false });
    });

    it('scales landscape and portrait images preserving aspect ratio', () => {
      expect(fitDimensions(8192, 4096, 4096)).toEqual({ width: 4096, height: 2048, resized: true });
      expect(fitDimensions(1500, 3000, 1500)).toEqual({ width: 750, height: 1500, resized: true });
    });
  });

  describe('chooseOutputType', () => {
    it('uses webp for formats that may carry alpha', () => {
      expect(chooseOutputType('image/png')).toBe('image/webp');
      expect(chooseOutputType('image/webp')).toBe('image/webp');
      expect(chooseOutputType('image/avif')).toBe('image/webp');
    });

    it('uses jpeg for opaque formats', () => {
      expect(chooseOutputType('image/jpeg')).toBe('image/jpeg');
      expect(chooseOutputType('image/bmp')).toBe('image/jpeg');
    });
  });

  describe('compressImageFile', () => {
    it('leaves animated GIFs untouched', async () => {
      const gif = new File([new Uint8Array(2 * 1024 * 1024)], 'anim.gif', { type: 'image/gif' });
      const result = await compressImageFile(gif, { targetBytes: 500 * 1024 });
      expect(result).toBe(gif);
    });

    it('leaves high-resolution images already under maxBytes untouched', async () => {
      const photo = new File([new Uint8Array(8 * 1024 * 1024)], 'detail.png', { type: 'image/png' });
      const result = await compressImageFile(photo, { maxBytes: 25 * 1024 * 1024 });
      expect(result).toBe(photo);
    });

    it('compresses photos exceeding maxBytes and caps dimensions at 4096px', async () => {
      const close = vi.fn();
      vi.stubGlobal('createImageBitmap', vi.fn(async () => ({ width: 8000, height: 6000, close })));

      const drawImage = vi.fn();
      const clearRect = vi.fn();
      const toBlob = vi.fn((cb: BlobCallback, mimeType?: string) => {
        cb(new Blob([new Uint8Array(3 * 1024 * 1024)], { type: mimeType || 'image/jpeg' }));
      });
      const fakeCanvas = {
        width: 0,
        height: 0,
        getContext: vi.fn(() => ({ drawImage, clearRect })),
        toBlob,
      };
      const origCreateElement = document.createElement.bind(document);
      vi.spyOn(document, 'createElement').mockImplementation(((tag: string) => {
        if (tag === 'canvas') return fakeCanvas as unknown as HTMLCanvasElement;
        return origCreateElement(tag);
      }) as typeof document.createElement);

      const bigPhoto = new File([new Uint8Array(6 * 1024 * 1024)], 'IMG_1234.JPG', { type: 'image/jpeg' });
      const result = await compressImageFile(bigPhoto, {
        maxBytes: 4 * 1024 * 1024,
      });

      expect(result).not.toBe(bigPhoto);
      expect(result.name).toBe('IMG_1234.jpg');
      expect(result.type).toBe('image/jpeg');
      expect(result.size).toBe(3 * 1024 * 1024);
      expect(fakeCanvas.width).toBe(4096);
      expect(fakeCanvas.height).toBe(3072);
      expect(close).toHaveBeenCalledTimes(1);
    });

    it('returns the original file if compression produces a larger result', async () => {
      const close = vi.fn();
      vi.stubGlobal('createImageBitmap', vi.fn(async () => ({ width: 2000, height: 1500, close })));

      const fakeCanvas = {
        width: 0,
        height: 0,
        getContext: vi.fn(() => ({ drawImage: vi.fn(), clearRect: vi.fn() })),
        toBlob: vi.fn((cb: BlobCallback, mimeType?: string) => {
          cb(new Blob([new Uint8Array(5 * 1024 * 1024)], { type: mimeType || 'image/webp' }));
        }),
      };
      const origCreateElement = document.createElement.bind(document);
      vi.spyOn(document, 'createElement').mockImplementation(((tag: string) => {
        if (tag === 'canvas') return fakeCanvas as unknown as HTMLCanvasElement;
        return origCreateElement(tag);
      }) as typeof document.createElement);

      const original = new File([new Uint8Array(2 * 1024 * 1024)], 'chart.png', { type: 'image/png' });
      const result = await compressImageFile(original, { targetBytes: 1.5 * 1024 * 1024 });
      expect(result).toBe(original);
      expect(close).toHaveBeenCalledTimes(1);
    });
  });
});
