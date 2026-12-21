import { adminHtml, adminJs } from './admin.mjs';
import { assetRoute } from './assets.mjs';

const HOUR = 3600000, DAY = 24 * HOUR;
const MAX_BYTES = 49152;
const scenes = new Set('nora yalda nowruz new-year spring summer autumn winter sanandaj rasht tehran isfahan shiraz tabriz caspian gulf desert'.split(' '));
const encoder = new TextEncoder();
const decoder = new TextDecoder('utf-8', {fatal:true});

class BadRequest extends Error {}
function assert(condition) { if (!condition) throw new BadRequest(); }
function exact(o, required, optional=[]) {
  return !!o && typeof o==='object' && !Array.isArray(o) &&
    required.every(k=>Object.hasOwn(o,k)) && Object.keys(o).every(k=>required.includes(k)||optional.includes(k));
}
function utc(s) {
  assert(typeof s==='string' && /^20[0-9]{2}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(\.[0-9]{3})?Z$/.test(s));
  const ms=Date.parse(s);
  assert(Number.isFinite(ms) && new Date(ms).toISOString()===s.replace(/(?<!\.\d{3})Z$/,'.000Z'));
  return ms;
}
export function validateRules(rules) {
  assert(Array.isArray(rules) && rules.length<=64);
  const seen=new Set();
  return rules.map((o)=>{
    assert(exact(o,['id','sceneId','priority','startsAt','endsAt'],['country','region','city']));
    const {id,sceneId,priority,startsAt,endsAt,country,region,city}=o;
    assert(typeof id==='string' && /^[a-z][a-z0-9-]{0,47}$/.test(id) && !seen.has(id));
    assert(scenes.has(sceneId) && Number.isInteger(priority) && priority>=0 && priority<=100);
    const a=utc(startsAt), b=utc(endsAt);
    assert(b>a && b-a<=366*DAY);
    if (country!==undefined) assert(typeof country==='string' && /^[A-Z]{2}$/.test(country));
    if (region!==undefined) assert(country && typeof region==='string' && /^[a-z0-9-]{1,40}$/.test(region));
    if (city!==undefined) assert(country && typeof city==='string' && /^[a-z0-9-]{1,40}$/.test(city));
    seen.add(id);
    return {id,sceneId,priority,startsAt,endsAt,...(country?{country}:{}),...(region?{region}:{}),...(city?{city}:{})};
  });
}
const saneCounter=n=>Number.isSafeInteger(n) && n>=0;
function id64(bytes) {return btoa(String.fromCharCode(...bytes)).replace(/\+/g,'-').replace(/\//g,'_').replace(/=+$/,'');}
function from64(text) {
  if (typeof text!=='string' || !/^[a-zA-Z0-9_-]{50,500}$/.test(text)) throw new Error('Signer missing');
  return Uint8Array.from(atob(text.replace(/-/g,'+').replace(/_/g,'/')), c=>c.charCodeAt(0));
}
async function sign(env,revision,rules,now) {
  const keyId=env.THEME_KEY_ID;
  if (typeof keyId!=='string' || !/^[a-z0-9-]{1,32}$/.test(keyId)) throw new Error('Signer missing');
  const expires=now+30*DAY;
  const data=encoder.encode(JSON.stringify({schemaVersion:1,revision,issuedAt:new Date(now).toISOString(),expiresAt:new Date(expires).toISOString(),rules:validateRules(rules)}));
  if(data.length>MAX_BYTES) throw new Error('Manifest exceeds bound');
  const key=await crypto.subtle.importKey('pkcs8',from64(env.THEME_SIGNING_PKCS8),{name:'ECDSA',namedCurve:'P-256'},false,['sign']);
  const signature=new Uint8Array(await crypto.subtle.sign({name:'ECDSA',hash:'SHA-256'},key,data));
  if(signature.length!==64) throw new Error('Unexpected signature form');
  return {expires, envelope:JSON.stringify({schemaVersion:1,keyId,payload:id64(data),signature:id64(signature)})};
}
const headers={'cache-control':'no-store','x-content-type-options':'nosniff','referrer-policy':'no-referrer','content-security-policy':"default-src 'none'; script-src 'self'; connect-src 'self'; style-src 'unsafe-inline'; img-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'"};
function respond(body, status=200, custom={}) {return new Response(body,{status,headers:{...headers,...custom}});}
function json(value,status=200) {return respond(JSON.stringify(value),status,{'content-type':'application/json; charset=utf-8'});}

async function isOwner(env,ctx) {
  const email=env.OWNER_EMAIL, aud=env.ADMIN_AUD;
  if(typeof aud!=='string' || !aud || typeof email!=='string' || !email || ctx?.access?.aud!==aud) return false;
  try {
    const identity=await ctx.access.getIdentity();
    return typeof identity?.email==='string' && identity.email.toLowerCase()===email.toLowerCase();
  } catch { return false; }
}

async function readJson(req) {
  assert((req.headers.get('content-type')??'').split(';')[0].trim().toLowerCase()==='application/json');
  const n=req.headers.get('content-length');
  assert(n===null || (/^[0-9]+$/.test(n)&&Number(n)<=MAX_BYTES));
  assert(req.body);
  const reader=req.body.getReader();
  const bytes=new Uint8Array(MAX_BYTES);
  let offset=0;
  try {
    for (;;) {
      const next=await reader.read();
      if(next.done) break;
      if(offset+next.value.length>MAX_BYTES) {await reader.cancel(); throw new BadRequest();}
      bytes.set(next.value,offset); offset+=next.value.length;
    }
    return JSON.parse(decoder.decode(bytes.subarray(0,offset)));
  } catch { throw new BadRequest(); }
  finally {reader.releaseLock();}
}

async function state(db) { const row=await db.prepare('SELECT * FROM theme_state WHERE id=1').first(); if(!row) throw new Error('No migration'); return row; }
async function release(env,row,rules,reason,now,{keepPending=false}={}) {
  if (!saneCounter(row.revision+1) || !saneCounter(row.version+1)) throw new Error('Counter exhausted');
  const {expires,envelope}=await sign(env,row.revision+1,rules,now);
  return env.THEME_DB.prepare('UPDATE theme_state SET version=version+1, revision=revision+1, active_rules=?, envelope=?, expires_ms=?, reason=?, pending_rules=?, pending_ms=? WHERE id=1 AND version=?')
    .bind(JSON.stringify(rules),envelope,expires,reason,keepPending?row.pending_rules:null,keepPending?row.pending_ms:null,row.version).run();
}

async function mutate(req,env,url,action) {
  if(req.headers.get('origin')!==url.origin || req.headers.get('sec-fetch-site')==='cross-site') return json({error:'origin'},403);
  const body=await readJson(req);
  const fields={draft:['rules'],publish:[],schedule:['publishAt'],cancel:[],rollback:['revision'],disable:['id']};
  const wanted=fields[action];
  if(!wanted) return json({error:'not_found'},404);
  const isDisable=action==='disable';
  assert(exact(body,isDisable?['version']:['version',...wanted],isDisable?wanted:[])&&saneCounter(body.version));
  if(isDisable&&Object.hasOwn(body,'id')) assert(typeof body.id==='string'&&/^[a-z][a-z0-9-]{0,47}$/.test(body.id));
  const db=env.THEME_DB;
  const row=await state(db);
  if(row.version!==body.version) return json({error:'stale_version'},409);
  if(!saneCounter(row.version+1)) throw new Error('Counter exhausted');
  const now=Date.now();
  let result;
  if(action==='draft') {
    result=await db.prepare('UPDATE theme_state SET version=version+1,draft=? WHERE id=1 AND version=?').bind(JSON.stringify(validateRules(body.rules)),row.version).run();
  } else if(action==='schedule') {
    const ms=utc(body.publishAt);
    assert(ms>now && ms<=now+366*DAY);
    result=await db.prepare('UPDATE theme_state SET version=version+1,pending_rules=draft,pending_ms=? WHERE id=1 AND version=?').bind(ms,row.version).run();
  } else if(action==='cancel') {
    result=await db.prepare('UPDATE theme_state SET version=version+1,pending_rules=NULL,pending_ms=NULL WHERE id=1 AND version=?').bind(row.version).run();
  } else if(action==='publish') result=await release(env,row,JSON.parse(row.draft),'publish',now);
  else if(action==='disable') {
    const active=JSON.parse(row.active_rules);
    if(body.id!==undefined) assert(active.some(r=>r.id===body.id));
    result=await release(env,row,body.id===undefined?[]:active.filter(r=>r.id!==body.id),'disable',now);
  } else {
    assert(saneCounter(body.revision) && body.revision>0);
    const old=await db.prepare('SELECT rules FROM theme_history WHERE revision=?').bind(body.revision).first();
    if(!old) return json({error:'not_found'},404);
    result=await release(env,row,JSON.parse(old.rules),'rollback',now);
  }
  return result?.meta?.changes===1 ? json({ok:true}) : json({error:'stale_version'},409);
}

export default {
 async fetch(req,env,ctx) {
  const url=new URL(req.url);
  const p=url.pathname;
  if(url.search || url.protocol!=='https:') return json({error:'not_found'},404);
  try {
   if(p==='/v1/themes/manifest.json' && (req.method==='GET'||req.method==='HEAD')) {
    const result=await env.THEME_DB.prepare('SELECT revision,envelope,expires_ms FROM theme_state WHERE id=1').first();
    if(!result?.envelope || result.expires_ms<=Date.now()) return json({error:'manifest_unavailable'},404);
    const etag='"nora-theme-'+result.revision+'"';
    const custom={'content-type':'application/json; charset=utf-8','cache-control':'public, max-age=60',etag};
    if(req.headers.get('if-none-match')===etag) return respond(null,304,custom);
    return respond(req.method==='HEAD'?null:result.envelope,200,custom);
   }
   if(p.startsWith('/v1/themes/assets/')) return await assetRoute(req,env,url,{respond,json}) ?? json({error:'not_found'},404);
   if(p!=='/admin' && !p.startsWith('/admin/')) return json({error:'not_found'},404);
   if(!await isOwner(env,ctx)) return json({error:'forbidden'},403);
   if(p.startsWith('/admin/assets')||p.startsWith('/admin/api/assets')) return await assetRoute(req,env,url,{respond,json,admin:true}) ?? json({error:'not_found'},404);
   if(req.method==='GET' && (p==='/admin' || p==='/admin/')) return respond(adminHtml,200,{'content-type':'text/html; charset=utf-8'});
   if(req.method==='GET' && p==='/admin/admin.js') return respond(adminJs,200,{'content-type':'text/javascript; charset=utf-8'});
   if(req.method==='GET' && p==='/admin/api/state') {
    const db=env.THEME_DB, row=await state(db);
    const history=await db.prepare('SELECT revision,reason FROM theme_history ORDER BY revision DESC LIMIT 50').all();
    return json({version:row.version,revision:row.revision,draft:JSON.parse(row.draft),
       activeRules:JSON.parse(row.active_rules),pendingAt:row.pending_ms?new Date(row.pending_ms).toISOString():null,
       history:history.results,scenes:[...scenes]});
   }
   if(req.method==='POST' && p.startsWith('/admin/api/')) return await mutate(req,env,url,p.slice(11));
   return json({error:'not_found'},404);
  } catch(e) {
   return e instanceof BadRequest ? json({error:'invalid_input'},400) : json({error:'unavailable'},503);
  }
 },
 async scheduled(event,env) {
  const now=event.scheduledTime;
  if(!saneCounter(now)) throw new Error('Bad trigger time');
  const row=await state(env.THEME_DB);
  if(row.pending_ms && row.pending_ms<=now)
    await release(env,row,JSON.parse(row.pending_rules),'scheduled',now);
  else if(row.expires_ms && row.expires_ms<=now+7*DAY)
    await release(env,row,JSON.parse(row.active_rules),'renew',now,{keepPending:true});
 }
};
