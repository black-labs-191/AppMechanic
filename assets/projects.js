'use strict';
// UI and bridge contract shared by the Android vault and offline sample.
const projectDesk=(()=>{
  let rows=[], selectedCopy, filter='Active', term='';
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
      btn('p-open','Open','soft')+btn('p-edit','Organize','link','edit')+'</div></article>').join('')||
      '<p>No matching copies. Open a package and choose Save a copy.</p>';
  }
  async function browse(){
    rows=(await request('projectList')).sort((a,b)=>Number(b.favorite)-Number(a.favorite)||b.created-a.created);
    sheet('Saved projects','<input type="search" id="copyQuery" placeholder="Search names and tags" aria-label="Search saved projects">'+
      '<div class="filters">'+['Active','Favorites','Archived'].map(f=>btn('p-filter',f,f===filter?'active':'')).join('')+'</div>'+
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
      case 'p-browse': filter='Active';term='';return browse();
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
          drafts:Array.from(layouts.values()).filter(d=>d.custom||modified(d))});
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
  function drafts(list=[]){
    if(!Array.isArray(list)||list.length>40)throw Error('Invalid saved layout list.');
    return list.map(({path,name,model,original,custom})=>{
      if(typeof path!=='string'||typeof name!=='string')throw Error('Invalid saved layout.');
      return {path,name,model:normalized(model),original:normalized(original),custom:!!custom};
    });
  }
  return {dispatch,drafts};
})();
