import assert from 'node:assert/strict';
import { test } from 'node:test';
import { DatabaseSync } from 'node:sqlite';
import { readFileSync } from 'node:fs';
import worker, { validateRules } from './worker.mjs';

const schema = readFileSync(new URL('./schema.sql', import.meta.url), 'utf8');
function sqlite() {
  const db = new DatabaseSync(':memory:');
  db.exec(schema);
  return { prepare(sql) {
    let parameters = [];
    const stmt = db.prepare(sql);
    return {bind(...p) { parameters = p; return this; },
      async first() {return stmt.get(...parameters) ?? null;},
      async all() {return {results:stmt.all(...parameters)};},
      async run() {return {meta:{changes:Number(stmt.run(...parameters).changes)}};}};
  }};
}
const rule={id:'nowruz-example',sceneId:'nowruz',priority:80,startsAt:'2027-03-20T00:00:00.000Z',endsAt:'2027-03-24T00:00:00.000Z',country:'IR'};
function decode(str){return Buffer.from(str,'base64url');}
async function setup() {
 const keys=await crypto.subtle.generateKey({name:'ECDSA',namedCurve:'P-256'},true,['sign','verify']);
 const env={THEME_DB:sqlite(),ADMIN_AUD:'the-app',OWNER_EMAIL:'owner@example.invalid',THEME_KEY_ID:'test-1',THEME_SIGNING_PKCS8:Buffer.from(await crypto.subtle.exportKey('pkcs8',keys.privateKey)).toString('base64url')};
 const ctx={access:{aud:env.ADMIN_AUD,async getIdentity(){return {email:env.OWNER_EMAIL};}}};
 const call=(path,body,context=ctx)=>worker.fetch(new Request('https://example.invalid'+path,body===undefined?undefined:{
  method:'POST',headers:{origin:'https://example.invalid','content-type':'application/json'},body:JSON.stringify(body)}),env,context);
 return {call,env,ctx,keys};
}
test('strict rule allowlist and canonical date window', () => {
 assert.deepEqual(validateRules([rule]),[rule]);
 for (const x of [{...rule, asset:'https://other.invalid'}, {...rule, country:'ir'}, {...rule, endsAt:rule.startsAt},
  {...rule, country:undefined, city:'rasht'}, {...rule, sceneId:'custom-js'}, {...rule, startsAt:'2027-02-30T00:00:00Z'}])
   assert.throws(()=>validateRules([x]));
 assert.throws(()=>validateRules([rule,rule]));
});
test('admin fail-closed and public initial offline fallback', async()=>{
 const {call,env,ctx}=await setup();
 assert.equal((await call('/admin/api/state',undefined,{})).status,403);
 assert.equal((await call('/admin/api/state',undefined,{access:{...ctx.access,aud:'different'}})).status,403);
 assert.equal((await call('/admin/api/state',undefined,{access:{...ctx.access,getIdentity:async()=>({email:'other@example.invalid'})}})).status,403);
 assert.equal((await worker.fetch(new Request('https://example.invalid/admin/api/draft',{method:'POST',headers:{origin:'https://other.invalid','content-type':'application/json'},body:'{}'}),env,ctx)).status,403);
 assert.equal((await call('/v1/themes/manifest.json')).status,404);
});
test('signed manifest and immutable revisions through publish/rollback/disable', async()=>{
 const {call,keys}=await setup();
 assert.equal((await call('/admin/api/draft',{version:0,rules:[rule]})).status,200);
 assert.equal((await call('/admin/api/draft',{version:0,rules:[]})).status,409);
 assert.equal((await call('/admin/api/publish',{version:1})).status,200);
 const response=await call('/v1/themes/manifest.json');
 assert.equal(response.status,200);
 const data=await response.json();
 assert.equal(data.schemaVersion,1);
 assert.equal(data.keyId,'test-1');
 const sig=decode(data.signature), bytes=decode(data.payload);
 assert.equal(sig.length,64);
 assert.equal(await crypto.subtle.verify({name:'ECDSA',hash:'SHA-256'},keys.publicKey,sig,bytes),true);
 const active=JSON.parse(bytes);
 assert.deepEqual(active.rules,[rule]);
 assert.equal(active.revision,1);
 assert.equal((await call('/admin/api/disable',{version:2})).status,200);
 assert.deepEqual(JSON.parse(decode((await (await call('/v1/themes/manifest.json')).json()).payload)).rules,[]);
 assert.equal((await call('/admin/api/rollback',{version:3,revision:1})).status,200);
 const restored=JSON.parse(decode((await (await call('/v1/themes/manifest.json')).json()).payload));
 assert.equal(restored.revision,3);
 assert.deepEqual(restored.rules,[rule]);
});
test('schedule is a snapshot and never publicly visible prematurely', async()=>{
 const {call,env}=await setup();
 const due=new Date(Date.now()+60000).toISOString();
 assert.equal((await call('/admin/api/draft',{version:0,rules:[rule]})).status,200);
 assert.equal((await call('/admin/api/schedule',{version:1,publishAt:due})).status,200);
 assert.equal((await call('/admin/api/draft',{version:2,rules:[]})).status,200);
 await worker.scheduled({scheduledTime:Date.parse(due)-10},env);
 assert.equal((await call('/v1/themes/manifest.json')).status,404);
 await worker.scheduled({scheduledTime:Date.parse(due)+10},env);
 const out=await (await call('/v1/themes/manifest.json')).json();
 assert.deepEqual(JSON.parse(decode(out.payload)).rules,[rule]);
});
test('invalid input does not change draft or publish unsigned content',async()=>{
 const {call,env}=await setup();
 assert.equal((await call('/admin/api/draft',{version:0,rules:[{...rule,priority:1001}]})).status,400);
 assert.equal((await call('/admin/api/draft',{version:0,rules:[rule]})).status,200);
 delete env.THEME_SIGNING_PKCS8;
 assert.equal((await call('/admin/api/publish',{version:1})).status,503);
 assert.equal((await call('/v1/themes/manifest.json')).status,404);
});

test('public cache validator, strict routes, and guarded administration files',async()=>{
 const {call,env,ctx}=await setup();
 assert.equal((await call('/admin/admin.js',undefined,{})).status,403);
 assert.equal((await call('/admin',undefined,ctx)).status,200);
 assert.equal((await call('/admin/admin.js',undefined,ctx)).headers.get('cache-control'),'no-store');
 assert.equal((await call('/admin/api/draft',{version:0,rules:[rule]})).status,200);
 assert.equal((await call('/admin/api/publish',{version:1})).status,200);
 const path='https://example.invalid/v1/themes/manifest.json';
 const a=await worker.fetch(new Request(path,{method:'HEAD'}),env,{});
 assert.equal(await a.text(),'');
 assert.equal(a.headers.get('etag'),'"nora-theme-1"');
 assert.equal((await worker.fetch(new Request(path,{headers:{'if-none-match':'"nora-theme-1"'}}),env,{})).status,304);
 assert.equal((await worker.fetch(new Request(path+'?coordinates=123'),env,{})).status,404);
});
test('overlapping writes cannot promote different data under one revision',async()=>{
 const {call}=await setup();
 assert.equal((await call('/admin/api/draft',{version:0,rules:[rule]})).status,200);
 const responses=await Promise.all([call('/admin/api/publish',{version:1}),call('/admin/api/disable',{version:1})]);
 assert.deepEqual(responses.map(r=>r.status).sort(),[200,409]);
 const state=await (await call('/admin/api/state')).json();
 assert.equal(state.revision,1);
 assert.equal(state.history.length,1);
});

test('owner publication actions arm the deployed scheduler, but draft and stale actions do not',async()=>{
 const {call,env}=await setup();
 let arms=0;
 env.THEME_PUBLISHER={getByName(name){assert.equal(name,'nora-schedule-v1');return {async arm(){arms++}};}};
 assert.equal((await call('/admin/api/draft',{version:0,rules:[rule]})).status,200);
 assert.equal(arms,0);
 assert.equal((await call('/admin/api/schedule',{version:1,publishAt:new Date(Date.now()+60000).toISOString()})).status,200);
 assert.equal(arms,1);
 assert.equal((await call('/admin/api/cancel',{version:1})).status,409);
 assert.equal(arms,1);
 assert.equal((await call('/admin/api/cancel',{version:2})).status,200);
 assert.equal(arms,2);
 env.THEME_PUBLISHER={getByName(){return {async arm(){throw Error('intermittent alarm failure')}};}};
 const res=await call('/admin/api/publish',{version:3});
 assert.equal(res.status,200);
 assert.deepEqual(await res.json(),{ok:true,onRead:true});
 assert.equal((await call('/v1/themes/manifest.json')).status,200);
});
