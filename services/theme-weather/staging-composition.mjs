import {makeWeatherGateway,parseCanonicalCell} from "./gateway.mjs";
import {singletonWeatherGate} from "./coordinator.mjs";

const NO_STORE={"Cache-Control":"no-store","X-Content-Type-Options":"nosniff"};
const weatherFields={
  condition:new Set(["sunny","partly-cloudy","cloudy","fog","rain","light-rain","heavy-rain","snow",
    "light-snow","heavy-snow","sleet","light-sleet","heavy-sleet","thunder"]),
  precipitation:new Set(["rain","light-rain","heavy-rain","snow","light-snow","heavy-snow","sleet","light-sleet","heavy-sleet"]),
  temperature:new Set(["very-hot","very-cold"]),
  wind:new Set(["wind","storm"])
};
const maximumStateBytes=4096;
const maximumFreshSeconds=3600;
const time=n=>Number.isSafeInteger(n) && n>0;
const empty=status=>new Response(null,{status,headers:NO_STORE});
const cacheAvailable=cache=>["match","put","delete"].every(m=>typeof cache?.[m]==="function");
const emailValid=email=>typeof email==="string" && email.length<=254 && email.trim()===email &&
  /^[a-z\d._%+-]+@[a-z\d.-]+\.[a-z]{2,}$/i.test(email);
const audienceValid=aud=>typeof aud==="string" && aud.length===64 && /^[0-9a-f]{64}$/.test(aud);

function stageOrigin(v) {
  if(typeof v!=="string" || v.length>253) return null;
  try {
    const u=new URL(v);
    if(u.protocol==="https:" && v===u.origin && !u.port &&
       /^nora-theme-weather-staging\.(?:[a-z0-9-]+\.)+[a-z0-9-]{2,}$/.test(u.hostname)) return u.origin;
  } catch{}
  return null;
}

function cacheKeyAllowed(k,origin) {
  if (k?.method!=="GET") return false;
  try {
    const u=new URL(k.url), prefix="/__nora_internal_theme_weather_v1/";
    return u.origin===origin && !u.search && !u.hash && u.pathname.startsWith(prefix) &&
      Boolean(parseCanonicalCell(u.pathname.slice(prefix.length)));
  } catch {return false;}
}

async function bodyWithin(res,max) {
  const size=res.headers.get("content-length");
  if (size!==null && (!/^\d{1,9}$/.test(size) || Number(size)>max)) return null;
  const reader=res.body?.getReader();
  if (!reader) return null;
  const decoder=new TextDecoder("utf-8",{fatal:true,ignoreBOM:true});
  let done=false,count=0,text="";
  try {
    for(;;) {
      const chunk=await reader.read();
      if (chunk.done) {done=true;return text+decoder.decode();}
      count+=chunk.value.byteLength;
      if(count>max) return null;
      text+=decoder.decode(chunk.value,{stream:true});
    }
  } finally {
    if(!done) void reader.cancel().catch(()=>{});
    reader.releaseLock();
  }
}

function validator(v) {
  if(v===null) return true;
  if(typeof v!=="string" || v.length!==29) return false;
  const t=Date.parse(v);
  return Number.isFinite(t) && new Date(t).toUTCString()===v;
}

async function readFreshState(response,now) {
  try {
    if(response?.status!==200 || !time(now)) return null;
    const cacheControl=response.headers.get("cache-control")??"";
    const policy=/^public, max-age=(\d{1,5})$/.exec(cacheControl);
    if(!policy) return null;
    const st=JSON.parse(await bodyWithin(response,maximumStateBytes));
    if(st?.v!==1 || Object.keys(st).length!==7 || !st.weather ||
       !time(st.nextRequestMs) || !time(st.validUntilMs) || !time(st.httpFreshUntilMs) ||
       !validator(st.lastModified) || typeof st.revalidate!=="boolean" ||
       Object.keys(st.weather).length!==4) return null;
    const weather={};
    for(const [key,allowed] of Object.entries(weatherFields)) {
      const value=st.weather[key];
      if(value!==null && !allowed.has(value)) return null;
      weather[key]=value;
    }
    if(Object.values(weather).every(v=>v===null)) return null;
    const seconds=Math.min(maximumFreshSeconds,Number(policy[1]),Math.floor((Math.min(st.validUntilMs,st.httpFreshUntilMs)-now)/1000));
    if(seconds<1) return null;
    return {state:{v:1,weather,nextRequestMs:st.nextRequestMs,validUntilMs:st.validUntilMs,httpFreshUntilMs:st.httpFreshUntilMs,
        lastModified:st.lastModified,revalidate:st.revalidate},seconds};
  } catch {return null;}
}

export function makeFreshCoarseCache(cache,origin,now=Date.now) {
  return Object.freeze({
    async match(key){
      if(!cacheKeyAllowed(key,origin)) return undefined;
      const old=await cache.match(key);
      if(!old) return undefined;
      const row=await readFreshState(old,now());
      if(!row) {await cache.delete(key);return undefined;}
      return Response.json(row.state,{headers:{"Cache-Control":"public, max-age="+row.seconds}});
    },
    async put(key,value){
      if(!cacheKeyAllowed(key,origin)) return;
      const row=await readFreshState(value,now());
      if(!row) {await cache.delete(key);return;}
      await cache.put(key,Response.json(row.state,{headers:{"Cache-Control":"public, max-age="+row.seconds}}));
    },
    async delete(key){if(cacheKeyAllowed(key,origin)) await cache.delete(key);}
  });
}

async function ownerVerified(access,audience,owner) {
  if(access?.aud!==audience || typeof access.getIdentity!=="function") return false;
  try{
    const identity=await access.getIdentity();
    return emailValid(identity?.email) && identity.email.toLowerCase()===owner.toLowerCase();
  } catch {return false;}
}

/** Build only the private staging request path. Missing opt-ins, budget/identity, or bindings deny before egress. */
export function makeStagingWeatherWorker({cache,fetchMet,now=Date.now}={}) {
  return async (request,env,ctx)=>{
    if (env?.NORA_WEATHER_MODE!=="staging-enabled" || env.NORA_WEATHER_PLAN!=="workers-free" ||
        env.NORA_WEATHER_STAGING_SAFETY!=="verified-singleton-budget-v1" ||
        !cacheAvailable(cache) || typeof fetchMet!=="function" || typeof now!=="function" ||
        !audienceValid(env.NORA_WEATHER_ACCESS_AUDIENCE) || !emailValid(env.NORA_WEATHER_STAGING_OWNER) ||
        typeof env.NORA_THEME_WEATHER_AUTHORITY?.getByName!=="function") return empty(503);
    const origin=stageOrigin(env.NORA_WEATHER_ORIGIN);
    if(!origin) return empty(503);
    const requested=new URL(request.url);
    if(requested.origin!==origin || requested.pathname!=="/v1/weather") return empty(404);
    // Only the Cloudflare-injected trusted context can authenticate the private stage, never headers.
    if(!await ownerVerified(ctx?.access,env.NORA_WEATHER_ACCESS_AUDIENCE,env.NORA_WEATHER_STAGING_OWNER)) return empty(403);
    const handle=makeWeatherGateway({cacheOrigin:origin,cache:makeFreshCoarseCache(cache,origin,now),
      gate:singletonWeatherGate(env.NORA_THEME_WEATHER_AUTHORITY),fetchMet,now});
    const result=await handle(request);
    if(result.status!==200) return result;
    const headers=new Headers(result.headers);
    headers.set("X-Nora-Weather-Attribution","MET Norway (CC BY 4.0)");
    headers.set("Link",'<https://creativecommons.org/licenses/by/4.0/>; rel="license"');
    return new Response(result.body,{status:result.status,headers});
  };
}
