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
  async function request(operation,{path,value,term}){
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
