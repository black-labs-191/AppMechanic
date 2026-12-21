'use strict';
// This recipe targets one checked-in source tree, never arbitrary imported code.
const cardStudio=(()=>{
  const original={tool:'card.build',project:'com.blacklabs.studiocard',greeting:'Welcome to Studio',accent:'#006C63'};
  const suggestion={...original,greeting:'Built with AppMechanic',accent:'#5046AB'};
  let current={...original},pendingPlan=null;
  const browser=!!window.StudioPreview;
  function validate(plan){
    if(!plan||Object.keys(plan).length!==4||plan.tool!==original.tool||plan.project!==original.project||
      typeof plan.greeting!=='string'||!plan.greeting.trim()||!/^[-\p{L}\p{N}_ .,!?]{1,64}$/u.test(plan.greeting)||
      !validHex(plan.accent))throw Error('Check the headline (1–64 letters, numbers or simple punctuation) and six-digit hex color.');
    return {...original,greeting:plan.greeting.trim().replace(/ +/g,' '),accent:plan.accent.toUpperCase()};
  }
  const read=()=>validate({...original,greeting:$('#cardText').value,accent:$('#cardAccent').value});
  function paint(){
    $('#cardTitle').textContent=$('#cardText').value;
    const color=$('#cardAccent').value;
    if(validHex(color))$('#cardStage').style.setProperty('--preview',color);
  }
  function open(){
    render('card-lab','<h1>Studio Card</h1><p>Controlled source project · Android SDK 35</p>'+
      '<section class="card pad"><span class="eyebrow">Static design preview</span>'+
      '<div id="cardStage"><b>STUDIO CARD</b><h2 id="cardTitle"></h2><span>TAP ME</span></div>'+
      '<label>Headline<input id="cardText" maxlength="64"></label><label>Accent hex<input id="cardAccent" maxlength="7"></label>'+
      '<div class="choices mt">'+btn('c-preset','Example edit','soft')+btn('c-reset','Original','secondary')+'</div></section>'+
      (browser?'':btn('c-native','Run Android preview','primary wide mt','screen')+'<p class="mt">Runs the built-in sample layout. Press Back to return.</p>')+
      (browser?'':'<section class="card pad"><h3>Plan with AI</h3><p>Send the instruction and two sample values only. Use your own key. Provider fees may apply.</p>'+
      '<label>Provider<select id="cardProvider" class="wide"><option>OpenAI</option><option>DeepSeek</option></select></label>'+
      '<input aria-label="Card instruction" id="cardPrompt" maxlength="500" placeholder="Make the greeting friendlier">'+
      btn('c-ai','Request suggestion','soft wide mt','ai')+'</section>')+
      '<section><h3>Build on Linux</h3><p>The plan changes only res/values/card.xml in the Studio Card sample. Review it, export the JSON, then use the repository worker. No package is uploaded.</p>'+
      btn('c-review','Review build plan','primary wide mt','check')+
      '<pre>python3 engineering/worker.py --plan studio-card.json --approve</pre>'+
      '<p>Run setup.sh and build.sh first. The worker creates and verifies two debug APKs in a new output folder.</p></section>','Sample build');
    $('#cardText').value=current.greeting;$('#cardAccent').value=current.accent;
    $('#cardText').oninput=$('#cardAccent').oninput=paint;
    paint();
  }
  function review(plan,ai){
    pendingPlan=validate(plan);
    if(pendingPlan.greeting===original.greeting&&pendingPlan.accent===original.accent)throw Error('Change the headline or accent first.');
    sheet(ai?'Review AI suggestion':'Review sample build','<p>Studio Card · res/values/card.xml</p>'+
      '<p>Headline</p><b>'+esc(original.greeting)+' → '+esc(pendingPlan.greeting)+'</b>'+
      '<p>Accent</p><b>'+esc(original.accent)+' → '+esc(pendingPlan.accent)+'</b>'+
      '<p>'+(ai?'Apply to the draft for visual review.':'Export a build plan for the sample worker. A separate approval starts compilation and debug signing on Linux.')+'</p>'+
      btn(ai?'c-apply':'c-export',ai?'Preview suggestion':'Export approved plan')+btn('dismiss','Cancel','link wide'));
  }
  async function dispatch(op){
    switch(op){
      case 'c-native':return request('cardPreview',read());
      case 'c-open':return open();
      case 'c-preset':current={...suggestion};return open();
      case 'c-reset':current={...original};return open();
      case 'c-ai':{
        const prompt=$('#cardPrompt').value.trim();
        if(!prompt)throw Error('Describe a greeting or color change.');
        const value=JSON.stringify(read()),provider=$('#cardProvider').value;
        const next=await request('ai',{task:'card',value,prompt,provider});
        return review(JSON.parse(next),true);
      }
      case 'c-apply':current=pendingPlan;return open();
      case 'c-review':return review(read(),false);
      case 'c-export':
        await request('cardPlan',{value:JSON.stringify(validate(pendingPlan),null,2)});
        current=pendingPlan;dismiss();
        return notice(browser?'Plan download requested':'Plan exported for Linux');
    }
  }
  return {dispatch};
})();
