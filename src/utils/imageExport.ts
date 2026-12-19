/**
 * Utilities for saving and sharing images from the Document Scanner and note pages.
 */

const MIME_EXTENSIONS: Record<string, string> = {
  'image/png': '.png',
  'image/jpeg': '.jpg',
  'image/jpg': '.jpg',
  'image/webp': '.webp',
  'image/gif': '.gif',
  'image/avif': '.avif',
  'image/bmp': '.bmp',
};

function sanitizeBaseName(name: string): string {
  const stripped = name.trim().replace(/\.[a-z0-9]+$/i, '');
  const cleaned = stripped.replace(/[^\w.-]+/g, '-').replace(/^-+|-+$/g, '');
  return cleaned || 'note-image';
}

function extensionForMime(mimeType: string): string {
  return MIME_EXTENSIONS[mimeType.toLowerCase()] || '.png';
}

/**
 * Decodes a base64 `data:image/...` URL into a File with the matching extension.
 */
export function dataUrlToFile(dataUrl: string, filenameBase = 'note-image'): File {
  const match = dataUrl.match(/^data:([^;,]+);base64,(.+)$/i);
  if (!match) {
    throw new Error('Could not read the image data.');
  }
  const mimeType = match[1].toLowerCase();
  const base64 = match[2];
  const binary = atob(base64);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) {
    bytes[i] = binary.charCodeAt(i);
  }
  const name = `${sanitizeBaseName(filenameBase)}${extensionForMime(mimeType)}`;
  return new File([bytes], name, { type: mimeType });
}

/**
 * Converts an HTMLImageElement into a File suitable for saving or sharing.
 */
export async function imageElementToFile(image: HTMLImageElement): Promise<File> {
  const baseName = image.alt || 'note-image';
  if (image.src.startsWith('data:')) {
    return dataUrlToFile(image.src, baseName);
  }
  const response = await fetch(image.src);
  if (!response.ok) {
    throw new Error('Could not load the image for export.');
  }
  const blob = await response.blob();
  const mimeType = blob.type || 'image/png';
  const name = `${sanitizeBaseName(baseName)}${extensionForMime(mimeType)}`;
  return new File([blob], name, { type: mimeType });
}

/**
 * Triggers a browser download for an image File.
 */
export function saveImageFile(file: File): void {
  const url = URL.createObjectURL(file);
  const link = document.createElement('a');
  link.href = url;
  link.download = file.name;
  link.rel = 'noopener';
  document.body.appendChild(link);
  link.click();
  link.remove();
  window.setTimeout(() => URL.revokeObjectURL(url), 1000);
}

/**
 * Shares an image via the native Web Share API when supported, otherwise falls
 * back to downloading the image file.
 */
export async function shareImageFile(
  file: File,
  title?: string
): Promise<'shared' | 'copied' | 'downloaded' | 'cancelled'> {
  const nav = typeof navigator !== 'undefined' ? navigator : undefined;
  const shareData: ShareData = {
    files: [file],
    title: title || file.name,
  };

  if (nav && typeof nav.share === 'function' && typeof nav.canShare === 'function' && nav.canShare({ files: [file] })) {
    try {
      await nav.share(shareData);
      return 'shared';
    } catch (error) {
      if (error instanceof DOMException && error.name === 'AbortError') {
        return 'cancelled';
      }
      // Some browsers throw even after canShare returns true; fall back to download.
    }
  }

  saveImageFile(file);
  return 'downloaded';
}
