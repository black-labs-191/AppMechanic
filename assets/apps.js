'use strict';
// Only cache the visible list for this session. Every native action re-resolves the identity.
const appDesk=(()=>{
  let rows=null,detail=null,term='',filter='All',order='Name',page=0,icons={},timer;
  const browser=!!window.StudioPreview;
  const stamp=t=>t?new Date(t).toLocaleDateString():'Unavailable';
  const pair=(k,v)=>'<div class="line"><p>'+esc(k)+'</p><b>'+esc(v??'Unavailable')+'</b></div>';
  const identity=()=>({name:detail.name,versionCode:detail.versionCode,updated:detail.updated});
  const picture=name=>icons[name]?.startsWith('data:image/png;base64,')?
    '<img class="appIcon" alt="" src="'+esc(icons[name])+'">':badge('box','teal');
  const select=(id,label,values,current)=>'<select id="'+id+'" aria-label="'+label+'">'+
    values.map(v=>'<option '+(v===current?'selected':'')+'>'+v+'</option>').join('')+'</select>';
  async function list(refresh=false){
    workspace.hideDrawer();
    if(!rows||refresh){
      const incoming=await request('appList');
      rows=incoming;icons={};page=0;
    }
    render('apps','<div class="between"><h1>'+(browser?'Package lab':'Installed apps')+'</h1>'+
      (browser?'':round('a-refresh','Refresh apps','refresh'))+'</div><p>'+
      (browser?'Browser preview · Built from the signed AppMechanic APK. No access to your device.':
        rows.length+' visible to Android in this profile. Some packages may be hidden.')+
      '</p><input id="appSearch" aria-label="Find apps" class="mt" type="search" placeholder="Search by app or package">'+
      '<div class="row mt appFilters">'+select('appFilter','Filter apps',browser?['All']:['All','User','System','Split','Disabled'],filter)+
      select('appOrder','Sort apps',browser?['Name','Package']:['Name','Package','Recently installed','Recently updated','Most splits'],order)+'</div><div id="appRows"></div>');
    $('#appSearch').value=term;
    $('#appSearch').oninput=e=>{term=e.target.value;page=0;show();};
    $('#appFilter').onchange=e=>{filter=e.target.value;page=0;show();};
    $('#appOrder').onchange=e=>{order=e.target.value;page=0;show();};
    show();
  }
  function show(){
    const matches=rows.filter(r=>(filter==='All'||(filter==='User'&&!r.system)||(filter==='System'&&r.system)||
      (filter==='Split'&&r.splitCount)||(filter==='Disabled'&&!r.enabled))&&
      (r.label+' '+r.name).toLowerCase().includes(term.trim().toLowerCase()));
    matches.sort((a,b)=>(order==='Most splits'&&b.splitCount-a.splitCount)||
      (order==='Recently installed'&&b.installed-a.installed)||(order==='Recently updated'&&b.updated-a.updated)||
      (order==='Package'?a.name.localeCompare(b.name):a.label.localeCompare(b.label)));
    const group=matches.slice(page*16,page*16+16);
    $('#appRows').innerHTML='<div class="between mt"><p>'+matches.length+' results</p><div class="row">'+
      (page?btn('a-prev','Previous','link'):'')+(matches.length>16*(page+1)?btn('a-next','Next','link'):'')+
      '</div></div><section class="card files">'+(group.map(a=>
        '<button class="item" data-op="a-details" data-name="'+esc(a.name)+'"><span class="appArt">'+picture(a.name)+
        '</span><div class="grow"><h3>'+esc(a.label)+'</h3><p>'+esc(a.name)+'</p><p>'+
        (browser?'Signed sample':a.system?'System':'User')+(a.splitCount?' · '+a.splitCount+' splits':'')+
        (a.version?' · '+esc(a.version):'')+(a.enabled?'':' · Disabled')+'</p></div>'+icon('arrow')+'</button>').join('')||
        '<p class="pad">No matching apps. Try another filter.</p>')+'</section>';
    clearTimeout(timer);
    const names=group.map(r=>r.name).filter(n=>!(n in icons));
    if(!browser&&names.length)timer=setTimeout(async()=>{
      if(view!=='apps'||pending)return;
      try{
        const loaded=await request('appIcons',{names});
        icons={...icons,...loaded};
        document.querySelectorAll('#appRows [data-name]').forEach(b=>b.querySelector('.appArt').innerHTML=picture(b.dataset.name));
      }catch(e){notice('Icons unavailable. You can still open app details.');}
    },230);
  }
  function group(title,content){
    return '<details class="card appFold"><summary>'+esc(title)+'</summary>'+content+'</details>';
  }
  function info(a){
    detail=a;
    const inv=a.inventory,parts=a.parts;
    const split=parts.length>1;
    const total=parts.reduce((n,r)=>n+r.size,0);
    const fixed=(title,value)=>'<div><b>'+esc(value)+'</b><p>'+title+'</p></div>';
    render('app-info','<div class="card pad"><div class="row">'+picture(a.name)+'<div class="grow"><h2>'+esc(a.label)+
      '</h2><p>'+esc(a.name)+'</p></div></div><div class="packageStats">'+fixed('Version',a.version||'—')+
      fixed('Total APKs',size(total))+fixed('Target SDK',a.target)+'</div>'+
      (browser?'<p>Offline sample · Installation and grant state unavailable.</p>':'')+
      (split?'<p>Studio opens the base APK only. Back up the complete set to retain split files.</p>':'')+
      btn('a-open','Open in Studio','primary wide mt','folder')+
      '<div class="choices mt">'+btn('a-project','Create project','soft','plus')+
      btn('a-base','Export base APK','secondary','save')+
      (split?btn('a-set','Back up all APKs','secondary','save'):'')+
      btn('a-report','JSON report','secondary','file')+'</div></div>'+
      '<section class="card pad"><h3>Package details</h3>'+pair('Version code',a.versionCode)+pair('Minimum SDK',a.min)+
      (browser?'':pair('Installed',stamp(a.installed))+pair('Updated',stamp(a.updated))+pair('Installer',a.installer)+
        pair('Debuggable',a.debuggable?'Yes':'No')+pair('Network config',a.networkConfig))+
      pair('Native ABIs',inv.abis.join(', ')||(inv.partial?'Unknown':'None found'))+
      pair('Resources / assets / DEX',[inv.resources,inv.assets,inv.dex].join(' / '))+
      (inv.partial?'<p>Some package files could not be indexed.</p>':'')+'</section>'+
      group('Permissions · '+a.permissions.length,a.permissions.map(p=>pair(p.name,p.granted==null?'Declared':p.granted?'Granted':'Not granted')).join('')||'<p>No declared permissions.</p>')+
      group('Components · '+a.components.length,'<input type="search" id="componentSearch" placeholder="Name or type" aria-label="Filter components"><div id="componentRows"></div>')+
      group('Signing certificates · '+a.certificates.length,a.certificates.map(c=>
        (c.subject?pair('Subject',c.subject)+pair('Expires',stamp(c.expires)):'')+'<p>SHA-256</p><code>'+esc(c.sha256)+'</code>').join('')||'<p>Certificate information unavailable.</p>')+
      group('APK files · '+parts.length,parts.map(p=>pair(p.name,size(p.size))).join(''))+
      group('Native libraries · '+inv.nativeCount,inv.libraries.map(path=>'<p>'+esc(path)+'</p>').join('')+
        (inv.nativeCount>inv.libraries.length?'<p>List truncated. See file explorer for base APK entries.</p>':'')+
        (!inv.nativeCount?'<p>No libraries in the indexed entries.</p>':''))+
      (browser?'':'<section class="choices">'+(a.launchable?btn('a-launch','Launch app','soft','launch'):'')+
        btn('a-settings','System settings','secondary','settings')+'</section>'),'App details');
    function components(){
      const q=$('#componentSearch').value.trim().toLowerCase();
      const found=a.components.filter(c=>(c.name+' '+c.type).toLowerCase().includes(q));
      $('#componentRows').innerHTML='<p>'+found.length+' matches · Showing up to 100</p>'+
        found.slice(0,100).map(c=>pair(c.name,c.type+(c.exported?' · Exported':'')+(c.enabled===false?' · Disabled':''))).join('');
    }
    $('#componentSearch').oninput=components;components();
  }
  async function dispatch(op,el){
    switch(op){
      case 'a-list':return list();
      case 'a-refresh':return list(true);
      case 'a-prev':case 'a-next':page+=op==='a-next'?1:-1;show();window.scrollTo(0,0);return;
      case 'a-details':return info(await request('appInfo',{name:el.dataset.name}));
      case 'a-open':case 'a-project':
        if(count())return sheet('Switch projects?','<p>Switching discards edits in the active session. Existing copies stay intact.</p>'+
          btn('p-save','Save a copy')+btn(op+'-confirm','Discard and switch','danger wide'));
        return dispatch(op+'-confirm');
      case 'a-open-confirm':case 'a-project-confirm':
        await openProject('appOpen',identity());
        overview();
        if(op==='a-project-confirm')return projectDesk.dispatch('p-save',el||document.body);
        return;
      case 'a-launch':case 'a-settings':return request(op==='a-launch'?'appLaunch':'appSettings',identity());
      case 'a-base':case 'a-set':case 'a-report':
        await request({'a-base':'appBase','a-set':'appSet','a-report':'appReport'}[op],identity());
        return notice(browser?'Download requested':'Export complete');
    }
  }
  return {dispatch,list,count:()=>rows?.length};
})();
