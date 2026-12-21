import {normalizeMetWeather,weatherCachePolicy,weatherFailureRetry,weatherRequest}
  from "../../design/nora-dynamic-themes/climate-reference.mjs";

const metBase="https://api.met.no/weatherapi/locationforecast/2.0/compact";
const userAgent="NoraProxy-ThemeGateway/1 https://github.com/hazhanhasani/noraproxy";
const minute=60_000, maximumBody=512*1024, maximumCache=4096, maximumRequest=64;
const hourPattern=/^\d{4}-\d{2}-\d{2}T\d{2}:00:00Z$/;
const statePattern=/^[a-z-]{2,24}$/;
const kinds={
  condition:new Set(["sunny","partly-cloudy","cloudy","fog","rain","light-rain","heavy-rain",
    "snow","light-snow","heavy-snow","sleet","light-sleet","heavy-sleet","thunder"]),
  precipitation:new Set(["rain","light-rain","heavy-rain","snow","light-snow","heavy-snow",
    "sleet","light-sleet","heavy-sleet"]),
  temperature:new Set(["very-hot","very-cold"]),
  wind:new Set(["wind","storm"])
};
const noStore={"Cache-Control":"no-store","X-Content-Type-Options":"nosniff"};
const time = n => Number.isSafeInteger(n) && n>0;

export function parseCanonicalCell(value) {
  if (typeof value!=="string" || value.length!==10) return null;
  const m=/^y(\d{3})-x(\d{4})$/.exec(value);
  if (!m) return null;
  const lat=Number(m[1]), lon=Number(m[2]);
  if (lat>720 || lon>1439 || ((lat===0 || lat===720) && lon!==720)) return null;
  return {id:value,latitude:(lat-360)/4,longitude:(lon-720)/4};
}

const empty=(status=204,more={})=>new Response(null,{status,headers:{...noStore,...more}});

async function limitedText(message,limit) {
  const length=message.headers.get("content-length");
  if (length!==null && (!/^\d{1,9}$/.test(length) || Number(length)>limit)) return null;
  const reader=message.body?.getReader();
  if (!reader) return null;
  const decoder=new TextDecoder("utf-8",{fatal:true,ignoreBOM:true});
  let text="",count=0,done=false;
  try {
    for (;;) {
      const chunk=await reader.read();
      if (chunk.done) {done=true; return text+decoder.decode();}
      count+=chunk.value.byteLength;
      if (count>limit) return null;
      text+=decoder.decode(chunk.value,{stream:true});
    }
  } finally {
    if (!done) void reader.cancel().catch(()=>{});
    reader.releaseLock();
  }
}

function checkedWeather(value) {
  if (value===null) return null;
  if (!value || typeof value!=="object" || Object.keys(value).length!==4) return undefined;
  const weather={};
  for (const [key,list] of Object.entries(kinds)) {
    const v=value[key];
    if (v!==null && (typeof v!=="string" || !statePattern.test(v) || !list.has(v))) return undefined;
    weather[key]=v;
  }
  return weather;
}

function readState(value) {
  if (!value || value.v!==1 || !time(value.nextRequestMs) ||
      !Number.isSafeInteger(value.validUntilMs) || value.validUntilMs<0 || !time(value.httpFreshUntilMs) ||
      ![true,false].includes(value.revalidate) ||
      !(value.lastModified===null || (typeof value.lastModified==="string" && value.lastModified.length===29))) return null;
  const weather=checkedWeather(value.weather);
  if (weather===undefined || (weather===null && value.validUntilMs!==0)) return null;
  return {v:1,weather,nextRequestMs:value.nextRequestMs,validUntilMs:value.validUntilMs,
    httpFreshUntilMs:value.httpFreshUntilMs,lastModified:value.lastModified,revalidate:value.revalidate};
}

function visible(state,now,oneRequestValidated=false) {
  if (!state?.weather || state.validUntilMs<=now || (state.revalidate && !oneRequestValidated)) return empty();
  const freshUntil=Math.max(state.httpFreshUntilMs,oneRequestValidated?now+1:0);
  if (freshUntil<=now) return empty();
  return Response.json({schemaVersion:1,provider:"met-no",validUntilMs:Math.min(freshUntil,state.validUntilMs),weather:state.weather},
    {headers:noStore});
}

async function cachedState(cache,key) {
  const row=await cache.match(key);
  if (!row) return null;
  const text=await limitedText(row,maximumCache);
  try {return text?readState(JSON.parse(text)):null;} catch{return null;}
}

async function updateCache(cache,key,state,checkedAt,retain) {
  // Cache lag/outage cannot open the upstream gate. Internal state never contains raw responses.
  try {
    if (!retain) {await cache.delete(key);return;}
    const age=Math.floor((Math.max(state.nextRequestMs,state.validUntilMs)-checkedAt)/1000);
    if (age>0) await cache.put(key,Response.json(state,{headers:{"Cache-Control":"public, max-age="+Math.min(age,21600)}}));
  } catch { /* Fail-soft cache; global lease remains the authority. */ }
}

const controlTokens=headers=>(headers.get("cache-control")??"").toLowerCase().split(",")
  .map(token=>token.trim().split("=")[0].trim());

function freshUntil(headers,at) {
  const parse=s=>{
    const n=typeof s==="string" && s.length===29?Date.parse(s):NaN;
    return Number.isFinite(n) && new Date(n).toUTCString()===s?n:null;
  };
  const seconds=s=>typeof s==="string" && /^\d{1,9}$/.test(s)?Number(s):null;
  const age=seconds(headers.get("age"))??0;
  const cacheControl=headers.get("cache-control")??"";
  const maxAge=seconds(/(?:^|,)\s*max-age\s*=\s*(\d{1,9})\s*(?:,|$)/i.exec(cacheControl)?.[1]);
  const expires=parse(headers.get("expires"));
  const date=parse(headers.get("date"));
  const elapsed=Math.max(age*1000,date===null?0:at-date);
  const ageLimit=maxAge===null?null:at+maxAge*1000-elapsed;
  // Conservatively stop displaying at the earlier explicit boundary. Fetch pacing is separate.
  return Math.max(1,expires===null && ageLimit===null
    ? at+30*minute : Math.min(expires??Infinity,ageLimit??Infinity));
}

function activeHourWeather(data,checkedAt) {
  const list=data?.properties?.timeseries;
  // The provider's current one-hour interval is UTC aligned. Never treat longer forecast horizons
  // or another hour as stale-but-current weather even when the upstream representation revalidates.
  if (!Array.isArray(list) || list.length>200) return null;
  const start=Math.floor(checkedAt/(60*minute))*60*minute;
  const exact=list.filter(item=>typeof item?.time==="string" && hourPattern.test(item.time) &&
    Date.parse(item.time)===start);
  if (exact.length!==1) return null;
  const result=checkedWeather(normalizeMetWeather({properties:{timeseries:exact}},checkedAt));
  return result && Object.values(result).some(v=>v!==null)?{weather:result,validUntilMs:start+60*minute}:null;
}

function safeCacheOrigin(value){
  try{
    const url=new URL(value);
    if (url.protocol==="https:" && !url.username && !url.password &&
        url.pathname==="/" && !url.search && !url.hash) return url.origin;
  }catch{}
  return null;
}

/**
 * No default deployment. A live caller must explicitly supply a documented, tested,
 * shared aggregate coordinator implementing acquire(cellId, instant)->lease|null and
 * lease.finish({notBeforeMs, globalNotBeforeMs})->true. A Cache API is never a rate limiter.
 */
export function makeWeatherGateway({cache,gate,cacheOrigin,fetchMet,now=Date.now}={}) {
  const origin=safeCacheOrigin(cacheOrigin);
  const enabled=Boolean(origin && typeof fetchMet==="function" && typeof now==="function" &&
    ["match","put","delete"].every(m=>typeof cache?.[m]==="function") && typeof gate?.acquire==="function");
  return async request=>{
    const url=new URL(request.url);
    if (!enabled) return empty(503);
    if (url.origin!==origin || url.pathname!=="/v1/weather") return empty(404);
    if (request.method!=="POST") return empty(405,{Allow:"POST"});
    if (url.search || !/^application\/json(?:\s*;\s*charset=utf-8)?$/i.test(request.headers.get("content-type")??"")) return empty(400);
    let cell;
    try {
      const payload=await limitedText(request,maximumRequest);
      const data=JSON.parse(payload);
      cell=parseCanonicalCell(data?.cell);
      if (!cell || payload!==JSON.stringify({cell:cell.id})) return empty(400);
    } catch{return empty(400);}
    const started=now();
    if (!time(started)) return empty(503);
    const key=new Request(origin+"/__nora_internal_theme_weather_v1/"+cell.id);
    let previous;
    try{previous=await cachedState(cache,key);}catch{return empty();}
    if (previous?.nextRequestMs>started) return visible(previous,started);
    let lease;
    try{lease=await gate.acquire(cell.id,started);}catch{return visible(previous,started);}
    if (typeof lease?.finish!=="function") return visible(previous,started);

    let checkedAt=started, notBeforeMs=started+30*minute, globalNotBeforeMs=null, pending=null, retain=true, validated=false;
    const advanceClock=()=>{const t=now(); if(time(t)) checkedAt=Math.max(t,checkedAt);};
    try{
      const conditional=weatherRequest({...previous,retain:true},started).headers;
      const target=metBase+"?lat="+cell.latitude.toFixed(2)+"&lon="+cell.longitude.toFixed(2);
      const result=await fetchMet(target,{method:"GET",redirect:"error",credentials:"omit",
        headers:{Accept:"application/json","User-Agent":userAgent,...conditional},signal:AbortSignal.timeout(5000)});
      advanceClock();
      const headers=result.headers;
      const policy=weatherCachePolicy(Object.fromEntries(headers),checkedAt);
      notBeforeMs=policy.nextRequestMs;
      const tokens=controlTokens(headers);
      retain=policy.retain && !tokens.includes("private") && !tokens.includes("no-store");
      const revalidate=tokens.includes("no-cache") || (result.status===304 &&
        !headers.has("cache-control") && previous?.revalidate===true);
      const next=patch=>({v:1,weather:null,nextRequestMs:notBeforeMs,validUntilMs:0,httpFreshUntilMs:freshUntil(headers,checkedAt),
        lastModified:retain?policy.lastModified:null,revalidate,...patch});
      if (result.status===429 || result.status===503) {
        globalNotBeforeMs=weatherFailureRetry(headers.get("retry-after"),checkedAt);
        notBeforeMs=Math.max(notBeforeMs,globalNotBeforeMs);
      } else if (result.status===304 && Object.hasOwn(conditional,"If-Modified-Since") && previous?.weather) {
        pending=next({weather:previous.weather,validUntilMs:previous.validUntilMs,
          lastModified:retain?policy.lastModified??previous.lastModified:null});
        validated=true;
      } else if (result.status===200 && /^application\/json(?:;|$)/i.test(headers.get("content-type")??"")) {
        const payload=await limitedText(result,maximumBody);
        advanceClock();
        const data=payload?JSON.parse(payload):null;
        const snapshot=activeHourWeather(data,checkedAt);
        pending=next(snapshot??{});
        validated=true;
      }
    } catch {
      advanceClock();
      notBeforeMs=Math.max(notBeforeMs,checkedAt+30*minute);
    }
    // Settle the globally reserved provider attempt before exposing results.
    try{if (await lease.finish({notBeforeMs,globalNotBeforeMs})!==true) return empty();}
    catch{return empty();}
    if (!retain) await updateCache(cache,key,pending,checkedAt,false);
    else if (pending) await updateCache(cache,key,pending,checkedAt,true);
    if (pending) return visible(pending,checkedAt,validated);
    return retain?visible(previous,checkedAt):empty();
  };
}
