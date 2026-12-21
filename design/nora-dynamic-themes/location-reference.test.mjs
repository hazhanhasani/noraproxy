import assert from "node:assert/strict";
import { test } from "node:test";
import * as l from "./location-reference.mjs";

const fixture = (latitude,longitude,accuracyMeters=1500) => ({latitude,longitude,accuracyMeters});
const cases = [
  ["sanandaj","kurdistan",35.31,47], ["rasht","gilan",37.28,49.59],
  ["tehran","tehran",35.69,51.42], ["isfahan","isfahan",32.65,51.68],
  ["shiraz","fars",29.61,52.53], ["tabriz","east-azerbaijan",38.08,46.29]
];
const none = {scope:"none",country:null,region:null,city:null,sceneId:"nora",hemisphere:null};
for (const [city,region,y,x] of cases) {
  test("bundled scene center: " + city, () => {
    assert.deepEqual(l.resolveRegionalTheme(fixture(y,x)),{scope:"city",country:"IR",region,city,sceneId:city,hemisphere:"north"});
  });
}

test("regional design fallback only uses same-fix trusted country+region context", () => {
  assert.deepEqual(l.resolveRegionalTheme(fixture(37.50,49.20),{country:"IR",region:"gilan"}),
    {scope:"region",country:"IR",region:"gilan",city:null,sceneId:"caspian",hemisphere:"north"});
  assert.equal(l.resolveRegionalTheme(fixture(27.51,55.30),{country:"IR",region:"hormozgan"}).sceneId,"gulf");
  assert.equal(l.resolveRegionalTheme(fixture(32.32,55.21),{country:"IR",region:"yazd"}).sceneId,"desert");
  assert.deepEqual(l.resolveRegionalTheme(fixture(37.50,49.20)),{...none,hemisphere:"north"});
  assert.equal(l.resolveRegionalTheme(fixture(37.50,49.20),{region:"gilan"}).sceneId,"nora");
});

test("country-only fallback is generic and can drive country-targeted occasions", () => {
  const a = l.resolveRegionalTheme(fixture(-38,145),{country:"AU"});
  assert.deepEqual(a,{scope:"country",country:"AU",region:null,city:null,sceneId:"nora",hemisphere:"south"});
  assert.equal(l.matchesRegionalTarget(a,{country:"AU"}),true);
  assert.equal(l.matchesRegionalTarget(a,{country:"AU",region:"victoria"}),false);
  assert.equal(l.matchesRegionalTarget(a,{country:"IR"}),false);
});

test("distant locations and uncertain or border-like fixes never pick the nearest named city", () => {
  assert.equal(l.resolveRegionalTheme(fixture(35.31,47,8500)).city,null);
  assert.equal(l.resolveRegionalTheme(fixture(37.35,49.59,3500),{country:"IR",region:"gilan"}).sceneId,"caspian");
  assert.equal(l.resolveRegionalTheme(fixture(37.39,49.68)).city,null);
  assert.equal(l.resolveRegionalTheme(fixture(35.69,51.42),{country:"AF"}).city,null);
  assert.equal(l.resolveRegionalTheme(fixture(35.69,51.42),{country:"IR",region:"alborz"}).city,null);
});

test("missing, invalid or revoked fix clears the region including cached context", () => {
  for (const p of [null, {},fixture("35.31",47),fixture(91,47),fixture(35,180.1),fixture(35,47,0),
    fixture(35,47,-1),fixture(35,47,Infinity),fixture(35,47,50001)]) {
    assert.deepEqual(l.resolveRegionalTheme(p,{country:"IR",region:"kurdistan"}),none);
  }
});

test("equator uncertainty prevents unsupported hemisphere inference and result contains no coordinates", () => {
  const e = l.resolveRegionalTheme(fixture(-0.005,179.996,2500),{country:"KI"});
  assert.equal(e.hemisphere,null);
  assert.equal(e.city,null);
  assert.deepEqual(Object.keys(e).sort(), Object.keys(none).sort());
  assert.equal(l.resolveRegionalTheme(fixture(-0.2,-180.0)).hemisphere,"south");
});

test("region rules use normalized supported hierarchy; unknown or inherited rule input fails safely", () => {
  const a = l.resolveRegionalTheme(fixture(35.31,47));
  assert.equal(l.matchesRegionalTarget(a,{}),true);
  assert.equal(l.matchesRegionalTarget(none,{}),true);
  assert.equal(l.matchesRegionalTarget(a,{country:"IR",region:"kurdistan",city:"sanandaj"}),true);
  assert.equal(l.matchesRegionalTarget(a,{country:"IR",city:"sanandaj"}),true);
  assert.equal(l.matchesRegionalTarget(a,{country:"IR",region:"fars",city:"sanandaj"}),false);
  assert.equal(l.matchesRegionalTarget(a,{city:"sanandaj"}),false);
  assert.equal(l.matchesRegionalTarget(a,{country:"IR",city:null}),false);
  assert.equal(l.matchesRegionalTarget(a,{country:"ir",city:"sanandaj"}),false);
  assert.equal(l.matchesRegionalTarget(none,{country:"IR"}),false);
  assert.equal(l.matchesRegionalTarget(a,Object.create({country:"AF"})),false);
});
