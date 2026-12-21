'use strict';
// A catalog is data only. Source paths and executable arguments stay on the worker.
const sourceDesk=(()=>{
  const browser=!!window.StudioPreview;
  let examples, active, screen=0, selected=0, drafts=[], tools=[], before=false, pendingPlan;
  const key=r=>'@'+r.kind+'/'+r.name;
  function valid(r,value){
    if(typeof value!=='string')return false;
    return r.kind==='color'?/^#[0-9a-fA-F]{6}$/.test(value):
      r.kind==='string'&&value.length>0&&value.length<=256&&value===value.trim()&&!/^[?@]|['"\\%\p{C}]|  /u.test(value);
  }
  function load(c){
    if(!c||!/^[\w.]+$/.test(c.project)||!/^\w{64}$/.test(c.revision)||!Array.isArray(c.resources)||
        !Array.isArray(c.screens)||c.resources.length>2000||c.screens.length>256||
        !c.resources.every(r=>r&&typeof r.file==='string'&&typeof r.name==='string'&&valid(r,r.before))||
        !c.screens.every(s=>typeof s.file==='string'&&Array.isArray(s.nodes)&&s.nodes.length<=500&&
          s.nodes.every(n=>n.attrs&&typeof n.attrs==='object'&&typeof n.tag==='string'&&Number.isInteger(n.depth)))||
        (c.tools&&(!Array.isArray(c.tools)||c.tools.some(t=>!t||!t.name))))
      throw Error('Choose a valid worker catalog with up to 256 layouts and 2,000 values.');
    if(c.capture){
      const {width,height,png,areas}=c.capture;
      if(!Number.isInteger(width)||!Number.isInteger(height)||width<1||height<1||width*height>12000000||
          typeof png!=='string'||!/^iVBORw0KGgo[A-Za-z0-9+/]+=*$/.test(png)||!Array.isArray(areas)||areas.length>500||
          !areas.every(area=>Number.isInteger(area.screen)&&c.screens[area.screen]&&Array.isArray(area.values)&&
            area.values.length&&area.values.every(i=>Number.isInteger(i)&&c.resources[i])&&
            Array.isArray(area.box)&&area.box.length===4&&area.box.every(Number.isInteger)&&
            area.box[0]>=0&&area.box[1]>=0&&area.box[0]<area.box[2]&&area.box[2]<=width&&
            area.box[1]<area.box[3]&&area.box[3]<=height))throw Error('Invalid capture mapping.');
    }
    active=c;
    screen=selected=0;
    drafts=c.resources.map(r=>r.before);
    before=false;
    tools=c.tools||[];
    open();
  }
  const options=(items,index)=>items.map((s,i)=>'<option value="'+i+'"'+(i===index?' selected':'')+'>'+esc(s)+'</option>').join('');
  function captured(c){
    const links=c.areas.map(({box,name},id)=>{
      const [x,y,r,b]=box;
      const style='left:'+100*x/c.width+'%;top:'+100*y/c.height+'%;width:'+100*(r-x)/c.width+'%;height:'+100*(b-y)/c.height+'%';
      return '<button data-op="e-jump" data-area="'+id+'" aria-label="Edit '+esc(name)+'" style="'+style+'"></button>';
    }).join('');
    return '<section class="card pad"><h3>Emulator capture</h3><p>Static screenshot · '+c.width+' × '+c.height+
      '. '+(c.areas.length?'Select an outlined control to edit its bound XML value below.':'No unique editable IDs found.')+
      '</p><div id="runtimeMap"><img alt="Captured Android application" src="data:image/png;base64,'+c.png+'">'+links+'</div></section>';
  }
  function open(){
    if(browser&&!examples){
      examples=JSON.parse($('#packageData').textContent);
      if(!active)return load({...examples.catalogs[0],tools:examples.tools});
    }
    let html='<h1>Source builds</h1><p>Use a Linux worker catalog to edit your Android source resources. Source files stay on your computer.</p>'+
      '<div class="choices mt">'+btn('e-file','Open catalog','soft','folder')+
      (tools.length?btn('e-tools','Tool manager','secondary','sliders'):'')+'</div>'+
      (browser?'<input type="file" id="catalogFile" hidden accept=".json"><label>Included projects<select id="examples" class="wide">'+
        options(['Choose a project',...examples.catalogs.map(c=>c.project)],0)+'</select></label>':'')+
      '<details class="card pad mt"><summary>Connect a source folder</summary><p>Run setup and build in the repository on Linux. Replace PROJECT with the path to your own module. Transfer catalog.json to this device and open it above. After an emulator run, you can open capture.json here to select controls by their Android IDs.</p>'+
      '<pre>./setup.sh --engineering\n./build.sh\npython3 engineering/worker.py --source PROJECT --catalog > catalog.json</pre>'+
      '<p>Opening another catalog replaces unsaved edits. Keep a copy by exporting your plan first.</p></details>';
    if(active){
      if(active.capture)html+=captured(active.capture);
      html+='<section class="card pad buildPanel"><span class="eyebrow">Source module</span><h3>'+esc(active.project)+'</h3>'+
        '<p>API '+esc(active.minSdk)+'+ · '+esc(active.java)+' Java · '+esc(active.kotlin)+' Kotlin · '+active.resources.length+' editable values</p>'+
        (active.screens.length?'<label>Screen<select class="wide" id="screenPick">'+options(active.screens.map(s=>s.file),screen)+'</select></label>'+
        '<div class="between mt"><small>Reconstructed XML · <b id="compareLabel"></b></small>'+btn('e-compare',before?'Show edits':'Show original','soft')+'</div>'+
        '<div id="boundScreen"></div><details><summary>Layout hierarchy</summary><div id="sourceTree"></div></details>':'<p>No default XML layouts found.</p>')+
        '</section>';
      if(active.resources.length)html+='<section class="card pad"><label>Bound resource<select class="wide" id="valuePick">'+
        options(active.resources.map(key),selected)+'</select></label><p id="sourcePath"></p><input id="sourceValue" maxlength="256" aria-label="New resource value">'+
        '<div class="between mt">'+btn('e-reset','Restore value','secondary')+'<span id="editCount"></span></div></section>'+
        (!browser?'<section class="card pad"><h3>Plan with AI</h3><p>Send the instruction and up to 32 named resource values bound to this screen for suggestions. Review the data before sending.</p>'+
          '<select id="sourceProvider" aria-label="Provider"><option>OpenAI</option><option>DeepSeek</option><option>Claude</option><option>Gemini</option><option>Qwen</option><option>OpenRouter</option><option value="Compatible">Compatible HTTPS · Ollama or custom</option></select>'+
          '<input id="instruction" placeholder="Make the heading shorter and the accent blue" maxlength="500">'+btn('e-context','Review AI request','soft wide mt','ai')+'</section>':'')+
        btn('e-review','Review build plan','primary wide mt','check')+
        '<p class="mt">Compilation and debug signing require separate approval on Linux. Export the plan and run</p>'+
        '<pre>python3 engineering/worker.py --source PROJECT --plan build-plan.json --approve</pre>';
      else html+='<p>No supported plain strings or six-digit colors in res/values.</p>';
    }
    render('source-lab',html,'Engineering');
    if(browser){
      $('#examples').onchange=e=>{
        if(+e.target.value)load({...examples.catalogs[+e.target.value-1],tools:examples.tools});
      };
      $('#catalogFile').onchange=async e=>{
        try{
          const file=e.target.files[0];
          if(!file)return;
          if(file.size>1048576)throw Error('Catalog exceeds 1 MiB.');
          load(JSON.parse(await file.text()));
        }catch(error){notice(error.message);}
      };
    }
    if(!active)return;
    if($('#screenPick'))$('#screenPick').onchange=e=>{screen=+e.target.value;paint();};
    if($('#valuePick')){
      $('#valuePick').onchange=e=>select(+e.target.value);
      $('#sourceValue').oninput=e=>{drafts[selected]=e.target.value;paint();};
      select(selected);
    }else paint();
  }
  function select(i){
    selected=i;
    $('#valuePick').value=i;
    $('#sourcePath').textContent=active.resources[i].file+' · Original: '+active.resources[i].before;
    $('#sourceValue').value=drafts[i];
    paint();
  }
  const ref=value=>active.resources.findIndex(r=>key(r)===value);
  const bindings=node=>[...new Set(Object.values(node.attrs).map(ref).filter(i=>i>=0))];
  function paint(){
    if($('#editCount'))$('#editCount').textContent=drafts.filter((v,i)=>v!==active.resources[i].before).length+' changed';
    if(!$('#boundScreen'))return;
    $('#compareLabel').textContent=before?'Original':'Draft';
    const resolve=v=>{const i=ref(v);return i<0?v:before?active.resources[i].before:drafts[i];};
    const nodes=active.screens[screen].nodes;
    $('#sourceTree').innerHTML=nodes.map(n=>'<div style="padding-left:'+Math.min(72,10*n.depth)+'px">'+esc(n.tag)+' '+
      bindings(n).map(i=>'<button data-op="e-bind" data-index="'+i+'" class="link">'+esc(key(active.resources[i]))+'</button>').join('')+'</div>').join('');
    $('#boundScreen').innerHTML=nodes.map(n=>{
      const a=n.attrs, bound=bindings(n), label=resolve(a.text||a.hint||a.contentDescription);
      if(!label&&!bound.length)return '';
      const color=resolve(a.textColor), bg=resolve(a.backgroundTint||a.background);
      const css=(validHex(color)?'color:'+color+';':'')+(validHex(bg)?'background:'+bg+';':'')+
        (a.textStyle==='bold'?'font-weight:bold;':'')+(/^\d+sp$/.test(a.textSize)?'font-size:'+Math.max(12,Math.min(32,parseInt(a.textSize)))+'px;':'');
      const value=esc(label||n.tag);
      if(!bound.length)return '<span style="'+css+'">'+value+'</span>';
      const index=bound.includes(ref(a.text))?ref(a.text):bound[0];
      return '<button class="boundNode '+(bound.includes(selected)?'picked ':'')+(n.tag==='Button'?'filled':'')+'" style="'+css+'" data-op="e-bind" data-index="'+index+'">'+value+'</button>';
    }).join('')||'<span>No text or color bindings</span>';
  }
  function review(values,ai){
    const changes=[];
    active.resources.forEach(({file,kind,name,before},i)=>{
      const after=values[i];
      if(before===after)return;
      if(!valid({kind},after))throw Error('Check '+name+'. Use plain text or #RRGGBB.');
      changes.push({file,kind,name,before,after});
    });
    if(!changes.length||changes.length>64)throw Error('Change between 1 and 64 values.');
    pendingPlan={tool:'resources.build',project:active.project,revision:active.revision,changes};
    sheet(ai?'Proposed draft':'Review source edits','<p>'+esc(active.project)+' · '+esc(active.revision.slice(0,12))+'</p>'+
      changes.map(c=>'<section><small>'+esc(c.file)+'</small><h3>'+esc(key(c))+'</h3><p>'+esc(c.before)+' → '+esc(c.after)+'</p></section>').join('')+
      '<p>Creates a separate working copy and builds both versions after Linux approval.</p>'+
      btn(ai?'e-apply':'e-export',ai?'Preview proposal':'Export build plan')+btn('dismiss','Cancel','wide link'));
  }
  let context;
  async function dispatch(op,el){
    switch(op){
      case 'e-open':return open();
      case 'e-file':
        if(browser)return $('#catalogFile').click();
        return load(await request('sourceCatalog'));
      case 'e-tools':return sheet('Worker tools','<p>Linux catalog snapshot. Detection checks tool availability. Confirm operation results in the job report.</p>'+
        tools.map(t=>'<section><h3>'+esc(t.name)+' · '+esc(t.status)+'</h3><p>'+esc(t.operation)+'</p><small>'+esc([t.version,t.detail,t.install].filter(Boolean).join(' · '))+'</small></section>').join(''));
      case 'e-jump':{
        const area=active.capture.areas[+el.dataset.area];
        screen=area.screen;before=false;
        $('#screenPick').value=screen;
        select(area.values[0]);
        $('#sourceValue').scrollIntoView({block:'center'});
        return $('#sourceValue').focus();
      }
      case 'e-bind':select(+el.dataset.index);return $('#sourceValue').focus();
      case 'e-reset':drafts[selected]=active.resources[selected].before;return select(selected);
      case 'e-compare':before=!before;return open();
      case 'e-context':{
        const prompt=$('#instruction').value.trim();
        if(!prompt)throw Error('Describe the requested edit.');
        const indices=[...new Set([selected,...(active.screens[screen]?.nodes||[]).flatMap(bindings)])].slice(0,32);
        const rows=indices.map(index=>({index,resource:key(active.resources[index]),value:drafts[index]}));
        context={task:'resource',prompt,provider:$('#sourceProvider').value,value:JSON.stringify(rows)};
        return sheet('Review AI request','<p>'+esc(prompt)+'</p><pre>'+esc(context.value)+'</pre>'+btn('e-ai','Continue to '+context.provider));
      }
      case 'e-ai':{
        const {edits}=JSON.parse(await request('ai',context));
        const values=drafts.slice(), seen=new Set(), allowed=JSON.parse(context.value).map(r=>r.index);
        if(!Array.isArray(edits)||!edits.length||edits.length>32)throw Error('No supported suggestions.');
        for(const {index,after} of edits){
          if(!allowed.includes(index)||seen.has(index)||!valid(active.resources[index],after))throw Error('Invalid suggestion.');
          seen.add(index);values[index]=after;
        }
        return review(values,true);
      }
      case 'e-apply':
        drafts=active.resources.map(r=>pendingPlan.changes.find(c=>key(c)===key(r)&&c.file===r.file)?.after??r.before);
        before=false;return open();
      case 'e-review':return review(drafts,false);
      case 'e-export':
        await request('resourcePlan',{value:JSON.stringify(pendingPlan,null,2)});
        dismiss();return notice(browser?'Plan download requested':'Build plan exported');
    }
  }
  return {dispatch};
})();
