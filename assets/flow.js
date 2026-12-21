'use strict';
// Only validated data crosses the native boundary. The editor and automation share the same history.
const flowStudio=(()=>{
  const browser=!!window.StudioPreview;
  const types=['heading','text','button','card','field','switch','check','slider','progress','divider','space'];
  const labels=['Heading','Text','Button','Card','Text field','Switch','Checkbox','Slider','Progress','Divider','Space'];
  const choices=['open','back','dialog','count'];
  const clone=value=>JSON.parse(JSON.stringify(value));
  const uid=()=> 'app'+Array.from(crypto.getRandomValues(new Uint8Array(6)),x=>x.toString(16).padStart(2,'0')).join('');
  const fresh=(name='New project')=>({format:'studio.flow/1',id:uid(),name,accent:'#176B63',background:'#F4F8FA',
    pages:[{title:'Home',items:[{type:'heading',text:name},{type:'text',text:'Tap a control to edit it.'},
      {type:'button',text:'Get started',action:'count',align:'center'}]}]});
  let p=fresh(),page=0,selected=0,undo=[],redo=[],proposal,rows=[],mode='phone',drag=null,dirty=false;
  const current=()=>p.pages[page],items=()=>current().items,focus=()=>items()[selected];
  const ensure=(condition,message='Invalid project data.')=>{if(!condition)throw Error(message);};
  const text=(s,max)=>typeof s==='string'&&s.length<=max;
  const keys=(obj,allowed)=>obj&&Object.keys(obj).every(k=>allowed.split(' ').includes(k));
  function validate(data){
    ensure(keys(data,'format id name accent background pages')&&data.format==='studio.flow/1','Choose a Studio visual project.');
    ensure(text(data.id,48)&&/^[a-z][a-z0-9_]{2,47}$/.test(data.id),'Use a lowercase ID of 3–48 letters, digits or underscores.');
    ensure(text(data.name,48)&&data.name.trim()&&data.name===data.name.trim()&&!/\p{C}/u.test(data.name),'Enter an application name.');
    ensure(validHex(data.accent)&&validHex(data.background),'Use #RRGGBB colors.');
    ensure(Array.isArray(data.pages)&&data.pages.length>0&&data.pages.length<=24,'Use 1–24 screens.');
    for(const s of data.pages){
      ensure(keys(s,'title items')&&text(s.title,64)&&s.title.trim()&&Array.isArray(s.items)&&s.items.length<=64,'Check screen titles and item counts.');
      for(const n of s.items){
        ensure(keys(n,'type text color size radius padding align width action target message value')&&types.includes(n.type)&&text(n.text,512),'Invalid component.');
        ensure(n.color===undefined||validHex(n.color),'Use a hex color.');
        ensure(n.align===undefined||['start','center','end'].includes(n.align));
        for(const [k,min,max] of [['size',10,48],['width',30,100],['radius',0,48],['padding',0,48],['value',0,100]])
          ensure(n[k]===undefined||Number.isInteger(n[k])&&n[k]>=min&&n[k]<=max,'Check '+k+' ('+min+'–'+max+').');
        if(n.type==='button'){
          ensure(choices.includes(n.action),'Select a valid button action.');
          if(n.action==='open')ensure(Number.isInteger(n.target)&&data.pages[n.target],'Select a target screen.');
          if(n.action==='dialog')ensure(text(n.message,512)&&n.message.trim(),'Provide a dialog message.');
        }
      }
    }
    ensure(new TextEncoder().encode(JSON.stringify(data)).length<=196608,'Project exceeds 192 KiB.');
    return data;
  }
  const pack=()=>({p:clone(p),page,selected});
  function restore(state){
    p=validate(state.p);page=state.page;selected=state.selected;dirty=true;open();
  }
  function commit(data,next=page,index=selected){
    validate(data);
    if(JSON.stringify(p)!==JSON.stringify(data)){
      undo.push(pack());if(undo.length>40)undo.shift();redo=[];dirty=true;
    }
    p=data;page=Math.max(0,Math.min(next,p.pages.length-1));
    selected=Math.max(0,Math.min(index,items().length-1));open();
  }
  const options=(list,value)=>list.map((s,i)=>'<option value="'+i+'"'+(i===value?' selected':'')+'>'+esc(s)+'</option>').join('');
  const field=(id,title,value,max=512)=>'<label>'+title+'<input id="f-'+id+'" maxlength="'+max+'" value="'+esc(value)+'"></label>';
  const number=(id,title,n,min,max)=>'<label>'+title+'<input id="f-'+id+'" type="number" min="'+min+'" max="'+max+'" value="'+n+'"></label>';
  const val=id=>$('#f-'+id).value;
  const actual=n=>n.color||p.accent;
  function contrast(hex){
    const [r,g,b]=hex.slice(1).match(/../g).map(h=>parseInt(h,16)/255).map(v=>v<=.04045?v/12.92:Math.pow((v+.055)/1.055,2.4));
    return (.2126*r+.7152*g+.0722*b)>.35?'#172230':'#FFFFFF';
  }
  function control(n,i){
    const fill=['button','card','divider'].includes(n.type);
    const c=actual(n),fg=fill?contrast(c):n.color||contrast(p.background);
    const style='width:'+(n.width||100)+'%;text-align:'+(n.align||'start')+';align-self:'+({start:'flex-start',center:'center',end:'flex-end'}[n.align||'start'])+
      ';color:'+fg+';background:'+(fill?c:'transparent')+';border-radius:'+(n.radius??16)+'px;font-size:'+(n.size||(n.type==='heading'?30:16))+
      'px;padding:'+(n.type==='divider'?1:n.padding??(n.type==='text'?4:14))+'px';
    const symbol={switch:'◉  ',check:'☐  ',field:'✎  ',space:'',slider:'',progress:''}[n.type]||'';
    const value=['divider','space'].includes(n.type)?'':esc(n.text);
    return '<button draggable="true" data-op="f-select" data-i="'+i+'" aria-label="'+esc(n.type+' '+n.text)+'" class="flowNode '+n.type+(selected===i?' marked':'')+'" style="'+style+'">'+symbol+value+
      (['slider','progress'].includes(n.type)?'<span class="flowMeter"><i style="width:'+(n.value??50)+'%;background:'+c+'"></i></span>':'')+'</button>';
  }
  function paint(){
    const canvas=$('#flowCanvas');
    canvas.style.background=p.background;
    canvas.className=mode;
    canvas.innerHTML=items().map(control).join('')||'<p>Use Add to insert the first element.</p>';
    canvas.querySelectorAll('.flowNode').forEach(b=>{
      b.ondragstart=e=>{drag=+b.dataset.i;e.dataTransfer.setData('text/plain',String(drag));};
      b.ondragover=e=>{if(drag!==null)e.preventDefault();};
      b.ondrop=e=>{e.preventDefault();if(drag!==null)move(drag,+b.dataset.i);drag=null;};
      b.ondragend=()=>{drag=null;};
    });
  }
  function open(){
    const n=focus();
    render('flow','<div class="between"><span class="eyebrow">Visual project'+(dirty?' · Unsaved':'')+'</span>'+btn('f-history','Versions','soft','clock')+'</div>'+
      '<div class="between flowName"><h1>'+esc(p.name)+'</h1>'+round('f-config','App settings','settings')+'</div>'+
      '<div class="flowBar">'+btn('f-new','New','secondary','plus')+btn('f-import','Open','secondary','folder')+btn('f-save','Save','secondary','save')+
      btn('f-json','Export','secondary','launch')+'</div>'+
      (browser?'<input id="flowFile" type="file" accept=".json" hidden>':'')+
      '<div class="flowWorkspace"><section class="card pad flowScene"><div class="flowBar"><select class="grow" id="f-screen" aria-label="Current screen">'+options(p.pages.map(x=>x.title),page)+'</select>'+
      round('f-screen-edit','Screen settings','edit')+round('f-screen-add','Add screen','plus')+'</div>'+
      '<div class="between"><small>Layout sketch</small>'+btn('f-mode',mode==='phone'?'Wide layout':'Phone layout','link')+'</div>'+
      '<div id="flowCanvas"></div><div class="flowBar">'+btn('f-add','Add control','soft','plus')+(n?btn('f-edit','Edit '+esc(n.type),'primary','edit'):'')+'</div>'+
      '<div class="flowBar">'+(undo.length?btn('f-undo','Undo','link','undo'):'')+(redo.length?btn('f-redo','Redo','link','redo'):'')+
      (n?btn('f-copy','Duplicate','link')+(selected>0?btn('f-up','Up','link'):'')+(selected+1<items().length?btn('f-down','Down','link'):''):'')+'</div></section>'+
      '<section class="card pad flowLaunch"><h3>Run &amp; build</h3><p>studio.local.'+esc(p.id)+' · '+p.pages.length+' screens</p>'+
      (browser?'<p>Export JSON to open this project on Android for native preview and APK packaging.</p>':
      btn('f-run','Run native preview','soft wide mt','screen')+'<p>Long-press a preview control to edit it.</p>'+btn('f-build','Build APK','primary wide mt','box'))+
      btn('f-check','Test project','secondary wide mt','check')+btn('f-automate',browser?'Local commands':'AI &amp; commands','secondary wide mt','ai')+
      btn('f-steps','Workflow builder','secondary wide mt','sliders')+btn('f-code','Project JSON','secondary wide mt','file')+btn('f-pc','Desktop companion','secondary wide mt','launch')+'<p class="mt">Visual projects use an embedded Android runtime. Save versions before switching devices.</p></section></div>','App builder');
    paint();
    $('#f-screen').onchange=e=>{page=+e.target.value;selected=0;open();};
    if(browser)$('#flowFile').onchange=async e=>{
      try{
        const f=e.target.files[0];if(!f)return;
        ensure(f.size<=196608,'File exceeds 192 KiB.');
        review(JSON.parse(await f.text()),'Import project');
      }catch(error){notice(error.message);}
    };
  }
  function locate(next,index){
    if(p.pages[next]?.items[index]){page=next;selected=index;open();edit();}
  }
  function move(from,to){
    const next=clone(p),list=next.pages[page].items;
    list.splice(to,0,list.splice(from,1)[0]);commit(next,page,to);
  }
  function edit(){
    const n=focus();
    sheet('Edit '+n.type,'<div class="flowForm">'+field('text','Label',n.text)+
      field('color','Color · leave blank to inherit',n.color||'',7)+
      '<div class="flowPair">'+number('size','Text size',n.size||(n.type==='heading'?30:16),10,48)+number('width','Width %',n.width||100,30,100)+
      number('padding','Padding',n.padding??(n.type==='text'?4:14),0,48)+number('radius','Corners',n.radius??16,0,48)+'</div>'+
      '<label>Alignment<select id="f-align">'+options(['Start','Center','End'],['start','center','end'].indexOf(n.align||'start'))+'</select></label>'+
      (['slider','progress'].includes(n.type)?number('value','Initial value',n.value??50,0,100):'')+
      (n.type==='button'?'<label>On tap<select id="f-action">'+options(['Open screen','Go back','Show dialog','Count taps'],choices.indexOf(n.action))+'</select></label>'+
      '<label id="targetField">Target<select id="f-target">'+options(p.pages.map(s=>s.title),n.target||0)+'</select></label><div id="messageField">'+field('message','Dialog message',n.message||'')+'</div>':'')+
      btn('f-property','Apply changes','primary wide mt')+btn('f-remove','Remove control','danger wide mt')+'</div>');
    const omit=id=>$('#f-'+id).closest('label').hidden=true;
    if(!['button','card'].includes(n.type))omit('radius');
    if(['divider','space','slider','progress'].includes(n.type))omit('size');
    if(['divider','slider','progress'].includes(n.type))omit('padding');
    if(['divider','space'].includes(n.type))omit('text');
    if(n.type==='space')omit('color');
    if(n.type==='button'){
      const update=()=>{$('#targetField').hidden=val('action')!=='0';$('#messageField').hidden=val('action')!=='2';};
      $('#f-action').onchange=update;update();
    }
  }
  let proposalPage=0;
  function review(data,title,position=0){
    proposalPage=position;
    proposal=validate(data);
    const a=JSON.stringify(p,null,2),b=JSON.stringify(data,null,2);
    ensure(a!==b,'This matches the current project.');
    sheet(title,'<p>'+esc(p.name)+' → '+esc(data.name)+' · '+data.pages.length+' screens</p><details><summary>Current project</summary><pre>'+esc(a)+'</pre></details><details open><summary>Proposed project</summary><pre>'+esc(b)+'</pre></details>'+
      '<p>A checkpoint of the current project will be saved before applying.</p>'+btn('f-accept','Save checkpoint & apply')+btn('dismiss','Cancel','link wide'));
  }
  async function checkpoint(){
    const saved=await request('flowSave',{value:JSON.stringify(validate(p))});dirty=false;return saved;
  }
  async function history(){
    rows=await request('flowList');
    sheet('Saved versions',rows.map((r,i)=>'<section class="card pad"><h3>'+esc(r.name)+'</h3><p>'+esc(new Date(r.time).toLocaleString())+'</p>'+
      '<small>studio.local.'+esc(r.id)+'</small><div class="flowBar"><button class="soft" data-op="f-load" data-i="'+i+'">Restore</button>'+
      (r.artifact?'<button class="primary" data-op="f-apk" data-i="'+i+'">Export APK</button>':'')+'</div></section>').join('')||'<p>Save a project to create its first version.</p>');
  }
  function inspect(){
    validate(p);
    const reached=new Set([0]),warnings=[],labels=new Set();
    for(const i of reached)for(const n of p.pages[i].items)if(n.action==='open'&&n.type==='button')reached.add(n.target);
    p.pages.forEach((s,i)=>{
      if(!reached.has(i))warnings.push(s.title+' is unreachable from the first screen.');
      if(!s.items.length)warnings.push(s.title+' has no controls.');
      if(labels.has(s.title))warnings.push('Repeated screen title '+s.title);
      labels.add(s.title);
      s.items.forEach(n=>{
        if(!n.text.trim()&&!['divider','space'].includes(n.type))warnings.push('Missing label on '+n.type+' in '+s.title);
        if(n.color===p.background)warnings.push('Matching foreground and background in '+s.title);
        if(n.type==='field')warnings.push('Input is temporary in '+s.title);
      });
    });
    return {reached:reached.size,warnings};
  }
  function report(){
    const {reached,warnings}=inspect();
    return '<h3>Project checks</h3><p>Schema valid · '+reached+'/'+p.pages.length+' screens reachable · No requested Android permissions</p>'+
      (warnings.length?'<ul>'+warnings.map(w=>'<li>'+esc(w)+'</li>').join('')+'</ul>':'<p>No navigation or label warnings.</p>')+
      '<p>Static checks only. Test the installed app separately.</p>';
  }
  function command(){
    const next=clone(p);
    for(const line of val('command').trim().split(/\n/)){
      let m;
      if((m=line.match(/^(?:set )?(?:accent|color) (#[\da-f]{6})$/i)))next.accent=m[1];
      else if((m=line.match(/^background (#[\da-f]{6})$/i)))next.background=m[1];
      else if((m=line.match(/^rename (.+)$/i)))next.name=m[1].trim();
      else if((m=line.match(/^add screen (.+)$/i)))next.pages.push({title:m[1],items:[]});
      else if((m=line.match(/^add (heading|text|card|field|check|switch) (.+)$/i)))next.pages[page].items.push({type:m[1].toLowerCase(),text:m[2]});
      else if((m=line.match(/^replace (.+?) with (.+)$/i))){
        for(const s of next.pages)for(const n of s.items)n.text=n.text.split(m[1]).join(m[2]);
      }else throw Error('Unknown command. Check the examples.');
    }
    review(next,'Review local workflow');
  }
  async function dispatch(op,el){
    const next=clone(p),s=next.pages[page],n=s.items[selected];
    switch(op){
      case 'f-open':return open();
      case 'f-select':selected=+el.dataset.i;paint();document.querySelector('[data-op=f-edit]').textContent='Edit '+focus().type;return edit();
      case 'f-edit':return edit();
      case 'f-mode':mode=mode==='phone'?'wide':'phone';return open();
      case 'f-up':return move(selected,selected-1);
      case 'f-down':return move(selected,selected+1);
      case 'f-copy':s.items.splice(selected+1,0,clone(n));return commit(next,page,selected+1);
      case 'f-undo':redo.push(pack());return restore(undo.pop());
      case 'f-redo':undo.push(pack());return restore(redo.pop());
      case 'f-new':return sheet('Create application',field('name','Application name','',48)+'<p>Your current work will be saved as a checkpoint.</p>'+btn('f-create','Create project'));
      case 'f-create':{
        const data=validate(fresh(val('name').trim()));await checkpoint();return commit(data,0,0);
      }
      case 'f-config':return sheet('Application settings',field('name','Application name',p.name,48)+field('accent','Accent',p.accent,7)+field('background','Canvas',p.background,7)+
        '<p>Package · studio.local.'+esc(p.id)+'</p>'+btn('f-config-save','Apply')+btn('f-fork','Duplicate with a new ID','secondary wide mt'));
      case 'f-fork':next.id=uid();next.name=val('name').trim();next.accent=val('accent');next.background=val('background');return review(next,'Duplicate application');
      case 'f-config-save':next.name=val('name').trim();next.accent=val('accent');next.background=val('background');return commit(next);
      case 'f-screen-add':case 'f-screen-edit':return sheet('Screen',field('title','Title',op==='f-screen-add'?'':s.title,64)+
        btn(op==='f-screen-add'?'f-insert':'f-title','Save screen')+(op==='f-screen-edit'&&p.pages.length>1?btn('f-drop-page','Remove screen','danger wide mt'):''));
      case 'f-drop-page':
        next.pages.splice(page,1);
        for(const other of next.pages)for(const item of other.items)if(item.action==='open'){
          ensure(item.target!==page,'Update links to this screen first.');if(item.target>page)item.target--;
        }
        return review(next,'Remove screen and its controls?');
      case 'f-title':s.title=val('title').trim();return commit(next);
      case 'f-insert':next.pages.push({title:val('title').trim(),items:[]});return commit(next,next.pages.length-1,0);
      case 'f-add':return sheet('Add control','<div class="flowPair">'+types.map((type,i)=>'<button class="secondary" data-op="f-place" data-i="'+i+'">'+labels[i]+'</button>').join('')+'</div>');
      case 'f-place':{
        const type=types[+el.dataset.i];s.items.push({type,text:labels[+el.dataset.i],...(type==='button'?{action:'count',align:'center'}:{})});
        commit(next,page,s.items.length-1);return edit();
      }
      case 'f-remove':return sheet('Remove this control?','<p>'+esc(n.text)+'</p>'+btn('f-remove-yes','Remove','danger wide')+btn('dismiss','Cancel','link wide'));
      case 'f-remove-yes':s.items.splice(selected,1);return commit(next);
      case 'f-property':
        n.text=val('text');if(val('color'))n.color=val('color');else delete n.color;
        for(const key of ['size','padding','width','radius','value'])if($('#f-'+key))n[key]=+val(key);
        n.align=['start','center','end'][+val('align')];
        if(n.type==='button'){
          n.action=choices[+val('action')];delete n.target;delete n.message;
          if(n.action==='open')n.target=+val('target');
          if(n.action==='dialog')n.message=val('message');
        }
        return commit(next);
      case 'f-import':
        if(browser)return $('#flowFile').click();
        return review(JSON.parse(await request('flowImport')),'Import project');
      case 'f-from-apk':return review(JSON.parse(await request('read',{path:'assets/project.json',original:true})),'Import embedded visual project');
      case 'f-json':return request('flowJson',{name:p.id,value:JSON.stringify(validate(p))});
      case 'f-save':await checkpoint();open();return notice('Saved a new revision');
      case 'f-history':return history();
      case 'f-load':return review(JSON.parse(await request('flowOpen',{key:rows[+el.dataset.i].key})),'Restore revision');
      case 'f-apk':{
        const row=rows[+el.dataset.i];await request('flowApk',{key:row.key,name:row.id});return notice('Verified APK exported');
      }
      case 'f-run':return request('flowPreview',{value:JSON.stringify(validate(p)),page});
      case 'f-check':return sheet('Test project',report());
      case 'f-build':return sheet('Build a development APK',report()+'<p>Save a snapshot, package '+esc(p.name)+' with the native runtime, sign using this device’s AppMechanic key, and verify. Uninstalling AppMechanic removes this key.</p>'+btn('f-confirm','Approve & build')+btn('dismiss','Cancel','link wide'));
      case 'f-confirm':{
        const row=await request('flowBuild',{value:JSON.stringify(validate(p))});dirty=false;rows=[row];open();
        return sheet('APK verified','<h3>'+esc(row.name)+'</h3><p>'+esc(row.artifact.package)+' · '+size(row.artifact.bytes)+' · '+row.artifact.ms+' ms</p>'+
          (row.alertBlocked?'<p>Android blocked the build notification.</p>':'')+'<p>SHA-256</p><code>'+esc(row.artifact.sha256)+'</code><p>Saved in Versions. Export to Files and open with Android’s installer to test.</p><button data-op="f-apk" data-i="0" class="primary wide">Export APK</button>');
      }
      case 'f-pc':return sheet('Desktop companion','<p>Export your project as JSON, then transfer it with the companion JAR to your computer. Install Java 17 or newer and run</p><pre>java -jar AppMechanic-PC.jar</pre><p>Open, edit and validate the project. Building requires your own single-key development PKCS12 keystore. The phone key stays on this device. Use a separate test installation for the desktop build.</p>'+btn('f-pc-save','Export companion JAR'));
      case 'f-pc-save':return request('desktopExport');
      case 'f-steps':return recipes.open(p,page,review);
      case 'f-code':return sheet('Project JSON','<textarea id="f-source" spellcheck="false" aria-label="Project JSON">'+esc(JSON.stringify(p,null,2))+'</textarea>'+
        btn('f-format','Format','soft wide mt')+btn('f-validate','Review edits','primary wide mt'));
      case 'f-format':$('#f-source').value=JSON.stringify(JSON.parse(val('source')),null,2);return;
      case 'f-validate':return review(JSON.parse(val('source')),'Review project changes');
      case 'f-accept':await checkpoint();return commit(proposal,proposalPage,0);
      case 'f-automate':return sheet('Project commands','<p>One local command per line. Commands apply together after review.</p><pre>rename Field Notes\naccent #176B63\nbackground #FAFAFA\nadd heading Travel\nadd screen Settings\nreplace Home with Today</pre>'+
        '<textarea id="f-command" aria-label="Instructions" placeholder="Describe your changes"></textarea>'+btn('f-local','Plan local commands','soft wide mt')+
        (browser?'':'<p>AI sends the project JSON and instructions to your selected provider after confirmation. Remove private text first.</p>'+
        '<select id="f-provider" aria-label="Provider">'+['OpenAI','DeepSeek','Gemini','Claude','Qwen','OpenRouter','Compatible'].map(name=>'<option>'+name+'</option>').join('')+'</select>'+btn('f-ai','Propose with AI','primary wide mt','ai')));
      case 'f-local':return command();
      case 'f-ai':{
        const prompt=val('command').trim();ensure(prompt,'Enter instructions.');
        const result=JSON.parse(await request('ai',{task:'flow',provider:val('provider'),prompt,value:JSON.stringify(p)}));
        ensure(result.id===p.id,'Provider changed the project identity.');return review(result,'Review AI proposal');
      }
    }
  }
  function convert(design){
    const model=normalized(design.model);
    ensure(!model.hidden&&model.rows.length>0,'Select a visible layout with controls.');
    ensure(model.rows.length<=64,'Keep up to 64 elements in a visual screen.');
    const layout={title:design.name.slice(0,64),items:model.rows.map(row=>({
      type:({input:'field',image:'text'})[row.kind]||row.kind,text:row.label,size:row.size,
      align:({left:'start',center:'center',right:'end'})[row.align],
      ...(row.color?{color:row.color}:{}),...(row.kind==='button'?{action:'count'}:{})
    }))};
    const data=clone(p);
    data.pages.push(layout);
    review(data,'Append a layout copy?',data.pages.length-1);
  }
  return {dispatch,locate,validate,convert};
})();
