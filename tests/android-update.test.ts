import { test } from 'node:test';
import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { mkdtempSync,writeFileSync,rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

test('upgrade rejects a changed package, stale version and mismatched signed output',t=>{
  const dir=mkdtempSync(join(tmpdir(),'upgrade-'));
  t.after(()=>rmSync(dir,{recursive:true,force:true}));
  const files=['previous','current','badging'].map(name=>join(dir,name));
  const config=(code:number,version:string)=>`applicationId "com.xiptvplay.app" versionCode ${code} versionName "${version}"`;
  const previous=config(90,'1.5.37'), current=config(91,'1.5.38');
  const check=()=>spawnSync('python3',['scripts/check-android-update.py',...files]).status;
  writeFileSync(files[0],previous);
  writeFileSync(files[2],"package: name='com.xiptvplay.app' versionCode='91' versionName='1.5.38'");
  for(const bad of [previous,current.replace('com.xiptvplay.app','com.other'),config(92,'1.5.38'),config(91,'1.5.37')]){
    writeFileSync(files[1],bad);
    assert.notEqual(check(),0);
  }
  writeFileSync(files[1],current);
  assert.equal(check(),0);
});
