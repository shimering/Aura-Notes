// @vitest-environment jsdom
import { describe, expect, it, vi, afterEach } from 'vitest';
import { dataUrlToFile, shareImageFile } from './imageExport';

describe('imageExport', () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  describe('dataUrlToFile', () => {
    it('decodes base64 PNG and JPEG data URLs with matching extensions', () => {
      const pngDataUrl = 'data:image/png;base64,iVBORw0KGgo=';
      const pngFile = dataUrlToFile(pngDataUrl, 'Whiteboard.PNG');
      expect(pngFile.name).toBe('Whiteboard.png');
      expect(pngFile.type).toBe('image/png');
      expect(pngFile.size).toBeGreaterThan(0);

      const jpgDataUrl = 'data:image/jpeg;base64,/9j/4AAQ';
      const jpgFile = dataUrlToFile(jpgDataUrl, 'Receipt scan!');
      expect(jpgFile.name).toBe('Receipt-scan.jpg');
      expect(jpgFile.type).toBe('image/jpeg');
      expect(jpgFile.size).toBeGreaterThan(0);
    });
  });

  describe('shareImageFile', () => {
    it('uses navigator.share when supported for files', async () => {
      const share = vi.fn().mockResolvedValue(undefined);
      const canShare = vi.fn().mockReturnValue(true);
      Object.defineProperty(navigator, 'share', { value: share, configurable: true });
      Object.defineProperty(navigator, 'canShare', { value: canShare, configurable: true });

      const file = new File([new Uint8Array([1, 2, 3])], 'scan.jpg', { type: 'image/jpeg' });
      const result = await shareImageFile(file, 'Scanned document');

      expect(result).toBe('shared');
      expect(canShare).toHaveBeenCalledWith({ files: [file] });
      expect(share).toHaveBeenCalledWith({ files: [file], title: 'Scanned document' });
    });

    it('returns cancelled when the user dismisses the share sheet', async () => {
      const abortErr = new DOMException('Share cancelled', 'AbortError');
      const share = vi.fn().mockRejectedValue(abortErr);
      const canShare = vi.fn().mockReturnValue(true);
      Object.defineProperty(navigator, 'share', { value: share, configurable: true });
      Object.defineProperty(navigator, 'canShare', { value: canShare, configurable: true });

      const file = new File([new Uint8Array([1, 2, 3])], 'scan.jpg', { type: 'image/jpeg' });
      const result = await shareImageFile(file, 'Scanned document');

      expect(result).toBe('cancelled');
    });

    it('falls back to downloading when Web Share is unavailable', async () => {
      Object.defineProperty(navigator, 'share', { value: undefined, configurable: true });
      Object.defineProperty(navigator, 'canShare', { value: undefined, configurable: true });

      const createObjectURL = vi.fn(() => 'blob:mock-url');
      const revokeObjectURL = vi.fn();
      Object.defineProperty(URL, 'createObjectURL', { value: createObjectURL, configurable: true });
      Object.defineProperty(URL, 'revokeObjectURL', { value: revokeObjectURL, configurable: true });

      const clickSpy = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => undefined);

      const file = new File([new Uint8Array([1, 2, 3])], 'scan.jpg', { type: 'image/jpeg' });
      const result = await shareImageFile(file, 'Scanned document');

      expect(result).toBe('downloaded');
      expect(createObjectURL).toHaveBeenCalledWith(file);
      expect(clickSpy).toHaveBeenCalledTimes(1);
    });
  });
});
