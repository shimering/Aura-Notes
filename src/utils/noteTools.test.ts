// @vitest-environment jsdom
import { afterEach, expect, it, vi } from 'vitest';
import { findPage, highlights, pageText, aiSummary } from './noteTools';
import { pageRange } from '../services/pdfWorkspace';
import { movePage, notePages } from './notePages';
import { parseNoteData } from './noteData';
import type { Note } from '../types/note';

const note: Note = {
  id:'n',title:'Example',tags:[],color:'',createdAt:1,updatedAt:2,
  content:'<p>Physics &amp; <b>math</b></p>', inkStrokes:[],
  extraPages:[{id:'pdf',content:'',pdfText:'Hydrogen',pdfImage:'data:image/jpeg;base64,YQ==',
    bookmarked:true,recognizedText:'Orbitals',inkStrokes:[]}]
};

afterEach(()=>vi.unstubAllGlobals());

it('reads page selections and rejects partial, reversed and out-of-bounds ranges',()=>{
  expect(pageRange('',3)).toEqual([1,2,3]);
  expect(pageRange('3, 1-2, 3',4)).toEqual([3,1,2]);
  for (const range of ['0','3-1','2,','4','1.5']) expect(()=>pageRange(range,3)).toThrow();
});

it('keeps imported pages, bookmarks and text together across moves and reloads',()=>{
  const moved = movePage(note,'pdf',-1);
  expect(moved.pdfText).toBe('Hydrogen');
  const restored = movePage(parseNoteData(JSON.parse(JSON.stringify(moved)))!, 'pdf', 1);
  expect(restored.pdfText).toBeUndefined();
  expect(restored.bookmarked).toBeUndefined();
  expect(notePages(restored)).toEqual(notePages(note));
  expect(parseNoteData({...note,pdfImage:'https://example.com'})).toBeNull();
});

it('searches visible text, PDF text and handwriting without indexing raw HTML or image data',()=>{
  expect(pageText(notePages(note)[0])).toBe('Physics & math');
  expect(findPage(note,'hydrogen')).toBe('pdf');
  expect(findPage(note,'orbitals')).toBe('pdf');
  expect(findPage(note,'base64')).toBeUndefined();
  expect(findPage(note,'<p>')).toBeUndefined();
});

it('returns local highlights in order and removes repeated lines',()=>{
  expect(highlights('First idea. Second idea. First idea.')).toBe('First idea.\n\nSecond idea.');
  expect(highlights('')).toBe('');
});

it('sends only the supplied text for a requested Gemini summary',async()=>{
  const fetcher = vi.fn()
    .mockResolvedValueOnce({ok:true,json:async()=>({models:[{name:'models/gemini-2.5-flash',supportedGenerationMethods:['generateContent']}]})})
    .mockResolvedValueOnce({ok:true,json:async()=>({candidates:[{content:{parts:[{text:'Answer'}]}}]})});
  vi.stubGlobal('fetch',fetcher);
  expect(await aiSummary('Only this text','sample-key')).toBe('Answer');
  const [url,request] = fetcher.mock.calls[1];
  expect(url).not.toContain('sample-key');
  expect(JSON.parse(request.body).contents[0].parts).toEqual([{text:'Only this text'}]);
});
