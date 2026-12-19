import { useRef, useState } from 'react';
import { FolderSearch, X } from 'lucide-react';
import { getStorageNamespace } from '../services/storage';

type Folder = {name:string; query:string; tag:string|null};
interface Props {query:string; tag:string|null; apply:(query:string,tag:string|null)=>void}

export function SmartFolders(props:Props) {
  const storageKey = 'aura.smartFolders.' + (getStorageNamespace() ?? 'local');
  return <SavedFilters key={storageKey} storageKey={storageKey} {...props}/>;
}

function SavedFilters({storageKey,query,tag,apply}:Props & {storageKey:string}) {
  const dialog = useRef<HTMLDialogElement>(null);
  const [name,setName] = useState('');
  const [error,setError] = useState('');
  const [filters,setFilters] = useState<Folder[]>(()=>{
    try {
      const list = JSON.parse(localStorage.getItem(storageKey) || '[]');
      return list.filter((f:Folder)=>typeof f?.name==='string' && typeof f.query==='string' &&
        (typeof f.tag==='string' || f.tag===null));
    } catch {return [];}
  });
  function save(next:Folder[]) {
    try {
      localStorage.setItem(storageKey,JSON.stringify(next));
      setFilters(next);setName('');setError('');
    } catch {setError('Could not save on this device.');}
  }
  return <>
    <button className="smart-trigger" aria-label="Smart folders" title="Smart folders"
      onClick={()=>dialog.current?.showModal()}><FolderSearch size={18}/></button>
    <dialog onKeyDown={event=>event.stopPropagation()} className="note-tools" ref={dialog} aria-label="Smart folders">
      <header><h2>Smart folders</h2><button aria-label="Close smart folders" onClick={()=>dialog.current?.close()}><X size={18}/></button></header>
      <section><p>Save a search or tag on this device. Matching notes appear automatically.</p>
        {filters.map(f=><div className="tools-line" key={f.name}>
          <button onClick={()=>{apply(f.query,f.tag);dialog.current?.close();}}>{f.name}</button>
          <button aria-label={'Remove filter '+f.name} onClick={()=>save(filters.filter(item=>item!==f))}><X size={16}/></button>
        </div>)}
        <button onClick={()=>{apply('',null);dialog.current?.close();}}>Show all notes</button>
      </section>
      {(query.trim()||tag)&&<section>
        <strong>{[query.trim(),tag&&'#'+tag].filter(Boolean).join(' · ')}</strong>
        <input placeholder="Smart folder name" aria-label="Smart folder name" maxLength={80} value={name} onChange={e=>setName(e.target.value)}/>
        <button className="tools-primary" disabled={!name.trim()||filters.some(f=>f.name===name.trim())}
          onClick={()=>save([...filters,{name:name.trim(),query:query.trim(),tag}])}>Save smart folder</button>
      </section>}
      {error&&<p role="alert">{error}</p>}
    </dialog>
  </>;
}
