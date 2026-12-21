import {parseCanonicalCell} from "./gateway.mjs";

export const WEATHER_AUTHORITY_NAME="nora-theme-weather-authority-v1";
const MINUTE=60_000, DAY=1440*MINUTE, WINDOW=1000;
const ceiling=Object.freeze({rolling:6,daily:720,cells:512});
const uuid=/^[a-f0-9]{8}-[a-f0-9]{4}-4[a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12}$/;
const tokenString=t=>typeof t==="string" && t.length===36 && uuid.test(t);
const clockValue=n=>Number.isSafeInteger(n) && n>0 && n<=Number.MAX_SAFE_INTEGER-DAY;
const deadlineValue=n=>Number.isSafeInteger(n) && n>0;
const sqlSchema=[
  `CREATE TABLE IF NOT EXISTS weather_state(
    singleton INTEGER PRIMARY KEY CHECK(singleton=1), last_ms INTEGER NOT NULL,
    global_until INTEGER NOT NULL, utc_day INTEGER NOT NULL, started INTEGER NOT NULL
  ) STRICT`,
  `CREATE TABLE IF NOT EXISTS weather_slots(
    cell TEXT PRIMARY KEY NOT NULL, token TEXT, not_before INTEGER NOT NULL
  ) STRICT`,
  "CREATE UNIQUE INDEX IF NOT EXISTS weather_one_open ON weather_slots((1)) WHERE token IS NOT NULL",
  "CREATE INDEX IF NOT EXISTS weather_slots_expiry ON weather_slots(not_before) WHERE token IS NULL",
  `CREATE TABLE IF NOT EXISTS weather_recent(
    seq INTEGER PRIMARY KEY, started_at INTEGER NOT NULL
  ) STRICT`,
  "CREATE INDEX IF NOT EXISTS weather_recent_clock ON weather_recent(started_at)",
  "INSERT OR IGNORE INTO weather_state VALUES (1,0,0,-1,0)"
];
const plainRecord=e=>e && typeof e==="object" && (Object.getPrototypeOf(e)===Object.prototype || Object.getPrototypeOf(e)===null);
function bound(n,cap) {
  if (!Number.isSafeInteger(n) || n<1 || n>cap) throw new RangeError("Weather limits outside compiled bounds");
  return n;
}
function storageAvailable(storage) {
  return typeof storage?.sql?.exec==="function" && typeof storage?.transactionSync==="function";
}

export class WeatherAdmission {
  #storage; #now; #rolling; #daily; #cells;
  constructor(storage,options={}) {
    if (!storageAvailable(storage)) throw new TypeError("Authoritative SQLite storage required");
    this.#storage=storage;
    this.#now=options.now??Date.now;
    this.#rolling=bound(options.rollingLimit??ceiling.rolling,ceiling.rolling);
    this.#daily=bound(options.dailyLimit??ceiling.daily,ceiling.daily);
    this.#cells=bound(options.cellLimit??ceiling.cells,ceiling.cells);
    storage.transactionSync(()=>{for(const sql of sqlSchema) this.#sql(sql);});
  }
  #sql(q,...args) {return this.#storage.sql.exec(q,...args);}
  #one(q,...args) {return this.#sql(q,...args).toArray()[0];}
  #meta() {return this.#one("SELECT last_ms, global_until, utc_day, started FROM weather_state WHERE singleton=1");}
  #prune(now) {
    // All tables are already hard-bounded by admission, never by client-supplied data.
    this.#sql("DELETE FROM weather_recent WHERE started_at<=?",now-WINDOW);
    this.#sql("DELETE FROM weather_slots WHERE token IS NULL AND not_before<=?",now);
  }

  acquire(id) {
    if (!parseCanonicalCell(id)) return null;
    return this.#storage.transactionSync(()=>{
      const now=this.#now(), state=this.#meta();
      if (!clockValue(now) || !state || now<state.last_ms || now<state.global_until) return null;
      const date=Math.floor(now/DAY), started=date===state.utc_day?state.started:0;
      if (started>=this.#daily || this.#one("SELECT 1 AS busy FROM weather_slots WHERE token IS NOT NULL LIMIT 1")) return null;
      const prior=this.#one("SELECT not_before FROM weather_slots WHERE cell=?",id);
      if (prior?.not_before>now) return null;
      const rolling=this.#one("SELECT COUNT(*) AS n FROM weather_recent WHERE started_at>?",now-WINDOW).n;
      if (rolling>=this.#rolling) return null;
      this.#prune(now);
      if (this.#one("SELECT COUNT(*) AS n FROM weather_slots").n>=this.#cells) return null;
      const token=crypto.randomUUID();
      this.#sql("INSERT INTO weather_slots(cell,token,not_before) VALUES(?,?,0)",id,token);
      this.#sql("INSERT INTO weather_recent(started_at) VALUES(?)",now);
      this.#sql("UPDATE weather_state SET last_ms=?, utc_day=?, started=? WHERE singleton=1",now,date,started+1);
      return token;
    });
  }

  finish(id,token,settlement) {
    if (!parseCanonicalCell(id) || !tokenString(token) || !plainRecord(settlement) ||
        !deadlineValue(settlement.notBeforeMs) ||
        (settlement.globalNotBeforeMs!==null && !deadlineValue(settlement.globalNotBeforeMs))) return false;
    return this.#storage.transactionSync(()=>{
      const now=this.#now(), state=this.#meta();
      if (!clockValue(now) || !state || now<state.last_ms) return false;
      const prior=this.#one("SELECT token FROM weather_slots WHERE cell=?",id);
      if (prior?.token!==token) return false;
      const cellUntil=Math.max(now+30*MINUTE,settlement.notBeforeMs);
      const globalUntil=Math.max(state.global_until,settlement.globalNotBeforeMs??0);
      this.#sql("UPDATE weather_slots SET token=NULL, not_before=? WHERE cell=?",cellUntil,id);
      this.#sql("UPDATE weather_state SET last_ms=?, global_until=? WHERE singleton=1",now,globalUntil);
      return true;
    });
  }

  // Invoked on the named object's alarm, and opportunistically when scheduling it.
  // Never deletes an unsettled reservation. It would be unsafe to infer provider state.
  cleanupAndNextAlarm() {
    return this.#storage.transactionSync(()=>{
      const now=this.#now(), state=this.#meta();
      if (!clockValue(now) || !state) return null;
      if (now<state.last_ms) return state.last_ms+WINDOW;
      this.#prune(now);
      this.#sql("UPDATE weather_state SET last_ms=? WHERE singleton=1",now);
      const cell=this.#one("SELECT MIN(not_before) AS due FROM weather_slots WHERE token IS NULL").due;
      const rolling=this.#one("SELECT MIN(started_at) AS due FROM weather_recent").due;
      const due=Math.min(cell??Infinity,rolling===null?Infinity:rolling+WINDOW);
      return Number.isFinite(due)?due:null;
    });
  }
}

export function openWeatherAuthority(ctx) {
  if (ctx?.id?.name!==WEATHER_AUTHORITY_NAME || !storageAvailable(ctx.storage)) return null;
  return new WeatherAdmission(ctx.storage);
}

export function singletonWeatherGate(namespace) {
  return Object.freeze({async acquire(id,_callerTime){
    // The public-facing Worker's wall clock is not the rate authority.
    if (!parseCanonicalCell(id) || typeof namespace?.getByName!=="function") return null;
    try {
      const stub=namespace.getByName(WEATHER_AUTHORITY_NAME);
      const token=await stub.acquire(id);
      if (!tokenString(token)) return null;
      let used=false;
      return Object.freeze({async finish(settlement){
        if (used) return false;
        used=true;
        try{return await stub.finish(id,token,settlement)===true;} catch{return false;}
      }});
    } catch {return null;}
  }});
}

/** Mirror durable deadlines into one DO alarm. The wrapper serializes this with blockConcurrencyWhile. */
export async function maintainWeatherAlarm(authority,storage) {
  try {
    const alarm=authority?.cleanupAndNextAlarm()??null;
    const current=await storage.getAlarm();
    if (alarm===null) {
      if (current!==null) await storage.deleteAlarm();
    } else if (current!==alarm) {
      await storage.setAlarm(alarm);
    }
    return true;
  } catch {return false;}
}
