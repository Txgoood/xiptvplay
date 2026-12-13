import test from 'node:test';
import assert from 'node:assert/strict';
import { startDownload, cancelAllDownloads } from '../src/services/downloadManager';
import type { MediaItem } from '../src/types';

test('a second request for the same active id cannot start a second transfer',()=>{
  const item={id:'same',title:'Example',streamUrl:''} as MediaItem;
  const events:string[]=[];
  const start=()=>startDownload(item,()=>{},()=>{},()=>{},state=>events.push(state));
  start();
  const before=events.slice();
  assert.ok(before.includes('downloading'));
  start();
  assert.deepEqual(events,before);
  cancelAllDownloads();
});
