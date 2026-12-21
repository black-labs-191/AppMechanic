'use strict';
// Read standard standalone DEX tables only. No instructions or app classes execute.
const dexDesk=(()=>{
  let data,viewData,strings,types,classes,methods,proto,files,kind,term,cursor,history,generation=0;
  function require(ok){if(!ok)throw Error('Unsupported or truncated DEX table.');}
  function u32(p){require(p>=0&&p+4<=data.length);return viewData.getUint32(p,true);}
  function u16(p){require(p>=0&&p+2<=data.length);return viewData.getUint16(p,true);}
  function table(at,width){
    const count=u32(at),start=u32(at+4);
    require(!count||(start>=112&&start+count*width<=data.length));
    return {count,offset(i){require(i>=0&&i<count);return start+width*i;}};
  }
  function string(i){
    let p=u32(strings.offset(i)),bytes=0;
    do {require(p<data.length&&++bytes<=5);}while(data[p++]&128);
    // Modified UTF-8 encodes supplementary characters as surrogate pairs.
    let result='';
    function next(){require(p<data.length&&(data[p]&192)===128);return data[p++]&63;}
    for(let j=0;j<512;j++){
      require(p<data.length);
      let c=data[p++];
      if(!c)return result;
      if((c&224)===192)c=((c&31)<<6)|next();
      else if((c&240)===224)c=((c&15)<<12)|(next()<<6)|next();
      else require(c<128);
      result+=String.fromCharCode(c);
    }
    return result+'…';
  }
  const type=i=>string(u32(types.offset(i)));
  function label(i){
    if(kind==='Strings')return string(i);
    if(kind==='Classes')return type(u32(classes.offset(i)));
    const m=methods.offset(i),sig=proto.offset(u16(m+2)),args=u32(sig+8);
    const count=args?u32(args):0;
    require(count<=255);
    const params=[];
    for(let j=0;j<Math.min(count,16);j++)params.push(type(u16(args+4+2*j)).slice(0,100));
    return type(u16(m))+' → '+string(u32(m+4))+'('+params.join(', ')+(count>16?'…':'')+') '+type(u32(sig+4));
  }
  function parse(bytes){
    data=bytes;viewData=new DataView(bytes.buffer,bytes.byteOffset,bytes.byteLength);
    require(/^dex\n(035|037|038|039|040)\x00$/.test(String.fromCharCode(...bytes.slice(0,8)))&&
      u32(32)===bytes.length&&u32(36)===112&&u32(40)===0x12345678);
    strings=table(56,4);types=table(64,4);proto=table(72,12);methods=table(88,8);classes=table(96,32);
  }
  function clear(){generation++;data=viewData=null;}
  async function open(path){
    const b64=await request('dexRead',{path});
    const raw=atob(b64),bytes=new Uint8Array(raw.length);
    for(let i=0;i<raw.length;i++)bytes[i]=raw.charCodeAt(i);
    try {parse(bytes);}catch(error){clear();throw error;}
    render('dex','<h1>DEX browser</h1><p>Read-only · Method IDs include external references. Search covers the displayed text of each entry.</p>'+
      '<select class="mt wide" id="dexFile" aria-label="DEX file">'+files.map(p=>'<option '+(p===path?'selected':'')+'>'+esc(p)+'</option>').join('')+'</select>'+
      '<div class="filters">'+['Classes','Methods','Strings'].map(k=>btn('d-table',k,k===kind?'active':'')).join('')+'</div>'+
      '<input type="search" aria-label="Search DEX" id="dexTerm" placeholder="Search this table" maxlength="100">'+
      '<div id="dexRows" aria-live="polite"></div>','DEX browser');
    const select=$('#dexFile');
    select.onchange=()=>open(select.value).catch(e=>{select.value=path;notice(e.message);if(!data)overview();});
    $('#dexTerm').oninput=()=>reset();
    reset();
  }
  function reset(){term=$('#dexTerm').value.toLowerCase();cursor=0;history=[];scan();}
  let next;
  async function scan(){
    const target=$('#dexRows'),token=++generation;
    const total=({Classes:classes,Methods:methods,Strings:strings})[kind].count;
    const hits=[];
    next=cursor;
    try{
      while(next<total&&hits.length<36){
        const until=performance.now()+9;
        do{
          const value=label(next++);
          if(value.toLowerCase().includes(term))hits.push('<div class="line"><p>'+next+'</p><code class="grow">'+esc(value)+'</code></div>');
        }while(next<total&&hits.length<36&&performance.now()<until);
        if(next<total&&hits.length<36){
          target.textContent='Reading '+next+' / '+total;
          await new Promise(r=>setTimeout(r,10));
          if(token!==generation||view!=='dex')return;
        }
      }
      target.innerHTML='<div class="between mt"><p>'+total+' '+kind.toLowerCase()+'</p>'+
        (history.length?btn('d-prev','Previous','link'):'')+(next<total?btn('d-next','More','link'):'')+'</div>'+
        '<div class="card pad mt">'+(hits.join('')||'<p>No further matches.</p>')+'</div>';
    }catch(e){target.textContent=e.message;}
  }
  function dispatch(op,el){
    if(op==='d-open'){
      files=pathsFor(project);kind='Classes';return open(files[0]);
    }
    if(op==='d-table'){
      kind=el.textContent;
      document.querySelectorAll('.filters button').forEach(b=>b.classList.toggle('active',b===el));
      $('#dexTerm').value='';return reset();
    }
    if(op==='d-next'){history.push(cursor);cursor=next;}
    if(op==='d-prev')cursor=history.pop();
    window.scrollTo(0,0);return scan();
  }
  const pathsFor=p=>p.files.filter(([name])=>/^classes[0-9]*\.dex$/.test(name)).map(f=>f[0]);
  return {dispatch,clear,pathsFor};
})();
