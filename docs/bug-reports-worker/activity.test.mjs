import test from "node:test";
import assert from "node:assert/strict";
import worker, { valid, validActivity } from "./receiver.mjs";

test("accepts only allowlisted, bounded diagnostic event codes", () => {
  const report = {
    schema: 1, batch: "a".repeat(32), app_version: "0.2.36",
    android_api: 35,
    events: {
      active_route_probe_failed: 1,
      underlying_network_lost: 2,
      auto_recovery_failed: 1
    }
  };
  assert.equal(valid(report), true);
  assert.equal(valid({ ...report, events: { raw_log: 1 } }), false);
  assert.equal(valid({ ...report, events: { active_route_probe_failed: 9 } }), false);
});

test("activity accepts only a same-day, fixed-shape payload", () => {
  const day = Math.floor(Date.now() / 86400000);
  const event = { schema: 1, day, nonce: "a".repeat(32) };
  assert.equal(validActivity(event, day), true);
  assert.equal(validActivity({ ...event, device: "not allowed" }, day), false);
  assert.equal(validActivity({ ...event, day: day - 1 }, day), false);
  assert.equal(validActivity({ ...event, nonce: event.nonce + "\n" }, day), false);
});
test("rejects malformed, stale, and unexpected activity without database access", async () => {
  const endpoint = "https://example.com/v1/daily-activity";
  for (const body of ["{", JSON.stringify({ schema: 1, day: 1, nonce: "a".repeat(32) })]) {
    const r = await worker.fetch(new Request(endpoint,{method:"POST",headers:{"Content-Type":"application/json"},body}), {});
    assert.equal(r.status, 400);
  }
  assert.equal((await worker.fetch(new Request(endpoint), {})).status, 405);
});
