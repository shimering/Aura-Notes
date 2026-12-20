import { convertApplePhoto } from './imageCompression';

const extensions: Record<string, string> = {
  png: 'png', jpg: 'jpeg', jpeg: 'jpeg', gif: 'gif', webp: 'webp',
  avif: 'avif', bmp: 'bmp', heic: 'heic', heif: 'heif',
};

export function acceptsImageDrag(data: DataTransfer) {
  return Array.from(data.types ?? []).some(type => /^(Files|text\/html|text\/uri-list|image\/.*)$/i.test(type)) ||
    Array.from(data.items ?? []).some(item => item.kind === 'file');
}

function imageFiles(files: File[]) {
  return files.flatMap(file => {
    if (/^image\/(?!jpg$)/i.test(file.type)) return [file];
    if (file.type && !['application/octet-stream', 'image/jpg'].includes(file.type)) return [];
    const ext = file.name.split('.').pop()?.toLowerCase() ?? '';
    const type = file.type === 'image/jpg' ? 'jpeg' : Object.hasOwn(extensions, ext) && extensions[ext];
    return type ? [new File([file], file.name, { type: 'image/' + type })] : [];
  });
}

// Read all drag data synchronously. The browser protects the transfer once drop returns.
export async function droppedPictures(data: {
  files?: ArrayLike<File>;
  items?: ArrayLike<DataTransferItem>;
  getData: DataTransfer['getData'];
}): Promise<File[]> {
  let files = imageFiles(Array.from(data.files ?? []));
  if (!files.length) {
    files = imageFiles(Array.from(data.items ?? []).flatMap(item => {
      const file = item.kind === 'file' && item.getAsFile();
      return file ? [file] : [];
    }));
  }
  if (files.length) return Promise.all(files.map(file =>
    /^image\/hei[cf]$/i.test(file.type) ? convertApplePhoto(file) : file));

  const template = document.createElement('template');
  template.innerHTML = data.getData?.('text/html') ?? '';
  const source = template.content.querySelector('img[src]')?.getAttribute('src') ||
    data.getData?.('text/uri-list')?.split(/\r?\n/).find(line => line && !line.startsWith('#'));
  if (!source || !/^(https:\/\/|data:image\/(png|jpeg|gif|webp|avif|bmp);base64,)/i.test(source)) {
    throw new Error('Drop an image from Photos or Files onto the page.');
  }
  try {
    const response = await fetch(source, { credentials: 'omit', referrerPolicy: 'no-referrer' });
    const type = response.headers.get('content-type')?.split(';')[0].toLowerCase();
    if (!response.ok || !type || !/^image\/(png|jpeg|gif|webp|avif|bmp)$/.test(type)) throw new Error();
    return [new File([await response.blob()], 'Image.' + type.slice(6), { type })];
  } catch {
    throw new Error('Unable to read this web image. Save it to Photos or Files, then drag it here.');
  }
}
