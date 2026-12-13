"""From repo root after npm ci and npm run build. Requires Python Playwright and /usr/bin/chromium. Network requests are intercepted."""
from playwright.sync_api import sync_playwright
from pathlib import Path
import subprocess
script="""
import React from 'react';
import {createRoot} from 'react-dom/client';
import {VirtualCatalogGrid} from './src/components/VirtualCatalogGrid';
import {CatalogMediaCard} from './src/components/screens/CatalogMediaCard';
import {installTvNavigation} from './src/services/tvNavigation';
installTvNavigation();
const type=location.pathname.slice(1);
const items=Array.from({length:70000},(_,n)=>({type,id:String(n),title:type+" "+n,category:'Test',poster:''}));
const open=item=>document.body.dataset.selected=item.id;
createRoot(document.getElementById("root")).render(<section data-catalog-tab={type}>
<VirtualCatalogGrid items={items} view="medium" getKey={x=>x.id} render={item=>
<CatalogMediaCard item={item} view="medium" onPlay={open} onInfo={open} onSeries={open}/>}/></section>);
"""
bundle=subprocess.run(['node_modules/.bin/esbuild','--loader=tsx','--jsx=automatic','--bundle','--define:process.env.NODE_ENV="production"'],input=script,text=True,capture_output=True,check=True).stdout
css=next(Path('dist/assets').glob('index-*.css')).read_text()
with sync_playwright() as pw:
    browser=pw.chromium.launch(executable_path='/usr/bin/chromium',headless=True)
    for kind in ['movie','series']:
        page=browser.new_page(viewport={'width':1920,'height':1080},user_agent='XIPTV-TV')
        page.on('pageerror',lambda e:print(str(e)[:200]))
        page.route('**/*',lambda route:route.fulfill(body='<html><body><div id="root"></div></body></html>',content_type='text/html') if route.request.resource_type=='document' else route.abort())
        page.goto('http://localhost/'+kind)
        page.add_style_tag(content=css)
        page.add_script_tag(content=bundle)
        page.locator('[data-tv-poster]').first.focus(timeout=3000)
        page.wait_for_timeout(300)
        columns=int(page.locator('[data-testid=catalog-grid]').get_attribute('data-tv-columns'))
        state="()=>[document.activeElement.closest('[data-grid-index]')?.dataset.gridIndex,scrollY,document.querySelectorAll('[data-tv-poster]').length]"
        for i in range(40):
            page.keyboard.press('ArrowDown')
            page.wait_for_timeout(85)
            pos,y,count=page.evaluate(state)
            assert int(pos)==(i+1)*columns,(i,pos,columns)
            assert count<500
        page.keyboard.down('ArrowDown')
        for i in range(25):
            page.keyboard.down('ArrowDown')
            page.wait_for_timeout(18)
        page.keyboard.up('ArrowDown')
        page.wait_for_timeout(180)
        end=page.evaluate(state)
        page.wait_for_timeout(1600)
        assert page.evaluate(state)==end
        page.keyboard.press('Enter')
        assert page.locator('body').get_attribute('data-selected')==end[0]
        print(kind,'columns',columns,'after repeats',end,'PASS')
        page.close()
    for width in (390, 840):
        page=browser.new_page(viewport={'width':width,'height':950},has_touch=True,is_mobile=True)
        page.route('**/*',lambda route:route.fulfill(body='<html><body><div id="root"></div></body></html>',content_type='text/html') if route.request.resource_type=='document' else route.abort())
        page.goto('http://localhost/movie')
        page.add_style_tag(content=css)
        page.add_script_tag(content=bundle)
        page.get_by_role("button",name="movie 0 bilgileri",exact=True).first.tap(timeout=4000)
        assert page.locator("body").get_attribute("data-selected")=="0"
        print("tap",width,"PASS")
        page.close()
    browser.close()
