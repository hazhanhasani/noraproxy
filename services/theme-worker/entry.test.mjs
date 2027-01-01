import {registerHooks} from 'node:module';
import assert from 'node:assert/strict';
import test from 'node:test';

// Node cannot resolve Workerd's base class. The test only checks entry wiring.
registerHooks({resolve(specifier, context, next) {
  return specifier === 'cloudflare:workers'
    ? {url:'data:text/javascript,export class DurableObject {}',shortCircuit:true}
    : next(specifier,context);
}});
const {default:entry}=await import('./entry.mjs');
const origin='https://nora.example';
const forecast=()=>new Request(origin+'/v1/weather',{
  method:'POST',headers:{'Content-Type':'application/json'},body:'{"cell":"y509-x0918"}'
});

test('Neither a binding alone nor an enabled service without a binding can call weather', async () => {
  let touched=0;
  const binding={getByName(){touched++; throw new Error('unexpected admission');}};
  for (const vars of [{WEATHER_AUTHORITY:binding},{WEATHER_ENABLED:'false',WEATHER_AUTHORITY:binding},
    {WEATHER_ENABLED:'true'},{WEATHER_ENABLED:true,WEATHER_AUTHORITY:binding}]) {
    const response=await entry.fetch(forecast(),{PUBLIC_ORIGIN:origin,...vars});
    assert.equal(response.status,503);
    assert.equal(response.headers.get('Cache-Control'),'no-store');
    assert.equal(await response.text(),'');
  }
  assert.equal(touched,0);
});

test('Configured weather routes still validate origin and body before admission', async () => {
  let touched=0;
  const prior=Object.getOwnPropertyDescriptor(globalThis,'caches');
  Object.defineProperty(globalThis,'caches',{configurable:true,value:{default:{
    async match(){throw new Error('invalid request must not reach cache');},
    async put(){},async delete(){}
  }}});
  try {
    const env={PUBLIC_ORIGIN:origin,WEATHER_ENABLED:'true',WEATHER_AUTHORITY:{
      getByName(){touched++; throw new Error('invalid request must not reach admission');}
    }};
    const response=await entry.fetch(new Request(origin+'/v1/weather',{
      method:'POST',headers:{'Content-Type':'application/json'},body:'{"cell":"unknown"}'
    }),env);
    assert.equal(response.status,400);
    assert.equal(response.headers.get('Cache-Control'),'no-store');
    assert.equal((await entry.fetch(new Request('https://other.example/v1/weather'),env)).status,404);
    assert.equal(touched,0);
  } finally {
    if(prior) Object.defineProperty(globalThis,'caches',prior);
    else delete globalThis.caches;
  }
});

test('deployed publisher class keeps pending publication and expiry alarms bounded',async()=>{
 const {NoraThemePublisher}=await import('./entry.mjs');
 const publisher=new NoraThemePublisher();
 let alarm=null;
 let row={pending_ms:Date.now()+60_000,expires_ms:Date.now()+10*86400000};
 publisher.ctx={blockConcurrencyWhile:async fn=>fn(),storage:{async setAlarm(ms){alarm=ms;},async deleteAlarm(){alarm=null;}}};
 publisher.env={THEME_DB:{prepare(sql){assert.match(sql,/pending_ms,expires_ms/);return {first:async()=>row};}}};
 await publisher.arm();assert.equal(alarm,row.pending_ms);
 row={pending_ms:null,expires_ms:Date.now()+9*86400000};await publisher.arm();assert.equal(alarm,row.expires_ms-7*86400000);
 row={pending_ms:null,expires_ms:null};await publisher.arm();assert.equal(alarm,null);
});
