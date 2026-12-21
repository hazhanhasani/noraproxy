import assert from "node:assert/strict";
import {test} from "node:test";
import {makeStagingWeatherWorker,makeFreshCoarseCache} from "./staging-composition.mjs";
import {WEATHER_AUTHORITY_NAME} from "./coordinator.mjs";

const epoch=Date.parse("2026-03-20T12:00:00Z");
const origin="https://nora-theme-weather-staging.example.invalid";
const audience="a".repeat(64), owner="operator@example.invalid";
const tile="y509-x0918";
const ctx={access:{aud:audience,async getIdentity(){return {email:owner};}}};
const config={
 NORA_WEATHER_MODE:"staging-enabled",
 NORA_WEATHER_PLAN:"workers-free",
 NORA_WEATHER_STAGING_SAFETY:"verified-singleton-budget-v1",
 NORA_WEATHER_ORIGIN:origin,
 NORA_WEATHER_ACCESS_AUDIENCE:audience,
 NORA_WEATHER_STAGING_OWNER:owner
};
function fixture() {
 const seen={names:[],leases:[],fetched:[],puts:[],drops:[]};
 const m=new Map();let now=epoch;
 const cache={
  async match(key){return m.get(key.url)?.clone();},
  async put(key,value){seen.puts.push([key.url,value.headers.get("cache-control")]);m.set(key.url,value.clone());},
  async delete(key){seen.drops.push(key.url);return m.delete(key.url);}
 };
 const binding={getByName(name){seen.names.push(name);return {
   async acquire(id){seen.leases.push(id);return "11111111-2222-4333-8444-555555555555";},
   async finish(){return true;}
 };}};
 const dependencies={cache,now:()=>now,fetchMet:async(url,init)=>{
   seen.fetched.push([url,init]);
   return Response.json({properties:{timeseries:[{
     time:"2026-03-20T12:00:00Z",data:{instant:{details:{air_temperature:7,wind_speed:3}},
     next_1_hours:{summary:{symbol_code:"fog"}}}
   }]}},{headers:{Expires:new Date(epoch+6*60000).toUTCString()}});
 }};
 return {m,seen,cache,worker:makeStagingWeatherWorker(dependencies),dependencies,
  env:{...config,NORA_THEME_WEATHER_AUTHORITY:binding},advance:n=>{now+=n;}};
}
function request(url=origin+"/v1/weather",extra={}) {
 return new Request(url,{method:"POST",headers:{"Content-Type":"application/json",
    Cookie:"never-forward", "Cf-Access-Authenticated-User-Email":owner, Authorization:"never-forward"},
    body:JSON.stringify({cell:tile}),...extra});
}
const internalKey=()=>new Request(origin+"/__nora_internal_theme_weather_v1/"+tile);

test("missing or nonexact no-cost staging controls cannot access the cache, coordinator or provider",async()=>{
 const x=fixture();
 for(const k of Object.keys(config)) {
   const env={...x.env};
   delete env[k];
   assert.equal((await x.worker(request(),env,ctx)).status,503);
 }
 for(const v of ["true","production","staging-enabled\n"]) {
   assert.equal((await x.worker(request(),{...x.env,NORA_WEATHER_MODE:v},ctx)).status,503);
 }
 for(const v of ["https://noraproxy.example.invalid","http://nora-theme-weather-staging.example.invalid",
   origin+"/",origin+"/v1/weather",origin+"?x=1",origin+":444"]) {
   assert.equal((await x.worker(request(),{...x.env,NORA_WEATHER_ORIGIN:v},ctx)).status,503);
 }
 assert.equal((await x.worker(request(),{...x.env,NORA_THEME_WEATHER_AUTHORITY:null},ctx)).status,503);
 assert.equal((await makeStagingWeatherWorker({})(request(),x.env,ctx)).status,503);
 assert.deepEqual(x.seen.names,[]);
 assert.deepEqual(x.seen.fetched,[]);
});

test("wrong origin or internal cache path is never exposed",async()=>{
 const x=fixture();
 assert.equal((await x.worker(request(origin+"/__nora_internal_theme_weather_v1/"+tile),x.env,ctx)).status,404);
 assert.equal((await x.worker(request("https://other.invalid/v1/weather"),x.env,ctx)).status,404);
 assert.equal(x.seen.fetched.length,0);
});

test("Access owner and audience are official runtime context, not forgeable HTTP headers",async()=>{
 const x=fixture();let wrongAudIdentityCalls=0;
 const callers=[
  {},
  {access:{...ctx.access,aud:"b".repeat(64),async getIdentity(){wrongAudIdentityCalls++;return {email:owner};}}},
  {access:{aud:audience}},
  {access:{aud:audience,async getIdentity(){return {email:"not-the-owner@example.invalid"};}}},
  {access:{aud:audience,async getIdentity(){throw new Error("synthetic Access outage");}}}
 ];
 for(const who of callers) assert.equal((await x.worker(request(),x.env,who)).status,403);
 assert.equal(wrongAudIdentityCalls,0);
 assert.equal(x.seen.fetched.length,0);
 assert.equal(x.seen.names.length,0);
});

test("authorized staging returns only approved normalized fields with visible attribution metadata",async()=>{
 const x=fixture();
 const r=await x.worker(request(),x.env,ctx);
 assert.equal(r.status,200);
 assert.equal(r.headers.get("Cache-Control"),"no-store");
 assert.equal(r.headers.get("X-Nora-Weather-Attribution"),"MET Norway (CC BY 4.0)");
 assert.ok(r.headers.get("Link").includes('rel="license"'));
 assert.deepEqual(await r.json(),{schemaVersion:1,provider:"met-no",validUntilMs:epoch+6*60000,
  weather:{condition:"fog",precipitation:null,temperature:null,wind:null}});
 assert.deepEqual(x.seen.names,[WEATHER_AUTHORITY_NAME]);
 assert.deepEqual(x.seen.leases,[tile]);
 const sent=new Headers(x.seen.fetched[0][1].headers);
 for(const key of ["cookie","authorization","cf-access-authenticated-user-email"]) assert.equal(sent.get(key),null);
 assert.deepEqual(x.seen.puts,[[internalKey().url,"public, max-age=360"]]);
});

test("a broken namespace fails closed, not through an uncoordinated fetch",async()=>{
 const x=fixture();
 const r=await x.worker(request(),{...x.env,NORA_THEME_WEATHER_AUTHORITY:{getByName(){throw new Error("absent");}}},ctx);
 assert.equal(r.status,204);
 assert.equal(r.headers.get("X-Nora-Weather-Attribution"),null);
 assert.deepEqual(x.seen.fetched,[]);
});

test("internal cache validates canonical key, drops stale/invalid/no-data entries, and bounds stored freshness",async()=>{
 const x=fixture();let now=epoch;
 const cache=makeFreshCoarseCache(x.cache,origin,()=>now);
 const state={v:1,weather:{condition:"fog",temperature:null,precipitation:null,wind:null},
  nextRequestMs:epoch+10*3600000,validUntilMs:epoch+45*60000,httpFreshUntilMs:epoch+120000,
  lastModified:null,revalidate:false};
 const result=p=>Response.json(p,{headers:{"Cache-Control":"public, max-age=21600"}});
 await cache.put(internalKey(),result(state));
 assert.deepEqual(x.seen.puts,[[internalKey().url,"public, max-age=120"]]);
 assert.ok(await cache.match(internalKey()));
 now=epoch+120001;
 assert.equal(await cache.match(internalKey()),undefined);
 assert.ok(x.seen.drops.includes(internalKey().url));
 await cache.put(internalKey(),result({...state,weather:null}));
 await cache.put(internalKey(),result({...state,history:[]}));
 await cache.put(new Request(origin+"/anything-else"),result(state));
 assert.equal(x.seen.puts.length,1);
});
