'use strict';
// Data-only extensions. Each step receives a draft copy, never a file handle or Android bridge.
const recipes=(()=>{
  const catalog={
    accent:['Set accent','RGB hex',''],
    background:['Set background','RGB hex',''],
    rename:['Rename application','New name',''],
    replace:['Replace labels','Find','Replace with'],
    recolor:['Replace color','Source hex','Destination hex'],
    scale:['Scale text','Percentage (50–200)',''],
    add:['Append screen','Screen name',''],
    heading:['Append heading','Heading text',''],
    require:['Require screen','Screen name','']
  };
  const clone=x=>JSON.parse(JSON.stringify(x));
  const check=(ok,message='Invalid workflow file.')=>{if(!ok)throw Error(message);};
  let recipe,project,apply,page,library=[];
  function valid(data){
    check(data&&data.format==='studio.steps/1'&&typeof data.name==='string'&&data.name.trim()&&data.name.length<=64&&
      Array.isArray(data.steps)&&data.steps.length>0&&data.steps.length<=32&&Object.keys(data).every(k=>['format','name','steps'].includes(k)));
    for(const node of data.steps){
      check(node&&typeof node.op==='string'&&Object.prototype.hasOwnProperty.call(catalog,node.op)&&
        Object.keys(node).every(k=>['op','a','b','scope'].includes(k))&&typeof node.a==='string'&&node.a.trim()&&node.a.length<=128&&
        typeof node.b==='string'&&node.b.length<=128&&['all','screen'].includes(node.scope));
      if(['accent','background','recolor'].includes(node.op))check(validHex(node.a)&&
        (node.op!=='recolor'||validHex(node.b)),'Provide #RRGGBB values.');
      if(node.op==='scale')check(/^\d+$/.test(node.a)&&+node.a>=50&&+node.a<=200,'Choose 50 to 200 percent.');
    }
    return data;
  }
  function run(input,plan,index){
    valid(plan);
    const result=clone(input);
    for(const [i,{op,a,b,scope}] of plan.steps.entries()){
      const screens=scope==='screen'?[result.pages[index]]:result.pages;
      if(op==='require')check(result.pages.some(s=>s.title===a),'Step '+(i+1)+' stopped. Missing screen '+a+'.');
      if(op==='accent'||op==='background')result[op]=a;
      if(op==='rename')result.name=a;
      if(op==='add')result.pages.push({title:a,items:[]});
      if(op==='recolor'&&scope==='all'){
        for(const key of ['accent','background'])if(result[key].toLowerCase()===a.toLowerCase())result[key]=b;
      }
      for(const s of screens){
        if(op==='heading')s.items.push({type:'heading',text:a});
        for(const n of s.items){
          if(op==='replace')n.text=n.text.split(a).join(b);
          if(op==='recolor'&&n.color?.toLowerCase()===a.toLowerCase())n.color=b;
          if(op==='scale'&&!['space','divider','slider','progress'].includes(n.type))
            n.size=Math.max(10,Math.min(48,Math.round((n.size||(n.type==='heading'?30:16))*(+a)/100)));
        }
      }
      flowStudio.validate(result);
    }
    return result;
  }
  function show(){
    sheet('Workflow builder','<p>Steps run in order on a copy. Review the result before applying.</p>'+
      '<div class="flowBar">'+btn('r-library','Library','secondary','folder')+btn('r-file','Import','secondary','plus')+
      (window.StudioPreview?'<input type="file" id="recipeFile" accept=".json" hidden>':'')+'</div>'+
      '<label>Name<input maxlength="64" id="recipeName" value="'+esc(recipe.name)+'"></label>'+
      '<ol class="steps">'+recipe.steps.map((step,i)=>'<li><b>'+esc(catalog[step.op][0])+'</b><p>'+esc(step.a)+(step.b?' → '+esc(step.b):'')+' · '+(step.scope==='all'?'Project':'This screen')+'</p>'+
      '<div class="flowBar">'+(i?'<button data-op="r-up" class="soft" data-i="'+i+'">Move up</button>':'')+
      '<button data-op="r-remove" class="secondary" data-i="'+i+'">Remove</button></div></li>').join('')+'</ol>'+
      '<div class="flowForm"><select id="recipeOp" aria-label="Operation">'+Object.entries(catalog).map(([k,v])=>'<option value="'+k+'">'+esc(v[0])+'</option>').join('')+'</select>'+
      '<input id="argA" aria-label="First parameter" maxlength="128"><input id="argB" aria-label="Second parameter" maxlength="128">'+
      '<select id="scope" aria-label="Scope"><option value="all">All screens</option><option value="screen">Current screen</option></select></div>'+
      btn('r-add','Add step','soft wide mt','plus')+
      (recipe.steps.length?'<div class="flowBar">'+btn('r-save','Save a copy','secondary')+btn('r-export','Export','secondary')+'</div>'+btn('r-review','Run & review'):''));
    $('#recipeName').oninput=e=>recipe.name=e.target.value;
    const update=()=>{
      const op=$('#recipeOp').value;
      const [,a,b]=catalog[op];
      $('#argA').placeholder=a;$('#argB').hidden=!b;$('#argB').placeholder=b;
      $('#scope').hidden=!['replace','recolor','heading','scale'].includes(op);
    };
    $('#recipeOp').onchange=update;update();
    if($('#recipeFile'))$('#recipeFile').onchange=async event=>{
      try{
        const file=event.target.files[0];if(!file)return;
        check(file.size<=65536,'Workflow exceeds 64 KiB.');
        recipe=valid(JSON.parse(await file.text()));show();
      }catch(error){notice(error.message);}
    };
  }
  function open(p,i,callback){
    project=clone(p);page=i;apply=callback;
    recipe={format:'studio.steps/1',name:'New workflow',steps:[]};show();
  }
  async function dispatch(op,el){
    const i=+el.dataset.i;
    switch(op){
      case 'r-add':{
        const node={op:$('#recipeOp').value,a:$('#argA').value,b:$('#argB').hidden?'':$('#argB').value,scope:$('#scope').hidden?'all':$('#scope').value};
        recipe=valid({...recipe,steps:[...recipe.steps,node]});return show();
      }
      case 'r-remove':recipe.steps.splice(i,1);return show();
      case 'r-up':[recipe.steps[i-1],recipe.steps[i]]=[recipe.steps[i],recipe.steps[i-1]];return show();
      case 'r-review':return apply(run(project,recipe,page),'Review workflow result');
      case 'r-library':{
        library=[{format:'studio.steps/1',name:'Larger reading text',steps:[{op:'scale',a:'125',b:'',scope:'all'}]},
          {format:'studio.steps/1',name:'Midnight theme',steps:[{op:'background',a:'#111827',b:'',scope:'all'},{op:'accent',a:'#2865C7',b:'',scope:'all'}]},
          ...await request('recipeList')];
        return sheet('Workflow library',library.map((item,index)=>'<button data-op="r-select" class="secondary wide mt" data-i="'+index+'">'+esc(item.name)+' · '+item.steps.length+' steps</button>').join(''));
      }
      case 'r-select':recipe=valid(clone(library[i]));return show();
      case 'r-file':
        if(window.StudioPreview)return $('#recipeFile').click();
        recipe=valid(JSON.parse(await request('recipeImport')));return show();
      case 'r-export':return request('recipeExport',{value:JSON.stringify(valid(recipe))});
      case 'r-save':await request('recipeSave',{value:JSON.stringify(valid(recipe))});return notice('Saved in workflow library');
    }
  }
  return {open,dispatch,run};
})();
