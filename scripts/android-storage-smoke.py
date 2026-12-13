"""Run after npm run build with Playwright and Chromium. No network or real user data."""
import json
from pathlib import Path
from urllib.parse import urlparse
from playwright.sync_api import sync_playwright

media = dict(id='film', title='Test', type='movie', category='TR', playlistId='b', streamUrl='', poster='')
fixtures = {
    'playlists_v3': [dict(id=i,name=i,type='m3u',isCached=True,liveCount=0,movieCount=1,seriesCount=0,status='active',statusLabel='Test',expiryDays=0,expiryDateStr='',lastSync='Test') for i in ['a','b']],
    'items_v3_a': [dict(media,playlistId='a')],
    'items_v3_b': [media],
    'settings_v3': dict(language='tr', hideAdultCategories=True),
    'favorite_items_v1': [media],
    'family_profiles_v1': dict(version=1, profiles=[dict(id='parent', name='Test',kind='adult',role='admin',pinHash='fixture',pinSalt='fixture',allowedCategories=[],allowedItemIds=[])]),
    'downloads_v3': [dict(id='dl',title='Test',type='movie',status='completed',mediaId='film',offlinePath='downloads/test.mp4')],
    'watch_history_v1_parent': [dict(id='film',media=media,profileId='parent',positionSeconds=32,durationSeconds=3600,completed=False,watchedAt=1)],
    'deleted_playlist_ids_v1': ['deleted']
}
# Legacy imports may lack all three counters. Their absence must not blank the screen.
for key in ['liveCount','movieCount','seriesCount']:
    del fixtures['playlists_v3'][0][key]
seed = {'xiptvplay_'+key:json.dumps(value,separators=(',',':')) for key,value in fixtures.items()}
seed.update(xiptvplay_active_playlist_id_v1='b',xiptv_interface_mode_v1='phone')
root=Path('dist').resolve()
def request(route):
    url=urlparse(route.request.url)
    path=(root/(url.path.strip('/') or 'index.html')).resolve()
    if url.netloc=='localhost' and root in path.parents and path.is_file():
        route.fulfill(path=path)
    else:
        route.abort()

with sync_playwright() as pw:
    browser=pw.chromium.launch(executable_path='/usr/bin/chromium',headless=True)
    page=browser.new_page()
    page.on("pageerror",lambda e:print(str(e)[:180]))
    page.route('**/*',request)
    page.add_init_script('window.androidBridge={}; if (!localStorage.seeded) { Object.assign(localStorage,'+json.dumps(seed)+'); localStorage.seeded="1"; }')
    for start in range(2):
        page.goto('http://localhost/')
        page.wait_for_selector('#root > *',timeout=2500)
        page.wait_for_timeout(900)
        assert "— Canlı" in page.locator("body").inner_text()
        actual=page.evaluate('()=>({...localStorage})')
        assert actual.get('xiptvplay_android_empty_start_build35_v1')=='done'
        for key,value in seed.items():
            assert actual.get(key)==value,key
        print('PASS startup',start+1,len(seed),'synthetic keys')
    browser.close()
