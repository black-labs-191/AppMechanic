'use strict';
// Registry keys map to existing dispatch handlers. Native capabilities never appear
// as runnable commands in the offline browser edition.
const workspace=(()=>{
  const browser=!!window.StudioPreview;
  const catalog=[
    ['v-start','Live designer','Select and style layout controls','screen','teal','Design'],
    ['files','File explorer','Browse and extract package files','folder','blue','Inspect'],
    ['assistant','AI editor','Request a text edit with OpenAI','ai','','Design','android'],
    ['images','Image studio',browser?'Preview image assets':'Preview and replace image assets','image','orange','Design'],
    ['permissions','Permissions','Review declared access','shield','teal','Inspect'],
    ['components','Components','Activities, services and providers','box','blue','Inspect'],
    ['play','Popup playground','Edit the sample welcome dialog','sliders','orange','Design','sample'],
    ['changes','Changes','Review edits and export drafts','edit','','Project'],
    ['overview','Package details','Version, SDKs and file counts','box','teal','Project']
  ].filter(t=>!browser||t[6]!=='android');
  const tabs=[['home','Home','home'],['w-tools','Tools','grid'],['w-projects','Projects','folder'],['w-settings','Settings','settings']];
  const accents=['Lagoon','Blue','Iris','Rose','Amber'];
  const defaults={theme:'Light',accent:'Lagoon',density:'Comfortable',motion:true,pins:catalog.slice(0,4).map(t=>t[0])};
  let prefs={...defaults},events=[],recent=[],unread=false,category='All',search='';
  let pinUndo=[],pinRedo=[];
  function read(){
    try{
      const d=JSON.parse(window.Mechanic?.appearance?.()||localStorage.getItem('appearance')||'{}');
      if(['Light','Dark','AMOLED'].includes(d.theme)) prefs.theme=d.theme;
      if(accents.includes(d.accent)) prefs.accent=d.accent;
      if(d.density==='Compact') prefs.density=d.density;
      if(d.motion===false) prefs.motion=false;
      if(Array.isArray(d.pins)) prefs.pins=[...new Set(d.pins)].filter(id=>catalog.some(t=>t[0]===id)).slice(0,6);
    }catch(e){ /* Private browser sessions can deny storage. */ }
    apply();
  }
  function apply(){
    const root=document.documentElement;
    Object.assign(root.dataset,{theme:prefs.theme,accent:prefs.accent,density:prefs.density,motion:String(prefs.motion)});
    window.Mechanic?.bars?.(prefs.theme);
  }
  function persist(){
    apply();
    const text=JSON.stringify(prefs);
    try{
      if(window.Mechanic?.appearance) window.Mechanic.saveAppearance(text);
      else localStorage.setItem('appearance',text);
    }catch(e){notice('Settings apply to this session only.');}
  }
  function init(){
    const system=window.Mechanic?.systemColors?.()?.split(',')||[];
    if(system.length===3&&system.every(validHex)){
      accents.push('System');
      system.forEach((color,i)=>document.documentElement.style.setProperty('--system-'+i,color));
    }
    Object.assign(paths,{
      menu:'M3 6h18M3 12h13M3 18h18',
      bell:'M4 17h16l-2-3V9a6 6 0 0 0-12 0v5ZM10 20q2 3 4 0M12 3V2',
      grid:'M3 3h7v7H3ZM14 3h7v7h-7ZM3 14h7v7H3ZM14 14h7v7h-7Z',
      settings:'M4 7h4m6 0h6M4 17h6m6 0h4M14 7a3 3 0 1 1-6 0 3 3 0 1 1 6 0M16 17a3 3 0 1 1-6 0 3 3 0 1 1 6 0',
      search:'M18 10a8 8 0 1 1-16 0 8 8 0 1 1 16 0ZM16 16l6 6',
      pin:'M8 3h8l-1 7 4 4H5l4-4ZM12 14v8',check:'M4 12l5 5L20 6',
      clock:'M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0M12 6v6l4 2',
      next:'M4 12h16M14 6l6 6-6 6'
    });
    read();
    $('#scrim').onclick=hideDrawer;
    document.addEventListener('keydown',e=>{
      if(e.key==='Escape') goBack();
      if((e.ctrlKey||e.metaKey)&&e.key.toLowerCase()==='k'&&!pending&&!isEditor()){
        e.preventDefault();hideDrawer();library();$('#findTool').focus();
      }
    });
    window.addEventListener('resize',()=>{if(innerWidth>=1100) hideDrawer();});
  }
  const isEditor=()=>view==='editor'||view==='design';
  function hideDrawer(){
    document.body.classList.remove('drawerOpen');
    $('#scrim').hidden=true;
    $('main').inert=false;
    $('nav').inert=false;
  }
  function navButton([id,title,symbol]){
    const active=view===id || (id==='w-projects'&&['overview','changes','files','library'].includes(view));
    return '<button data-op="'+id+'" '+(active?'class="active" aria-current="page"':'')+'><span>'+icon(symbol)+'</span>'+title+'</button>';
  }
  function chrome(title){
    hideDrawer();
    const editor=isEditor();
    document.body.dataset.view=view;
    document.body.classList.toggle('tabs',!editor);
    const titlebar=title?'<div class="row">'+round('back','Back','back')+'<h2>'+title+'</h2></div>':
      '<div class="row">'+round('w-menu','Open navigation','menu')+logo+'</div>';
    $('header').innerHTML=titlebar+'<div class="row">'+(editor?round('help','Help','help'):
      round('w-search','Search tools','search')+round('w-activity','Activity','bell'))+'</div>';
    if(project&&['library','files','overview','changes'].includes(view)){
      const links=[['overview','Overview'],['files','Files'],['changes','Changes ('+count()+')']];
      $('header').insertAdjacentHTML('afterend','<div class="projectLinks">'+links.map(([id,text])=>btn(id,text,id===view?'soft':'link')).join('')+'</div>');
    }
    $('nav').hidden=editor;
    $('nav').innerHTML=tabs.map(navButton).join('');
    $('aside').hidden=editor;
    $('aside').innerHTML='<div class="between">'+logo+round('w-hide','Close navigation','close')+'</div><div class="rail">'+
      tabs.map(navButton).join('')+
      (project?'<p class="eyebrow">Workspace</p>'+[['overview','Overview','box'],['files','Files','folder'],['changes','Changes ('+count()+')','edit']].map(navButton).join(''):'')+
      '<p class="eyebrow">Studio</p>'+[['w-activity','Activity','bell'],['help','Help & about','help']].map(navButton).join('')+'</div>'+
      '<p class="asideFoot">'+(browser?'Browser preview · Sample only':'Android · On device')+'<br>AppMechanic 1.2.0</p>';
    document.body.classList.toggle('unread',unread);
  }
  function toolButton(t){
    const [id,name,desc,symbol,color]=t;
    return '<button class="tile" data-op="'+id+'" draggable="true" data-shortcut="'+id+'"><span class="between">'+
      badge(symbol,color)+icon('launch')+'</span><h3>'+name+'</h3><p>'+desc+'</p></button>';
  }
  function listRow(id,name,desc,symbol,color=''){
    return btn(id,badge(symbol,color)+'<div class="grow"><h3>'+esc(name)+'</h3><p>'+esc(desc)+'</p></div>'+icon('arrow'),'item');
  }
  function recentRows(){
    const live=project?listRow('overview',project.name,project.files.length+' files · '+count()+' changes · Open','box','teal'):'';
    const previous=recent.filter(r=>r.id!==project?.recentId).map(r=>
      listRow('w-recent-'+r.id,r.name,'Reopen original · '+size(r.size),'clock','blue')).join('');
    const sampleRow=project?.sample?'':listRow('w-demo','AppMechanic sample','Built-in APK · Explore a dialog','screen','blue');
    return '<div class="card files">'+live+previous+sampleRow+'</div>';
  }
  let session=0;
  function rememberProject(info){
    session++;
    if(!info.recentId || !/^[a-z0-9-]{1,64}$/i.test(info.recentId)) return;
    recent=[{id:info.recentId,name:info.name,size:info.size},...recent.filter(r=>r.id!==info.recentId)].slice(0,5);
  }
  function dashboard(){
    const primary=browser?btn('v-start','Try designer','primary','screen'):btn('import','Import APK or ZIP','primary','plus');
    const usable=prefs.pins.map(id=>catalog.find(t=>t[0]===id)).filter(visible);
    render('home','<div class="hero"><img src="layers.svg" alt=""><div class="tag"><i class="dot"></i>'+(browser?'Browser preview':'On device')+'</div>'+
      '<h1>APK workspace</h1><p>'+(browser?'Explore the built-in sample and edit its layout.':'Inspect packages and design screens visually.')+'</p>'+primary+'</div>'+
      '<section><div class="between"><h2>Shortcuts</h2>'+btn('w-pins','Customize','link','settings')+'</div>'+
      (usable.length?'<div class="grid quick">'+usable.map(toolButton).join('')+'</div>':btn('w-tools','Browse tools','secondary wide','grid'))+'</section>'+
      '<section><div class="between"><h2>Recent projects</h2>'+btn('w-projects','View all','link','next')+'</div>'+recentRows()+'</section>'+
      (project?'<section class="card item">'+badge('edit')+'<div class="grow"><h3>'+count()+' changes</h3><p>Saved in this session</p></div>'+btn('changes','Review','link')+'</section>':'')+
      '<footer>'+icon('lock')+(browser?'Offline sample · Import and AI require Android':'Local by default · AI is optional')+'</footer>');
    let source;
    document.querySelectorAll('[data-shortcut]').forEach(tile=>{
      tile.ondragstart=e=>{source=tile.dataset.shortcut;e.dataTransfer.setData('text/plain',source);};
      tile.ondragend=()=>{source=null;};
      tile.ondragover=e=>{if(source)e.preventDefault();};
      tile.ondrop=e=>{
        e.preventDefault();
        if(!source||source===tile.dataset.shortcut)return;
        reorder(source,tile.dataset.shortcut);dashboard();notice('Shortcuts reordered');
      };
    });
  }
  function visible(t){return t && (t[6]!=='sample'||!project||project.sample);}
  function projects(){
    render('w-projects','<h1>Projects</h1><p>Recently opened in this session. Reopening loads the original file.</p>'+
      (browser?'':btn('import','Import APK or ZIP','primary mt','plus'))+'<section>'+recentRows()+'</section>'+
      (project?btn('changes','Review changes ('+count()+')','soft wide mt','edit')+btn('close','Close project','danger wide mt'):''));
  }
  function library(){
    render('w-tools','<h1>Tool library</h1><p>'+(project?esc(project.name):'Tools open the built-in sample until you import a project.')+'</p>'+
      '<input id="findTool" class="mt" type="search" aria-label="Search tools" placeholder="Search by tool or task">'+
      '<div class="filters">'+['All','Design','Inspect','Project'].map(k=>btn('w-category',k,k===category?'active':'')).join('')+'</div><div id="matches"></div>');
    $('#findTool').value=search;
    $('#findTool').oninput=e=>{search=e.target.value;results();};
    results();
  }
  function results(){
    const found=catalog.filter(visible).filter(t=>(category==='All'||t[5]===category)&&t.slice(1).join(' ').toLowerCase().includes(search.trim().toLowerCase()));
    $('#matches').innerHTML=found.length?'<div class="card files">'+found.map(([id,title,desc,symbol,color])=>
      '<div class="row toolRow">'+listRow(id,title,desc,symbol,color)+pinButton(id,title)+'</div>').join('')+'</div>':
      '<p class="card pad">No matches. Clear the filter or try another task.</p>';
  }
  function pinButton(id,title){
    const pinned=prefs.pins.includes(id);
    return '<button class="round '+(pinned?'pinned':'')+'" data-op="w-pin" data-id="'+id+'" aria-label="'+(pinned?'Unpin ':'Pin ')+title+'" aria-pressed="'+pinned+'">'+icon('pin')+'</button>';
  }
  function setPins(next){
    pinUndo.push(prefs.pins); if(pinUndo.length>30)pinUndo.shift();
    pinRedo=[]; prefs.pins=next;persist();
  }
  function reorder(id,target){
    const next=prefs.pins.slice(),a=next.indexOf(id),b=next.indexOf(target);
    if(a<0||b<0)return;
    next.splice(b,0,next.splice(a,1)[0]);setPins(next);
  }
  function pins(){
    const ordered=[...prefs.pins,...catalog.map(t=>t[0]).filter(id=>!prefs.pins.includes(id))];
    sheet('Customize shortcuts','<p>Pin up to six. Use the arrows to reorder, or drag cards on the dashboard.</p>'+
      '<div class="row">'+(pinUndo.length?btn('w-undo','Undo','link','undo'):'')+(pinRedo.length?btn('w-redo','Redo','link','redo'):'')+'</div>'+
      ordered.map((id,i)=>{
        const t=catalog.find(t=>t[0]===id);
        const move=(dir,label,symbol)=>'<button class="move" aria-label="'+label+' '+t[1]+'" data-op="w-move" data-i="'+i+'" data-dir="'+dir+'">'+symbol+'</button>';
        return '<div class="line"><b class="grow">'+t[1]+'</b>'+(i<prefs.pins.length?
          (i?move(-1,'Move up','↑'):'')+(i<prefs.pins.length-1?move(1,'Move down','↓'):''):'')+pinButton(id,t[1])+'</div>';
      }).join('')+btn('dismiss','Done','primary wide'));
  }
  function settings(){
    const choice=(key,label,items)=>'<section class="card pad"><h3>'+label+'</h3><div class="choices mt">'+items.map(value=>
      '<button data-op="w-set" data-key="'+key+'" data-value="'+value+'" aria-pressed="'+(prefs[key]===value)+'">'+
      (key==='accent'?'<i data-accent="'+value+'"></i>':'')+value+'</button>').join('')+'</div></section>';
    render('w-settings','<h1>Settings</h1><p>Personalize your studio</p>'+choice('theme','Appearance',['Light','Dark','AMOLED'])+
      choice('accent','Accent color',accents)+choice('density','Interface density',['Comfortable','Compact'])+
      '<section class="card pad"><div class="between"><h3>Motion</h3><button role="switch" aria-label="Motion" aria-checked="'+prefs.motion+'" data-op="w-motion"><i></i></button></div>'+
      '<p>Reduced motion preferences on your device take priority.</p></section>'+
      '<section class="card files">'+listRow('w-pins','Shortcuts','Choose and order tools','grid')+listRow('help','Help & about','AppMechanic AI Pro · 1.2.0','help','blue')+'</section>');
  }
  function log(label,status,destination){
    events.unshift({label,status,destination,time:new Date().toLocaleTimeString([], {hour:'2-digit',minute:'2-digit'})});
    events.length=Math.min(events.length,30);
    unread=true;document.body.classList.add('unread');
  }
  function activity(){
    unread=false;document.body.classList.remove('unread');
    sheet('Activity','<p>Latest operations in this session</p>'+(events.length?events.map(e=>'<div class="line"><div class="grow"><h3>'+
      esc(e.label)+'</h3><p>'+esc(e.status)+' · '+esc(e.time)+'</p></div>'+
      (e.destination&&e.project===session&&project?btn(e.destination,'Review','link'):'')+'</div>').join(''):'<p>No operations yet.</p>')+
      (events.length?btn('w-clear','Clear activity','secondary wide'):''));
  }
  const names={import:'Package import',demo:'Sample workspace',recent:'Reopen original',save:'Save asset',replace:'Replace image',export:'Export assets',layoutExport:'Export layout',extract:'Extract file',ai:'AI suggestion',undo:'Restore asset',close:'Close project',layout:'Read layout',search:'Text search',layoutFind:'Layout search'};
  function finish(op,error){
    if(!names[op])return;
    log(names[op],error?(error==='cancel'?'Canceled':'Failed'):'Completed',!error&&['save','replace','undo','export'].includes(op)?'changes':null);
    events[0].project=session;
  }
  function progress(id,label){
    if(pending?.id===id) $('#busy').textContent=label;
  }
  let nextId;
  async function dispatch(op,el){
    hideDrawer();
    switch(op){
      case 'w-menu':
        document.body.classList.add('drawerOpen');$('#scrim').hidden=false;
        $('main').inert=true;$('nav').inert=true;$('aside button').focus();return;
      case 'w-hide':return;
      case 'w-tools':return library();
      case 'w-search':search='';category='All';library();$('#findTool').focus();return;
      case 'w-projects':return projects();
      case 'w-category':
        category=el.textContent;
        document.querySelectorAll('.filters button').forEach(b=>b.classList.toggle('active',b===el));
        return results();
      case 'w-settings':return settings();
      case 'w-set':prefs[el.dataset.key]=el.dataset.value;persist();return settings();
      case 'w-motion':prefs.motion=!prefs.motion;persist();return settings();
      case 'w-activity':return activity();
      case 'w-clear':events=[];return activity();
      case 'w-pins':return pins();
      case 'w-move':{
        const i=Number(el.dataset.i);reorder(prefs.pins[i],prefs.pins[i+Number(el.dataset.dir)]);break;
      }
      case 'w-pin':{
        const id=el.dataset.id;
        if(prefs.pins.includes(id))setPins(prefs.pins.filter(x=>x!==id));
        else if(prefs.pins.length<6)setPins([...prefs.pins,id]);
        else return notice('Unpin a shortcut first. The maximum is six.');
        if(view==='w-tools'&&$('#overlay').hidden)return results();
        break;
      }
      case 'w-undo':pinRedo.push(prefs.pins);prefs.pins=pinUndo.pop();persist();break;
      case 'w-redo':pinUndo.push(prefs.pins);prefs.pins=pinRedo.pop();persist();break;
      case 'w-confirm':await openProject(nextId?'recent':'demo',{recentId:nextId});return overview();
      default:
        if(op==='w-demo'||op.startsWith('w-recent-')){
          nextId=op==='w-demo'?null:op.slice(9);
          if(count())return sheet('Switch projects?','<p>Export your edits first. Opening the original will discard session changes.</p>'+btn('changes','Review changes')+btn('w-confirm','Discard and switch','wide danger'));
          return dispatch('w-confirm');
        }
        return;
    }
    if(view==='home')dashboard();
    pins();
  }
  return {init,chrome,dashboard,rememberProject,dispatch,finish,progress,hideDrawer,browser,names};
})();
