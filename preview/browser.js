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
  function packageInfo(){
    const m=sample.metadata;
    const count=prefix=>m.files.filter(f=>f[0].startsWith(prefix)).length;
    const libraries=m.files.map(f=>f[0]).filter(p=>p.startsWith('lib/')&&p.endsWith('.so'));
    return {label:'AppMechanic AI Pro',name:m.name,version:m.version,versionCode:m.versionCode,
      min:m.min,target:m.target,enabled:true,splitCount:0,parts:[{name:'Base',size:m.size}],
      permissions:m.permissions.map(name=>({name})),certificates:[{sha256:sample.certificate}],
      components:['activities','services','receivers','providers'].flatMap((k,i)=>
        m[k].map(name=>({type:['Activity','Service','Receiver','Provider'][i],name}))),
      inventory:{resources:count('res/'),assets:count('assets/'),dex:m.files.filter(f=>/^classes[0-9]*\.dex$/.test(f[0])).length,
        nativeCount:libraries.length,libraries,abis:[...new Set(libraries.map(p=>p.split('/')[1]))]}};
  }
  async function request(operation,args){
    if(['projectSave','projectList','projectOpen','projectEdit'].includes(operation))return projects(operation,args);
    const {path,value,term}=args;
    switch(operation){
      case 'desktopExport':return download('AppMechanic-PC.jar',bytes('assets/AppMechanic-PC.jar'));
      case 'recipeExport':return download('workflow.json',value);
      case 'recipeSave':case 'recipeList':{
        const data=JSON.parse(localStorage.getItem('flow.steps')||'[]');
        if(operation==='recipeList')return data;
        data.unshift(JSON.parse(value));localStorage.setItem('flow.steps',JSON.stringify(data));return true;
      }
      case 'flowJson':return download(args.name+'.json',value);
      case 'flowList':case 'flowSave':case 'flowOpen':{
        const rows=JSON.parse(localStorage.getItem('flow.versions')||'[]');
        if(operation==='flowList')return rows.map(r=>r.meta);
        if(operation==='flowOpen')return rows.find(r=>r.meta.key===args.key).value;
        const p=flowStudio.validate(JSON.parse(value));
        const meta={name:p.name,id:p.id,time:Date.now(),key:crypto.randomUUID()};
        localStorage.setItem('flow.versions',JSON.stringify([{value,meta},...rows]));
        return meta;
      }
      case 'resourcePlan':return download('build-plan.json',value);
      case 'cardPlan':return download('studio-card.json',value);
      case 'dexRead':return sample.contents[path];
      case 'appList':return [packageInfo()];
      case 'appInfo':return packageInfo();
      case 'appBase':return download('AppMechanic.apk',Uint8Array.from(atob(sample.apk),c=>c.charCodeAt(0)));
      case 'appReport':return download('AppMechanic.json',JSON.stringify(packageInfo(),null,2));
      case 'appOpen':case 'demo':changes.clear();return sample.metadata;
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
