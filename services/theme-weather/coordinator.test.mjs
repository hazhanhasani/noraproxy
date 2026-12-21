import assert from "node:assert/strict";
import {makeWeatherGateway} from "./gateway.mjs";
import {DatabaseSync} from "node:sqlite";
import {test} from "node:test";
import {WeatherAdmission,openWeatherAuthority,singletonWeatherGate,maintainWeatherAlarm,WEATHER_AUTHORITY_NAME}
  from "./coordinator.mjs";

const min=60000, day=1440*min, base=Date.parse("2026-03-20T12:00:00Z");
const cell=(i=0)=>"y510-x"+String(910+i).padStart(4,"0");

function fixture(t=base,limits={}) {
  const db=new DatabaseSync(":memory:");
  let now=t, fail=false;
  const storage={
    sql:{exec(q,...args){return {toArray:()=>db.prepare(q).all(...args)};}},
    transactionSync(fn){
      db.exec("BEGIN IMMEDIATE");
      try {const v=fn(); if(fail) throw new Error("synthetic commit failure");db.exec("COMMIT");return v;}
      catch(e){db.exec("ROLLBACK");throw e;}
    }
  };
  // Match Workers SQL eager mutation semantics: the database executes exec() even if
  // production chooses not to iterate the returned cursor.
  storage.sql.exec=(q,...args)=>{
    const rows=db.prepare(q).all(...args);
    return {toArray:()=>rows};
  };
  const make=()=>new WeatherAdmission(storage,{now:()=>now,...limits});
  return {db,storage,make,a:make(),at:t=>{now=t;},fail:flag=>{fail=flag;}};
}
const done=(a,id,token,when=base)=>a.finish(id,token,{notBeforeMs:when,globalNotBeforeMs:null});

test("wrong Durable Object name or missing storage keeps the authority detached",()=>{
 const f=fixture();
 assert.equal(openWeatherAuthority({id:{name:"another-shard"},storage:f.storage}),null);
 assert.equal(openWeatherAuthority({id:{},storage:f.storage}),null);
 assert.equal(openWeatherAuthority({id:{name:WEATHER_AUTHORITY_NAME}}),null);
 assert.ok(openWeatherAuthority({id:{name:WEATHER_AUTHORITY_NAME},storage:f.storage}));
});

test("one global durable lease tolerates concurrency and survives isolate reopen",async()=>{
 const f=fixture();
 const requests=await Promise.all(Array.from({length:20},(_,i)=>Promise.resolve().then(()=>f.make().acquire(cell(i)))));
 assert.equal(requests.filter(Boolean).length,1);
 const first=requests.findIndex(Boolean);
 f.at(base+5*day);
 const reopened=f.make();
 assert.equal(reopened.acquire(cell(first+1)),null);
 assert.equal(done(reopened,cell(first),requests[first],base+5*day),true);
 assert.ok(reopened.acquire(cell(first+1)));
});

test("settlement requires the exact cell and token, rejects replay and enforces no early refresh",()=>{
 const f=fixture();
 const tok=f.a.acquire(cell());
 assert.equal(done(f.a,cell(1),tok),false);
 assert.equal(done(f.a,cell(),"00000000-0000-4000-8000-000000000000"),false);
 assert.equal(f.a.acquire(cell(1)),null);
 assert.equal(done(f.a,cell(),tok,base+58*min),true);
 assert.equal(done(f.a,cell(),tok),false);
 f.at(base+57*min);
 assert.equal(f.a.acquire(cell()),null);
 f.at(base+58*min);
 assert.ok(f.a.acquire(cell()));
});

test("provider global Retry-After denies other cells, never shortens a cell cooldown",()=>{
 const f=fixture();
 const tok=f.a.acquire(cell());
 assert.equal(f.a.finish(cell(),tok,{notBeforeMs:base,globalNotBeforeMs:base+90*min}),true);
 f.at(base+89*min);
 assert.equal(f.a.acquire(cell(1)),null);
 f.at(base+90*min);
 assert.ok(f.a.acquire(cell(1)));
});

test("rolling admission and UTC-day caps are independent and an idle boundary permits new attempts",()=>{
 const start=Date.parse("2026-03-20T23:59:59.600Z");
 const f=fixture(start,{rollingLimit:2,dailyLimit:2});
 for (const id of [cell(),cell(1)]) assert.equal(done(f.a,id,f.a.acquire(id),start),true);
 assert.equal(f.a.acquire(cell(2)),null);
 f.at(start+500); // UTC date changed, but both earlier grants are still in rolling window.
 assert.equal(f.a.acquire(cell(2)),null);
 f.at(start+1000);
 assert.ok(f.a.acquire(cell(2)));
});

test("backward clock fails closed and cannot shorten prior deadlines",()=>{
 const f=fixture();
 const tok=f.a.acquire(cell());
 f.at(base-1);
 assert.equal(done(f.a,cell(),tok),false);
 assert.equal(f.a.acquire(cell(1)),null);
 f.at(base+1);
 assert.equal(done(f.a,cell(),tok),true);
 f.at(base+30*min);
 assert.equal(f.a.acquire(cell()),null);
 f.at(base+30*min+1);
 assert.ok(f.a.acquire(cell()));
});

test("capped temporary slots reclaim only expired settled entries; an open lease has no automatic expiry",()=>{
 const f=fixture(base,{cellLimit:2});
 const first=f.a.acquire(cell());assert.equal(done(f.a,cell(),first),true);
 f.at(base+2);
 const second=f.a.acquire(cell(1));assert.equal(done(f.a,cell(1),second),true);
 f.at(base+3000);
 assert.equal(f.a.acquire(cell(2)),null);
 f.at(base+30*min);
 assert.ok(f.a.acquire(cell(2)));
 f.at(base+80*min);
 const next=f.a.cleanupAndNextAlarm();
 assert.equal(next,null);
 assert.equal(f.a.acquire(cell(1)),null);
 assert.equal(f.db.prepare("SELECT COUNT(*) AS n FROM weather_slots").get().n,1);
});

test("rolling marks and settled cells are physically deleted by maintenance",()=>{
 const f=fixture();
 const tok=f.a.acquire(cell());
 assert.equal(f.a.cleanupAndNextAlarm(),base+1000);
 assert.equal(done(f.a,cell(),tok),true);
 f.at(base+1000);
 assert.equal(f.a.cleanupAndNextAlarm(),base+30*min);
 assert.equal(f.db.prepare("SELECT COUNT(*) AS n FROM weather_recent").get().n,0);
 f.at(base+30*min);
 assert.equal(f.a.cleanupAndNextAlarm(),null);
 assert.equal(f.db.prepare("SELECT COUNT(*) AS n FROM weather_slots").get().n,0);
});

test("an atomic SQLite rollback does not leave a partly opened or settled lease",()=>{
 const f=fixture();
 f.fail(true); assert.throws(()=>f.a.acquire(cell()),/synthetic commit failure/); f.fail(false);
 assert.equal(f.db.prepare("SELECT COUNT(*) AS n FROM weather_slots").get().n,0);
 assert.equal(f.db.prepare("SELECT COUNT(*) AS n FROM weather_recent").get().n,0);
 const tok=f.a.acquire(cell());
 f.fail(true); assert.throws(()=>done(f.a,cell(),tok),/synthetic commit failure/); f.fail(false);
 assert.equal(f.a.acquire(cell(1)),null);
 assert.equal(done(f.a,cell(),tok),true);
});

test("binding uses only one hard-coded name, no fallback permit, and one-shot settlement",async()=>{
 const f=fixture(), seen=[];
 const fakeNamespace={getByName(name){seen.push(name);return {acquire:(id)=>f.a.acquire(id),finish:(id,t,p)=>f.a.finish(id,t,p)};}};
 const gate=singletonWeatherGate(fakeNamespace);
 const lease=await gate.acquire(cell(),base);
 assert.equal((await gate.acquire(cell(1),base)),null);
 assert.equal(await lease.finish({notBeforeMs:base,globalNotBeforeMs:null}),true);
 assert.equal(await lease.finish({notBeforeMs:base,globalNotBeforeMs:null}),false);
 assert.deepEqual(seen,[WEATHER_AUTHORITY_NAME,WEATHER_AUTHORITY_NAME]);
 assert.equal(await singletonWeatherGate(null).acquire(cell()),null);
 assert.equal(await singletonWeatherGate({getByName(){throw Error("bad");}}).acquire(cell()),null);
 assert.throws(()=>new WeatherAdmission(f.storage,{rollingLimit:1001}),/compiled bounds/);
});

test("maintenance advances the persisted clock fence before deleting rolling marks",()=>{
 const f=fixture(base,{rollingLimit:1});
 assert.equal(done(f.a,cell(),f.a.acquire(cell())),true);
 f.at(base+1000); f.a.cleanupAndNextAlarm();
 f.at(base+500);
 assert.equal(f.a.acquire(cell(1)),null);
 f.at(base+1000);
 assert.ok(f.a.acquire(cell(1)));
});

test("one alarm mirrors next expiry and clears itself after the last state is purged",async()=>{
 const f=fixture(), seen=[];
 let due=null;
 const alarms={getAlarm:async()=>due,setAlarm:async ms=>{seen.push(ms);due=ms;},deleteAlarm:async()=>{seen.push(null);due=null;}};
 const token=f.a.acquire(cell());assert.equal(await maintainWeatherAlarm(f.a,alarms),true);
 assert.equal(done(f.a,cell(),token),true);
 assert.equal(await maintainWeatherAlarm(f.a,alarms),true);
 f.at(base+1000);
 assert.equal(await maintainWeatherAlarm(f.a,alarms),true);
 f.at(base+30*min);
 assert.equal(await maintainWeatherAlarm(f.a,alarms),true);
 assert.deepEqual(seen,[base+1000,base+30*min,null]);
 assert.equal(await maintainWeatherAlarm(f.a,{...alarms,getAlarm:async()=>{throw new Error("storage");}}),false);
});

test("real coordinator backs the existing gateway lease and blocks alternate cells after 429",async()=>{
 const f=fixture(), facade={acquire:(id)=>f.a.acquire(id),finish:(id,t,p)=>f.a.finish(id,t,p)};
 const gate=singletonWeatherGate({getByName:name=>{
   assert.equal(name,WEATHER_AUTHORITY_NAME);
   return facade;
 }});
 let calls=0;
 const origin="https://themes.example.invalid";
 const handle=makeWeatherGateway({gate,cacheOrigin:origin,now:()=>base,
   cache:{async match(){return undefined;},async put(){},async delete(){}},
   fetchMet:async()=>{calls++;return new Response(null,{status:429,headers:{"retry-after":"3600"}});}
 });
 const feel=id=>new Request(origin+"/v1/weather",{method:"POST",
   headers:{"Content-Type":"application/json"},body:JSON.stringify({cell:id})});
 assert.equal((await handle(feel(cell()))).status,204);
 assert.equal((await handle(feel(cell(1)))).status,204);
 assert.equal(calls,1);
 assert.equal(f.db.prepare("SELECT global_until FROM weather_state").get().global_until,base+60*min);
});
