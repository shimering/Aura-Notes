/**
 * Client-side image compression used before embedding pictures into notes.
 *
 * Pictures are stored as base64 data URLs inside note JSON, so compressing
 * oversized photos keeps notes fast, well under the per-note sync limit, and
 * allows users to drop large phone photos without hitting size errors.
 */

export const DEFAULT_MAX_DIMENSION = 4096;
export const DEFAULT_TARGET_BYTES = 25 * 1024 * 1024;
const MIN_COMPRESS_BYTES = 256 * 1024;
const QUALITY_STEPS = [0.95, 0.9, 0.85, 0.78, 0.7] as const;

const COMPRESSIBLE_TYPE = /^image\/(?:png|jpeg|webp|avif|bmp)$/i;

export interface ImageCompressionOptions {
  /** Maximum width or height in pixels; aspect ratio is always preserved. */
  maxDimension?: number;
  /** Target maximum file size in bytes (best effort). */
  targetBytes?: number;
  /** If true, compress even when the file is already below targetBytes (above MIN_COMPRESS_BYTES). */
  maxBytes?: number;
}

/**
 * Returns the scaled width/height fitting within `maxDimension`, never upscaling.
 */
export function fitDimensions(
  width: number,
  height: number,
  maxDimension: number = DEFAULT_MAX_DIMENSION
): { width: number; height: number; resized: boolean } {
  const w = Math.max(1, Math.round(width));
  const h = Math.max(1, Math.round(height));
  const limit = Math.max(1, Math.round(maxDimension));
  const longest = Math.max(w, h);
  if (longest <= limit) {
    return { width: w, height: h, resized: false };
  }
  const scale = limit / longest;
  return {
    width: Math.max(1, Math.round(w * scale)),
    height: Math.max(1, Math.round(h * scale)),
    resized: true,
  };
}

/**
 * Picks the preferred output MIME type for a compressible raster image.
 * - PNG / WebP / AVIF -> WebP (preserves transparency and compresses well)
 * - JPEG / BMP -> JPEG (universally supported and compact for photos)
 */
export function chooseOutputType(inputType: string): 'image/webp' | 'image/jpeg' {
  if (/^image\/(?:png|webp|avif)$/i.test(inputType)) return 'image/webp';
  return 'image/jpeg';
}

function replaceExtension(filename: string, mimeType: string): string {
  const ext = mimeType === 'image/webp' ? '.webp' : mimeType === 'image/jpeg' ? '.jpg' : '';
  if (!ext) return filename;
  if (/\.[a-z0-9]+$/i.test(filename)) {
    return filename.replace(/\.[a-z0-9]+$/i, ext);
  }
  return `${filename}${ext}`;
}

interface DecodedImage {
  width: number;
  height: number;
  draw: (ctx: CanvasRenderingContext2D, width: number, height: number) => void;
  close: () => void;
}

async function decodeImage(file: File): Promise<DecodedImage> {
  if (typeof createImageBitmap === 'function') {
    try {
      const bitmap = await createImageBitmap(file);
      return {
        width: bitmap.width,
        height: bitmap.height,
        draw: (ctx, width, height) => ctx.drawImage(bitmap, 0, 0, width, height),
        close: () => bitmap.close(),
      };
    } catch {
      // Fall through to HTMLImageElement decoding.
    }
  }

  const url = URL.createObjectURL(file);
  try {
    const img = new Image();
    img.decoding = 'async';
    await new Promise<void>((resolve, reject) => {
      img.onload = () => resolve();
      img.onerror = () => reject(new Error('Could not decode image.'));
      img.src = url;
    });
    return {
      width: img.naturalWidth || img.width,
      height: img.naturalHeight || img.height,
      draw: (ctx, width, height) => ctx.drawImage(img, 0, 0, width, height),
      close: () => URL.revokeObjectURL(url),
    };
  } catch (err) {
    URL.revokeObjectURL(url);
    throw err;
  }
}

function encodeCanvas(
  canvas: HTMLCanvasElement,
  mimeType: string,
  quality: number
): Promise<Blob | null> {
  return new Promise((resolve) => {
    canvas.toBlob((blob) => resolve(blob), mimeType, quality);
  });
}

/**
 * Compresses an image File client-side before insertion.
 *
 * - Leaves animated GIFs and non-raster types untouched.
 * - Leaves images already at or below `targetBytes` / `maxBytes` untouched so
 *   high-resolution photos stay at 100% original detail when zooming in.
 * - Only when a file exceeds the limit, scales down oversized dimensions
 *   (default max 4096px) and steps quality down gently until it fits.
 * - Always returns the original File if encoding fails or produces a larger file.
 */
export async function compressImageFile(
  file: File,
  options: ImageCompressionOptions = {}
): Promise<File> {
  if (!file.size || !COMPRESSIBLE_TYPE.test(file.type)) return file;

  const maxDimension = options.maxDimension ?? DEFAULT_MAX_DIMENSION;
  const maxBytes = options.maxBytes ?? Infinity;
  const targetBytes = options.targetBytes ?? (Number.isFinite(maxBytes) ? maxBytes : DEFAULT_TARGET_BYTES);

  if (file.size <= Math.min(targetBytes, maxBytes) || file.size <= MIN_COMPRESS_BYTES) {
    return file;
  }
  if (typeof document === 'undefined') return file;

  let decoded: DecodedImage | null = null;
  try {
    decoded = await decodeImage(file);
    if (!decoded.width || !decoded.height) return file;

    const outputType = chooseOutputType(file.type);
    let { width, height } = fitDimensions(decoded.width, decoded.height, maxDimension);

    const canvas = document.createElement('canvas');
    const ctx = canvas.getContext('2d');
    if (!ctx) return file;

    let bestBlob: Blob | null = null;

    // Try progressively lower quality, and if still over maxBytes, scale down further once.
    const dimensionScales = [1, 0.75, 0.5];
    for (const scale of dimensionScales) {
      const w = Math.max(1, Math.round(width * scale));
      const h = Math.max(1, Math.round(height * scale));
      canvas.width = w;
      canvas.height = h;
      ctx.clearRect(0, 0, w, h);
      decoded.draw(ctx, w, h);

      for (const quality of QUALITY_STEPS) {
        const blob = await encodeCanvas(canvas, outputType, quality);
        if (!blob) continue;

        if (!bestBlob || blob.size < bestBlob.size) {
          bestBlob = blob;
        }
        if (blob.size <= targetBytes && blob.size <= maxBytes) {
          return bestBlob.size < file.size
            ? new File([bestBlob], replaceExtension(file.name, bestBlob.type || outputType), {
                type: bestBlob.type || outputType,
                lastModified: file.lastModified,
              })
            : file;
        }
      }

      // If we're already under maxBytes, don't sacrifice more resolution.
      if (bestBlob && bestBlob.size <= maxBytes && bestBlob.size < file.size) {
        break;
      }
    }

    if (bestBlob && bestBlob.size < file.size) {
      const finalType = bestBlob.type || outputType;
      return new File([bestBlob], replaceExtension(file.name, finalType), {
        type: finalType,
        lastModified: file.lastModified,
      });
    }

    return file;
  } catch {
    return file;
  } finally {
    decoded?.close();
  }
}

// Convert while the source photo is available so synced notes work on non-Apple devices.
export async function convertApplePhoto(file: File): Promise<File> {
  let decoded: DecodedImage | undefined;
  try {
    decoded = await decodeImage(file);
    const { width, height } = fitDimensions(decoded.width, decoded.height);
    const canvas = document.createElement('canvas');
    canvas.width = width;
    canvas.height = height;
    const context = canvas.getContext('2d');
    if (!context) throw new Error();
    decoded.draw(context, width, height);
    const jpeg = await encodeCanvas(canvas, 'image/jpeg', 0.95);
    if (!jpeg) throw new Error();
    return new File([jpeg], replaceExtension(file.name, 'image/jpeg'), { type: 'image/jpeg' });
  } catch {
    throw new Error('This browser could not open the HEIC photo. Export it as JPEG and drop it again.');
  } finally {
    decoded?.close();
  }
}
