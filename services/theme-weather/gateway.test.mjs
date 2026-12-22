import assert from "node:assert/strict";
import {test} from "node:test";
import {makeWeatherGateway, parseCanonicalCell} from "./gateway.mjs";

const epoch=Date.parse("2026-03-20T12:00:00Z");
const origin="https://themes.example.invalid";
const candidate="y509-x0918"; // 37.25 N, 49.50 E; synthetic.
const base=(s=candidate)=>new Request(origin+"/v1/weather",{method:"POST",headers:{"Content-Type":"application/json"},body:JSON.stringify({cell:s})});
const json=(payload,h={})=>new Response(JSON.stringify(payload),{headers:{"content-type":"application/json",...h}});
const provider=(time="2026-03-20T12:00:00Z")=>({properties:{timeseries:[{time,data:{
  instant:{details:{air_temperature:22,wind_speed:2}},next_1_hours:{summary:{symbol_code:"heavyrain_day"}}
}}]}});
const modified=new Date(epoch-minute()).toUTCString();
const expiry=new Date(epoch+31*minute()).toUTCString();
function minute(){return 60000;}

function fixture(fetchMet,opts={}) {
  let nowMs=epoch;
  const entries=new Map(), locks=new Map(), embargo=new Map(), calls=[], settlements=[];
  let allUntil=0;
  const gate={
    async acquire(cell,at) {
      if (allUntil>at || locks.has(cell) || (embargo.get(cell)??0)>at) return null;
      locks.set(cell,true);
      return {async finish(value){
        assert.ok(locks.delete(cell)); settlements.push(value);
        embargo.set(cell,value.notBeforeMs);
        if (value.globalNotBeforeMs) allUntil=Math.max(allUntil,value.globalNotBeforeMs);
        return true;
      }};
    }
  };
  const cache={
    async match(key){const v=entries.get(key.url);return v?.clone();},
    async put(key,value){entries.set(key.url,value.clone());},
    async delete(key){return entries.delete(key.url);}
  };
  const handler=makeWeatherGateway({cache,gate,cacheOrigin:origin,now:()=>nowMs,
    fetchMet:async (url,init)=>{calls.push([url,init]);return fetchMet(url,init,calls.length);},...opts});
  return {handler,calls,settlements,entries,advance:n=>{nowMs+=n;}};
}

test("valid coarse cells only; pole and zero coordinate representations are unique",()=>{
 assert.deepEqual(parseCanonicalCell(candidate),{id:candidate,latitude:37.25,longitude:49.5});
 assert.deepEqual(parseCanonicalCell("y000-x0720"),{id:"y000-x0720",latitude:-90,longitude:0});
 assert.equal(parseCanonicalCell("y000-x0000"),null);
 for(const x of ["y0509-x0918","y509-x1440","y721-x0720","y509-x-001","37.25,49.50","y509-x0918\n","",42]) {
  assert.equal(parseCanonicalCell(x),null);
 }
});

test("module is inert unless cache, upstream and authoritative gate are explicitly supplied", async()=>{
 let n=0;
 const h=makeWeatherGateway({fetchMet:async()=>{n++;return json(provider());}});
 assert.equal((await h(base())).status,503);
 assert.equal(n,0);
});

test("reject methods, query/precise input, oversized body, and noncanonical or duplicate JSON", async()=>{
 const x=fixture(()=>json(provider()));
 assert.equal((await x.handler(new Request(origin+"/v1/weather"))).status,405);
 for (const [p,body] of [
  ["?latitude=37.25",'{"cell":"y509-x0918"}'],
  ["",'{"latitude":37.25,"longitude":49.50}'],
  ["",'{"cell":"y509-x0918","deviceId":"1"}'],
  ["",'{"cell":"y509-x0918","cell":"y509-x0918"}'],
  ["",'{"cell":"y509-x0918"}'+" ".repeat(400)],
  ["",'{"cell":"37.251,49.500"}']
 ]) {
 const r=await x.handler(new Request(origin+"/v1/weather"+p,{method:"POST",headers:{"content-type":"application/json"},body}));
 assert.equal(r.status,400);
 }
 assert.equal(x.calls.length,0);
});

test("success contains only typed theme attributes and no personal inputs or upstream body",async()=>{
 const x=fixture(()=>json(provider(),{Expires:expiry,"Last-Modified":modified}));
 const r=await x.handler(base());
 assert.equal(r.status,200);
 assert.equal(r.headers.get("cache-control"),"no-store");
 assert.deepEqual(await r.json(),{schemaVersion:1,provider:"met-no",validUntilMs:epoch+31*minute(),
   weather:{condition:"heavy-rain",precipitation:"heavy-rain",temperature:null,wind:null}});
 assert.equal(x.calls.length,1);
 const [url,init]=x.calls[0];
 assert.equal(url,"https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=37.25&lon=49.50");
 assert.equal(init.redirect,"error");
 assert.equal(init.credentials,"omit");
 assert.ok(new Headers(init.headers).get("user-agent").includes("github.com/hazhanhasani/noraproxy"));
 assert.equal(new Headers(init.headers).get("cookie"),null);
 assert.equal(x.settlements[0].notBeforeMs,Date.parse(expiry));
 assert.equal((await x.handler(base())).status,200);
 assert.equal(x.calls.length,1);
});

test("304 uses the exact validator, keeps original render expiry, and does not invent weather",async()=>{
 const x=fixture((_url,_init,n)=>n===1
  ?json(provider(),{Expires:expiry,"Last-Modified":modified})
  :new Response(null,{status:304,headers:{Expires:new Date(epoch+91*minute()).toUTCString()}}));
 await x.handler(base());
 x.advance(31*minute());
 const fresh=await x.handler(base());
 assert.equal(fresh.status,200);
 assert.equal((await fresh.json()).validUntilMs,epoch+60*minute());
 assert.equal(new Headers(x.calls[1][1].headers).get("if-modified-since"),modified);
 x.advance(31*minute());
 assert.equal((await x.handler(base())).status,204);
 assert.equal(x.calls.length,2);
 const noPrevious=fixture(()=>new Response(null,{status:304}));
 assert.equal((await noPrevious.handler(base())).status,204);
});

test("no-store discards weather and validators, while the coordinator still observes embargo",async()=>{
 const x=fixture(()=>json(provider(),{Expires:expiry,"Last-Modified":modified,"Cache-Control":"no-store"}));
 assert.equal((await x.handler(base())).status,200);
 assert.equal(x.entries.size,0);
 assert.equal((await x.handler(base())).status,204);
 assert.equal(x.calls.length,1);
 x.advance(32*minute());
 assert.equal((await x.handler(base())).status,200);
 assert.equal(new Headers(x.calls[1][1].headers).get("if-modified-since"),null);
});

test("429 Retry-After applies a provider-wide gate; no retry with another cell",async()=>{
 const x=fixture(()=>new Response(null,{status:429,headers:{"Retry-After":"4000"}}));
 assert.equal((await x.handler(base())).status,204);
 assert.equal(x.settlements[0].globalNotBeforeMs,epoch+4000000);
 assert.equal((await x.handler(base("y510-x0919"))).status,204);
 assert.equal(x.calls.length,1);
});

test("no-cache is not served from a cache hit without revalidation",async()=>{
 const x=fixture(()=>json(provider(),{"Cache-Control":"no-cache"}));
 assert.equal((await x.handler(base())).status,200);
 assert.equal((await x.handler(base())).status,204);
 assert.equal(x.calls.length,1);
});

test("oversized, bad/stale/malformed forecast responses and fetching errors return no weather",async()=>{
 for(const success of [
  ()=>new Response("x".repeat(600_000),{headers:{"Content-Type":"application/json"}}),
  ()=>new Response("<html>error",{headers:{"Content-Type":"text/html"}}),
  ()=>json(provider("2026-03-20T11:00:00Z")),
  ()=>json({properties:{timeseries:[]}}),
  ()=>{throw new Error("synthetic error");}
 ]) {
   const x=fixture(success);
   assert.equal((await x.handler(base())).status,204);
   assert.equal((await x.handler(base())).status,204);
   assert.equal(x.calls.length,1);
 }
});

test("gateway refuses to fetch when global gate denies, fails, or same cell is leased elsewhere",async()=>{
 for(const acquire of [async()=>null,async()=>{throw new Error("unreachable");},async()=>true]){
  const x=fixture(()=>json(provider()),{gate:{acquire}});
  assert.equal((await x.handler(base())).status,204);
  assert.equal(x.calls.length,0);
 }
 let start, release;
 const begun=new Promise(r=>{start=r;});
 const blocked=new Promise(r=>{release=r;});
 const x=fixture(async()=>{start();await blocked;return json(provider());});
 const first=x.handler(base()); await begun;
 assert.equal((await x.handler(base())).status,204);
 release();
 assert.equal((await first).status,200);
 assert.equal(x.calls.length,1);
});

test("settlement failure does not expose candidate bytes or cache unconfirmed weather",async()=>{
 const x=fixture(()=>json(provider()),{gate:{async acquire(){return {async finish(){return false;}};}}});
 assert.equal((await x.handler(base())).status,204);
 assert.equal(x.calls.length,1);
 assert.equal(x.entries.size,0);
});

test("an early HTTP freshness boundary suppresses cache display without allowing an early provider request", async()=>{
 const x=fixture(()=>json(provider(),{Expires:new Date(epoch+5*minute()).toUTCString()}));
 const a=await x.handler(base());
 assert.equal((await a.json()).validUntilMs,epoch+5*minute());
 x.advance(6*minute());
 assert.equal((await x.handler(base())).status,204);
 assert.equal(x.calls.length,1);
 assert.equal(x.settlements[0].notBeforeMs,epoch+30*minute());
});
test("HTTP cache age shortens presentation freshness, without weakening cache gating",async()=>{
 const x=fixture(()=>json(provider(),{"Cache-Control":"max-age=900",Age:"600"}));
 const a=await x.handler(base());
 assert.equal((await a.json()).validUntilMs,epoch+5*minute());
 x.advance(6*minute());
 assert.equal((await x.handler(base())).status,204);
 assert.equal(x.calls.length,1);
});
