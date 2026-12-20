// Offline file adapter. Native-only tools are excluded from the browser edition.
window.StudioPreview=(()=>{
  const sample=JSON.parse(document.getElementById('packageData').textContent);
  const changes=new Map();
  function bytes(path){
    return changes.get(path)||Uint8Array.from(atob(sample.contents[path]),c=>c.charCodeAt(0));
  }
  function read(path){
    if(path.endsWith('.png'))return 'data:image/png;base64,'+sample.contents[path];
    const text=new TextDecoder('utf-8',{fatal:true}).decode(bytes(path));
    if(text.includes('\0'))throw Error('Binary Android resource');
    return text;
  }
  function download(file,content){
    const url=URL.createObjectURL(new Blob([content],{type:'application/octet-stream'}));
    const a=document.createElement('a');
    a.download=file;a.href=url;a.click();
    setTimeout(()=>URL.revokeObjectURL(url),30000);
  }
  function contains(s,term){return s.toLowerCase().includes(term.toLowerCase().trim());}
  function projects(operation,args){
    const store='studio.projects.1';
    const rows=JSON.parse(localStorage.getItem(store)||'[]');
    if(operation==='projectList')return rows.map(r=>r.meta);
    const record=rows.find(r=>r.meta.key===args.key);
    if(operation!=='projectSave'&&!record)throw Error('Project copy unavailable.');
    if(operation==='projectOpen'){
      const drafts=projectDesk.drafts(record.drafts);
      const restored=new Map();
      for(const [path,text] of record.files){
        if(!sample.metadata.files.some(f=>f[0]===path&&f[3])||typeof text!=='string')
          throw Error('Invalid saved asset.');
        restored.set(path,new TextEncoder().encode(text));
      }
      changes.clear();
      restored.forEach((bytes,path)=>changes.set(path,bytes));
      return {...sample.metadata,title:record.meta.title,tags:record.meta.tags,drafts,
        sizes:Object.fromEntries(Array.from(changes,([k,v])=>[k,v.length]))};
    }
    const {title,tags,favorite,archived}=args;
    const fields={title,tags,favorite,archived};
    if(operation==='projectEdit')Object.assign(record.meta,fields);
    else rows.push({meta:{...fields,key:crypto.randomUUID(),created:Date.now()},
      drafts:args.drafts,files:Array.from(changes,([k,v])=>[k,new TextDecoder().decode(v)])});
    localStorage.setItem(store,JSON.stringify(rows));
    return true;
  }
  async function request(operation,args){
    if(['projectSave','projectList','projectOpen','projectEdit'].includes(operation))return projects(operation,args);
    const {path,value,term}=args;
    switch(operation){
      case 'demo':changes.clear();return sample.metadata;
      case 'close':changes.clear();return;
      case 'read':return read(path);
      case 'layout':return sample.layouts[path];
      case 'layoutFind':return Object.keys(sample.layouts).filter(k=>sample.layouts[k].some(r=>contains(r.label,term)));
      case 'search':return sample.metadata.files.filter(([k,,,editable])=>editable&&contains(read(k),term)).map(r=>r[0]);
      case 'layoutExport':return download('studio_preview.xml',value);
      case 'extract':return download(path.split('/').pop(),bytes(path));
      case 'save':{
        if(!sample.metadata.files.some(f=>f[0]===path&&f[3]))throw Error('Read only');
        const content=new TextEncoder().encode(value);
        if(content.length>262144)throw Error('Text is limited to 256 KiB.');
        if(value===new TextDecoder().decode(Uint8Array.from(atob(sample.contents[path]),c=>c.charCodeAt(0))))changes.delete(path);
        else changes.set(path,content);
        break;
      }
      case 'undo':changes.delete(path);break;
      default:throw Error('This action requires Android.');
    }
    return Object.fromEntries(Array.from(changes,([k,v])=>[k,v.length]));
  }
  return {request};
})();
