'use strict';
// Layouts are plain data. Imported XML, scripts and classes never enter the WebView.
const layouts = new Map();
const palette = ['#6545ed','#1657ce','#00765f','#ba355c','#c45709','#20233c'];
const widgets = {text:'TextView',button:'Button',switch:'Switch',input:'EditText',image:'TextView'};
let labelMatches=null, labelQuery='';
let canvas, selected=0, layoutQuery='', showingOriginal=false;
let undoStack=[], redoStack=[], layoutFilter='All';
let deviceMode='phone';
const screenHistory=new Map();
const componentLibrary=new Map();
const VISUAL_SCHEMA='appmechanic.visual.v1';
let pendingVisualProposal=null;
let visualRevision=0;
const visualProposalSchema='appmechanic.visual.operations.v1';
function visualId(path,index){let h=2166136261;const v=path+'#'+index;for(let i=0;i<v.length;i++){h^=v.charCodeAt(i);h=Math.imul(h,16777619);}return 'component_'+(h>>>0).toString(36);}
function canonicalModel(model,path){const clean=normalized(model),seen=new Set(clean.rows.map(r=>r.id).filter(Boolean));if(seen.size!==clean.rows.filter(r=>r.id).length)throw Error('Duplicate component ID');clean.rows.forEach((r,i)=>{if(r.id)return;let n=i,id=visualId(path,n);while(seen.has(id))id=visualId(path,++n);seen.add(id);r.id=id;});return clean;}
let componentSerial=0;
function freshComponentId(path,rows){const used=new Set(rows.map(r=>r.id));let id;do{id=visualId(path,'new_'+(++componentSerial));}while(used.has(id));return id;}
function screenId(path){return 'screen_'+visualId(path,0).slice('component_'.length);}
function visualDocument(){return {schema:VISUAL_SCHEMA,version:1,screens:[...layouts.values()].filter(d=>d.custom||modified(d)).map(d=>({id:screenId(d.path),path:d.path,name:d.name,custom:!!d.custom,model:canonicalModel(d.model,d.path),original:canonicalModel(d.original,d.path)}))};}
function validateVisualDocument(doc){if(!doc||doc.schema!==VISUAL_SCHEMA||doc.version!==1||!Array.isArray(doc.screens)||doc.screens.length>40)throw Error('Unsupported visual project format');const seen=new Set();return doc.screens.map(d=>{if(!d||typeof d.path!=='string'||!d.path||d.path.length>240||typeof d.name!=='string'||d.name.length>240||seen.has(d.path))throw Error('Invalid screen path');seen.add(d.path);if(!d.custom&&!(project.layouts||[]).some(x=>x[0]===d.path))throw Error('Unknown APK layout: '+d.path);if(d.id!==undefined&&d.id!==screenId(d.path))throw Error('Screen ID does not match path');return {path:d.path,name:d.name,custom:!!d.custom,model:canonicalModel(d.model,d.path),original:canonicalModel(d.original,d.path)};});}
function validateVisualProposal(proposal){
 if(!proposal||proposal.schema!=='appmechanic.visual.operations.v1'||!Array.isArray(proposal.operations)||proposal.operations.length<1||proposal.operations.length>100)throw Error('Unsupported visual proposal');
 const staged=new Map();
 for(const op of proposal.operations){
  if(!op||!['set-property','insert-control','remove-control','move-control','set-screen'].includes(op.type)||typeof op.screen!=='string')throw Error('Invalid operation');
  const d=layouts.get(op.screen)||[...layouts.values()].find(item=>screenId(item.path)===op.screen);if(!d)throw Error('Open the target screen first: '+op.screen);
  const path=d.path;
  if(!staged.has(path))staged.set(path,canonicalModel(d.model,d.path));
  const model=staged.get(path),rows=model.rows;
  if(op.type==='set-screen'){
   if(!['popup','hidden','accent'].includes(op.property))throw Error('Invalid screen property');
   model[op.property]=op.value;
  }else if(op.type==='insert-control'){
   if(!Number.isInteger(op.index)||op.index<0||op.index>rows.length||rows.length>=160)throw Error('Invalid insert position');
   const value=canonicalModel({popup:false,hidden:false,accent:model.accent,rows:[op.control]},path).rows[0];if(!op.control.id)value.id=freshComponentId(path,rows);
   if(rows.some(r=>r.id===value.id))throw Error('Duplicate component ID');
   rows.splice(op.index,0,value);
  }else{
   const index=rows.findIndex(r=>r.id===op.componentId);
   if(index<0)throw Error('Component not found: '+op.componentId);
   if(op.type==='remove-control')rows.splice(index,1);
   if(op.type==='set-property'){
    if(!['label','kind','size','align','color','width','padding','margin','enabled','group','target'].includes(op.property))throw Error('Property is not editable');
    rows[index][op.property]=op.value;
   }
   if(op.type==='move-control'){
    if(!Number.isInteger(op.index)||op.index<0||op.index>=rows.length)throw Error('Invalid destination');
    rows.splice(op.index,0,rows.splice(index,1)[0]);
   }
  }
  staged.set(path,canonicalModel(model,path));
 }
 return staged;
}
function applyVisualProposal(proposal){
 const staged=validateVisualProposal(proposal),previous=new Map();
 for(const [path,model] of staged){const d=layouts.get(path);previous.set(path,copyModel(d.model));}
 for(const [path,model] of staged){
  const d=layouts.get(path);
  if(canvas?.path===path){remember();d.model=model;normalizeSelection();}
  else {const h=screenHistory.get(path)||{undo:[],redo:[],selected:0,selectedRows:[]};h.undo.push({model:previous.get(path),selected:h.selected,selectedRows:[...(h.selectedRows||[])]});if(h.undo.length>25)h.undo.shift();h.redo=[];screenHistory.set(path,h);d.model=model;}
 }
 if(canvas&&staged.has(canvas.path)){showingOriginal=false;paint();reveal();}
 visualRevision++;
 return staged.size;
}
const reviewedVisualProposals=new WeakSet();
function reviewVisualProposal(proposal){const staged=validateVisualProposal(proposal);const review={proposal:copyModel(proposal),revision:visualRevision,fingerprints:[...staged.keys()].map(path=>[path,JSON.stringify(layouts.get(path).model)]),screens:[...staged.keys()]};reviewedVisualProposals.add(review);return review;}
function applyReviewedVisualProposal(review){if(!review||!reviewedVisualProposals.has(review)||review.revision!==visualRevision||review.fingerprints.some(([path,value])=>JSON.stringify(layouts.get(path)?.model)!==value))throw Error('Proposal review is stale');reviewedVisualProposals.delete(review);return applyVisualProposal(review.proposal);}
const VisualEditorBridge=Object.freeze({
  version:1,
  exportProject:()=>copyModel(visualDocument()),
  validateProject:doc=>copyModel(validateVisualDocument(doc)),
  importProject:doc=>importVisualDocument(doc),
  exportProposal:operations=>({schema:visualProposalSchema,operations:copyModel(operations)}),
  validateProposal:proposal=>[...validateVisualProposal(proposal)].map(([path,model])=>({screen:path,model:copyModel(model)})),
  reviewProposal:proposal=>reviewVisualProposal(proposal),
  applyReviewedProposal:review=>applyReviewedVisualProposal(review),
  listScreens:()=>[...layouts.values()].map(d=>({id:screenId(d.path),path:d.path,name:d.name,popup:d.model.popup,hidden:d.model.hidden})),
  getScreen:path=>{const d=layouts.get(path);return d?copyModel({id:screenId(path),path,name:d.name,model:canonicalModel(d.model,path)}):null;}
});
function importVisualDocument(doc){const incoming=validateVisualDocument(doc);if(layouts.size+incoming.filter(d=>!layouts.has(d.path)).length>40)throw Error('Maximum 40 screens');for(const d of incoming)if(layouts.has(d.path)&&modified(layouts.get(d.path)))throw Error('Edited screen conflict: '+d.path);incoming.forEach(d=>{layouts.set(d.path,d);screenHistory.delete(d.path);});visualRevision++;if(canvas&&layouts.has(canvas.path)){canvas=layouts.get(canvas.path);undoStack=[];redoStack=[];selectRows(canvas.model.rows.length?[0]:[]);paint();}return incoming.length;}

function moveSelectedRows(destination){const rows=canvas.model.rows,indices=[...selectedRows].sort((a,b)=>a-b);if(!indices.length||destination<0||destination>rows.length)return;const group=indices.map(i=>rows[i]);const insertion=destination-indices.filter(i=>i<destination).length;if(indices.every((v,i)=>v===indices[0]+i)&&insertion===indices[0])return;editRows(items=>{const rest=items.filter((_,i)=>!selectedRows.has(i));items.splice(0,items.length,...rest.slice(0,insertion),...group,...rest.slice(insertion));selectRows(group.map((_,i)=>insertion+i));});}

const screenTemplates={Welcome:[['text','Welcome'],['text','Get started'],['button','Continue']],Settings:[['text','Preferences'],['switch','Notifications'],['switch','Compact layout'],['button','Save']],Form:[['text','Contact details'],['input','Full name'],['input','Email'],['button','Submit']],'Confirmation dialog':[['text','Confirm action'],['text','Do you want to continue?'],['button','Cancel'],['button','Confirm']]};

function normalizeSelection(){const n=canvas.model.rows.length;selectedRows=new Set([...selectedRows].filter(i=>Number.isInteger(i)&&i>=0&&i<n));selected=n?Math.min(Math.max(selected,0),n-1):0;if(n&&!selectedRows.size&&!multiMode)selectedRows.add(selected);if(selectedRows.size&&!selectedRows.has(selected))selected=[...selectedRows][0];}
function selectRows(indices){selectedRows=new Set(indices);selected=indices[0]??0;normalizeSelection();}
function editRows(fn){remember();fn(canvas.model.rows);canvas.model=canonicalModel(canvas.model,canvas.path);normalizeSelection();paint();reveal();}

let selectedRows=new Set(), clipboard=[], multiMode=false;
const devicePresets={phone:340,tablet:600,wide:960};
const dialogName=name=>/popup|dialog|bottom_sheet|alert|popover/i.test(name);
const copyModel=model=>JSON.parse(JSON.stringify(model));
const validHex=s=>typeof s==='string' && /^#[0-9a-f]{6}$/i.test(s);
const modified=d=>JSON.stringify(d.model)!==JSON.stringify(d.original);
const visualChanges=()=>Array.from(layouts.values()).filter(modified);

function resetDesigner(){
  layouts.clear(); visualRevision++; labelMatches=null; labelQuery='';
  canvas=null;
  layoutQuery=''; layoutFilter='All';
  undoStack=[]; redoStack=[]; screenHistory.clear();componentLibrary.clear();pendingVisualProposal=null;selectedRows.clear();clipboard=[];multiMode=false;
}
function layoutLibrary(){
  const screens=project.layouts||[];
  render('library','<div class="between"><div><span class="eyebrow">Design studio</span><h1>Layouts</h1></div>'+
    btn('v-new','New','soft','plus')+'</div><p>'+screens.length+' XML layouts · Static previews only</p>'+
    '<input class="mt" id="layoutSearch" aria-label="Find layout" placeholder="Search screens, dialogs and menus">'+
    btn('v-find','Find by visible text','link','file')+
    '<div class="filters">'+['All','Dialogs','Menus','Edited'].map(t=>btn('v-filter',t,t===layoutFilter?'active':'')).join('')+
    '</div><div id="layoutList"></div>','Live preview');
  $('#layoutSearch').value=layoutQuery;
  $('#layoutSearch').oninput=e=>{layoutQuery=e.target.value; layoutResults();};
  layoutResults();
}
function layoutResults(){
  const rows=[...(project.layouts||[])];
  for(const d of layouts.values()) if(d.custom) rows.unshift([d.path,d.name]);
  const found=rows.filter(([path,name])=>{
    if(labelMatches && !labelMatches.has(path)) return false;
    if(!(path+' '+name).toLowerCase().includes(layoutQuery.toLowerCase().trim())) return false;
    if(layoutFilter==='Edited') return layouts.has(path)&&modified(layouts.get(path));
    if(layoutFilter==='Dialogs') return dialogName(name);
    if(layoutFilter==='Menus') return /menu|option|setting|pref|list/i.test(name);
    return true;
  });
  $('#layoutList').innerHTML=(labelMatches?btn('v-clear','Clear “'+esc(labelQuery)+'”','soft wide','close'):'')+'<p>'+found.length+' matches</p><div class="files card mt" id="screens"></div>';
  let start=0;
  function more(){
    const part=found.slice(start,start+32);
    start+=part.length;
    $('#screens').insertAdjacentHTML('beforeend',part.map(([path,name])=>
      '<button class="item" data-op="v-open" data-path="'+esc(path)+'">'+badge('screen',dialogName(name)?'':'blue')+
      '<div class="grow"><h3>'+esc(name)+'</h3><p>'+esc(path)+'</p></div>'+
      (layouts.has(path)&&modified(layouts.get(path))?'<span class="pill">Edited</span>':icon('arrow'))+'</button>').join(''));
    if(start<found.length){
      $('#screens').insertAdjacentHTML('beforeend','<button class="wide link" id="moreLayouts">Load more</button>');
      $('#moreLayouts').onclick=e=>{e.target.remove();more();};
    }
  }
  if(found.length) more();
  else $('#screens').innerHTML='<p class="pad">No matching static XML layouts. You can create a mockup with New. Screens built in code or loaded remotely cannot be reconstructed here.</p>';
}
function normalized(model){
  if(!model || !Array.isArray(model.rows) || model.rows.length>160 || !validHex(model.accent) ||
     typeof model.popup!=='boolean' || typeof model.hidden!=='boolean') throw Error('Check popup, hidden, accent and rows. Maximum 160 elements.');
  const rows=model.rows.map(r=>{
    if(!r || typeof r.kind!=='string' || !Object.prototype.hasOwnProperty.call(widgets,r.kind) || typeof r.label!=='string' ||
       r.label.length>512 || !Number.isInteger(r.size) || r.size<10 || r.size>36 ||
       !['left','center','right'].includes(r.align) || (r.color!==''&&!validHex(r.color)))
      throw Error('Check element type, label, alignment, color or size (10–36).');
    const id=r.id===undefined?'':r.id;if(typeof id!=='string'||(id&&!/^component_[a-zA-Z0-9_-]{1,64}$/.test(id)))throw Error('Invalid component ID');
    return {id,kind:r.kind,label:r.label,size:r.size,align:r.align,color:r.color,
      width:r.width===undefined?'match':(['match','wrap'].includes(r.width)?r.width:(()=>{throw Error('Invalid control width.');})()),
      padding:r.padding===undefined?12:(Number.isInteger(r.padding)&&r.padding>=0&&r.padding<=48?r.padding:(()=>{throw Error('Padding must be 0–48.');})()),
      margin:r.margin===undefined?4:(Number.isInteger(r.margin)&&r.margin>=0&&r.margin<=32?r.margin:(()=>{throw Error('Spacing must be 0–32.');})()),
      enabled:r.enabled!==false,
      group:r.group===undefined?'':(typeof r.group==='string'&&(!r.group||/^[a-zA-Z0-9_-]{1,32}$/.test(r.group))?r.group:(()=>{throw Error('Invalid group.');})()),
      target:r.target===undefined?'':(typeof r.target==='string'&&r.target.length<=240?r.target:(()=>{throw Error('Invalid target.');})())};
  });
  return {popup:model.popup,hidden:model.hidden,accent:model.accent,rows};
}
function newRow(kind,label,i){
  return {id:'',kind,label,size:i===0&&kind==='text'?21:15,align:kind==='button'?'center':'left',color:'',width:'match',padding:12,margin:4,enabled:true,group:'',target:''};
}
async function design(path,custom=false){
  if(!layouts.has(path)){
    const record=(project.layouts||[]).find(f=>f[0]===path);
    if(!custom&&!record) throw Error('Layout not found');
    const name=custom?path:record[1];
    const elements=custom?[]:await request('layout',{path});
    const model=canonicalModel({popup:custom||dialogName(name),hidden:false,accent:palette[0],
      rows:elements.map((r,i)=>({...newRow(r.kind,r.label,i),color:validHex(r.color)?r.color:''}))},path);
    // Keep edits, discard unused previews.
    for(const [key,d] of layouts) if(!modified(d)&&!d.custom) layouts.delete(key);
    if(layouts.size>=40) {
      const spare=Array.from(layouts.values()).find(d=>!modified(d));
      if(spare) layouts.delete(spare.path);
    }
    if(layouts.size>=40) throw Error('Export and reset a draft first. Limit of 40 open designs.');
    layouts.set(path,{path,name,model,original:copyModel(model),custom});
  }
  canvas=layouts.get(path);
  const saved=screenHistory.get(path)||{undo:[],redo:[],selected:0,selectedRows:[]};
  undoStack=saved.undo; redoStack=saved.redo; selected=saved.selected;selectedRows=new Set(saved.selectedRows||[]);multiMode=false;showingOriginal=false;
  render('design','<div class="between"><div class="grow"><span class="eyebrow">Static layout</span><h2>'+esc(canvas.name)+'</h2></div>'+
    btn('v-export','XML','primary','save')+'</div>'+
    '<div class="row designTools">'+btn('v-undo','Undo','link','undo')+btn('v-redo','Redo','link','redo')+
    '<span class="grow"></span>'+btn('v-compare','Original','link')+btn('v-advanced','Advanced','link')+'</div>'+
    '<div class="designModes" role="group" aria-label="Preview device">'+
    Object.keys(devicePresets).map(k=>btn('v-device',k+' · '+devicePresets[k]+'px',k===deviceMode?'active':'soft')).join('')+
    btn('v-library','All screens','link')+'</div>'+ 
    '<div class="row designTools">'+btn('v-proposal','Review operations','soft')+btn('v-data','Project data','soft')+btn('v-template','Templates','soft')+btn('v-components','Components','soft')+btn('v-bulk','Bulk edit','soft')+btn('v-inline','Edit text','soft')+'</div>'+ 
    '<div class="visualWorkspace"><div><div id="stage"></div><div id="v-hierarchy"></div></div><div id="inspector"></div></div>'+
    btn('v-copy-flow','Copy controls to app builder','soft wide mt','box')+
    '<p class="foot">A copy uses a vertical layout and text in place of images. Buttons start as counters. Original logic and permissions stay out of the copy.</p>'+
    '<p class="foot">Tap a control to edit. This mockup approximates layout and text. Export XML separately for your source project.</p>','Live designer');
  paint();
}
function persistHistory(){if(canvas)screenHistory.set(canvas.path,{undo:undoStack,redo:redoStack,selected,selectedRows:[...selectedRows]});}
function remember(){
  visualRevision++;
  undoStack.push({model:copyModel(canvas.model),selected,selectedRows:[...selectedRows]});
  if(undoStack.length>25) undoStack.shift();
  redoStack=[];persistHistory();
}
function historyStep(from,to){
  if(!from.length) return;
  visualRevision++;
  to.push({model:copyModel(canvas.model),selected,selectedRows:[...selectedRows]});if(to.length>25)to.shift();
  const entry=from.pop();
  canvas.model=entry.model;
  selected=entry.selected;selectedRows=new Set(entry.selectedRows||[selected]);
  normalizeSelection();persistHistory();paint();
}
function knownScreens(){return [...new Set([...(project.layouts||[]).map(x=>x[0]),...[...layouts.values()].filter(x=>x.custom).map(x=>x.path)])];}
function navigationRows(){return [...layouts.values()].flatMap(d=>d.model.rows.map((r,i)=>({source:d.name,sourcePath:d.path,index:i,label:r.label||widgets[r.kind],target:r.target})).filter(x=>x.target));}
function navigationSummary(){const paths=new Set(knownScreens()),links=navigationRows();return '<p>'+links.length+' mapped control links across '+layouts.size+' loaded screens. Links are editor metadata, not executable navigation.</p>'+ (links.length?'<div class="visualTree">'+links.map(x=>'<div class="navEdge"><b>'+esc(x.source)+'</b> / '+esc(x.label)+'<span>→ '+esc(x.target)+'</span>'+(paths.has(x.target)?'':'<em>Missing target</em>')+'</div>').join('')+'</div>':'<p>No navigation links have been configured.</p>');}
function screenOptions(current){
  const all=[...(project.layouts||[]),...[...layouts.values()].filter(x=>x.custom).map(x=>[x.path,x.name])];
  return all.filter(([path])=>path!==canvas.path).map(([path,name])=>'<option value="'+esc(path)+'"'+(current===path?' selected':'')+'>'+esc(name)+'</option>').join('')+(current&&!all.some(([path])=>path===current)?'<option value="'+esc(current)+'" selected>Missing: '+esc(current)+'</option>':'');
}
function colorFor(row,model){
  return row.color || (row.kind==='button'?'#ffffff':'#222541');
}
function scene(){
  const m=showingOriginal?canvas.original:canvas.model;
  const layer=m.hidden?'<p class="noLayer">Layer removed</p>':
    '<div class="surface '+(m.popup?'floating':'')+'" role="group" aria-label="'+(m.popup?'Dialog controls':'Screen controls')+'">'+m.rows.map((r,i)=>
      '<button data-op="v-select" data-index="'+i+'" class="block '+r.kind+(selectedRows.has(i)&&!showingOriginal?' chosen':'')+
      '" style="font-size:'+r.size+'px;text-align:'+r.align+';color:'+colorFor(r,m)+';width:'+(r.width==='wrap'?'auto':'100%')+';padding:'+r.padding+'px;margin:'+r.margin+'px auto;opacity:'+(r.enabled?1:.45)+'" '+(showingOriginal?'disabled':'')+'>'+
      (r.kind==='image'?icon('image'):'')+'<span>'+esc(r.label||'…')+'</span>'+
      (r.kind==='switch'?'<i></i>':'')+'</button>').join('')+
      (m.rows.length?'':'<p>Add an element to start.</p>')+'</div>';
  const scroll=$('.viewport')?.scrollTop||0;
  $('#stage').innerHTML='<div class="canvas device-'+deviceMode+'" style="--accent:'+m.accent+'"><div class="between status"><span>9:41</span><i></i><span>▰ ▰</span></div>'+
    '<div class="viewport '+(m.popup?'dialogMode':'')+'">'+layer+'</div><div class="handle"></div></div>';
  $('.viewport').scrollTop=scroll;
  let start=null;
  if(!showingOriginal)document.querySelectorAll('.block').forEach(block=>{
    block.draggable=true;
    block.ondragstart=e=>{start=Number(block.dataset.index);e.dataTransfer.effectAllowed='move';e.dataTransfer.setData('application/x-appmechanic-row',String(start));};
    block.ondragend=()=>{start=null;};
    block.ondblclick=e=>{e.preventDefault();selected=Number(block.dataset.index);selectedRows=new Set([selected]);designerAction('v-inline',block);};
    block.ondragover=e=>{if(start!==null){e.preventDefault();e.dataTransfer.dropEffect='move';}};
    block.ondrop=e=>{
      e.preventDefault();
      const end=Number(block.dataset.index);
      if(start===null||start===end)return;
      if(selectedRows.has(start)&&selectedRows.size>1)return moveSelectedRows(end);
      remember();
      m.rows.splice(end,0,m.rows.splice(start,1)[0]);selected=end;selectedRows=new Set([end]);
      paint();
    };
  });
  const surface=$('#stage .surface');
  if(surface&&!showingOriginal){surface.ondragover=e=>{if(start!==null)e.preventDefault();};
    surface.ondrop=e=>{if(start===null||e.target.closest('.block'))return;e.preventDefault();if(selectedRows.has(start)&&selectedRows.size>1)return moveSelectedRows(m.rows.length);remember();
      m.rows.push(m.rows.splice(start,1)[0]);selected=m.rows.length-1;selectedRows=new Set([selected]);paint();};}
  $('[data-op="v-undo"]').disabled=showingOriginal||!undoStack.length;
  $('[data-op="v-redo"]').disabled=showingOriginal||!redoStack.length;
  $('[data-op="v-export"]').disabled=showingOriginal;
  $('[data-op="v-copy-flow"]').disabled=showingOriginal;
  $('[data-op="v-advanced"]').disabled=showingOriginal;
  $('[data-op="v-compare"]').textContent=showingOriginal?'Edited':'Original';
}
function paint(){
  dismiss();normalizeSelection();scene();
  const m=canvas.model, row=m.rows[selected];
  persistHistory();
  const tree=$('#v-hierarchy');
  tree.innerHTML='<div class="card inspectorPad"><div class="between"><b>Component hierarchy</b>'+btn('v-all','Select all','link')+'</div>'+
    '<div class="visualTree">'+m.rows.map((r,i)=>'<button data-op="v-select" data-index="'+i+'" class="'+(selectedRows.has(i)?'picked':'')+'">'+
      '<small>'+(i+1)+'</small> '+esc(r.group?'['+r.group+'] ':'')+esc(r.label||widgets[r.kind])+'</button>').join('')+'</div>'+
    '<p class="foot">Tap to select. Use Multi-select to add or remove controls.</p></div>';
  const panel=$('#inspector');
  if(showingOriginal){
    tree.innerHTML='';panel.innerHTML='<p class="pad card">Viewing the original reconstruction. Tap Edited to continue.</p>';
    return;
  }
  let quick='';
  if(row&&!m.hidden){
    quick='<div class="between"><h3>Quick edit · '+esc(widgets[row.kind])+'</h3>'+(workspace.browser?'':btn('v-ai','AI rewrite','link','ai'))+'</div>'+
      '<textarea id="labelEdit" maxlength="512" rows="2" aria-label="Selected label" placeholder="Label"></textarea>'+ 
      '<div class="designProperties"><label>Width<select id="vWidth"><option value="match">Fill width</option><option value="wrap">Fit content</option></select></label>'+ 
      '<label>Padding <input id="vPadding" type="number" min="0" max="48"></label>'+ 
      '<label>Spacing <input id="vMargin" type="number" min="0" max="32"></label>'+ 
      '<label><input id="vEnabled" type="checkbox"> Enabled</label></div>'+
      '<div class="between rowActions">'+btn('v-multi',multiMode?'Finish selecting':'Multi-select',multiMode?'active':'soft')+btn('v-copy','Copy','soft')+btn('v-paste','Paste','soft')+'</div>'+ 
      '<div class="between rowActions">'+btn('v-align-left','Left','soft')+btn('v-align-center','Center','soft')+btn('v-align-right','Right','soft')+'</div>'+ 
      '<div class="between rowActions">'+btn('v-up','↑','soft')+btn('v-down','↓','soft')+btn('v-clone','Duplicate','soft grow')+btn('v-remove','Remove','danger')+'</div>';
  }
  panel.innerHTML='<div class="between">'+btn('v-popup',m.popup?'Popup ▾':'Screen ▾','link')+
    (m.hidden?'':btn('v-add','Add control','link','plus'))+btn('v-duplicate-screen','Duplicate screen','link')+btn('v-navigation','Navigation','link')+
    btn('v-hide',m.hidden?'Restore':m.popup?'Remove popup':'Hide screen',m.hidden?'link':'danger')+'</div>'+
    '<div class="card inspectorPad">'+quick+'<div class="between"><b>Accent</b><div class="row swatches">'+
    palette.map(c=>'<button aria-label="Accent '+c+'" data-op="v-color" data-color="'+c+'" style="background:'+c+'" class="'+(m.accent===c?'picked':'')+'"></button>').join('')+
    '</div></div>'+btn('v-reset','Reset design','link wide')+'</div>';
  if(row&&!m.hidden){
    $('#labelEdit').value=row.label;
    const properties=$('.designProperties');
    properties.insertAdjacentHTML('beforeend','<label>Group<input id="vGroup" maxlength="32" placeholder="Group name"></label>'+ 
      '<label>Navigate to<select id="vTarget"><option value="">No navigation</option>'+screenOptions(row.target)+'</select></label>');
    $('#vGroup').value=row.group;$('#vTarget').value=row.target;
    $('#vGroup').onchange=e=>{const name=e.target.value.trim();if(name&&!/^[a-zA-Z0-9_-]{1,32}$/.test(name))throw Error('Group: letters, numbers, _ and - only.');remember();canvas.model.rows[selected].group=name;paint();};
    $('#vTarget').onchange=e=>{remember();canvas.model.rows[selected].target=e.target.value;paint();};
    $('#vWidth').value=row.width;$('#vPadding').value=row.padding;$('#vMargin').value=row.margin;$('#vEnabled').checked=row.enabled;
    for(const [id,key] of [['vWidth','width'],['vPadding','padding'],['vMargin','margin'],['vEnabled','enabled']]){
      $('#'+id).onchange=e=>{const next=copyModel(canvas.model);next.rows[selected][key]=key==='enabled'?e.target.checked:key==='width'?e.target.value:Number(e.target.value);
        const valid=normalized(next);remember();canvas.model=valid;paint();};
    }
    $('#labelEdit').onfocus=()=>{ $('#labelEdit').dataset.clean='1'; };
    $('#labelEdit').oninput=e=>{
      if(e.target.dataset.clean!=='0') remember();
      e.target.dataset.clean='0'; row.label=e.target.value; scene();
    };
    $('[data-op="v-paste"]').disabled=!clipboard.length||m.rows.length+clipboard.length>160;
    $('[data-op="v-copy"]').disabled=!selectedRows.size;
    $('[data-op="v-remove"]').disabled=!selectedRows.size;
    $('[data-op="v-up"]').disabled=selected===0;
    $('[data-op="v-down"]').disabled=selected===m.rows.length-1;
  }
}
function xmlLabel(str){
  // Escape XML attributes, not JavaScript strings. Preserve literal user text.
  return str.replace(/[\u0000-\u0008\u000b\u000c\u000e-\u001f]/g,'')
    .replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;')
    .replace(/"/g,'&quot;').replace(/'/g,'&apos;').replace(/\r/g,'&#13;').replace(/\n/g,'&#10;');
}
function layoutXml(model){
  // Only emit fixed Android widget names. No handlers or imported class names.
  const xml=['<?xml version="1.0" encoding="utf-8"?>',
    '<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"',
    '    android:orientation="vertical" android:padding="20dp"',
    '    android:layout_width="match_parent" android:layout_height="'+(model.popup?'wrap_content':'match_parent')+'"',
    '    android:visibility="'+(model.hidden?'gone':'visible')+'">'];
  for(const r of model.rows){
    const attr=r.kind==='input'?'hint':'text';
    xml.push('    <'+widgets[r.kind]+' android:layout_width="'+(r.width==='wrap'?'wrap_content':'match_parent')+'" android:layout_height="wrap_content"',
      '        android:'+attr+'="'+xmlLabel(r.label)+'" android:textSize="'+r.size+'sp"',
      '        android:gravity="'+r.align+'" android:enabled="'+r.enabled+'" android:padding="'+r.padding+'dp" android:layout_margin="'+r.margin+'dp" android:textColor="'+colorFor(r,model)+'"'+
      (r.kind==='button'?' android:backgroundTint="'+model.accent+'"':'')+' />');
  }
  return xml.concat('</LinearLayout>','').join('\n');
}
function reveal(){
  const item=$('.chosen');
  if(item){
    const box=$('.viewport');
    box.scrollTop+=item.getBoundingClientRect().top-box.getBoundingClientRect().top-50;
  }
}
async function designerAction(op,el){
  if(op==='v-start'){
    if(!project) await openProject('demo');
    if(project.sample&&project.layouts?.length===1) return design(project.layouts[0][0]);
    return layoutLibrary();
  }
  if(op==='v-open') return design(el.dataset.path);
  if(op==='v-library') return layoutLibrary();
  if(op==='v-device'){deviceMode=el.textContent.trim().split(' · ')[0];document.querySelectorAll('.designModes button').forEach(b=>b.classList.toggle('active',b===el));return scene();}
  if(op==='v-clear'){ labelQuery=''; labelMatches=null; return layoutResults(); }
  if(op==='v-find'){
    return sheet('Find by visible text','<p>Enter a phrase from the original screen. Searches readable static XML labels and hints. Dynamic text and unsaved drafts are excluded.</p>'+
      '<input id="labelQuery" maxlength="100" placeholder="For example, Welcome">'+btn('v-search','Search layouts'));
  }
  if(op==='v-search'){
    const query=$('#labelQuery').value.trim();
    if(!query) throw Error('Enter a word or phrase.');
    labelMatches=new Set(await request('layoutFind',{term:query}));
    labelQuery=query; layoutQuery=''; layoutFilter='All'; return layoutLibrary();
  }
  if(op==='v-new'){
    labelMatches=null; layoutQuery=''; layoutFilter='All';
    let number=1;
    while(layouts.has('Mockup '+number)) number++;
    return design('Mockup '+number,true);
  }
  if(op==='v-filter'){
    layoutFilter=el.textContent;
    document.querySelectorAll('.filters button').forEach(b=>b.classList.toggle('active',b===el));
    return layoutResults();
  }
  const m=canvas.model, rows=m.rows, row=rows[selected];
  if(op==='v-compare'){showingOriginal=!showingOriginal;return paint();}
  if(showingOriginal) return;
  switch(op){
    case 'v-proposal':return sheet('Structured visual operations','<p>Paste a versioned operation proposal. Validation happens before approval. No proposal is applied automatically.</p>'+btn('v-export-proposal','Export proposal template','secondary wide')+'<textarea id="visualOps" rows="12" spellcheck="false" aria-label="Visual operations JSON"></textarea>'+btn('v-review-proposal','Validate and review','primary wide'));
    case 'v-export-proposal':{const d=canvas,first=d.model.rows[0];$('#visualOps').value=JSON.stringify({schema:visualProposalSchema,operations:first?[{type:'set-property',screen:d.path,componentId:canonicalModel(d.model,d.path).rows[0].id,property:'label',value:first.label}]:[{type:'set-screen',screen:d.path,property:'popup',value:d.model.popup}]},null,2);return;}
    case 'v-review-proposal':{const proposal=JSON.parse($('#visualOps').value);const staged=validateVisualProposal(proposal);pendingVisualProposal=reviewVisualProposal(proposal);return sheet('Approve visual changes','<p>'+proposal.operations.length+' operations across '+staged.size+' screens. All operations are validated together and can be undone by screen.</p>'+btn('v-approve-proposal','Apply approved changes','primary wide')+btn('dismiss','Cancel','secondary wide'));}
    case 'v-approve-proposal':{if(!pendingVisualProposal)throw Error('No reviewed proposal');const n=applyReviewedVisualProposal(pendingVisualProposal);pendingVisualProposal=null;dismiss();notice(n+' screens updated');return;}
    case 'v-data':return sheet('Visual project data','<p>Export versioned JSON or paste a document to import. Conflicting edits are rejected.</p>'+btn('v-data-export','Show export JSON','secondary wide')+'<textarea id="visualData" rows="12" spellcheck="false" aria-label="Visual project JSON"></textarea>'+btn('v-data-import','Import validated JSON','primary wide'));
    case 'v-data-export':$('#visualData').value=JSON.stringify(visualDocument(),null,2);return;
    case 'v-data-import':{const n=importVisualDocument(JSON.parse($('#visualData').value));dismiss();notice(n+' screens imported');return;}
    case 'v-template':return sheet('Screen templates',Object.keys(screenTemplates).map(name=>'<button class="secondary wide" data-op="v-use-template" data-name="'+esc(name)+'">'+esc(name)+'</button>').join(''));
    case 'v-use-template':{const name=el.dataset.name,template=screenTemplates[name];if(!template)throw Error('Unknown template');remember();canvas.model=normalized({popup:/dialog/i.test(name),hidden:false,accent:m.accent,rows:template.map(([kind,label],i)=>newRow(kind,label,i))});selectRows([0]);paint();return;}
    case 'v-components':return sheet('Reusable components','<input id="componentName" maxlength="48" placeholder="Component name">'+btn('v-save-component','Save selection','primary wide')+[...componentLibrary].map(([name,items])=>'<button class="secondary wide" data-op="v-insert-component" data-name="'+esc(name)+'">'+esc(name)+' · '+items.length+' controls</button>').join(''));
    case 'v-save-component':{const name=$('#componentName').value.trim();if(!/^[a-zA-Z0-9 _-]{1,48}$/.test(name))throw Error('Invalid component name');if(!selectedRows.size)throw Error('Select controls first');if(componentLibrary.size>=30&&!componentLibrary.has(name))throw Error('Maximum 30 components');componentLibrary.set(name,copyModel([...selectedRows].sort((a,b)=>a-b).map(i=>rows[i])));dismiss();notice('Component saved');return;}
    case 'v-insert-component':{const items=componentLibrary.get(el.dataset.name);if(!items)throw Error('Component not found');if(rows.length+items.length>160)throw Error('Maximum 160 controls');const at=rows.length?selected+1:0;editRows(list=>{list.splice(at,0,...normalized({popup:false,hidden:false,accent:m.accent,rows:copyModel(items)}).rows);selectRows(items.map((_,i)=>at+i));});return;}
    case 'v-bulk':{if(!selectedRows.size)throw Error('Select controls first');return sheet('Bulk properties','<label>Alignment<select id="bulkAlign"><option value="keep">Keep existing</option><option>left</option><option>center</option><option>right</option></select></label><label>Width<select id="bulkWidth"><option value="keep">Keep existing</option><option value="match">Fill</option><option value="wrap">Fit</option></select></label><label>Text size<input id="bulkSize" type="number" min="10" max="36" placeholder="Keep existing"></label><label>Padding<input id="bulkPadding" type="number" min="0" max="48" placeholder="Keep existing"></label><label>Spacing<input id="bulkMargin" type="number" min="0" max="32" placeholder="Keep existing"></label>'+btn('v-apply-bulk','Apply','primary wide'));}
    case 'v-apply-bulk':{const indices=[...selectedRows],changes={};for(const [id,key] of [['bulkAlign','align'],['bulkWidth','width'],['bulkSize','size'],['bulkPadding','padding'],['bulkMargin','margin']]){const v=$('#'+id).value;if(v&&v!=='keep')changes[key]=['size','padding','margin'].includes(key)?Number(v):v;}const next=copyModel(m);for(const i of indices)Object.assign(next.rows[i],changes);const valid=normalized(next);remember();canvas.model=valid;selectedRows=new Set(indices);paint();return;}
    case 'v-inline':{if(!row)throw Error('Select a control');sheet('Edit canvas text','<textarea id="inlineLabel" maxlength="512" rows="3"></textarea>'+btn('v-apply-inline','Apply text','primary wide'));$('#inlineLabel').value=row.label;return;}
    case 'v-apply-inline':{const value=$('#inlineLabel').value;remember();rows[selected].label=value;paint();return;}
    case 'v-copy-flow':return flowStudio.convert(canvas);
    case 'v-select': {const i=Number(el.dataset.index);if(!Number.isInteger(i)||i<0||i>=rows.length)return;
      if(multiMode){selectedRows.has(i)?selectedRows.delete(i):selectedRows.add(i);}else selectedRows=new Set([i]);
      selected=selectedRows.has(i)?i:([...selectedRows][0]??i);persistHistory();paint();return;}
    case 'v-multi':multiMode=!multiMode;if(!multiMode)selectedRows=new Set([selected]);paint();notice(multiMode?'Multi-selection enabled':'Multi-selection disabled');return;
    case 'v-all':selectedRows=new Set(rows.map((_,i)=>i));multiMode=true;paint();return;
    case 'v-copy':clipboard=[...selectedRows].sort((a,b)=>a-b).map(i=>copyModel(rows[i])).filter(Boolean);notice(clipboard.length+' controls copied');return;
    case 'v-paste':{if(!clipboard.length)return notice('Copy controls first');if(rows.length+clipboard.length>160)throw Error('Maximum 160 controls');const at=rows.length?selected+1:0;return editRows(items=>{items.splice(at,0,...copyModel(clipboard));selectRows(clipboard.map((_,i)=>at+i));});}
    case 'v-align-left':case 'v-align-center':case 'v-align-right':{if(!selectedRows.size)return;const indices=[...selectedRows],align=op.slice('v-align-'.length);return editRows(items=>{for(const i of indices)items[i].align=align;selectedRows=new Set(indices);});}
    case 'v-duplicate-screen':{if(layouts.size>=40)throw Error('Limit of 40 open designs');let n=1;let path;do{path=canvas.name+' copy '+n++;}while(layouts.has(path)||(project.layouts||[]).some(x=>x[0]===path));layouts.set(path,{path,name:path,model:copyModel(m),original:copyModel(m),custom:true});return design(path,true);}
    case 'v-navigation':return sheet('Screen navigation map',navigationSummary());
    case 'v-undo': return historyStep(undoStack,redoStack);
    case 'v-redo': return historyStep(redoStack,undoStack);
    case 'v-color': remember(); m.accent=el.dataset.color; break;
    case 'v-hide': remember(); m.hidden=!m.hidden; break;
    case 'v-popup': remember(); m.popup=!m.popup; break;
    case 'v-reset': remember(); canvas.model=copyModel(canvas.original);selectRows(canvas.model.rows.length?[0]:[]);break;
    case 'v-up': case 'v-down': {
      const to=selected+(op==='v-up'?-1:1);
      if(to<0||to>=rows.length) return;
      remember();
      rows.splice(to,0,rows.splice(selected,1)[0]); selected=to;
      break;
    }
    case 'v-remove': {const indices=[...selectedRows].sort((a,b)=>b-a);return editRows(items=>{for(const i of indices)items.splice(i,1);selectRows(items.length?[Math.min(indices[indices.length-1],items.length-1)]:[]);});}
    case 'v-add': return sheet('Add control',['text','button','switch','input','image'].map(k=>
      '<button class="secondary wide" data-op="v-insert" data-kind="'+k+'">'+(k==='image'?'Image placeholder':widgets[k])+'</button>').join(''));
    case 'v-insert': case 'v-clone':
      if(rows.length>=160) throw Error('The preview supports 160 controls.');
      remember();
      selected=rows.length?selected+1:0;
      rows.splice(selected,0,op==='v-clone'?copyModel(row):newRow(el.dataset.kind,'New '+el.dataset.kind,selected));selectRows([selected]);
      break;
    case 'v-advanced': {
      const choices=(title,id,values,active)=>'<label>'+title+'<select id="'+id+'">'+values.map(k=>'<option '+(active===k?'selected':'')+'>'+k+'</option>').join('')+'</select></label>';
      sheet('Appearance','<div class="visualForm">'+
        '<label>Accent<input type="color" id="layoutAccent" value="'+m.accent+'"></label>'+
        (row?'<label>Text size <output>'+row.size+'</output><input type="range" id="fontSize" min="10" max="36" value="'+row.size+'"></label>'+
        choices('Alignment','alignment',['left','center','right'],row.align)+choices('Control','widget',Object.keys(widgets),row.kind)+
        '<label>Text color<input type="color" id="textColor" value="'+colorFor(row,m)+'"></label><div class="styleExample"></div>':'')+
        '</div>'+btn('v-style','Apply appearance')+btn('v-json','Advanced JSON','link wide'));
      if(row) {
        const refresh=()=>{
          const example=$('.styleExample');
          example.textContent=row.label;
          $('output').textContent=$('#fontSize').value;
          Object.assign(example.style,{color:$('#textColor').value,fontSize:$('#fontSize').value+'px',textAlign:$('#alignment').value,
            background:$('#widget').value==='button'?$('#layoutAccent').value:'#fff'});
        };
        $('.visualForm').oninput=refresh;
        refresh();
      }
      return;
    }
    case 'v-style': {
      const next=copyModel(m);
      next.accent=$('#layoutAccent').value;
      if(row) Object.assign(next.rows[selected],{size:Number($('#fontSize').value),align:$('#alignment').value,
        kind:$('#widget').value,color:$('#textColor').value===colorFor(row,m)?row.color:$('#textColor').value});
      const valid=normalized(next);
      remember();canvas.model=valid;break;
    }
    case 'v-json':
      sheet('Advanced editor','<p>Edit the preview model. Each row has a label, type, text color, size (10–36) and alignment (left, center or right). Use six-digit hex colors.</p>'+
        '<textarea id="model" spellcheck="false" aria-label="Layout JSON" rows="14"></textarea>'+btn('v-apply','Apply to preview')+
        btn('v-xml','Inspect current XML','secondary wide'));
      $('#model').value=JSON.stringify(m,null,2);
      return;
    case 'v-apply': {
      const next=normalized(JSON.parse($('#model').value));
      remember(); canvas.model=next;selectRows(next.rows.length?[Math.min(selected,next.rows.length-1)]:[]);break;
    }
    case 'v-xml':
      sheet('Generated XML','<pre id="generated"></pre>'+btn('v-export','Export XML'));
      $('#generated').textContent=layoutXml(m);
      return;
    case 'v-export':
      await request('layoutExport',{value:layoutXml(m)});
      dismiss(); return notice('Source layout draft exported');
    case 'v-ai':
      sheet('Rewrite selected label','<p>Only the selected text and your instruction will go to OpenAI after confirmation.</p>'+
        '<pre id="originalLabel"></pre><input id="rewrite" maxlength="500" aria-label="Rewrite instruction" placeholder="Make this shorter and friendly">'+btn('v-request','Review and send','primary wide','ai'));
      $('#originalLabel').textContent=row.label;
      return;
    case 'v-request': {
      const prompt=$('#rewrite').value.trim();
      if(!prompt) throw Error('Add a rewrite instruction.');
      const text=await request('ai',{prompt,value:row.label});
      if(text.length>512) throw Error('The suggestion is too long for a label.');
      sheet('Review label','<h3>Before</h3><pre id="before"></pre><h3>After</h3><pre id="after"></pre>'+btn('v-use','Apply label')+btn('dismiss','Cancel','secondary wide'));
      $('#before').textContent=row.label; $('#after').textContent=text;
      return;
    }
    case 'v-use': remember(); row.label=$('#after').textContent; break;
    default: return;
  }
  normalizeSelection();paint();
  reveal();
}
