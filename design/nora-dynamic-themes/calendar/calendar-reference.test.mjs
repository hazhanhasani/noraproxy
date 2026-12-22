import assert from "node:assert/strict";
import test from "node:test";
import {readFileSync} from "node:fs";
import {resolveCalendar,validateSeed,validateOverrides} from "./calendar-reference.mjs";

const seed=JSON.parse(readFileSync(new URL("./calendar-seed.json",import.meta.url),"utf8"));
const at=(stamp,zone="UTC",geo=null,overrides=[]) =>
  resolveCalendar(seed,{t:Date.parse(stamp),zone,geo,overrides});
const idOf=r=>r?.id??null;
const us={country:"US"};
const iq={country:"IQ",region:"kurdistan-region"};
const ir={country:"IR"};
// Synthetic intervals exercise the resolver only. This URL/date combination is not published.
const mock=(id="ramadan",scope=ir,startUtc="2040-04-22T10:00:00Z",endUtc="2040-04-22T15:00:00Z") =>
  ({id,scope,startUtc,endUtc,sourceUrl:"https://example.com/fixture",sourceStatus:"local-announcement"});

test("seed excludes native defaults; tentative Hijri records never activate without local input",()=>{
  const map=validateSeed(seed);
  assert.equal(map.size,17);
  for (const id of seed.reservedNativeIds) assert.equal(map.has(id),false);
  for (const id of ["ramadan","eid-al-fitr","eid-al-adha","eid-al-ghadir","ashura-remembrance"])
    assert.equal(map.get(id).rule.kind,"managed-hijri");
  assert.equal(idOf(at("2040-02-10T13:00:00Z","Asia/Tehran",ir)),null);
  assert.equal(idOf(at("2040-10-13T13:00:00Z","Asia/Tehran",ir)),null);
});

test("device civil zone and exact midnight, no geographic inference",()=>{
  assert.equal(idOf(at("2040-04-21T10:00:00Z","Pacific/Kiritimati")),"earth-day");
  assert.equal(idOf(at("2040-04-21T09:59:59Z","Pacific/Kiritimati")),null);
  assert.equal(idOf(at("2040-04-22T10:00:00Z","Pacific/Kiritimati")),null);
  assert.equal(idOf(at("2040-04-22T12:00:00Z","invalid/zone")),null);
  assert.equal(idOf(at("2040-12-25T05:00:00Z","America/New_York",us)),"christmas-day");
  assert.equal(idOf(at("2040-12-25T04:59:59Z","America/New_York",us)),null);
  assert.equal(idOf(at("2040-12-25T10:00:00Z","America/New_York")),null);
});

test("recognizes 13 Farvardin through explicit Persian calendar and limits region scope",()=>{
  assert.equal(idOf(at("2026-04-02T12:00:00Z","Asia/Tehran",ir)),"sizdah-bedar");
  assert.equal(idOf(at("2026-04-02T12:00:00Z","Asia/Tehran",{country:"TJ"})),null);
  assert.equal(idOf(at("2026-03-21T06:00:00Z","Asia/Baghdad",iq)),"kurdish-newroz");
  assert.equal(idOf(at("2026-03-21T06:00:00Z","Asia/Baghdad",{country:"IQ"})),null);
  assert.equal(idOf(at("2026-03-21T06:00:00Z","Asia/Baghdad")),null);
  assert.equal(idOf(at("2026-01-30T06:00:00Z","Asia/Dushanbe",{country:"TJ"})),"sadeh");
});

test("editorial evening activation uses local wall time and never spills into next day",()=>{
  assert.equal(idOf(at("2040-10-31T21:59:59Z","America/New_York",us)),null);
  assert.equal(idOf(at("2040-10-31T22:00:00Z","America/New_York",us)),"halloween");
  assert.equal(idOf(at("2040-11-01T04:00:00Z","America/New_York",us)),null);
});

test("exact managed UTC interval wins calendar overlay only in matching region, keeps quiet motion",()=>{
  const rules=[mock("eid-al-fitr"),mock("ashura-remembrance")];
  assert.equal(idOf(at("2040-04-22T09:59:59Z","Asia/Tehran",ir,rules)),"earth-day");
  const out=at("2040-04-22T10:00:00Z","Asia/Tehran",ir,rules);
  assert.equal(idOf(out),"ashura-remembrance");
  assert.equal(out.motion,"static");
  assert.equal(out.basis,"local-announcement");
  assert.equal(idOf(at("2040-04-22T15:00:00Z","Asia/Tehran",ir,rules)),"earth-day");
  assert.equal(idOf(at("2040-04-22T11:00:00Z","Asia/Baghdad",iq,rules)),"earth-day");
  assert.equal(idOf(at("2040-04-22T11:00:00Z","Asia/Tehran",null,rules)),"earth-day");
});

test("ties use priority, then scope specificity, then ordinal event ID",()=>{
  const t="2040-04-22T12:00:00Z";
  const cases=[mock("eid-al-fitr"),mock("eid-al-adha")];
  const irRegion={country:"IR",region:"kurdistan"};
  assert.equal(idOf(at(t,"Asia/Tehran",ir,cases)),"eid-al-adha");
  assert.equal(idOf(at(t,"Asia/Tehran",irRegion,[...cases,mock("eid-al-fitr",irRegion)])),"eid-al-fitr");
  assert.equal(idOf(at(t,"Asia/Tehran",ir,cases.reverse())),"eid-al-adha");
});

test("override validation rejects unscoped faith, untrusted-looking evidence, bad dates and overlap",()=>{
  const res=rules=>validateOverrides(validateSeed(seed),rules);
  assert.throws(()=>res([mock("ramadan",null)]),/scope/);
  assert.throws(()=>res([mock("mehregan",us)]),/scope/);
  assert.throws(()=>res([mock("earth-day")]),/provenance/);
  assert.throws(()=>res([{...mock(),sourceUrl:"https://cred@example.com"}]),/provenance/);
  assert.throws(()=>res([mock("ramadan",ir,"2040-02-30T00:00:00Z")]),/window/);
  assert.throws(()=>res([mock("ramadan",ir,"2040-04-22T10:00:00+00:00")]),/window/);
  assert.throws(()=>res([mock("ramadan",ir,"2040-04-22T10:00:00Z","2040-08-01T00:00:00Z")]),/window/);
  assert.throws(()=>res([mock(),mock()]),/overlapping/);
  assert.doesNotThrow(()=>res([mock(),mock("ramadan",ir,"2040-04-22T15:00:00Z","2040-04-22T16:00:00Z")]));
});

test("seed rejects native duplicate IDs, recurrence with missing evidence, and animated mourning",()=>{
  const changed=structuredClone(seed);
  changed.events[0].id="nowruz";
  assert.throws(()=>validateSeed(changed),/invalid event/);
  const noEvidence=structuredClone(seed);
  noEvidence.events[0].sourceRefs=[];
  assert.throws(()=>validateSeed(noEvidence),/provenance/);
  const motion=structuredClone(seed);
  motion.events.find(e=>e.id==="ashura-remembrance").motion="gentle";
  assert.throws(()=>validateSeed(motion),/unsafe motion/);
});
