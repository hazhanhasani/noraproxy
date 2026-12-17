import test from "node:test";
import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { writeFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { filters, renderDashboard } from "./dashboard.mjs";

const now = Date.parse("2026-12-16T08:30:00Z");
const url = query => new URL("https://panel.example.org/?" + query);
const data = [
  ["2026-12-16", "0.2.44", 34, "process_crash", 4],
  ["2026-12-14", "0.2.44", 34, "process_crash", 5],
  ["2026-12-15", "0.2.43", 34, "invalid_configuration", 3],
  ["2026-12-14", "0.2.44", 29, "preparation_failed", 1],
  ["2026-12-13", "0.2.43", 29, "underlying_network_lost", 3],
  ["2026-12-11", "0.2.43", 30, "invalid_configuration", 6],
  ["2026-12-10", "0.2.43", 33, "auto_recovery_failed", 2],
  ["2026-12-09", "0.2.42", 33, "process_anr", 9],
  ["2026-11-16", "0.2.41", 34, "process_crash", 300],
  ["2026-12-17", "0.2.45", 34, "process_crash", 200]
];

// Execute actual dashboard SELECTs against a disposable SQLite instance, never production D1.
function fixture(rows = data, receipts = 58) {
  return {
    prepare(sql) {
      assert.match(sql, /^SELECT /);
      assert.doesNotMatch(sql, /nonce|report_batches|\bip\b|SELECT \*/i);
      return {
        bind(...args) {
          return { sql, args, async first() {
            assert.match(sql, /COUNT\(\*\).*activity_receipts WHERE day = \?/);
            assert.deepEqual(args, [Math.floor(now / 86400000)]);
            if (receipts === null) throw new Error("unavailable");
            return { n: receipts };
          } };
        }
      };
    },
    batch(queries) {
      const result = execFileSync("python3", ["-c", [
        "import json, sqlite3, sys",
        "db=sqlite3.connect(':memory:')",
        "db.row_factory=sqlite3.Row",
        "db.executescript(open('schema.sql').read())",
        "data=json.load(sys.stdin)",
        "db.executemany('INSERT INTO report_daily VALUES (?,?,?,?,?)',data['rows'])",
        "print(json.dumps([{'results':[dict(r) for r in db.execute(q['sql'],q['args'])]} for q in data['queries']]))"
      ].join("\n")], {
        input: JSON.stringify({ rows, queries }),
        cwd: fileURLToPath(new URL(".", import.meta.url))
      });
      return JSON.parse(result);
    }
  };
}

test("filters accept only supported keys and values", () => {
  assert.deepEqual(filters(url("days=200&api=2&version=abc&code=constructor").searchParams),
    { days: 7, api: "", code: "", version: "", platform: "android" });
  assert.equal(filters(url("api=29&days=14&version=0.2.44-dev").searchParams).version, "0.2.44-dev");
});

test("UTC range, gaps, newest date, aggregate shares and independent receipts", async () => {
  const html = await renderDashboard(url(""), fixture(), now);
  assert.match(html, /کل رخدادها<\/div><strong>۲۴</);
  assert.match(html, /رسیدهای امروز<\/div><strong>۵۸</);
  assert.match(html, /۳۷٫۵٪/);
  assert.match(html, /2026-12-12<\/td><td>۰/);
  assert.doesNotMatch(html, /<script|receipt_id|2026-12-09|2026-12-17|0\.2\.41/);
  assert.equal(html.match(/class="bin"/g).length, 7);
  if (process.env.NORA_PANEL_PREVIEW) writeFileSync(process.env.NORA_PANEL_PREVIEW, html);
});

test("combined filters, empty results and failed daily count", async () => {
  const query = "version=0.2.44&api=34&code=process_crash&days=1";
  const html = await renderDashboard(url(query), fixture(data, null), now);
  assert.match(html, /کل رخدادها<\/div><strong>۴</);
  assert.match(html, /رسیدهای امروز<\/div><strong>نامشخص</);
  assert.match(html, /value="34" selected/);
  assert.match(html, /value="process_crash" selected/);
  const empty = await renderDashboard(url("version=0.2.22"), fixture(), now);
  assert.match(empty, /گزارشی پیدا نشد/);
  assert.match(empty, /رسیدهای امروز<\/div><strong>۵۸</);
  assert.match(empty, /value="0.2.22" selected/);
  const month = await renderDashboard(url("days=30"), fixture(), now);
  assert.match(month, /کل رخدادها<\/div><strong>۳۳</);
});

test("malformed database and URL strings never turn into markup", async () => {
  const html = await renderDashboard(url("version=<iframe>&code=toString&api=33a"),
    fixture([["2026-12-16", "<img>", 30, "<script>", 1]]), now);
  assert.doesNotMatch(html, /<iframe|<img|<script|toString|33a/);
});

test("Windows filter isolates Windows reports from Android and ignores Android API", async () => {
  const rows = [...data, ["2026-12-16", "0.1.7", 0, "invalid_configuration", 1]];
  const win = await renderDashboard(url("platform=windows&api=34"), fixture(rows), now);
  assert.match(win, /0\.1\.7/);
  assert.doesNotMatch(win, /0\.2\.44|API 0|name="api"/);
  const android = await renderDashboard(url("platform=android"), fixture(rows), now);
  assert.match(android, /0\.2\.44/);
  assert.doesNotMatch(android, /0\.1\.7/);
});

test("Windows panel keeps platform on reset and hides Android-only counters", async () => {
  const events = [["2026-12-16", "0.2.1", 0, "tunnel_stop_failed", 3],
                  ["2026-12-16", "0.2.1", 0, "ssh_host_key_mismatch", 1]];
  const win = await renderDashboard(url("platform=windows&code=ssh_host_key_mismatch"), fixture(events), now);
  assert.match(win, /اثر انگشت SSH/);
  assert.match(win, /توقف تأیید نشد/);
  assert.match(win, /روزهای دارای گزارش/);
  assert.doesNotMatch(win, /رسیدهای امروز|کرش برنامه|name="api"/);
  assert.equal(filters(url("platform=android&code=ssh_host_key_mismatch").searchParams).code, "");
});
