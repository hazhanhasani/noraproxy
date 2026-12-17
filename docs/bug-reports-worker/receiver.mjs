const PATH = "/v1/bug-reports";
const ACTIVITY_PATH = "/v1/daily-activity";
const HEALTH_PATH = "/health";
const MAX = 2048;
const REQUIRED_DB_OBJECTS = [
  "activity_quota", "activity_receipts", "activity_ingest", "activity_ingest_once",
  "report_batches", "report_daily", "report_quota", "report_ingest", "report_ingest_once"
];
const CODES = new Set(["native_start_failed", "preparation_failed", "confirmation_timeout",
  "invalid_configuration", "process_crash", "process_native_crash", "process_anr",
  "active_route_probe_failed", "underlying_network_lost", "auto_recovery_failed"]);
const FIELDS = ["android_api", "app_version", "batch", "events", "schema"];
const obj = x => x !== null && typeof x === "object" && !Array.isArray(x);
const whole = (x, min, max) => Number.isInteger(x) && x >= min && x <= max;
const status = (code, extra = {}) => new Response(null, {
  status: code, headers: { "Cache-Control": "no-store", ...extra }
});
const jsonStatus = (code, body, method = "GET") => new Response(
  method === "HEAD" ? null : JSON.stringify(body),
  { status: code, headers: {
    "Cache-Control": "no-store",
    "Content-Type": "application/json; charset=utf-8"
  } }
);
async function databaseReady(env) {
  if (!env?.DB) return false;
  const placeholders = REQUIRED_DB_OBJECTS.map(() => "?").join(", ");
  const result = await env.DB.prepare(
    `SELECT name FROM sqlite_master WHERE name IN (${placeholders})`
  ).bind(...REQUIRED_DB_OBJECTS).all();
  const found = new Set((result.results || []).map(row => row.name));
  return REQUIRED_DB_OBJECTS.every(name => found.has(name));
}
const WINDOWS_CODES = new Set([
  "invalid_configuration",
  "native_start_failed",
  "preparation_failed",
  "confirmation_timeout",
  "active_route_probe_failed",
  "underlying_network_lost",
  "auto_recovery_failed",
  "vpn_permission_denied",
  "subscription_refresh_failed",
  "credential_rejected",
  "runtime_unavailable",
  "tunnel_stop_failed",
  "ssh_host_key_mismatch",
  "openvpn_tls_failed",
  "wireguard_unconfirmed"
]);
const WINDOWS_FIELDS = ["app_version", "batch", "events", "platform", "schema"];
function validEvents(x, allowed = CODES) {
  return typeof x.batch === "string" && x.batch.length === 32 && /^[a-f0-9]{32}$/.test(x.batch) &&
    typeof x.app_version === "string" && !/[^0-9.dev-]/.test(x.app_version) && /^[0-9]{1,3}\.[0-9]{1,3}\.[0-9]{1,3}(?:-dev)?$/.test(x.app_version) &&
    obj(x.events) && Object.keys(x.events).length > 0 &&
    Object.entries(x.events).every(([key, count]) => allowed.has(key) && whole(count, 1, 8));
}
export function valid(x) {
  return obj(x) && Object.keys(x).sort().join(",") === FIELDS.join(",") && x.schema === 1 &&
    whole(x.android_api, 24, 100) && validEvents(x);
}
export function validWindows(x) {
  return obj(x) && Object.keys(x).sort().join(",") === WINDOWS_FIELDS.join(",") &&
    x.schema === 2 && x.platform === "windows" && validEvents(x, WINDOWS_CODES);
}
export function validActivity(x, today) {
  return obj(x) && Object.keys(x).sort().join(",") === "day,nonce,schema" &&
    x.schema === 1 && x.day === today && typeof x.nonce === "string" &&
    x.nonce.length === 32 && /^[0-9a-f]{32}$/.test(x.nonce);
}
async function acceptActivity(env, sample, now) {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(sample.day + ":" + sample.nonce));
  const receipt = Array.from(new Uint8Array(digest), b => b.toString(16).padStart(2, "0")).join("");
  const [, stored] = await env.DB.batch([
    env.DB.prepare("INSERT INTO activity_ingest VALUES (?, ?, ?)")
      .bind(sample.day, receipt, Math.floor(now / 60000)),
    env.DB.prepare("SELECT 1 FROM activity_receipts WHERE day = ? AND receipt = ?").bind(sample.day, receipt)
  ]);
  return stored.results.length ? status(202) : status(429, { "Retry-After": "60" });
}
async function boundedBody(request) {
  if (!request.body) return new Uint8Array();
  const reader = request.body.getReader();
  const bytes = new Uint8Array(MAX);
  let length = 0;
  try {
    for (;;) {
      const part = await reader.read();
      if (part.done) return bytes.subarray(0, length);
      if (part.value.length > MAX - length) {
        try { await reader.cancel(); } catch {}
        return null;
      }
      bytes.set(part.value, length);
      length += part.value.length;
    }
  } finally { reader.releaseLock(); }
}
export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (url.search) return status(404);
    if (url.pathname === HEALTH_PATH) {
      if (request.method !== "GET" && request.method !== "HEAD") {
        return status(405, { Allow: "GET, HEAD" });
      }
      try {
        const ready = await databaseReady(env);
        if (!ready) {
          console.error("nora_reports_worker_health_degraded", { stage: "health_endpoint" });
        }
        return jsonStatus(ready ? 200 : 503,
          { status: ready ? "ok" : "degraded", service: "noraproxy-reports" }, request.method);
      } catch {
        console.error("nora_reports_worker_health_check_failed", { stage: "health_endpoint" });
        return jsonStatus(503, { status: "degraded", service: "noraproxy-reports" }, request.method);
      }
    }
    if (url.pathname !== PATH && url.pathname !== ACTIVITY_PATH) return status(404);
    if (request.method !== "POST") return status(405, { Allow: "POST" });
    if (request.headers.get("content-type")?.split(";", 1)[0].trim().toLowerCase() !== "application/json") {
      return status(415);
    }
    const header = request.headers.get("content-length");
    if (header !== null && (!/^[0-9]{1,8}$/.test(header) || Number(header) > MAX)) return status(413);
    let sample;
    try {
      const body = await boundedBody(request);
      if (body === null) return status(413);
      sample = JSON.parse(new TextDecoder("utf-8", { fatal: true }).decode(body));
    } catch { return status(400); }
    const now = Date.now();
    if (url.pathname === ACTIVITY_PATH) {
      if (!validActivity(sample, Math.floor(now / 86400000))) return status(400);
      try { return await acceptActivity(env, sample, now); } catch {
        console.error("nora_reports_worker_db_write_failed", { stage: "daily_activity" });
        return status(503);
      }
    }
    const windows = validWindows(sample);
    if (!windows && !valid(sample)) return status(400);
    const receiptKey = windows ? "win-" + sample.batch : sample.batch;
    const day = new Date(now).toISOString().slice(0, 10);
    const expires = new Date(now + 3 * 86400000).toISOString();
    try {
      const [, receipt] = await env.DB.batch([
        env.DB.prepare("INSERT INTO report_ingest VALUES (?, ?, ?, ?, ?, ?, ?)").bind(
          receiptKey, expires, Math.floor(now / 60000), day, sample.app_version,
          windows ? 0 : sample.android_api, JSON.stringify(sample.events)),
        env.DB.prepare("SELECT 1 AS accepted FROM report_batches WHERE nonce = ?").bind(receiptKey)
      ]);
      if (receipt.results.length > 0) return status(202);
      return status(429, { "Retry-After": "60" });
    } catch {
      console.error("nora_reports_worker_db_write_failed", { stage: "report_ingest" });
      return status(503);
    }
  },
  async scheduled(controller, env) {
    const cron = controller?.cron || "unknown";
    try {
      if (!(await databaseReady(env))) throw new Error("schema_unavailable");
    } catch {
      console.error("nora_reports_worker_cron_health_failed", { cron });
      throw new Error("NoraProxy reports D1 readiness check failed");
    }

    // Keep the existing daily retention cleanup. The separate five-minute cron
    // is a lightweight D1 heartbeat and intentionally performs no writes.
    if (cron !== "17 3 * * *") return;
    const now = Date.now();
    try {
      await env.DB.batch([
        env.DB.prepare("DELETE FROM activity_receipts WHERE day < ?").bind(Math.floor(now / 86400000)),
        env.DB.prepare("DELETE FROM activity_quota WHERE minute < ?").bind(Math.floor(now / 60000) - 2),
        env.DB.prepare("DELETE FROM report_batches WHERE expires <= ?").bind(new Date(now).toISOString()),
        env.DB.prepare("DELETE FROM report_daily WHERE day < ?")
          .bind(new Date(now - 29 * 86400000).toISOString().slice(0, 10)),
        env.DB.prepare("DELETE FROM report_quota WHERE minute < ?").bind(Math.floor(now / 60000) - 2)
      ]);
    } catch {
      console.error("nora_reports_worker_cleanup_failed", { cron });
      throw new Error("NoraProxy reports D1 cleanup failed");
    }
  }
};
