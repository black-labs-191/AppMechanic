'use strict';
// UI and bridge contract shared by the Android vault and offline sample.
const projectDesk=(()=>{
  let rows=[], selectedCopy, filter='Active', term='', deleteTarget;
  function form(row){
    selectedCopy=row;
    const title=row?.title||project.title||project.name;
    sheet(row?'Organize copy':'Save a new copy',
      '<p>'+(row?'The original package and edits stay intact.':workspace.browser?
      'Stores the sample edits in this browser. Clearing site data removes them.':
      'Stores the package ('+size(project.size)+') and edits in private app storage. Uninstalling removes copies.')+'</p>'+
      '<label>Project name<input id="copyName" maxlength="64" value="'+esc(title.slice(0,64))+'"></label>'+
      '<label>Tags<input id="copyTags" maxlength="100" placeholder="Design, review" value="'+esc(row?.tags??project?.tags??'')+'"></label>'+
      '<label class="check"><input id="copyFavorite" type="checkbox" '+(row?.favorite?'checked':'')+'>Favorite</label>'+
      (row?'<label class="check"><input id="copyArchived" type="checkbox" '+(row.archived?'checked':'')+'>Archived</label>':'')+
      btn('p-commit',row?'Save details':'Create copy'));
  }
  function matches(){
    const items=rows.map((r,i)=>[r,i]).filter(([r])=>!r.unreadable&&
      (filter==='Archived'?r.archived:!r.archived&&(filter!=='Favorites'||r.favorite))&&
      (r.title+' '+r.tags).toLowerCase().includes(term.trim().toLowerCase()));
    $('#savedRows').innerHTML=items.map(([r,i])=>
      '<article data-index="'+i+'" class="saved"><h3>'+(r.favorite?'★ ':'')+esc(r.title)+'</h3>'+
      '<p>'+esc(r.tags)+' · '+esc(new Date(r.created).toLocaleString())+'</p><div class="row">'+
      btn('p-open','Open','soft')+btn('p-edit','Organize','link','edit')+(workspace.browser?'':btn('p-duplicate','Duplicate','link','plus')+btn('p-inspect','Verify','link','check')+btn('p-backup','Backup','link','save')+btn('p-delete','Delete','link danger','close'))+'</div></article>').join('')||
      '<p>No matching copies. Open a package and choose Save a copy.</p>';
  }
  async function browse(){
    rows=(await request('projectList')).sort((a,b)=>Number(b.favorite)-Number(a.favorite)||b.created-a.created);
    sheet('Saved projects','<input type="search" id="copyQuery" placeholder="Search names and tags" aria-label="Search saved projects">'+
      '<div class="filters">'+['Active','Favorites','Archived'].map(f=>btn('p-filter',f,f===filter?'active':'')).join('')+'</div>'+(workspace.browser?'':'<div class="row">'+btn('p-restore','Restore backup','soft','plus')+'</div>')+
      (rows.some(r=>r.unreadable)?'<p>Some copies could not be read.</p>':'')+'<div id="savedRows"></div>');
    $('#copyQuery').value=term;
    $('#copyQuery').oninput=e=>{term=e.target.value;matches();};
    matches();
  }
  async function dispatch(op,el){
    const row=rows[el.closest('[data-index]')?.dataset.index];
    switch(op){
      case 'p-save': return form(null);
      case 'p-edit': return form(row);
      case 'p-browse': deleteTarget=null;filter='Active';term='';return browse();
      case 'p-duplicate':
        if(!row)return;
        await request('projectDuplicate',{key:row.key});
        filter='Active';term='';
        await browse();
        return notice('Independent project copy created');
      case 'p-inspect':{
        if(!row)return;
        const report=await request('projectInspect',{key:row.key});
        const items=Object.entries(report.files||{});
        sheet('Project verified','<p>'+esc(report.title)+' — '+size(report.bytes)+' inspected. All listed files passed size and type checks.</p>'+
          items.map(([name,item])=>'<p><strong>'+esc(name)+'</strong> · '+size(item.bytes)+'<br><small>SHA-256: '+esc(item.sha256)+'</small></p>').join('')+
          btn('p-browse','Back to projects','soft wide'));
        return;
      }
      case 'p-backup': return backup(row);
      case 'p-delete': deleteTarget=row; return confirmDelete();
      case 'p-delete-confirm': return remove();
      case 'p-restore': return restore();
      case 'p-filter':
        filter=el.textContent;
        document.querySelectorAll('#overlay .filters button').forEach(b=>b.classList.toggle('active',b===el));
        return matches();
      case 'p-commit':{
        const title=$('#copyName').value.trim(),tags=$('#copyTags').value.trim();
        if(!title)return notice('Enter a project name.');
        const data={title,tags,favorite:$('#copyFavorite').checked,archived:!!$('#copyArchived')?.checked};
        if(selectedCopy)await request('projectEdit',{...data,key:selectedCopy.key});
        else await request('projectSave',{...data,sample:!!project.sample,
          drafts:visualDocument().screens});
        filter=data.archived?'Archived':'Active';term='';
        await browse();
        return notice(selectedCopy?'Details saved':'Project copy saved');
      }
      case 'p-open':
        selectedCopy=row;
        if(count())return sheet('Switch projects?','<p>Unsaved changes in this session will be lost. Saved copies stay intact.</p>'+
          btn('p-save','Save a copy')+btn('p-confirm','Discard and switch','danger wide'));
        return dispatch('p-confirm',el);
      case 'p-confirm':
        await openProject('projectOpen',{key:selectedCopy.key});
        return overview();
    }
  }
  async function backup(row){
    if(!row)return;
    try{ await request('projectBackup',{key:row.key,name:row.title}); notice('Backup exported'); }
    catch(error){ if(error.message!=='cancel')throw error; }
  }
  function confirmDelete(){
    if(!deleteTarget)return;
    sheet('Delete project copy?','<p>This permanently removes <strong>'+esc(deleteTarget.title)+'</strong> from private app storage. Exported backups are not affected.</p>'+btn('p-delete-confirm','Delete permanently','danger wide')+btn('p-browse','Keep copy','soft wide'));
  }
  async function remove(){
    const target=deleteTarget; deleteTarget=null;
    if(!target)return;
    await request('projectDelete',{key:target.key});
    await browse();
    notice('Project copy deleted');
  }
  async function restore(){
    try{ await request('projectRestore'); }
    catch(error){ if(error.message==='cancel')return; throw error; }
    await browse();
    notice('Backup restored');
  }
  function drafts(list=[]){
    if(!Array.isArray(list)||list.length>40)throw Error('Invalid saved layout list.');
    const seen=new Set();return list.map(({path,name,model,original,custom,id})=>{
      if(typeof path!=='string'||!path||path.length>240||typeof name!=='string'||name.length>240||seen.has(path))throw Error('Invalid saved layout.');
       if(id!==undefined&&id!==screenId(path))throw Error('Invalid saved screen ID.');seen.add(path);
      return {path,name,model:canonicalModel(model,path),original:canonicalModel(original,path),custom:!!custom};
    });
  }
  return {dispatch,drafts};
})();
