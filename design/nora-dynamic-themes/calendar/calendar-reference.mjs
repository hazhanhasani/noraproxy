// Nora Calendar v1 reference only. No I/O, location lookup, deployment, or native wiring.
const DAY = 86400000;
const ISO = /^\d{4}-\d\d-\d\dT\d\d:\d\d:\d\dZ$/;
const SLUG = /^[a-z0-9]+(?:-[a-z0-9]+)*$/;
const COUNTRY = /^[A-Z]{2}$/;
const PRIORITY = n => Number.isInteger(n) && n >= 1 && n <= 100;
const PALETTES = new Set(["earth","spring","summer","autumn","winter","warm","rose","quiet","mourning","nora"]);
const RESERVED = ["yalda","nowruz","gregorian-new-year"];
const isRecord = x => x !== null && typeof x === "object" && !Array.isArray(x);
const has = (o,k) => Object.hasOwn(o,k);
const exact = (o,keys) => isRecord(o) && Object.keys(o).length === keys.length && keys.every(k=>has(o,k));
const require = (x,m) => { if (!x) throw new TypeError(m); };
const normalize = v => typeof v === "string" && v.length <= 48 && SLUG.test(v);
const managed = kind => kind === "managed" || kind === "managed-hijri";
const positiveInt = (n,max) => Number.isInteger(n) && n >= 1 && n <= max;
const compare = (a,b) => a === b ? 0 : a < b ? -1 : 1;

function evidence(value) {
  if (typeof value !== "string" || value.length > 240) return false;
  try {
    const u = new URL(value);
    return u.protocol === "https:" && !u.username && !u.password && !!u.hostname;
  } catch { return false; }
}

// ISO-3166 alpha-2 shape, then product-owned coarse region/city slugs.
// Geographic context is provided by the caller; never inferred from language, GPS or IP here.
function scopeOk(v) {
  return isRecord(v) && has(v,"country") && COUNTRY.test(v.country) &&
    typeof v.country === "string" &&
    Object.keys(v).every(k=>k==="country" || k==="region" || k==="city") &&
    (!has(v,"region") || normalize(v.region)) &&
    (!has(v,"city") || (has(v,"region") && normalize(v.city)));
}
function matching(scope, geo) {
  return scope === null || (geo !== null && Object.entries(scope).every(([k,v])=>geo[k]===v));
}
function specificity(scope) { return scope === null ? 0 : Object.keys(scope).length; }

function validateRule(rule) {
  require(isRecord(rule),"invalid rule");
  const {kind,month,day,startMinute,endMinute} = rule;
  if (managed(kind)) {
    require(exact(rule,["kind"]),"managed recurrence is not allowed");
    return;
  }
  let maxDay;
  if (kind === "gregorian")
    maxDay = [31,29,31,30,31,30,31,31,30,31,30,31][month-1];
  if (kind === "persian")
    maxDay = month <= 6 ? 31 : 30;
  require((kind==="gregorian" || kind==="persian") &&
    exact(rule,["kind","month","day","startMinute","endMinute"]) &&
    positiveInt(month,12) && positiveInt(day,maxDay) &&
    Number.isInteger(startMinute) && startMinute >= 0 &&
    Number.isInteger(endMinute) && endMinute > startMinute && endMinute <= 1440,
    "invalid civil window");
}

export function validateSeed(seed) {
  require(exact(seed,["policyVersion","reservedNativeIds","sources","events"]) &&
    seed.policyVersion===1 && Array.isArray(seed.reservedNativeIds) &&
    seed.reservedNativeIds.join(",")===RESERVED.join(",") &&
    isRecord(seed.sources) && Array.isArray(seed.events) && seed.events.length<=64,"invalid calendar seed");
  for (const [id,url] of Object.entries(seed.sources))
    require(normalize(id) && evidence(url),"invalid source");
  const map = new Map();
  for (const ev of seed.events) {
    require(exact(ev,["id","label","priority","palette","motion","scope","rule","sourceRefs"]) &&
      normalize(ev.id) && !RESERVED.includes(ev.id) && !map.has(ev.id) &&
      exact(ev.label,["fa","en"]) && Object.values(ev.label).every(s=>typeof s==="string" && s.length>0 && s.length<=80) &&
      PRIORITY(ev.priority) && PALETTES.has(ev.palette) && ["static","gentle"].includes(ev.motion) &&
      Array.isArray(ev.scope) && ev.scope.length<=12 && ev.scope.every(scopeOk) &&
      Array.isArray(ev.sourceRefs) && ev.sourceRefs.every(k=>has(seed.sources,k)),"invalid event");
    validateRule(ev.rule);
    require((managed(ev.rule.kind) || ev.sourceRefs.length>0) &&
      (!(ev.rule.kind==="managed-hijri" || ["quiet","mourning"].includes(ev.palette)) || ev.motion==="static"),
      "missing date provenance or unsafe motion");
    map.set(ev.id,ev);
  }
  return map;
}

function milliseconds(value) {
  if (typeof value!=="string" || !ISO.test(value)) return NaN;
  const t=Date.parse(value);
  return Number.isFinite(t) && new Date(t).toISOString().replace(".000Z","Z")===value ? t : NaN;
}

export function validateOverrides(eventMap, overrides) {
  require(Array.isArray(overrides) && overrides.length<=96,"invalid overrides");
  const index = new Map();
  return overrides.map(o=>{
    require(exact(o,["id","scope","startUtc","endUtc","sourceUrl","sourceStatus"]),"invalid override");
    const ev=eventMap.get(o.id);
    require(ev && managed(ev.rule.kind) && evidence(o.sourceUrl) &&
      ["published-local-schedule","local-announcement","editorial-brand"].includes(o.sourceStatus),
      "missing provenance");
    // Religious/local themes cannot broadcast globally or declare a faith for a user.
    const brand=ev.id==="nora-brand-occasion";
    require((o.sourceStatus==="editorial-brand")===brand &&
      ((o.scope===null && brand) || scopeOk(o.scope)) &&
      (!ev.scope.length || ev.scope.some(parent=>matching(parent,o.scope))),"invalid override scope");
    const start=milliseconds(o.startUtc), end=milliseconds(o.endUtc);
    require(Number.isFinite(start) && Number.isFinite(end) &&
      start>=Date.UTC(1901,0,1) && end<Date.UTC(2100,0,1) &&
      end>start && end-start<=45*DAY,"invalid override window");
    const k=[o.id,o.scope?.country,o.scope?.region,o.scope?.city].join("|");
    if (!index.has(k)) index.set(k,[]);
    require(!index.get(k).some(s=>s.start<end && start<s.end),"overlapping override windows");
    index.get(k).push({start,end});
    return {ev,scope:o.scope,start,end,sourceStatus:o.sourceStatus};
  });
}

function localParts(time,zone,calendar) {
  const fmt = new Intl.DateTimeFormat("en-US",{
    timeZone:zone,calendar,numberingSystem:"latn",month:"numeric",day:"numeric",hour:"numeric",minute:"numeric",hourCycle:"h23"
  });
  if (fmt.resolvedOptions().calendar !== calendar) return null;
  return Object.fromEntries(fmt.formatToParts(time).map(p=>[p.type,Number(p.value)]));
}

// t is the current UTC instant, zone its current IANA civil zone.
// An unknown/unsupported civil zone disables local recurrence rather than guessing UTC.
export function resolveCalendar(seed,{t,zone,geo=null,overrides=[]}) {
  require(typeof t==="number" && Number.isFinite(t) && t>=Date.UTC(1901,0,1) && t<Date.UTC(2100,0,1),
    "invalid instant");
  require(geo===null || scopeOk(geo),"invalid coarse geographic context");
  const eventMap=validateSeed(seed);
  const approved=validateOverrides(eventMap,overrides);
  const candidates=[];
  let gregorian=null, persian=null;
  if (typeof zone==="string" && zone.length<=80 && zone.length>0) {
    try { gregorian=localParts(t,zone,"gregory"); } catch(e) { if (!(e instanceof RangeError)) throw e; }
    try { persian=localParts(t,zone,"persian"); } catch(e) { if (!(e instanceof RangeError)) throw e; }
  }
  for (const ev of eventMap.values()) {
    const {kind,month,day,startMinute,endMinute}=ev.rule;
    if (managed(kind)) continue;
    const parts=kind==="persian" ? persian : gregorian;
    if (parts===null || parts.month!==month || parts.day!==day ||
        parts.hour*60+parts.minute<startMinute || parts.hour*60+parts.minute>=endMinute) continue;
    const eligible=ev.scope.length ? ev.scope.filter(s=>matching(s,geo)) : [null];
    if (eligible.length)
      candidates.push({id:ev.id,priority:ev.priority,palette:ev.palette,motion:ev.motion,
        specificity:Math.max(...eligible.map(specificity)),basis:"civil-date"});
  }
  for (const {ev,scope,start,end,sourceStatus} of approved)
    if (t>=start && t<end && matching(scope,geo))
      candidates.push({id:ev.id,priority:ev.priority,palette:ev.palette,motion:ev.motion,
        specificity:specificity(scope),basis:sourceStatus});
  candidates.sort((a,b)=>b.priority-a.priority || b.specificity-a.specificity || compare(a.id,b.id));
  return candidates[0] ?? null;
}
