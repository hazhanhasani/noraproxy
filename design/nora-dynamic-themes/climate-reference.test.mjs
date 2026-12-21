import assert from "node:assert/strict";
import { test } from "node:test";
import * as c from "./climate-reference.mjs";

const ny = { latitude:40.75, longitude:-74 };
const ms = Date.parse("2026-03-20T12:00:00Z");
test("coarse cell rounds without revealing precise coordinates", () => {
  assert.deepEqual(c.coarseWeatherCell(37.2794, 49.5832), {latitude:37.25, longitude:49.5});
  assert.deepEqual(c.coarseWeatherCell(-0.02, 179.99), {latitude:0, longitude:-180});
  assert.equal(c.coarseWeatherCell("37.2", 49.5), null);
  assert.equal(c.coarseWeatherCell(91, 20), null);
});
test("solar times in New York have plausible equinox sunrise and sunset", () => {
  const s = c.solarTimes("2026-03-20", "America/New_York", ny);
  assert.equal(s.mode,"normal");
  assert.ok(s.sunriseLocalMinute >= 410 && s.sunriseLocalMinute <= 435, JSON.stringify(s));
  assert.ok(s.sunsetLocalMinute >= 1130 && s.sunsetLocalMinute <= 1150, JSON.stringify(s));
  assert.ok(s.sunriseUtcMs < s.noonUtcMs && s.noonUtcMs < s.sunsetUtcMs);
});
test("DST changes displayed local wall time, not the astronomy instant", () => {
  const live = c.solarTimes("2026-03-08", "America/New_York", ny);
  const fixed = c.solarTimes("2026-03-08", "Etc/GMT+5", ny);
  assert.equal(live.sunriseUtcMs, fixed.sunriseUtcMs);
  assert.equal(live.sunriseLocalMinute - fixed.sunriseLocalMinute, 60);
});
test("Kiritimati local date can start on prior UTC day", () => {
  const s = c.solarTimes("2026-03-20", "Pacific/Kiritimati",{latitude:2,longitude:-157.5});
  assert.equal(s.mode,"normal");
  assert.equal(new Date(s.sunriseUtcMs).toISOString().slice(0,10),"2026-03-19");
  assert.ok(s.sunriseLocalMinute > 340 && s.sunriseLocalMinute < 440);
});
test("polar cases and bad/absent input return explicit fallback", () => {
  const tromso = {latitude:69.75,longitude:19};
  assert.equal(c.solarTimes("2026-06-21","Europe/Oslo",tromso).mode,"polar-day");
  assert.equal(c.solarTimes("2026-12-21","Europe/Oslo",tromso).mode,"polar-night");
  for (const [date,zone,position] of [
    ["2026-02-30","UTC",ny],["2026-03-20","not-a-zone",ny],["2026-03-20","UTC",null],
    ["2011-12-30","Pacific/Apia",{latitude:-13.75,longitude:-171.75}]
  ]) assert.equal(c.solarTimes(date,zone,position).mode,"clock-fallback");
});
test("solar daypart uses crossing intervals without midnight wrap errors", () => {
  const s = c.solarTimes("2026-03-20", "America/New_York", ny);
  assert.equal(c.solarDaypart(s.sunriseUtcMs - 5*60000,s),"dawn");
  assert.equal(c.solarDaypart(s.sunriseUtcMs + 5*60000,s),"sunrise");
  assert.equal(c.solarDaypart(s.sunsetUtcMs, s), "sunset");
  assert.equal(c.solarDaypart(0,{mode:"clock-fallback"}), null);
});
test("moon reference uses UTC and NASA epoch, not location or device timezone", () => {
  const start = Date.parse("2000-01-06T18:14:00Z");
  assert.equal(c.lunarPhase(start).phase,"new");
  assert.ok(c.lunarPhase(start).illuminated < 0.01);
  assert.equal(c.lunarPhase(Date.parse("2000-01-21T04:40:00Z")).phase,"full");
  assert.ok(c.lunarPhase(Date.parse("2000-01-21T04:40:00Z")).illuminated > 0.97);
  assert.equal(c.lunarPhase(NaN),null);
});
const f = (symbol, details={}) => ({properties:{timeseries:[{time:"2026-03-20T12:00:00Z", data:{
  instant:{details},next_1_hours:{summary:{symbol_code:symbol}}
}}]}});
test("MET symbol precedence and modifiers are independent", () => {
  assert.deepEqual(c.normalizeMetWeather(f("heavyrainshowersandthunder_night",{air_temperature:43,wind_speed:27}),ms),
    {condition:"thunder", precipitation:"heavy-rain", temperature:"very-hot", wind:"storm"});
  assert.deepEqual(c.normalizeMetWeather(f("heavysnow",{air_temperature:-24,wind_speed:21}),ms),
    {condition:"heavy-snow", precipitation:"heavy-snow",temperature:"very-cold",wind:"wind"});
});
test("unknown values do not invent weather, dust or blizzard", () => {
  assert.deepEqual(c.normalizeMetWeather(f("duststorm",{wind_speed:-20,air_temperature:400}),ms),
    {condition:null,precipitation:null,temperature:null,wind:null});
  assert.equal(c.normalizeMetWeather(f("fog"),ms+3600001),null);
  assert.equal(c.normalizeMetWeather({properties:{timeseries:new Array(201)}},ms),null);
  assert.equal(c.normalizeMetWeather(f("lightrainshowers_day"),ms).condition,"light-rain");
  assert.equal(c.normalizeMetWeather(f("rain"),ms).condition,"rain");
});
test("cache honors HTTP Expires and Last-Modified conditional validation", () => {
  const cache = c.weatherCachePolicy({expires:new Date(ms+7200000).toUTCString(),"last-modified":new Date(ms-123000).toUTCString()}, ms);
  assert.equal(cache.nextRequestMs,ms+7200000);
  assert.ok(cache.staleUntilMs >= cache.nextRequestMs);
  assert.deepEqual(c.weatherRequest(cache,ms+7199000),{fetch:false,headers:{}});
  assert.deepEqual(c.weatherRequest(cache,ms+7200000),{fetch:true,headers:{"If-Modified-Since":new Date(ms-123000).toUTCString()}});
});
test("no-store never retains validators, and 429/backoff prevents rapid retries", () => {
  const policy = c.weatherCachePolicy({"cache-control":"no-store","last-modified":new Date(ms-1000).toUTCString()},ms);
  assert.equal(policy.retain,false);
  assert.equal(policy.lastModified,null);
  assert.equal(c.weatherFailureRetry("3600",ms),ms+3600000);
  assert.equal(c.weatherFailureRetry(new Date(ms+2400000).toUTCString(),ms),ms+2400000);
  assert.equal(c.weatherFailureRetry("invalid",ms),ms+1800000);
});
