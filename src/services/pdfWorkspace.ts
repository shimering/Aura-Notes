import type { NotePage } from '../types/note';
import { getPageSize } from '../utils/pageLayout';
import { saveLocalMedia, uploadMediaInBackground } from './mediaService';
import workerUrl from 'pdfjs-dist/build/pdf.worker.min.mjs?url';

async function canvasToJpegBlob(canvas: HTMLCanvasElement, quality: number): Promise<Blob | null> {
  if (typeof canvas.toBlob !== 'function') return null;
  return new Promise<Blob | null>((resolve) => {
    canvas.toBlob((blob) => resolve(blob), 'image/jpeg', quality);
  });
}

export function pageRange(input: string, total: number) {
  const selected = new Set<number>();
  for (const token of (input.trim() || '1-' + total).split(',')) {
    const match = /^(\d+)(?:\s*-\s*(\d+))?$/.exec(token.trim());
    const start = Number(match?.[1]), end = Number(match?.[2] ?? start);
    if (!match || start < 1 || end < start || end > total) throw Error('Choose pages between 1 and ' + total + '.');
    for (let i = start; i <= end; i++) selected.add(i);
  }
  return Array.from(selected);
}

export async function importPdf(file: File, range: string, available: number, report: (s:string)=>void) {
  const pdf = await import('pdfjs-dist');
  pdf.GlobalWorkerOptions.workerSrc = workerUrl;
  const task = pdf.getDocument({ data: await file.arrayBuffer(), stopAtErrors:true });
  task.onPassword = (respond:(error:Error)=>void) => respond(new Error('Unlock this PDF before importing.'));
  const pages: NotePage[] = [];
  const canvas = document.createElement('canvas');
  try {
    const doc = await task.promise;
    const selected = pageRange(range,doc.numPages);
    for (const n of selected) {
      report('Importing page ' + (pages.length+1) + ' of ' + selected.length);
      const page = await doc.getPage(n);
      const unit = page.getViewport({scale:1});
      const pageLayout = unit.width > unit.height ? 'landscape' : 'portrait';
      const size = getPageSize(pageLayout);
      const viewport = page.getViewport({scale:1.75*Math.min(size.width/unit.width,size.height/unit.height)});
      canvas.width = Math.ceil(viewport.width);
      canvas.height = Math.ceil(viewport.height);
      await page.render({canvas,viewport}).promise;
      const text = await page.getTextContent();
      const blob = await canvasToJpegBlob(canvas, 0.9);
      let pdfImage: string;
      if (blob && blob.size > 0) {
        const saved = await saveLocalMedia(blob);
        uploadMediaInBackground(saved.id, blob);
        pdfImage = saved.url;
      } else {
        pdfImage = canvas.toDataURL('image/jpeg', 0.9);
      }
      const item: NotePage = {
        id: crypto.randomUUID(), pageLayout, pageColor:'#ffffff', inkBackground:'none', content:'', inkStrokes:[],
        pdfImage,
        pdfText:text.items.map(t=>'str' in t ? t.str : '').join(' ').trim()
      };
      available -= new Blob([JSON.stringify(item)]).size;
      if (available < 0) throw Error('These pages exceed the note size limit. Import a smaller range.');
      pages.push(item);
      page.cleanup();
    }
    return pages;
  } finally {
    canvas.width = canvas.height = 0;
    await task.destroy();
  }
}

export async function exportPdf(title:string, pages:NotePage[], show:(id:string)=>void, report:(s:string)=>void) {
  const [{PDFDocument}, {toCanvas}] = await Promise.all([import('pdf-lib'),import('html-to-image')]);
  const pdf = await PDFDocument.create();
  pdf.setTitle(title);
  for (const [i,page] of pages.entries()) {
    report('Exporting page ' + (i+1) + ' of ' + pages.length);
    show(page.id);
    await new Promise(resolve=>requestAnimationFrame(()=>requestAnimationFrame(resolve)));
    const paper = document.querySelector<HTMLElement>('main .note-paper');
    if (!paper) throw Error('Page unavailable.');
    await Promise.all(Array.from(paper.querySelectorAll('img'),img=>img.decode()));
    const width = paper.offsetWidth, height = paper.offsetHeight;
    const canvas = await toCanvas(paper,{
      width,height,pixelRatio:Math.min(1.75,4096/Math.max(width,height)),skipFonts:true,
      style:{transform:'none',boxShadow:'none',outline:'none'},
      filter: el => !el.matches?.('[data-ink-ui], .note-insertion-point, button, input, textarea, [data-selection-overlay]')
    });
    const image = await pdf.embedJpg(canvas.toDataURL('image/jpeg',.94));
    pdf.addPage([width*.75,height*.75]).drawImage(image,{x:0,y:0,width:width*.75,height:height*.75});
    canvas.width = canvas.height = 0;
  }
  return new Blob([new Uint8Array(await pdf.save())],{type:'application/pdf'});
}
