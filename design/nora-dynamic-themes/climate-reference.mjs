// Reference policy for Nora Dynamic Themes. Does not perform network I/O.
const minute = 60000;
const day = 1440 * minute;
const rad = Math.PI / 180;
const synodicDays = 29.530588;
const moonEpoch = Date.UTC(2000, 0, 6, 18, 14);
const moonPhases = ["new","waxing-crescent","first-quarter","waxing-gibbous","full","waning-gibbous","last-quarter","waning-crescent"];
const bounded = (n, low, high) => Number.isFinite(n) && n >= low && n <= high;
const zero = n => n === 0 ? 0 : n;

export function coarseWeatherCell(latitude, longitude) {
  if (!bounded(latitude,-90,90) || !bounded(longitude,-180,180)) return null;
  const y = zero(Math.round(latitude*4)/4);
  const x = zero(Math.round(longitude*4)/4);
  return {latitude:y, longitude:x === 180 ? -180 : x};
}

export function lunarPhase(utcMs) {
  // Visual phase only: mean synodic month does not model orbital perturbations.
  if (!bounded(utcMs,Date.UTC(1901,0,1),Date.UTC(2100,0,1)-1)) return null;
  const cycles = (utcMs-moonEpoch)/(day*synodicDays);
  const fraction = cycles-Math.floor(cycles);
  return {phase:moonPhases[Math.round(fraction*8)%8],
    illuminated:(1-Math.cos(2*Math.PI*fraction))/2, waxing:fraction<0.5};
}

function calendarParts(format,ms) {
  const p = Object.fromEntries(format.formatToParts(ms).map(o=>[o.type,o.value]));
  return {date:p.year+"-"+p.month+"-"+p.day, minute:Number(p.hour)*60+Number(p.minute)};
}

function solarForUtcDay(utcMidnight, pos) {
  const y = new Date(utcMidnight).getUTCFullYear();
  const start = Date.UTC(y,0,1);
  const days = (Date.UTC(y+1,0,1)-start)/day;
  const g = (2*Math.PI/days) * ((utcMidnight-start)/day);
  const e = 229.18*(0.000075+0.001868*Math.cos(g)-0.032077*Math.sin(g)-
    0.014615*Math.cos(2*g)-0.040849*Math.sin(2*g));
  const d = 0.006918-0.399912*Math.cos(g)+0.070257*Math.sin(g)-0.006758*Math.cos(2*g)+
    0.000907*Math.sin(2*g)-0.002697*Math.cos(3*g)+0.00148*Math.sin(3*g);
  const phi = pos.latitude*rad;
  const threshold = Math.cos(90.833*rad);
  const noonUtcMs = utcMidnight + Math.round(720-4*pos.longitude-e)*minute;
  const a = Math.sin(phi)*Math.sin(d), b = Math.cos(phi)*Math.cos(d);
  if (a-b > threshold) return {mode:"polar-day",noonUtcMs};
  if (a+b < threshold) return {mode:"polar-night",noonUtcMs};
  if (b < 1e-12) return {mode:"clock-fallback",noonUtcMs};
  const cosH = Math.max(-1,Math.min(1,(threshold-a)/b));
  const delta = Math.round((Math.acos(cosH)/rad)*4)*minute;
  return {mode:"normal",noonUtcMs,sunriseUtcMs:noonUtcMs-delta,sunsetUtcMs:noonUtcMs+delta};
}

export function solarTimes(civilDate,zone,position) {
  const fallback = {mode:"clock-fallback"};
  if (typeof civilDate!=="string" || !/^\d{4}-\d{2}-\d{2}$/.test(civilDate) ||
      typeof zone!=="string" || !bounded(position?.latitude,-90,90) ||
      !bounded(position?.longitude,-180,180)) return fallback;
  const y = Number(civilDate.slice(0,4));
  if (!bounded(y,1901,2099)) return fallback;
  const utcMidnight = Date.parse(civilDate+"T00:00:00Z");
  if (!Number.isFinite(utcMidnight) || new Date(utcMidnight).toISOString().slice(0,10)!==civilDate) return fallback;
  let format;
  try { format = new Intl.DateTimeFormat("en-CA",{ timeZone:zone, calendar:"gregory",
    numberingSystem:"latn", year:"numeric",month:"2-digit",day:"2-digit",
    hour:"2-digit",minute:"2-digit",hourCycle:"h23" }); }
  catch { return fallback; }
  const matches = [-2,-1,0,1,2].map(i=>solarForUtcDay(utcMidnight+i*day,position))
    .map(s=>({s,p:calendarParts(format,s.noonUtcMs)}))
    .filter(o=>o.p.date===civilDate)
    .sort((a,b)=>Math.abs(a.p.minute-720)-Math.abs(b.p.minute-720));
  if (!matches.length) return fallback;
  const {s,p} = matches[0];
  if (s.mode!=="normal") return s.mode==="clock-fallback"?fallback:{mode:s.mode};
  const rise = calendarParts(format,s.sunriseUtcMs), set = calendarParts(format,s.sunsetUtcMs);
  if (rise.date!==civilDate || set.date!==civilDate || s.sunriseUtcMs===s.sunsetUtcMs) return fallback;
  return {...s,sunriseLocalMinute:rise.minute,noonLocalMinute:p.minute,sunsetLocalMinute:set.minute};
}

export function solarDaypart(utcMs,times) {
  if (!Number.isFinite(utcMs) || times?.mode!=="normal") return null;
  const {sunriseUtcMs:r,noonUtcMs:n,sunsetUtcMs:s} = times;
  if (![r,n,s].every(Number.isFinite) || !(r<n && n<s)) return null;
  const riseLen = Math.min(60*minute,(n-r)/3);
  const setLen = Math.min(45*minute,(s-n)/3);
  const noonLen = Math.min(75*minute,(n-r)/4,(s-n)/4);
  if (utcMs<r-60*minute || utcMs>=s+180*minute) return "midnight";
  if (utcMs<r) return "dawn";
  if (utcMs<r+riseLen) return "sunrise";
  if (utcMs<n-noonLen) return "morning";
  if (utcMs<n+noonLen) return "noon";
  if (utcMs<s-setLen) return "afternoon";
  if (utcMs<s+30*minute) return "sunset";
  return "evening";
}

const sky = new Map([["clearsky","sunny"],["fair","partly-cloudy"],["partlycloudy","partly-cloudy"],
  ["cloudy","cloudy"],["fog","fog"]]);
const knownPrecip = /^(light|heavy)?(rain|snow|sleet)(showers)?(andthunder)?$/;
function weatherSymbol(value) {
  if (typeof value!=="string" || value.length>48) return {};
  const symbol = value.replace(/_(day|night|polartwilight)$/,"");
  if (sky.has(symbol)) return {condition:sky.get(symbol)};
  const m = knownPrecip.exec(symbol);
  if (!m) return {};
  const [,intensity,form,,thunder] = m;
  const precipitation = intensity==="heavy" ? "heavy-"+form :
    intensity==="light" ? "light-"+form : form;
  return {condition:thunder?"thunder":precipitation,precipitation};
}

function isoUtc(value) {
  if (typeof value!=="string" || !/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z$/.test(value)) return NaN;
  const t = Date.parse(value);
  return Number.isFinite(t) && new Date(t).toISOString().replace(".000Z","Z")===value ? t : NaN;
}

export function normalizeMetWeather(response,utcMs) {
  const series = response?.properties?.timeseries;
  if (!Number.isFinite(utcMs) || !Array.isArray(series) || series.length>200) return null;
  let selected, latest = -Infinity;
  for (const item of series) {
    const t = isoUtc(item?.time);
    if (t<=utcMs && t>latest) { latest=t; selected=item; }
  }
  // Only current hour data. Do not treat the rest of a multi-hour forecast as observation.
  if (!selected || utcMs-latest>=60*minute) return null;
  const details = selected.data?.instant?.details;
  const temperature = bounded(details?.air_temperature,-100,80)
    ? details.air_temperature>=40?"very-hot":details.air_temperature<=-20?"very-cold":null : null;
  // Theme thresholds; only sustained provider wind values, never inferred from gust alone.
  const wind = bounded(details?.wind_speed,0,150)
    ? details.wind_speed>=24.5?"storm":details.wind_speed>=14?"wind":null : null;
  const {condition=null,precipitation=null} = weatherSymbol(selected.data?.next_1_hours?.summary?.symbol_code);
  return {condition,precipitation,temperature,wind};
}

const httpDate = /^(?:Mon|Tue|Wed|Thu|Fri|Sat|Sun), \d{2} (?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec) \d{4} \d{2}:\d{2}:\d{2} GMT$/;
const parseHttpDate = x => typeof x==="string" && httpDate.test(x) &&
  Number.isFinite(Date.parse(x)) && new Date(Date.parse(x)).toUTCString()===x ? Date.parse(x) : NaN;

export function weatherCachePolicy(headers,utcMs) {
  if (!Number.isFinite(utcMs)) return null;
  const expires = parseHttpDate(headers?.expires);
  const cc = typeof headers?.["cache-control"]==="string"?headers["cache-control"]:"";
  const maxAge = /(?:^|,)\s*max-age=(\d{1,9})\s*(?:,|$)/i.exec(cc);
  const nextRequestMs = Math.max(utcMs+30*minute,Number.isFinite(expires)?expires:0,
    maxAge?utcMs+Number(maxAge[1])*1000:0);
  const retain = !/(?:^|,)\s*no-store\s*(?:,|$)/i.test(cc);
  const modified = headers?.["last-modified"];
  return {retain,nextRequestMs,
    lastModified:retain && parseHttpDate(modified)<=utcMs ? modified : null,
    staleUntilMs:retain ? Math.min(utcMs+6*60*minute,nextRequestMs+60*minute) : utcMs};
}

export function weatherRequest(cache,utcMs) {
  const fetch = Number.isFinite(utcMs) && !(cache?.nextRequestMs>utcMs);
  const modified=cache?.lastModified;
  return {fetch,headers:fetch && cache?.retain && parseHttpDate(modified)<=utcMs
    ? {"If-Modified-Since":modified} : {}};
}

export function weatherFailureRetry(retryAfter,utcMs) {
  if (!Number.isFinite(utcMs)) return null;
  const suggested=typeof retryAfter==="string" && /^\d{1,9}$/.test(retryAfter)
    ? utcMs+Number(retryAfter)*1000 : parseHttpDate(retryAfter);
  return Math.max(utcMs+30*minute,Number.isFinite(suggested)?suggested:0);
}
