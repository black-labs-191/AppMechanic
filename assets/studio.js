'use strict';
const paths = {
  undo:'M9 4 3 10l6 6M3 10h11q7 0 7 9',
  redo:'M15 4l6 6-6 6M21 10H10q-7 0-7 9',
  screen:'M7 2h10q2 0 2 2v16q0 2-2 2H7q-2 0-2-2V4q0-2 2-2ZM11 18h2',
  help:'M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0M9 9a3 3 0 1 1 4.7 2.5Q12 12.5 12 14M12 17h.01',
  plus:'M12 5v14M5 12h14',
  back:'M20 12H4m7-7-7 7 7 7',
  arrow:'M9 6l6 6-6 6',
  launch:'M6 18 18 6M6 6h12v12',
  close:'M6 6l12 12M6 18 18 6',
  file:'M14 2H6q-2 0-2 2v16q0 2 2 2h12q2 0 2-2V8zM14 2v6h6M8 13h8M8 17h6',
  folder:'M2 7V5q0-2 2-2h6l3 3h7q2 0 2 2v11q0 2-2 2H4q-2 0-2-2ZM2 10h20',
  ai:'M10 4q1 9 9 9-8 1-9 9-1-8-9-9 8 0 9-9ZM19 2v6M16 5h6',
  shield:'M12 2 3 6v5q0 8 9 11 9-3 9-11V6ZM8 12l3 3 5-6',
  lock:'M7 10V7a5 5 0 1 1 10 0v3M6 10h12q2 0 2 2v7q0 2-2 2H6q-2 0-2-2v-7q0-2 2-2ZM12 14v3',
  image:'M5 3h14q2 0 2 2v14q0 2-2 2H5q-2 0-2-2V5q0-2 2-2ZM3 17l5-5 4 4 4-5 5 6M8 8h.1',
  box:'M12 2 2 7v10l10 5 10-5V7ZM2 7l10 5 10-5M12 12v10M7 4.5l10 5',
  edit:'M14 5l5 5M3 21l5-1L21 7q2-2-4-5L4 15ZM13 21h8',
  save:'M12 2v13m-5-5 5 5 5-5M3 15v4q0 2 2 2h14q2 0 2-2v-4',
  home:'M3 10 12 2l9 8v11h-6v-7H9v7H3Z',
  sliders:'M3 7h4m6 0h8M3 17h8m6 0h4M13 7a3 3 0 1 1-6 0 3 3 0 1 1 6 0M17 17a3 3 0 1 1-6 0 3 3 0 1 1 6 0'
};
const $ = selector => document.querySelector(selector);
const esc = s => String(s).replace(/[&<>"']/g, c => '&#' + c.charCodeAt(0) + ';');
const icon = name => '<svg aria-hidden="true" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="'+paths[name]+'"/></svg>';
const badge = (name,color='') => '<span class="icon '+color+'">'+icon(name)+'</span>';
const btn = (op,label,kind='primary wide',symbol='') => '<button class="'+kind+'" data-op="'+op+'">'+(symbol?icon(symbol):'')+label+'</button>';
const round = (op,label,symbol) => '<button class="round" aria-label="'+label+'" data-op="'+op+'">'+icon(symbol)+'</button>';
const logo = '<div class="brand"><svg viewBox="0 0 48 48"><rect width="48" height="48" rx="15" fill="var(--primary)"/><path fill="white" d="M6 18 24 8 42 18 24 28ZM6 26 10 24 24 32 38 24 42 26 24 37Z"/></svg>AppMechanic <small>AI PRO</small></div>';
const size = n => n < 1024 ? n+' B' : n < 1048576 ? (n/1024).toFixed(1)+' KiB' : (n/1048576).toFixed(1)+' MiB';
const base = path => path.split('/').pop();
const sample = 'assets/studio.json';
let project, current, view='home', origin='files', edits={}, draft='', query='', filter='All', page=0;
let serial=0, pending=null, timer;
function notice(text){
  clearTimeout(timer);
  $('#notice').textContent=text;
  $('#notice').hidden=false;
  timer=setTimeout(()=>$('#notice').hidden=true,3600);
}
function request(op, data={}){
  if(pending) throw Error('An operation is already running.');
  if(workspace.browser) return window.StudioPreview.request(op,data).then(value=>{workspace.finish(op,null);return value;},error=>{workspace.finish(op,error.message);throw error;});
  if(!window.Mechanic) throw Error('Open the Android app to use this feature.');
  const id=++serial;
  $('#busy').textContent=(workspace.names[op]||'Reading file')+'…';
  $('#busy').hidden=false;
  return new Promise((resolve,reject)=>{
    pending={id,op,resolve,reject};
    window.Mechanic.send(JSON.stringify({id,op,...data}));
  });
}
function receive(encoded){
  const [id,value,error]=JSON.parse(new TextDecoder().decode(Uint8Array.from(atob(encoded),c=>c.charCodeAt(0))));
  if(!pending || pending.id!==id) return;
  const call=pending;
  workspace.finish(call.op,error);
  pending=null;
  $('#busy').hidden=true;
  if(error) call.reject(Error(error)); else call.resolve(value);
}
function dismiss(){ $('#overlay').hidden=true; $('#overlay section').innerHTML=''; }
function sheet(title,content){
  $("#notice").hidden=true;
  $('#overlay section').innerHTML='<div class="between"><h2>'+title+'</h2>'+round('dismiss','Close','close')+'</div>'+content;
  $('#overlay').hidden=false;
  $('#overlay section').scrollTop=0;
}
function render(name,content,title){
  if(view==='dex'&&name!=='dex')dexDesk.clear();
  view=name;
  dismiss();
  $('main').innerHTML='<header></header><div class="page">'+content+'</div>';
  workspace.chrome(title);
  window.scrollTo(0,0);
}
const count=()=>Object.keys(edits).length+visualChanges().length;
function home(){ workspace.dashboard(); }
function help(){
  sheet('About AppMechanic',(workspace.browser?'<p>Offline browser edition. This sample uses real data from the packaged APK. Android file picking, ZIP export, image replacement and AI require the Android app.</p>':'')+'<h3>Open an APK or ZIP</h3><p>Use packages you own or have permission to edit. Import reads a private copy up to 512 MiB. Files are indexed locally and extracted on demand. The package is never launched.</p>'+
    '<h3>Live designer</h3><p>Import an APK or ZIP containing one compiled Android package. Select a static XML layout and tap a control to edit it. Some labels are placeholders. Export a simplified XML draft for your source project. Changes here are separate from asset edits.</p>'+
    '<h3>Work with assets</h3><p>Edit UTF-8 text up to 256 KiB and replace PNG, JPEG or WebP files up to 4 MiB inside assets/. Compiled files are read-only. To change an app’s behavior, rebuild its source with the exported assets.</p>'+
    '<h3>Optional AI</h3><p>AI uses your own OpenAI API key for one request. Review the file and remove secrets first. No APK is uploaded.</p>'+
    '<h3>Project storage</h3><p>Use Save a copy to preserve edits and layouts before closing or switching. Export important files separately. Clearing storage or uninstalling removes saved projects.</p><p>AppMechanic AI Pro 1.6 · Black Labs</p>');
}
async function openProject(op,data={}){
  const incoming=await request(op,data);
  workspace.rememberProject(incoming);
  const restored=projectDesk.drafts(incoming.drafts);
  project=incoming; resetDesigner();
  restored.forEach(d=>layouts.set(d.path,d));
  edits=incoming.sizes||{}; contentPaths=null; query=''; filter='All'; page=0;
  current=null;
  dismiss();
}
async function tool(op){
  if(!project) await openProject('demo');
  if(op==='permissions'){ overview(); permissions(); return; }
  if(op==='play' || (op==='assistant' && project.sample)){
    overview();
    await edit(project.files.find(f=>f[0]===sample),'overview');
    if(op==='assistant') assistant();
    return;
  }
  contentPaths=null;
  filter=op==='images'?'Images':op==='assistant'?'Editable text':'All';
  query=''; page=0;
  files();
}
function overview(){
  const line=(title,value)=>'<div class="line"><p>'+title+'</p><b>'+esc(value)+'</b></div>';
  const n=project.files.filter(f=>f[3]).length;
  render('overview','<div class="card pad"><div class="row">'+badge('box')+'<div class="grow"><span class="eyebrow">'+(project.sample?'Sample APK':project.wrapped?'Imported ZIP':'Imported APK')+'</span><h2>'+esc(project.name)+'</h2></div></div>'+
    '<div class="mt">'+(project.title?line('Saved copy',project.title):'')+line('Version',project.version||'Unknown')+line('Package size',size(project.size))+line('Min / target SDK',project.min+' / '+project.target)+line('Total files',project.files.length)+line('Text and image assets',n)+'</div></div>'+
    '<section><h2>Workspace</h2>'+btn('v-start','Live designer · '+(project.layouts||[]).length+' layouts','wide primary','screen')+
    btn('files','Browse files','wide secondary mt','folder')+
    (workspace.browser?'':btn('l-scan','Check & compare APKs','secondary wide mt','shield'))+
    (project.name.startsWith('studio.local.')&&project.files.some(f=>f[0]==='assets/project.json')?btn('f-from-apk','Edit visual project','primary wide mt','edit'):'')+
    (project.name==='com.blacklabs.studiocard'?btn('c-open','Studio Card source build','soft wide mt','edit'):'')+
    (dexDesk.pathsFor(project).length?btn('d-open','Browse DEX','secondary wide mt','file'):'')+
    btn('components','Manifest components','secondary wide mt','box')+
    btn('permissions','Permissions ('+project.permissions.length+')','secondary wide mt','shield')+
    (project.sample?btn('play','Popup playground','soft wide mt','sliders'):'')+
    btn('p-save','Save a copy','secondary wide mt','folder')+
    btn('changes','Export assets','secondary wide mt','save')+
    btn('close','Close project','danger wide mt')+'</section>','Overview');
}
function components(){
  const group=key=>'<h3 class="mt">'+key[0].toUpperCase()+key.slice(1)+' ('+project[key].length+')</h3>'+
    (project[key].length?'<div class="card pad mt">'+project[key].map(n=>'<div class="line">'+esc(n)+'</div>').join('')+'</div>':'');
  sheet('Manifest components',['activities','services','providers','receivers'].map(group).join(''));
}
function permissions(){
  sheet('Requested permissions','<p>Declared in the package manifest. Android decides which are granted.</p><div class="card pad">'+
    (project.permissions.map(p=>'<div class="line">'+esc(p)+'</div>').join('')||'No permissions declared.')+'</div>');
}
function item(f){
  const [path,bytes,kind,canEdit]=f;
  const changed=Object.prototype.hasOwnProperty.call(edits,path);
  const label=kind==='image'?badge('image','orange'):kind==='text'?badge('file','blue'):badge('box');
  return '<button class="item" data-op="edit" data-file="'+esc(path)+'">'+label+'<div class="grow"><h3>'+esc(base(path))+'</h3><p>'+esc(path.slice(0,path.lastIndexOf('/')+1))+' · '+size(changed?edits[path]:bytes)+(changed?' · Edited':canEdit?' · Asset':'')+'</p></div>'+icon('arrow')+'</button>';
}
let contentPaths=null, term='';
function files(){
  render('files','<input type="search" aria-label="Search files" placeholder="Search by filename or path" id="query">'+btn('find','Search inside text assets','link','file')+
    '<div class="filters">'+['All','Assets','Editable text','Images','Compiled'].map(f=>btn('filter',f,f===filter?'active':'')).join('')+'</div>'+
    '<div id="results"></div>','File explorer');
  $('#query').value=query;
  $('#query').oninput=e=>{ query=e.target.value; page=0; results(); };
  results();
}
function results(){
  const q=query.trim().toLowerCase();
  const matches=project.files.filter(([path,bytes,kind,allowed])=>{
    if(contentPaths && !contentPaths.has(path)) return false;
    if(!path.toLowerCase().includes(q)) return false;
    switch(filter){
      case 'Assets': return path.startsWith('assets/');
      case 'Editable text': return allowed && kind==='text' && bytes<=262144;
      case 'Images': return kind==='image';
      case 'Compiled': return /\.(dex|so|arsc)$/i.test(path);
      default: return true;
    }
  });
  const start=page*40;
  $('#results').innerHTML=(contentPaths?btn('clearFind','Clear search for “'+esc(term)+'”','soft wide','close'):'')+'<p>'+matches.length+' files'+(filter==='Editable text'&&!workspace.browser?' · Open a file to use AI':'')+'</p>'+
    '<div class="card files mt">'+(matches.length?matches.slice(start,start+40).map(item).join(''):'<p class="pad">No matching files. Try a different filter.</p>')+'</div>'+
    '<div class="between mt">'+(page?btn('prev','Previous','secondary'):'<span></span>')+(start+40<matches.length?btn('next','Next','secondary'):'')+'</div>';
}
function changes(){
  const list=project.files.filter(f=>Object.prototype.hasOwnProperty.call(edits,f[0]));
  const assets=project.files.some(f=>f[0].startsWith('assets/'));
  const designs=visualChanges();
  const designList=designs.map(d=>'<button class="item" data-op="v-open" data-path="'+esc(d.path)+'">'+badge('screen')+'<div class="grow">'+esc(d.name)+'<p>Open to export XML</p></div>'+icon('arrow')+'</button>').join('');
  render('changes',btn('p-save','Save a copy','soft wide','folder')+(designs.length?'<h2>Layout drafts</h2><div class="card files mt">'+designList+'</div><p class="mt">Export layouts individually. Asset ZIPs exclude these drafts.</p><br>':'')+'<div class="card pad"><h2>'+list.length+' changed files</h2><p class="mt">'+(workspace.browser?'Open an edited file and choose Extract saved file to download it. ZIP export requires Android.':'Save a ZIP for your Android source project. Your APK stays unchanged. Export before leaving this session.')+'</p>'+
    (list.length&&!workspace.browser?btn('export','Export changes','primary wide mt','save'):'')+
    (workspace.browser?'':assets?btn('all','Export all assets','secondary wide mt','folder'):'<p class="mt">No assets directory in this APK.</p>')+'</div>'+
    (list.length?'<section><h2>Review edits</h2><div class="card files">'+list.map(item).join('')+'</div></section>':btn('files','Browse files','soft wide mt','folder')),'Changes');
}
async function edit(f,from){
  const [path,bytes,kind,canEdit]=f;
  let data=null, reason='Compiled or unsupported format. Extract a copy to inspect it separately.';
  if(kind!=='binary'){
    try{ data=await request('read',{path}); }
    catch(e){ reason=e.message; }
  }
  origin=from; current=f;
  const editable=canEdit && data!==null && (!workspace.browser||kind==='text');
  const text=kind==='text' && data!==null;
  draft=text?data:'';
  const changed=Object.prototype.hasOwnProperty.call(edits,path);
  const playground=project.sample && path===sample;
  render('editor','<h2>'+esc(base(path))+'</h2><p class="details">'+esc(path)+' · '+size(changed?edits[path]:bytes)+' · '+(editable?changed?'Edited':'Editable':'Read only')+'</p>'+
    (playground?'<div class="card pad mt"><h3>Welcome popup</h3><p>Toggle the sample dialog, then preview your draft.</p><div class="row mt">'+btn('toggle','Toggle popup','soft grow')+btn('preview','Preview','secondary grow')+'</div></div>':'')+
    (text?'<div class="between">'+btn('within','Find in file','link')+
        (editable && path.toLowerCase().endsWith('.json')?btn('pretty','Format JSON','link'):'')+'</div>':'')+
    (text?'<textarea id="source" aria-label="File content" autocorrect="off" autocapitalize="off" spellcheck="false"></textarea>':
      data?'<img class="preview mt" alt="Asset preview">':'<p class="pad card mt">'+esc(reason)+'</p>')+
    (editable && text?'<div class="row mt">'+(workspace.browser?'':btn('ai','AI edit','soft grow','ai'))+btn('save','Save edit','primary grow','edit')+'</div>':
      editable?btn('replace','Replace image','wide primary mt','image'):'')+
    btn('extract','Extract saved file','wide secondary mt','save')+
    (changed?btn('undo','Restore original','wide danger mt'):'')+
    '<p class="foot">Save edits to the session, then export from Changes.</p>','File details');
  if(text){ $('#source').value=data; $('#source').readOnly=!editable; draft=$('#source').value; }
  else if(data) $('.preview').src=data;
}
function config(){
  const obj=JSON.parse($('#source').value);
  if(!obj || typeof obj.showWelcomePopup!=='boolean' || typeof obj.title!=='string' ||
      typeof obj.message!=='string' || !/^#[0-9a-f]{6}$/i.test(String(obj.accent))) throw Error('Keep the sample fields and a six-digit hex color.');
  return obj;
}
function preview(){
  const obj=config();
  sheet('Sample preview',obj.showWelcomePopup?'<div class="card pad"><h2>'+esc(obj.title)+'</h2><p>'+esc(obj.message)+'</p>'+btn('dismiss','Continue')+'</div>':'<div class="card pad"><h3>Workspace opened</h3><p>The welcome popup is off.</p></div>');
  if(obj.showWelcomePopup) $('#overlay .primary').style.background=obj.accent;
}
function assistant(){
  if($('#source').value.length>12000) throw Error('AI supports up to 12,000 characters.');
  sheet('AI editor','<p>Describe your change. You’ll review a replacement before it reaches the editor.</p>'+
    '<textarea id="prompt" rows="4" maxlength="1200" aria-label="Instruction" placeholder="Make the welcome message shorter and friendlier"></textarea>'+
    '<p>Uses your OpenAI API key. Only your instruction and editor text are sent after confirmation. Remove sensitive data first.</p>'+
    btn('suggest','Review and send','primary wide','ai'));
}
function leave(){
  if(origin==='w-tools') workspace.dispatch('w-tools');
  else if(origin==='changes') changes();
  else if(origin==='overview') overview();
  else files();
}
function goBack(){
  if(pending) return true;
  if(!$('#overlay').hidden){ dismiss(); return true; }
  if(document.body.classList.contains('drawerOpen')){workspace.hideDrawer();return true;}
  if(view==='device'){workspace.dispatch('w-tools');return true;}
  if(view==='audit'){overview();return true;}
  if(view==='flow'){home();return true;}
  if(view==='source-lab'){workspace.dispatch('w-tools');return true;}
  if(view==='card-lab'){if(project)overview();else workspace.dispatch('w-tools');return true;}
  if(view==='app-info'){appDesk.list();return true;}
  if(view==='apps'||view.startsWith('w-')){home();return true;}
  if(view==='design'){ layoutLibrary(); return true; }
  if(view==='editor'){
    if($('#source') && $('#source').value!==draft) sheet('Discard your draft?',btn('discard','Discard draft','wide danger')+btn('dismiss','Keep editing'));
    else leave();
  } else if(view==='home'){
    if(!project) return false;
    sheet('Close this session?','<p>Save your edits before closing. Previously saved copies will be kept.</p>'+btn('p-save','Save a copy')+btn('closeNow','Close project','wide danger')+btn('dismiss','Keep working'));
  } else if(view==='overview') home();
  else overview();
  return true;
}
async function action(op,el){
  if(op.startsWith('r-'))return recipes.dispatch(op,el);
  if(op.startsWith('l-'))return lab.dispatch(op,el);
  if(op.startsWith('f-'))return flowStudio.dispatch(op,el);
  if(op.startsWith('e-'))return sourceDesk.dispatch(op,el);
  if(op.startsWith('c-'))return cardStudio.dispatch(op);
  if(op.startsWith('d-'))return dexDesk.dispatch(op,el);
  if(op.startsWith('a-')) return appDesk.dispatch(op,el);
  if(op.startsWith('p-')) return projectDesk.dispatch(op,el);
  if(op.startsWith('w-')) return workspace.dispatch(op,el);
  workspace.hideDrawer();
  if(!project&&['components','overview','changes'].includes(op))await openProject('demo');
  if(op==='components'&&view!=='overview') overview();
  if(op.startsWith('v-')) return designerAction(op,el);
  const path=current && current[0];
  switch(op){
    case 'dismiss': return dismiss();
    case 'back': return goBack();
    case 'discard': return leave();
    case 'home': return home();
    case 'help': return help();
    case 'import':
      if(count()) return sheet('Replace the current APK?','<p>Opening another package discards session edits.</p>'+btn('changes','Review changes')+btn('importNow','Discard and import','wide danger'));
      break;
    case 'importNow': break;
    case 'close': return sheet('Close project?','<p>All session edits will be lost.</p>'+btn('dismiss','Keep editing')+btn('closeNow','Close project','wide danger'));
    case 'closeNow': await request('close'); resetDesigner(); project=current=null; edits={}; return home();
    case 'overview': return overview();
    case 'changes': return changes();
    case 'files': case 'play': case 'assistant': case 'permissions': case 'images': return tool(op);
    case 'components': return components();
    case 'find':
      return sheet('Find text','<p>Search UTF-8 assets for visible copy or settings, such as “welcome”. Compiled dialogs and server content won’t appear.</p><input id="term" maxlength="100" placeholder="Text to find">'+btn('search','Find files'));
    case 'search': {
      const input=$('#term').value.trim();
      const found=await request('search',{term:input});
      term=input; contentPaths=new Set(found); query=''; filter='All'; page=0;
      return files();
    }
    case 'clearFind': contentPaths=null; page=0; return results();
    case 'filter':
      filter=el.textContent; page=0;
      document.querySelectorAll('.filters button').forEach(b=>b.classList.toggle('active',b===el));
      return results();
    case 'prev': case 'next': page+=op==='next'?1:-1; results(); return window.scrollTo(0,0);
    case 'edit': return edit(project.files.find(f=>f[0]===el.dataset.file),view);
    case 'export': case 'all':
      await request('export',{only:op==='export'}); return notice('ZIP exported');
    case 'extract': await request('extract',{path}); return notice('File extracted');
    case 'replace': case 'undo':
      edits=await request(op,{path});
      contentPaths=null;
      await edit(current,origin);
      return notice(op==='undo'?'Original restored':'Image updated');
    case 'save': {
      const value=$('#source').value;
      if(path.toLowerCase().endsWith('.json')) JSON.parse(value);
      if(project.sample && path===sample) config();
      edits=await request('save',{path,value});
      contentPaths=null;
      await edit(current,origin);
      return notice('Saved to this session');
    }
    case 'within':
      return sheet('Find in file','<input id="needle" placeholder="Exact text" maxlength="200">'+btn('locate','Find next'));
    case 'locate': {
      const needle=$('#needle').value;
      if(!needle) throw Error('Enter text first');
      const area=$('#source'), value=area.value;
      let at=value.indexOf(needle,area.selectionEnd);
      if(at<0) at=value.indexOf(needle);
      if(at<0) throw Error('Text not found');
      dismiss();
      area.focus();
      area.setSelectionRange(at,at+needle.length);
      const mirror=document.createElement('div');
      const styles=getComputedStyle(area);
      Object.assign(mirror.style,{position:'absolute',visibility:'hidden',font:styles.font,
        lineHeight:styles.lineHeight,width:styles.width,padding:styles.padding,
        whiteSpace:'pre-wrap',overflowWrap:'anywhere'});
      mirror.textContent=value.slice(0,at)+'|';
      document.body.appendChild(mirror);
      area.scrollTop=Math.max(0,mirror.offsetHeight-area.clientHeight/2);
      mirror.remove();
      return;
    }
    case 'pretty': {
      const area=$('#source');
      const parsed=JSON.parse(area.value);
      if(/\d{16,}/.test(area.value)) throw Error('Formatting may alter large numbers. Use the raw text instead.');
      area.value=JSON.stringify(parsed,null,2);
      return;
    }
    case 'toggle': {
      const obj=config();
      obj.showWelcomePopup=!obj.showWelcomePopup;
      $('#source').value=JSON.stringify(obj,null,2);
      return notice('Welcome popup '+(obj.showWelcomePopup?'on':'off'));
    }
    case 'preview': return preview();
    case 'ai': return assistant();
    case 'suggest': {
      const prompt=$('#prompt').value.trim(), value=$('#source').value;
      if(!prompt) throw Error('Enter an instruction first.');
      const suggestion=await request('ai',{value,prompt});
      if(suggestion===value) return notice('No changes suggested');
      sheet('Review suggestion','<h3>Before</h3><pre id="before"></pre><h3>After</h3><pre id="after"></pre>'+
        btn('apply','Use in editor')+btn('dismiss','Keep original','secondary wide'));
      $('#before').textContent=value;
      $('#after').textContent=suggestion;
      return;
    }
    case 'apply': $('#source').value=$('#after').textContent; dismiss(); return notice('Review your draft before saving');
    default: return;
  }
  await openProject('import');
  overview();
}
document.addEventListener('click',event=>{
  if(pending) return;
  if(event.target===$('#overlay')) return dismiss();
  const el=event.target.closest('button[data-op]');
  if(el && !el.disabled) action(el.dataset.op,el).catch(error=>{
    if(error.message!=='cancel') notice(error instanceof SyntaxError?'Invalid JSON. Check punctuation and quotes.':error.message);
  });
});
workspace.init();
home();
