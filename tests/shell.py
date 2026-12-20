"""Exercise the real packaged browser edition, without Android or provider stubs."""
import os
import shutil
from functools import partial
from http.server import ThreadingHTTPServer, SimpleHTTPRequestHandler
from pathlib import Path
from threading import Thread
from playwright.sync_api import sync_playwright, expect

server = ThreadingHTTPServer(('127.0.0.1',0),partial(SimpleHTTPRequestHandler,directory='out/live'))
Thread(target=server.serve_forever, daemon=True).start()
with sync_playwright() as pw:
    browser = pw.chromium.launch(executable_path=None if os.environ.get('GITHUB_ACTIONS') else shutil.which('chromium'))
    page = browser.new_page()
    page.set_default_timeout(3500)
    errors=[]
    page.on('pageerror',lambda e:errors.append(str(e)))
    page.on('console',lambda msg:errors.append(msg.text) if 'Content Security Policy' in msg.text else None)
    page.goto('http://127.0.0.1:%d/'%server.server_port)
    def button(op):
        return page.locator(f'button[data-op="{op}"]:visible').first
    def click(op):
        button(op).click()
    def fits():
        assert page.evaluate('document.documentElement.scrollWidth<=innerWidth')
    expect(page.locator('.hero')).to_contain_text('Browser preview')
    assert not page.locator('[data-op="import"],[data-op="assistant"]').count()
    for width in (320,390,820,1366):
        page.set_viewport_size({'width':width,'height':900})
        fits()
        if width >= 390:
            page.screenshot(path=f'out/screen-{width}.png',full_page=True,animations='disabled')
    expect(page.locator('aside')).to_be_visible()
    first=page.locator('.quick .tile').first
    title=first.inner_text()
    first.drag_to(page.locator('.quick .tile').nth(1))
    assert first.inner_text()!=title
    click('w-pins')
    click('w-undo')
    click('dismiss')
    assert first.inner_text()==title
    click('w-settings')
    page.get_by_role('button',name='AMOLED',exact=True).click()
    page.get_by_role('button',name='Rose',exact=True).click()
    page.get_by_role('button',name='Compact',exact=True).click()
    click('w-motion')
    page.reload()
    for key,value in [('theme','AMOLED'),('density','Compact'),('accent','Rose'),('motion','false')]:
        expect(page.locator('html')).to_have_attribute('data-'+key,value)
    expect(page.locator('body')).to_have_css('background-color','rgb(0, 0, 0)')
    page.set_viewport_size({'width':390,'height':844})
    click('w-menu')
    page.locator('aside [data-op="w-settings"]').click()
    page.get_by_role('button',name='Dark',exact=True).click()
    page.screenshot(path='out/dark.png',full_page=True)
    click('w-search')
    page.locator('#findTool').fill('Components')
    expect(page.locator('.toolRow')).to_have_count(1)
    click('w-pin')
    click('home')
    expect(page.locator('.quick')).to_contain_text('Components')
    click('w-pins')
    click('w-move')
    click('w-undo')
    click('w-redo')
    click('dismiss')
    click('w-projects')
    click('w-demo')
    expect(page.locator('main')).to_contain_text('com.blacklabs.appmechanic')
    click('v-start')
    expect(page.locator('.block')).to_have_count(4)
    page.locator('.block').first.drag_to(page.locator('.block').nth(1))
    expect(page.locator('.block').nth(1)).to_have_text('Welcome to Studio')
    click('v-undo')
    expect(page.locator('.block').first).to_have_text('Welcome to Studio')
    page.locator('#labelEdit').fill('Offline preview')
    with page.expect_download() as event:
        click('v-export')
    assert 'Offline preview' in Path(event.value.path()).read_text()
    click('back')
    click('overview')
    click('play')
    click('toggle')
    click('save')
    expect(page.locator('.details')).to_contain_text('Edited')
    with page.expect_download() as event:
        click('extract')
    assert '"showWelcomePopup": false' in Path(event.value.path()).read_text()
    click('back')
    click('w-activity')
    expect(page.locator('#overlay')).to_contain_text('Save asset')
    page.locator('#overlay [data-op=changes]').first.click()
    expect(page.locator('main')).to_contain_text('studio.json')
    click('w-activity')
    click('w-clear')
    expect(page.locator('#overlay')).to_contain_text('No operations yet')
    assert not errors,errors
    browser.close()
server.shutdown()
print('Offline preview, navigation, settings, shortcuts, storage, activity and exports passed')
