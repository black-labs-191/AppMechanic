'use strict';
const lab=(()=>{
  const row=(name,value)=>'<div class="line"><p>'+esc(name)+'</p><b>'+esc(value??'Unknown')+'</b></div>';
  const yes=b=>b?'Yes':'No';
  function group(name,values){
    if(!values.length)return '';
    return '<details class="appFold"><summary>'+esc(name)+' · '+values.length+'</summary>'+
      values.slice(0,150).map(s=>'<p>'+esc(s)+'</p>').join('')+(values.length>150?'<p>Export the report for the remaining results.</p>':'')+'</details>';
  }
  function summary(data){
    return '<section class="card pad"><h3>'+esc(data.name)+'</h3>'+
      row('Version',data.version+' ('+data.versionCode+')')+row('Signature check',data.signature)+
      row('APK size',size(data.bytes))+row('Unpacked',size(data.unpacked))+row('Files',data.files)+
      row('Identical content',data.duplicateCount+' · '+size(data.duplicateBytes))+
      row('Min / target API',data.minimum+' / '+data.target)+row('Debuggable',yes(data.debuggable))+row('Backup flag',yes(data.backup))+
      '<p>SHA-256</p><code>'+esc(data.sha256)+'</code>'+
      group('Signing certificates',data.certificates.map(c=>[c.subject,c.sha256,c.expires?new Date(c.expires).toLocaleDateString():''].join(' · ')))+
      group('Declared permissions',data.permissions)+group('Exported components',data.components.filter(c=>c.exported).map(c=>c.type+' · '+c.name))+
      group('Largest files',data.largest.map(f=>size(f.bytes)+' · '+f.path))+
      group('Duplicate content',data.duplicates.map(d=>d.first+' = '+d.copy))+'</section>';
  }
  async function scan(compare){
    if(!project)await openProject('demo');
    const {original,candidate,changes}=await request(compare?'auditCompare':'audit');
    let detail='';
    if(candidate){
      detail='<section class="card pad"><h3>File changes</h3>'+row('Added',changes.added.length)+row('Removed',changes.removed.length)+row('Modified',changes.modified.length)+
        group('New paths',changes.added)+group('Removed paths',changes.removed)+group('Changed contents',changes.modified);
      for(const k of ['permissions','certificates','components'])detail+=group('Added '+k,changes[k].added)+group('Removed '+k,changes[k].removed);
      detail+='</section>';
    }
    render('audit','<h1>Package checks</h1><p>Static analysis of the original APK. No draft edits or private app data are included. A valid signature does not establish app safety.</p>'+
      '<div class="flowBar">'+btn('l-compare','Compare APK','primary','folder')+btn('l-export','Save report','soft','save')+'</div>'+detail+
      '<div class="flowWorkspace"><div><h3>Current APK</h3>'+summary(original)+'</div>'+(candidate?'<div><h3>Selected APK</h3>'+summary(candidate)+'</div>':'')+'</div>','Package checks');
  }
  async function device(){
    const d=await request('deviceInfo');
    render('device','<div class="between"><h1>Device lab</h1>'+round('l-device','Refresh','refresh')+'</div><section class="card pad"><h3>'+esc(d.model)+'</h3>'+
      row('Android',d.version+' · API '+d.api)+row('CPU',d.abi+' · '+d.cores+' cores')+
      row('Available memory',size(d.available)+' / '+size(d.ram))+row('Storage free',size(d.storage))+
      row('Low memory',yes(d.lowMemory))+row('Battery',d.battery>=0&&d.battery<=100?d.battery+'%':'Unknown')+row('Battery saver',yes(d.powerSave))+
      '<p>Standard Android access. No root, debugging connection or delegated permissions required.</p></section>'+
      '<section class="card pad"><h3>Build notifications</h3>'+row('Android allows alerts',yes(d.allowed))+row('Build alerts',d.enabled?'Enabled':'Off')+
      row('Channel importance',d.importance)+'<p>Get a notification when a visual APK passes verification. Android manages importance, sound and vibration.</p>'+
      btn(d.enabled?'l-disable':'l-enable',d.enabled?'Disable build alerts':'Enable build alerts','primary wide mt')+
      btn('l-test','Send test notification','soft wide mt')+btn('l-channel','Android channel settings','secondary wide mt')+'</section>','Device lab');
  }
  let parts=[];
  function sets(){
    render('device','<h1>Split packages</h1><p>Open a ZIP-based APKS, XAPK or APKM file. Select an APK to inspect its files. Resource splits may require a base APK for full details. No split installation or merging.</p>'+
      btn('l-set-file','Choose package set','primary wide mt','folder')+
      (parts.length?'<h3 class="mt">'+parts.length+' APK entries</h3><input id="partSearch" placeholder="Filter paths"><div class="card files" id="partRows"></div>':''),'Split packages');
    if(!parts.length)return;
    function filter(){
      const term=$('#partSearch').value.toLowerCase();
      $('#partRows').innerHTML=parts.map(({path,bytes},i)=>path.toLowerCase().includes(term)?
        '<button data-op="l-part" data-i="'+i+'" class="item">'+badge('box','teal')+'<div class="grow"><h3>'+esc(path)+'</h3><p>'+size(bytes)+'</p></div>'+icon('arrow')+'</button>':'').join('')||'<p class="pad">No matching entries.</p>';
    }
    $('#partSearch').oninput=filter;filter();
  }
  async function dispatch(op,el){
    if(op==='l-sets')return sets();
    if(op==='l-set-file'){parts=await request('setImport');return sets();}
    if(op==='l-part'){
      ensureClean();
      await openProject('setOpen',{part:parts[+el.dataset.i].path});return overview();
    }
    function ensureClean(){
      if(project&&(Object.keys(edits).length||visualChanges().length))throw Error('Save your changes and close this project first.');
    }
    if(op==='l-device')return device();
    if(op==='l-scan'||op==='l-compare')return scan(op==='l-compare');
    if(op==='l-export'){await request('auditExport');return notice('Report saved');}
    const name={'l-test':'alertTest','l-enable':'alertEnable','l-disable':'alertDisable','l-channel':'alertSettings'}[op];
    if(!name)throw Error('Unknown action.');
    await request(name);
    if(op!=='l-channel')return device();
  }
  return {dispatch};
})();
