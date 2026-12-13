import test from 'node:test';
import assert from 'node:assert/strict';
import { StorageService as storage } from '../src/services/storage';
import type { Playlist } from '../src/types';

const a={id:'a',name:'First',type:'xtream',serverUrl:'https://old.invalid'} as Playlist;
const b={...a,id:'b',name:'Second'};
const entries=new Map<string,string>();
Object.defineProperty(globalThis,'localStorage',{configurable:true,value:{
  getItem:(key:string)=>entries.get(key)??null,
  setItem:(key:string,value:string)=>entries.set(key,value),
  removeItem:(key:string)=>entries.delete(key)
}});

test('missing legacy marker does not erase data or change active playlist on upgrade',()=>{
  entries.clear();
  storage.savePlaylists([a,b]);
  storage.setActivePlaylistId('b');
  for(const key of ['items_v3_b','settings_v3','downloads_v3','favorite_items_v1','watch_history_v1_parent','profiles'])
    entries.set('xiptvplay_'+key,'preserve');
  const original=new Map(entries);
  storage.initializeAndroidPlaylists();
  storage.initializeAndroidPlaylists();
  for(const [key,value] of original) assert.equal(entries.get(key),value,key);
  assert.deepEqual(storage.selectedPlaylist(storage.getPlaylists()),b);
  assert.equal(storage.useManualPlaylistsOnly(),true);
});

test('an obsolete refresh cannot replace a newer source or revive a deleted playlist',t=>{
  t.mock.method(storage,'deletePlaylistItemsPersistent',async()=>{});
  entries.clear();
  storage.savePlaylists([a,b]);
  assert.equal(storage.isCurrentSource(a),true);
  const replacement={...a,serverUrl:'https://new.invalid',catalogRevision:'2'};
  storage.savePlaylists([replacement,b]);
  assert.equal(storage.isCurrentSource(a),false);
  assert.equal(storage.isCurrentSource(replacement),true);
  assert.equal(storage.deletePlaylist(a.id),true);
  storage.savePlaylists([replacement,b]);
  storage.initializeAndroidPlaylists();
  assert.equal(storage.isCurrentSource(replacement),false);
  assert.deepEqual(storage.getPlaylists(),[b]);
});
