"""Exercise the packaged frontend using a simulated Android bridge."""
import json
import xml.etree.ElementTree as ET
import os
import shutil
from functools import partial
from http.server import ThreadingHTTPServer, SimpleHTTPRequestHandler
from pathlib import Path
from threading import Thread
from playwright.sync_api import sync_playwright, expect


class Handler(SimpleHTTPRequestHandler):
    def log_message(self, *args):
        pass


server = ThreadingHTTPServer(('127.0.0.1', 0), partial(Handler, directory='assets'))
Thread(target=server.serve_forever, daemon=True).start()
with sync_playwright() as pw:
    browser = pw.chromium.launch(executable_path=os.getenv("STUDIO_CHROME") if os.environ.get("GITHUB_ACTIONS") else shutil.which("chromium"))
    page = browser.new_page(viewport={'width': 390, 'height': 844})
    page.set_default_timeout(3000)
    errors = []
    page.on("pageerror", lambda e: errors.append(str(e)))
    page.add_init_script('''
      const original = %s;
      let saved = original;
      window.exported = null;
      window.Mechanic = {
        systemColors(){return "#205040,#d0fff0,#98e2bc";},
        send(raw) {
        const {id, op, path, value, only} = JSON.parse(raw);
        let result = true;
        const samplePath = "assets/studio.json";
        switch(op){
          case "appList": result=[
            {name:"org.demo",label:"A <Demo>",enabled:true,system:false,splitCount:2},
            {name:"com.system",label:"System",enabled:true,system:true,splitCount:0}];break;
          case "appIcons":result={};break;
          case "appInfo":result={name:"org.demo",label:"A <Demo>",version:"1.0",versionCode:"9",updated:123,
            min:27,target:33,parts:[{name:"base",size:100},{name:"split",size:10}],certificates:[],
            permissions:[{name:"CAMERA",granted:false}],components:[{name:"Demo",type:"Activity",exported:true}],
            inventory:{abis:["arm64-v8a"],resources:3,assets:1,dex:2,nativeCount:0,libraries:[]}};break;
          case "appSet":window.testSet=JSON.parse(raw);break;
          case "appOpen":
          case "recent": case "import": case "demo":
            result = {name:"com.blacklabs.appmechanic", sample:op==="demo", recentId:op==="demo"?null:"item-1", version:"1.2.0",
              min:26, target:35, size:100000, permissions:["android.permission.INTERNET"],
              activities:["Main"], services:[], providers:[], receivers:[],
              layouts:[["res/layout/welcome_dialog.xml","welcome_dialog"]],
              files:[[samplePath,132,"text",true],["classes.dex",100,"binary",false],
              ["assets/<script>alert(1)</script>.txt",20,"text",true],
              ["assets/mark.png",150,"image",true]]};
            break;
          case "layoutFind": result=["res/layout/welcome_dialog.xml"]; break;
          case "layout":
            result=[{kind:"text",label:"Welcome to Studio"},{kind:"text",label:"Keep your projects and recent edits in one place."},
              {kind:"switch",label:"Show tips on startup"},{kind:"button",label:"Get started"}]; break;
          case "setImport":result=[{path:"base.apk",bytes:443},{path:"split-en.apk",bytes:111}];break;
          case "deviceInfo":result={model:'Test Android',abi:'arm64',version:'14',api:34,available:512,ram:1024,storage:1024,battery:71,enabled:false};break;
          case "alertEnable":
            setTimeout(()=>receive(btoa(JSON.stringify([id,null,'Notification permission denied. Building still works.']))),10);return;
          case "audit": case "auditCompare":{
            const original={name:"org.example",bytes:123,unpacked:555,files:3,version:'1.1',versionCode:'5',signature:'Verified',certificates:[],permissions:['CAMERA'],components:[],largest:[],duplicates:[],duplicateBytes:0,duplicateCount:0};
            const diff={added:[],removed:[]};
            result=op==='audit'?{original}:{original,candidate:{...original,version:'2.0'},changes:{added:[],removed:[],modified:['assets/color.json'],permissions:diff,components:diff,certificates:diff}};
            break;
          }
          case "sourceCatalog":result=window.catalog;break;
          case "layoutExport": window.xml=value; break;
          case "ai":
            if(JSON.parse(raw).task==="resource"){
              result=JSON.stringify({edits:[{index:window.bad?999:0,after:"Mindful time"}]});break;
            }
            if(JSON.parse(raw).task==="card"){
              window.provider=JSON.parse(raw).provider;
              result=JSON.stringify({...JSON.parse(value),greeting:"Calm blue",accent:"#263C99"});
              break;
            }
            result = !value.startsWith("{")?"Hello there":JSON.stringify({...JSON.parse(value),title:"Welcome 🐳"}); break;
          case "read": result = path.endsWith(".png")?"mark.png":saved; break;
          case "search": result = [samplePath]; break;
          case "save": saved = value; result = {[path]:value.length}; break;
          case "undo": saved = original; result = {}; break;
          case "replace": result = {[path]:777}; break;
          case "export": window.exported = {only,saved}; break;
        }
        const text=JSON.stringify([id,result,null]);
        setTimeout(()=>receive(btoa(unescape(encodeURIComponent(text)))),10);
      }};
    ''' % json.dumps(Path('assets/studio.json').read_text()))
    page.goto('http://127.0.0.1:%d/' % server.server_port)
    page.evaluate('document.fonts.ready')

    def click(op):
        page.locator(f'button[data-op="{op}"]:visible').first.click()

    def fits():
        assert page.evaluate('document.documentElement.scrollWidth <= innerWidth')

    for width in (320, 360, 390, 768):
        page.set_viewport_size({'width': width, 'height': 844})
        fits()
    page.set_viewport_size({'width': 390, 'height': 844})
    page.screenshot(path="out/home.png")
    click('w-tools')
    import sys
    sys.path.insert(0,str(Path.cwd()))
    from engineering.project import Project
    page.evaluate('c=>{window.catalog=c;window.bad=true}',Project(Path('engineering/fixtures/pulse')).catalog())
    click('l-sets')
    click('l-set-file')
    page.locator('#partSearch').fill('split-en')
    expect(page.locator('#partRows button')).to_have_count(1)
    click('w-tools')
    click('l-device')
    expect(page.locator('main')).to_contain_text('Test Android')
    click('l-enable')
    expect(page.locator('#notice')).to_contain_text('permission denied')
    click('w-tools')
    click('l-scan')
    expect(page.locator('main')).to_contain_text('Verified')
    click('l-compare')
    expect(page.locator('main')).to_contain_text('assets/color.json')
    click('w-tools')
    click('e-open')
    click('e-file')
    page.locator('#instruction').fill('Change the title')
    click('e-context')
    click('e-ai')
    expect(page.locator('#notice')).to_contain_text('Invalid suggestion')
    click('dismiss')
    page.evaluate('window.bad=false')
    click('e-context')
    click('e-ai')
    expect(page.locator('#overlay')).to_contain_text('Mindful time')
    expect(page.locator('#boundScreen')).to_contain_text('Focus timer')
    click('e-apply')
    expect(page.locator('#boundScreen')).to_contain_text('Mindful time')
    click('w-tools')
    click('c-open')
    page.locator('#cardProvider').select_option('DeepSeek')
    page.locator('#cardPrompt').fill('Use calm blue')
    click('c-ai')
    expect(page.locator('#overlay')).to_contain_text('Calm blue')
    expect(page.locator('#cardTitle')).to_have_text('Welcome to Studio')
    click('c-apply')
    expect(page.locator('#cardTitle')).to_have_text('Calm blue')
    assert page.evaluate('window.provider')=='DeepSeek'
    click('a-list')
    page.locator('#appFilter').select_option('System')
    expect(page.locator('#appRows')).to_contain_text('com.system')
    page.locator('#appFilter').select_option('Split')
    page.locator('#appOrder').select_option('Most splits')
    expect(page.locator('#appRows')).to_contain_text('A <Demo>')
    assert not page.locator('demo').count()
    click('a-details')
    page.locator('.appFold summary').first.click()
    expect(page.locator('main')).to_contain_text('Not granted')
    page.screenshot(path='out/app-info.png',full_page=True)
    fits()
    click('a-set')
    assert page.evaluate('window.testSet.versionCode')=='9'
    click('a-open')
    click('w-projects')
    click('close')
    click('closeNow')
    click('v-start')
    expect(page.locator('.block')).to_have_count(4)
    for width in (320, 390):
        page.set_viewport_size({'width': width,'height': 844})
        fits()
    page.locator('.block.switch').click()
    page.screenshot(path='out/designer.png',full_page=True)
    click('v-remove')
    expect(page.locator('.block')).to_have_count(3)
    click('v-undo')
    expect(page.locator('.block.switch')).to_be_visible()
    click('v-redo')
    click('v-hide')
    expect(page.locator('.noLayer')).to_be_visible()
    click('v-hide')
    click('v-compare')
    expect(page.locator('.block')).to_have_count(4)
    click('v-compare')
    click('v-select')
    click('v-ai')
    page.locator('#rewrite').fill('Shorter')
    click('v-request')
    expect(page.locator('#after')).to_have_text('Hello there')
    click('v-use')
    expect(page.locator('.chosen')).to_have_text('Hello there')
    page.locator('#labelEdit').fill('Hello <example> & "friend"')
    expect(page.locator('.chosen')).to_contain_text('Hello <example>')
    click('v-advanced')
    page.locator('#fontSize').fill('23')
    page.locator('#alignment').select_option('center')
    click('v-style')
    expect(page.locator('.chosen')).to_have_css('font-size','23px')
    expect(page.locator('.chosen')).to_have_css('text-align','center')
    click('v-advanced')
    click('v-json')
    model = json.loads(page.locator('#model').input_value())
    model['accent']='#2255aa'
    model['rows'][0]['size']=19
    page.locator('#model').fill(json.dumps(model))
    click('v-apply')
    expect(page.locator('.chosen')).to_have_css('font-size','19px')
    click('v-export')
    page.wait_for_function('window.xml !== undefined')
    xml=page.evaluate('window.xml')
    root=ET.fromstring(xml)
    assert root.find("Switch") is None and "<example>" in root[0].get("{http://schemas.android.com/apk/res/android}text") and "#2255aa" in xml
    Path('out/studio_preview.xml').write_text(xml)
    click('back')
    click('v-open')
    expect(page.locator('.block')).to_have_count(3)
    click('v-reset')
    click('back')
    click('home')
    click('overview')
    click('play')
    expect(page.locator('#source')).to_be_visible()
    fits()
    click('pretty')
    click('within')
    page.locator('#needle').fill('showWelcomePopup')
    click('locate')
    assert page.locator('#source').evaluate('el => el.value.slice(el.selectionStart,el.selectionEnd)') == 'showWelcomePopup'
    click('preview')
    expect(page.locator('#overlay')).to_contain_text('Welcome back!')
    click('dismiss')
    click('toggle')
    click('preview')
    expect(page.locator('#overlay')).to_contain_text('popup is off')
    click('dismiss')
    click('ai')
    page.locator('#prompt').fill("Shorter")
    click('suggest')
    expect(page.locator('#after')).to_contain_text("🐳")
    assert "🐳" not in page.locator('#source').input_value()
    click('apply')
    click('save')
    expect(page.locator('.details')).to_contain_text('Edited')
    page.locator('#notice').wait_for(state='hidden', timeout=5000)
    page.screenshot(path='out/editor.png')
    click('back')
    click('changes')
    click('export')
    page.wait_for_function('window.exported !== null')
    assert page.evaluate('exported.only && JSON.parse(exported.saved).showWelcomePopup === false')
    click("edit")
    click("undo")
    expect(page.locator(".details")).to_contain_text("Editable")
    click('back')
    click('home')
    click('import')
    click('v-start')
    click('v-find')
    page.locator('#labelQuery').fill('welcome')
    click('v-search')
    expect(page.locator('#screens .item')).to_have_count(1)
    click('v-clear')
    page.locator('#layoutSearch').fill('welcome')
    click('v-open')
    expect(page.locator('.block')).to_have_count(4)
    click('back')
    click('overview')
    click('components')
    expect(page.locator('#overlay')).to_contain_text('Main')
    click('dismiss')
    click('permissions')
    expect(page.locator('#overlay')).to_contain_text('INTERNET')
    click('dismiss')
    click('files')
    fits()
    assert page.locator('main script').count() == 0
    click("find")
    page.locator("#term").fill("welcome")
    click("search")
    expect(page.locator('#results .item')).to_have_count(1)
    click("clearFind")
    page.locator('#query').fill('dex')
    click('edit')
    expect(page.locator('.details')).to_contain_text('Read only')
    assert page.locator('#source').count() == 0
    click('back')
    click('home')
    click('images')
    click('edit')
    click('replace')
    expect(page.locator('.details')).to_contain_text('777 B')
    click("back")
    click("w-projects")
    click("close")
    click("closeNow")
    click("w-projects")
    click("w-recent-item-1")
    expect(page.locator("main")).to_contain_text("com.blacklabs.appmechanic")
    click("w-settings")
    page.get_by_role("button",name="System",exact=True).click()
    expect(page.locator("html")).to_have_attribute("data-accent","System")
    assert not errors, errors
    print("Mobile UI checks passed with simulated Android and AI responses")
    browser.close()
server.shutdown()
