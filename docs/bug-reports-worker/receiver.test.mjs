import test from "node:test";
import assert from "node:assert/strict";
import worker from "./receiver.mjs";

const REQUIRED = [
  "activity_quota", "activity_receipts", "activity_ingest", "activity_ingest_once",
  "report_batches", "report_daily", "report_quota", "report_ingest", "report_ingest_once"
];

function mockDb(names = REQUIRED) {
  return {
    prepare(sql) {
      let bound = [];
      return {
        bind(...values) { bound = values; return this; },
        async all() {
          assert.match(sql, /sqlite_master/);
          assert.deepEqual(bound, REQUIRED);
          return { results: names.map(name => ({ name })) };
        }
      };
    }
  };
}

test("health endpoint reports ready only when the complete D1 schema exists", async () => {
  const response = await worker.fetch(
    new Request("https://example.com/health"),
    { DB: mockDb() }
  );
  assert.equal(response.status, 200);
  assert.deepEqual(await response.json(), { status: "ok", service: "noraproxy-reports" });
  assert.equal(response.headers.get("cache-control"), "no-store");
});

test("health endpoint is read-only, supports HEAD, and rejects other methods", async () => {
  const head = await worker.fetch(
    new Request("https://example.com/health", { method: "HEAD" }),
    { DB: mockDb() }
  );
  assert.equal(head.status, 200);
  assert.equal(await head.text(), "");

  const post = await worker.fetch(
    new Request("https://example.com/health", { method: "POST" }),
    { DB: mockDb() }
  );
  assert.equal(post.status, 405);
  assert.equal(post.headers.get("allow"), "GET, HEAD");
  assert.equal((await worker.fetch(new Request("https://example.com/health?debug=1"), { DB: mockDb() })).status, 404);
});

test("health endpoint reports degraded when D1 is missing or schema is incomplete", async () => {
  const missing = await worker.fetch(new Request("https://example.com/health"), {});
  assert.equal(missing.status, 503);
  assert.deepEqual(await missing.json(), { status: "degraded", service: "noraproxy-reports" });

  const partial = await worker.fetch(
    new Request("https://example.com/health"),
    { DB: mockDb(REQUIRED.filter(name => name !== "report_ingest_once")) }
  );
  assert.equal(partial.status, 503);
});

test("five-minute scheduled heartbeat checks D1 without running retention writes", async () => {
  let batches = 0;
  const db = mockDb();
  db.batch = async () => { batches++; };
  await worker.scheduled({ cron: "*/5 * * * *" }, { DB: db });
  assert.equal(batches, 0);
});

test("daily scheduled run keeps retention cleanup enabled", async () => {
  let batches = 0;
  const db = mockDb();
  db.batch = async statements => { batches++; assert.equal(statements.length, 5); };
  await worker.scheduled({ cron: "17 3 * * *" }, { DB: db });
  assert.equal(batches, 1);
});
