import test from 'node:test';
import assert from 'node:assert/strict';
import {readNormalCatalogSession} from '../src/services/categoryFavorites';
test('legacy favorite filter is cleared once without changing tab',()=>{const map=new Map<string,string>([['catalog',JSON.stringify({tab:'live',category:'Çocuk',search:''})],['catalog_scroll','50']]);const store={getItem:(k:string)=>map.get(k)??null,setItem:(k:string,v:string)=>{map.set(k,v);},removeItem:(k:string)=>{map.delete(k);}};assert.deepEqual(readNormalCatalogSession(store,'catalog'),{tab:'live',category:'Tümü',search:''});assert.equal(map.has('catalog_scroll'),false);store.setItem('catalog',JSON.stringify({tab:'movie',category:'Komedi',search:''}));assert.equal(readNormalCatalogSession(store,'catalog').category,'Komedi');});
