const PATH = "/v1/bug-reports";
const ACTIVITY_PATH = "/v1/daily-activity";
const MAX = 2048;
const CODES = new Set(["native_start_failed", "preparation_failed", "confirmation_timeout",
  "invalid_configuration", "process_crash", "process_native_crash", "process_anr"]);
const FIELDS = ["android_api", "app_version", "batch", "events", "schema"];
const obj = x => x !== null && typeof x === "object" && !Array.isArray(x);
const whole = (x, min, max) => Number.isInteger(x) && x >= min && x <= max;
const status = (code, extra = {}) => new Response(null, {
  status: code, headers: { "Cache-Control": "no-store", ...extra }
});
export function valid(x) {
  return obj(x) && Object.keys(x).sort().join(",") === FIELDS.join(",") && x.schema === 1 &&
    typeof x.batch === "string" && /^[a-f0-9]{32}$/.test(x.batch) && x.batch.length === 32 &&
    typeof x.app_version === "string" && !/[^0-9.dev-]/.test(x.app_version) &&
    /^[0-9]{1,3}\.[0-9]{1,3}\.[0-9]{1,3}(?:-dev)?$/.test(x.app_version) &&
    whole(x.android_api, 24, 100) && obj(x.events) &&
    Object.keys(x.events).length > 0 &&
    Object.entries(x.events).every(([key, count]) => CODES.has(key) && whole(count, 1, 8));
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
    if ((url.pathname !== PATH && url.pathname !== ACTIVITY_PATH) || url.search) return status(404);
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
      try { return await acceptActivity(env, sample, now); } catch { return status(503); }
    }
    if (!valid(sample)) return status(400);
    const day = new Date(now).toISOString().slice(0, 10);
    const expires = new Date(now + 3 * 86400000).toISOString();
    try {
      const [, receipt] = await env.DB.batch([
        env.DB.prepare("INSERT INTO report_ingest VALUES (?, ?, ?, ?, ?, ?, ?)").bind(
          sample.batch, expires, Math.floor(now / 60000), day, sample.app_version,
          sample.android_api, JSON.stringify(sample.events)),
        env.DB.prepare("SELECT 1 AS accepted FROM report_batches WHERE nonce = ?").bind(sample.batch)
      ]);
      if (receipt.results.length > 0) return status(202);
      return status(429, { "Retry-After": "60" });
    } catch { return status(503); }
  },
  async scheduled(_controller, env) {
    const now = Date.now();
    await env.DB.batch([
      env.DB.prepare("DELETE FROM activity_receipts WHERE day < ?").bind(Math.floor(now / 86400000)),
      env.DB.prepare("DELETE FROM activity_quota WHERE minute < ?").bind(Math.floor(now / 60000) - 2),
      env.DB.prepare("DELETE FROM report_batches WHERE expires <= ?").bind(new Date(now).toISOString()),
      env.DB.prepare("DELETE FROM report_daily WHERE day < ?")
        .bind(new Date(now - 29 * 86400000).toISOString().slice(0, 10)),
      env.DB.prepare("DELETE FROM report_quota WHERE minute < ?").bind(Math.floor(now / 60000) - 2)
    ]);
  }
};
