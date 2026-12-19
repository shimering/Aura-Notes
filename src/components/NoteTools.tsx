import { useEffect, useRef, useState } from 'react';
import { Bookmark, Download, FileUp, Link2, Sparkles, X, ArrowUp, ArrowDown, Check } from 'lucide-react';
import type { Note, NotePage } from '../types/note';
import { aiSummary, highlights, pageText } from '../utils/noteTools';
import { plainTextToNoteHtml } from '../utils/noteHtml';
import { notePages } from '../utils/notePages';

interface Props {
  note: Note;
  notes: Note[];
  pageId: string;
  close: () => void;
  update: (patch: Partial<Note>)=>void;
  append: (pages:NotePage[])=>void;
  preview: (id?:string)=>void;
  select: (id:string)=>void;
  open: (id:string)=>void;
  move: (direction:number)=>void;
  index: ()=>void;
}

export function NoteTools({note, notes, pageId, close, update, append, preview, select, open, move, index}:Props) {
  const dialog = useRef<HTMLDialogElement>(null);
  const [tab,setTab] = useState('Document');
  const [busy,setBusy] = useState('');
  const [message,setMessage] = useState('');
  const [range,setRange] = useState('');
  const [file,setFile] = useState<File>();
  const [scope,setScope] = useState('All pages');
  const [summary,setSummary] = useState('');
  const [query,setQuery] = useState('');
  const [url,setUrl] = useState('');
  const [key,setKey] = useState(()=>{
    try { return localStorage.getItem('aura_gemini_api_key') || ''; } catch { return ''; }
  });
  const pages = notePages(note);
  const current = pages.findIndex(p=>p.id===pageId);
  const page = pages[current];
  const linked = new Set(note.linkedNoteIds);
  const candidates = notes.filter(n=>n.id!==note.id && !n.isFolder);
  const related = candidates.filter(n=>linked.has(n.id)||n.linkedNoteIds?.includes(note.id));
  useEffect(()=>{ dialog.current?.showModal(); },[]);
  useEffect(()=>()=>{ if(url) URL.revokeObjectURL(url); },[url]);
  const run = async (label:string, job:()=>Promise<void>)=>{
    setMessage(''); setBusy(label);
    try { await job(); } catch(e) {setMessage(e instanceof Error?e.message:'Could not complete this action.');}
    finally {setBusy('');}
  };
  const readPdf = async ()=>{
    if (!file) return;
    const {importPdf} = await import('../services/pdfWorkspace');
    const available = 40*1024*1024 - new Blob([JSON.stringify(note)]).size - 8192;
    const additions = await importPdf(file,range,available,setBusy);
    append(additions);
    close();
  };
  const savePdf = async ()=>{
    setUrl('');
    const {exportPdf} = await import('../services/pdfWorkspace');
    try {
      const blob = await exportPdf(note.title,scope==='All pages'?pages:[page],preview,setBusy);
      setUrl(URL.createObjectURL(blob));
    } finally {preview();}
  };
  const summarize = async (cloud:boolean)=>{
    const text = (scope==='All pages'?pages:[page]).map(pageText).filter(Boolean).join('\n\n');
    if (!text) throw Error('Add text or recognize handwriting first.');
    setSummary(cloud ? await aiSummary(text,key.trim()) : highlights(text));
  };
  if (!page) return null;
  return <dialog ref={dialog} className="note-tools" aria-label="Note tools"
    onCancel={event=>{event.preventDefault(); if(!busy) close();}}>
    <header><h2>Note tools</h2><button aria-label="Close note tools" disabled={!!busy} onClick={close}><X size={19}/></button></header>
    <fieldset disabled={!!busy}>
      <div className="tools-tabs">{['Document','Summary','Links'].map(name=>
        <button key={name} aria-pressed={name===tab} onClick={()=>{setTab(name);setMessage('');if(name!=='Document'){setFile(undefined);setRange('');}}}>{name}</button>)}</div>
      {tab==='Document' && <>
        <section>
          <div className="tools-line page-move"><strong>Page {current+1} of {pages.length}</strong>
            <button aria-label="Move page earlier" disabled={!current} onClick={()=>move(-1)}><ArrowUp size={17}/></button>
            <button aria-label="Move page later" disabled={current===pages.length-1} onClick={()=>move(1)}><ArrowDown size={17}/></button>
          </div>
          <button aria-pressed={!!page.bookmarked} onClick={()=>update(current===0 ? {bookmarked:!page.bookmarked} :
            {extraPages:pages.slice(1).map(p=>p.id===page.id?{...p,bookmarked:!p.bookmarked}:p)})}>
            <Bookmark size={16} fill={page.bookmarked?'currentColor':'none'}/>{page.bookmarked?'Remove bookmark':'Bookmark page'}</button>
          <div className="tools-line">{pages.map((p,i)=>p.bookmarked &&
            <button key={p.id} onClick={()=>{select(p.id); close();}}>Page {i+1}</button>)}</div>
        </section>
        <section>
          <strong>Annotate a PDF</strong>
          <p>Append fixed pages to this note. Keep your original file for selectable text and forms.</p>
          <input type="file" aria-label="Choose PDF" accept="application/pdf,.pdf" onChange={e=>setFile(e.target.files?.[0])}/>
          {file && <>
          <input aria-label="PDF page range" placeholder="All pages or 1–3, 5" value={range} onChange={e=>setRange(e.target.value.replace(/[–—]/g,'-'))}/>
          <button className="tools-primary" disabled={!file} onClick={()=>run('Reading PDF',readPdf)}><FileUp size={17}/>Import pages</button>
          </>}
        </section>
      </>}
      {tab!=='Links' && <section>
        <div className="tools-line"><strong>{tab==='Document'?'Export PDF':'Summarize'}</strong>
          <select aria-label="Page scope" value={scope} onChange={e=>{setScope(e.target.value);setSummary('');setUrl('');}}>
            <option>All pages</option><option>Current page</option></select></div>
        {tab==='Document' ? <>
          <button onClick={()=>run('Preparing PDF',savePdf)}><Download size={17}/>Prepare PDF</button>
          {url && <a download={(note.title||'Note')+'.pdf'} href={url}>Download PDF</a>}
        </> : <>
          <p>Use typed text, extracted PDF text and saved handwriting transcripts.</p>
          <div className="tools-line"><button onClick={()=>run('Picking highlights',()=>summarize(false))}>Local highlights</button>
            <button disabled={!page.inkStrokes.length} onClick={()=>{close();index();}}>Recognize handwriting</button></div>
          <details><summary>Gemini AI summary</summary>
            <p>Send the selected text to Google Gemini using your API key. Images and ink stay on this device.</p>
            <input type="password" aria-label="Gemini API key" placeholder="Gemini API key" value={key} onChange={e=>setKey(e.target.value)}/>
            <button disabled={!key.trim()} onClick={()=>run('Summarizing',()=>summarize(true))}><Sparkles size={16}/>Send text and summarize</button>
          </details>
          {summary && <><textarea aria-label="Summary" rows={7} value={summary} onChange={e=>setSummary(e.target.value)}/>
            <button onClick={async()=>{await run('Copying',async()=>{await navigator.clipboard.writeText(summary);setMessage('Copied');});}}>Copy summary</button>
            <button disabled={!summary.trim()} onClick={()=>{
              append([{id:crypto.randomUUID(),inkStrokes:[],content:'<h2>Summary</h2><p>'+plainTextToNoteHtml(summary)+'</p>'}]);
              close();
            }}>Add summary as a page</button></>}
        </>}
      </section>}
      {tab==='Links' && <>
        <section><strong>Linked notes</strong>
          {related.map(n=><div key={n.id} className="tools-line">
            <button onClick={()=>{close();open(n.id);}}><Link2 size={16}/>{n.title||'Untitled Note'}</button>
            {linked.has(n.id)?<button aria-label={'Unlink '+n.title} onClick={()=>update({linkedNoteIds:[...linked].filter(id=>id!==n.id)})}><X size={16}/></button>:<small>Links here</small>}
          </div>)}
          <input type="search" placeholder="Find a note to link" aria-label="Find a note to link" value={query} onChange={e=>setQuery(e.target.value)}/>
          {candidates.filter(n=>!linked.has(n.id)&&n.title.toLowerCase().includes(query.trim().toLowerCase())).slice(0,10).map(n=>
            <button key={n.id} onClick={()=>{update({linkedNoteIds:[...linked,n.id]});setQuery('');}}>+ {n.title||'Untitled Note'}</button>)}
        </section>
        <section><strong>Template</strong>
          <p>Use this note’s current pages and tags as a starting point from the New note menu.</p>
          <button aria-pressed={!!note.isTemplate} onClick={()=>update({isTemplate:!note.isTemplate})}>{note.isTemplate&&<Check size={16}/>}Show in templates</button>
        </section>
      </>}
    </fieldset>
    {(busy||message)&&<p role="status">{busy||message}</p>}
  </dialog>;
}
