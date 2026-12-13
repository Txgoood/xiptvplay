import test from 'node:test';
import assert from 'node:assert/strict';
import { classifyTr, createContentFilter, categoryKey } from '../src/services/smartTrFilter';
test('provider Turkish prefixes',()=>{for(const category of ['TR Netflix','[TR] Netflix','(TR) Netflix','TR_Netflix','TR: Netflix','🇹🇷 Netflix','TUR Netflix','Türkiye Netflix','Türkçe Dublaj','Yerli Diziler'])assert.equal(classifyTr({category,type:'series'}),'tr',category);});
test('local live and foreign categories',()=>{for(const category of ['Ulusal','Ulusal RAW','Çocuk','Tabii Spor','Tivibu Spor / Spor Smart','Belgesel'])assert.equal(classifyTr({category,type:'live'}),'tr',category);for(const category of ['US - Usa','VE - Venezuela','UK - United Kingdom','TM - Turkmenistan','TW - Taiwan','UA - Ukraine','DE - Germany','IN - India'])assert.equal(classifyTr({category,type:'live',title:'TRT 1'}),'foreign',category);});
test('unknown mixed category and manual overrides',()=>{const f=createContentFilter({showOnlyTurkishCategories:true,hideAdultCategories:true});assert.equal(f({category:'Premium HD',title:'TRT 1 HD',type:'live'}),true);assert.equal(f({category:'Premium HD',title:'BBC One',type:'live'}),false);const g=createContentFilter({showOnlyTurkishCategories:true,hideAdultCategories:true,trOverrides:{[categoryKey('live','US - USA')]:'show'}});assert.equal(g({category:'US - USA',title:'BBC One',type:'live'}),true);assert.equal(g({category:'US - USA',title:'XXX',type:'live'}),false);});

import { FamilyProfilesService, type FamilyProfile } from '../src/services/familyProfiles';
import type { MediaItem } from '../src/types';
test('child approvals cannot bypass adult title or category filters',()=>{
  const child={id:'child',name:'Test',kind:'child',childPolicyVersion:2,allowedItemIds:['a'],allowedCategories:[]} as FamilyProfile;
  const item={id:'a',type:'movie',category:'Film',title:'Örnek'} as MediaItem;
  assert.equal(FamilyProfilesService.allows(child,item),true);
  assert.equal(FamilyProfilesService.allows(child,{...item,title:'18+ Örnek'}),false);
  assert.equal(FamilyProfilesService.allows(child,{...item,category:'YETİŞKİN'}),false);
});
