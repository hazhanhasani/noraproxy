// Private panel view. Import only behind the existing owner/Access gate.
// No route, identity configuration, identifiers, external assets or analytics.
const labels = {
    native_start_failed: "سرویس اتصال شروع نشد",
    preparation_failed: "آماده‌سازی اتصال ناموفق",
    confirmation_timeout: "تأیید تغییر وضعیت دیر شد",
    invalid_configuration: "کانفیگ قابل اجرا نبود",
    process_crash: "کرش برنامه",
    process_native_crash: "کرش موتور بومی",
    process_anr: "برنامه پاسخ نداد",
    active_route_probe_failed: "مسیر فعال پاسخ نداد",
    underlying_network_lost: "شبکه اصلی هنگام اتصال قطع شد",
    auto_recovery_failed: "بازیابی خودکار ناموفق بود",
  };
const windowsLabels = {
  "invalid_configuration": "کانفیگ نامعتبر",
  "native_start_failed": "راه‌اندازی ناموفق موتور",
  "preparation_failed": "اشکال در آماده‌سازی",
  "confirmation_timeout": "پایان مهلت تأیید اتصال",
  "active_route_probe_failed": "تأیید نشدن مسیر تونل",
  "underlying_network_lost": "قطع شبکهٔ اصلی",
  "auto_recovery_failed": "بازیابی ناموفق",
  "vpn_permission_denied": "رد مجوز اتصال",
  "subscription_refresh_failed": "دریافت ناموفق اشتراک",
  "credential_rejected": "رد احراز هویت",
  "runtime_unavailable": "موتور نصب یا تأیید نشد",
  "tunnel_stop_failed": "توقف تأیید نشد",
  "ssh_host_key_mismatch": "اثر انگشت SSH ناسازگار بود",
  "openvpn_tls_failed": "تأیید نشدن گواهی OpenVPN",
  "wireguard_unconfirmed": "تأیید نشدن تبادل کلید WireGuard"
};
const iso = ms => new Date(ms).toISOString().slice(0, 10);
const DAY = 86400000;
const dateFmt = new Intl.DateTimeFormat("fa-IR", { month: "short", day: "numeric", timeZone: "UTC" });
const day = value => {
  const d = new Date(value + "T00:00:00Z");
  return Number.isNaN(d.getTime()) ? "—" : dateFmt.format(d);
};
const fmt = new Intl.NumberFormat("fa-IR", { maximumFractionDigits: 1 });
const num = n => fmt.format(n);
const esc = s => String(s).replace(/[&<>"']/g, c => ({
  "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;"
})[c]);
const isVersion = v => typeof v === "string" && /^\d{1,3}\.\d{1,3}\.\d{1,3}(?:-dev)?$/.test(v);
const isApi = v => /^(?:2[4-9]|[3-9]\d|100)$/.test(String(v));
const labelsFor = platform => platform === "windows" ? windowsLabels : labels;

export function filters(params) {
  const days = Number(params.get("days"));
  const app = params.get("version");
  const api = params.get("api");
  const code = params.get("code");
  const platform = params.get("platform") === "windows" ? "windows" : "android";
  return {
    days: [1, 7, 14, 30].includes(days) ? days : 7,
    version: isVersion(app) ? app : "",
    platform,
    api: platform === "android" && isApi(api) ? api : "",
    code: Object.hasOwn(labelsFor(platform), code) ? code : ""
  };
}

export async function renderDashboard(url, db, now = Date.now()) {
  const f = filters(url.searchParams);
  const today = Math.floor(now / DAY) * DAY;
  const dates = Array.from({ length: f.days }, (_, i) => iso(today - (f.days - 1 - i) * DAY));
  const platformSql = f.platform === "windows" ? "api = 0" : "api BETWEEN 24 AND 100";
  const terms = ["day BETWEEN ? AND ?", platformSql];
  const values = [dates[0], dates.at(-1)];
  // Only constant column names enter SQL. All query values go through D1 bindings.
  for (const [column, value] of [["app", f.version], ["api", Number(f.api)], ["code", f.code]]) {
    if (value) { terms.push(column + " = ?"); values.push(value); }
  }
  const group = (column, limit) => db.prepare(
    `SELECT ${column}, SUM(count) AS total FROM report_daily WHERE ${terms.join(" AND ")}
       GROUP BY ${column} ORDER BY total DESC, ${column} LIMIT ${limit}`
  ).bind(...values);
  const [series, kinds, versions, levels, options, apiList] = await db.batch([
    group("day", 30), group("code", Object.keys(labelsFor(f.platform)).length), group("app", 10), group("api", 77),
    db.prepare(`SELECT DISTINCT app FROM report_daily WHERE day BETWEEN ? AND ? AND ${platformSql} ORDER BY app DESC LIMIT 100`)
      .bind(iso(today - 29 * DAY), iso(today)),
    db.prepare("SELECT DISTINCT api FROM report_daily WHERE day BETWEEN ? AND ? AND api BETWEEN 24 AND 100 ORDER BY api DESC LIMIT 77")
      .bind(iso(today - 29 * DAY), iso(today))
  ]);
  let daily = null;
  if (f.platform === "android") try {
    const row = await db.prepare("SELECT COUNT(*) AS n FROM activity_receipts WHERE day = ?")
      .bind(today / DAY).first();
    if (Number.isSafeInteger(row?.n) && row.n >= 0) daily = row.n;
  } catch { /* Missing receipt telemetry must not appear as zero or hide the error report. */ }
  const totals = new Map(series.results.map(row => [row.day, Number(row.total)]));
  const trend = dates.map(date => ({ date, count: totals.get(date) || 0 }));
  const total = trend.reduce((sum, x) => sum + x.count, 0);
  const latest = trend.filter(x => x.count).at(-1)?.date;
  const apps = Array.from(new Set([f.version, ...options.results.map(row => row.app)].filter(isVersion)))
    .sort((a, b) => b.localeCompare(a, "en", { numeric: true }));
  const apis = Array.from(new Set([f.api, ...apiList.results.map(x => String(x.api))].filter(isApi)))
    .sort((a, b) => Number(b) - Number(a));
  return page({ f, trend, total, latest, daily, apps, apis, kinds: kinds.results,
    versions: versions.results, levels: levels.results });
}

const symbols = {
  pulse: "M2 12h5l3-9 4 18 3-9h5",
  grid: "M3 3h7v7H3zM14 3h7v7h-7zM3 14h7v7H3zM14 14h7v7h-7z",
  clock: "M12 3a9 9 0 1 1 0 18 9 9 0 1 1 0-18M12 7v5l4 2",
  check: "M4 5l8-3 8 3v7q0 6-8 10-8-4-8-10zM8 12l3 3 5-6",
  exit: "M14 7l5 5-5 5M19 12H7M10 3H4v18h6",
  tune: "M3 7h3m5 0h10M3 17h10m5 0h3M6 4v6h5V4zM13 14v6h5v-6z"
};
const icon = name => `<svg aria-hidden="true" viewBox="0 0 24 24"><path d="${symbols[name]}"/></svg>`;
const option = (value, label, active) =>
  `<option value="${esc(value)}"${String(value) === String(active) ? " selected" : ""}>${esc(label)}</option>`;
const metric = (name, title, value, note) =>
  `<article class="card metric"><div>${icon(name)}${title}</div><strong>${value}</strong><small>${note}</small></article>`;

function rank(title, rows, label, total) {
  const items = rows.map(row => {
    const share = total ? Math.min(100, Math.max(0, row.total * 100 / total)) : 0;
    return `<li><div class="row"><bdi>${esc(label(row))}</bdi>
      <span>${num(row.total)} <small>‌ · ‌ ${num(share)}٪</small></span></div>
      <div class="track" aria-hidden="true"><i style="width:${share.toFixed(2)}%"></i></div></li>`;
  }).join("");
  return `<section class="card"><h2>${title}</h2><ol>${items}</ol></section>`;
}

function page({ f, trend, total, latest, daily, apps, apis, kinds, versions, levels }) {
  const peak = Math.max(1, ...trend.map(d => d.count));
  const bars = trend.map(({ date, count }) => {
    const h = count ? Math.max(3, count * 100 / peak) : 0;
    const hint = day(date) + "، " + num(count) + " رخداد";
    return `<div class="bin" title="${esc(hint)}">
      <i style="height:${h.toFixed(2)}%">${f.days <= 7 && count ? `<b>${num(count)}</b>` : ""}</i>
    </div>`;
  }).join("");
  const table = trend.slice().reverse().map(({ date, count }) =>
    `<tr><th scope="row">${day(date)}</th><td dir="ltr">${date}</td><td>${num(count)}</td></tr>`).join("");
  const selection = [
    f.platform === "windows" ? "ویندوز" : "اندروید", num(f.days) + " روز", f.version, f.api && "API " + f.api, labelsFor(f.platform)[f.code]
  ].filter(Boolean).map(s => `<bdi>${esc(s)}</bdi>`).join(" ‌·‌ ");
  const dayOptions = [1, 7, 14, 30].map(n => option(n, n === 1 ? "امروز" : num(n) + " روز اخیر", f.days)).join("");
  const versionsList = apps.map(v => option(v, v, f.version)).join("");
  const apiOptions = apis.map(n => option(n, "API " + n, f.api)).join("");
  const codes = Object.entries(labelsFor(f.platform)).map(([k, title]) => option(k, title, f.code)).join("");
  return `<!doctype html><html lang="fa" dir="rtl"><head>
<meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>مرکز گزارش‌ها | نوراپروکسی</title><style>${CSS}</style></head>
<body><main>
<header class="row"><div class="brand"><i>${icon("pulse")}</i><strong>NoraProxy</strong><small>پنل خصوصی</small></div>
<a href="/cdn-cgi/access/logout">خروج ${icon("exit")}</a></header>
<div class="intro"><h1>گزارش خطاها</h1><p>${selection}</p></div>
<form action="/" method="get" class="card">
<label>بازهٔ زمانی<select name="days">${dayOptions}</select></label>
<label>نسخهٔ نورا<select name="version"><option value="">همهٔ نسخه‌ها</option>${versionsList}</select></label>
<label>پلتفرم<select name="platform">${option("android", "اندروید", f.platform)}${option("windows", "ویندوز", f.platform)}</select></label>
${f.platform === "android" ? `<label>اندروید<select name="api"><option value="">همهٔ سطوح API</option>${apiOptions}</select></label>` : ""}
<label>نوع خطا<select name="code"><option value="">همهٔ خطاها</option>${codes}</select></label>
<button>${icon("tune")} اعمال فیلتر</button><a href="/?platform=${f.platform}">پاک کردن</a>
</form>
<div class="metrics">
${metric("pulse", "کل رخدادها", num(total), "در بازهٔ انتخابی")}
${metric("grid", "انواع خطا", num(kinds.length), "دسته‌های گزارش‌شده")}
${metric("clock", "آخرین دریافت", latest ? day(latest) : "—", "تاریخ بر پایهٔ UTC")}
${f.platform === "windows" ? metric("check", "روزهای دارای گزارش", num(trend.filter(x => x.count).length), "در بازهٔ انتخابی") : metric("check", "رسیدهای امروز", daily === null ? "نامشخص" : num(daily), "همهٔ نسخه‌ها ‌·‌ مستقل از فیلتر")}
</div>
${total ? `<div class="analysis"><section class="card">
<div class="row"><h2>روند روزانه</h2><small>میانگین روزانه ‌ ${num(total / f.days)}</small></div>
<div class="chart" aria-hidden="true">${bars}</div>
<div class="row axis" dir="ltr"><small>${day(trend[0].date)}</small><small>${f.days > 1 ? day(trend.at(-1).date) : ""}</small></div>
<details><summary>جدول روزانه و تاریخ میلادی</summary>
<table><thead><tr><th>روز</th><th>تاریخ UTC</th><th>رخدادها</th></tr></thead><tbody>${table}</tbody></table></details></section>
${rank("سهم هر خطا", kinds, x => Object.hasOwn(labelsFor(f.platform), x.code) ? labelsFor(f.platform)[x.code] : "سایر", total)}
${rank("نسخه‌های پرتکرار ‌·‌ حداکثر ۱۰ مورد", versions, x => isVersion(x.app) ? x.app : "نامشخص", total)}
${f.platform === "android" ? rank("سطح API اندروید", levels, x => isApi(x.api) ? "API " + x.api : "نامشخص", total) : ""}
</div>` : `<section class="card empty">${icon("pulse")}<h2>در این بازه گزارشی پیدا نشد</h2>
<p>بازه یا فیلترها را تغییر بده.</p><a href="/?days=30&amp;platform=${f.platform}">نمایش ۳۰ روز گذشته</a></section>`}
<footer>آمار فقط شامل گزارش‌های اختیاری است. درصدها سهم هر دسته از کل رخدادهای فیلترشده را نشان می‌دهند.
${f.platform === "windows" ? "فقط خطاهایی شمرده می‌شوند که کاربر ویندوز بازبینی و ارسال کرده است." : "رسید امروز با هر نصب گزارش‌دهنده در روز UTC ثبت می‌شود. نصب دوباره یا تغییر رضایت ممکن است شمارش را تغییر دهد."}</footer>
</main></body></html>`;
}

export const CSS = `
:root{color-scheme:dark;--base:#07111f;--panel:#101f32;--edge:#283c56;--fg:#f2f7ff;--sub:#afc2d9;--a:#62ebd1;--b:#82c6ff}
*{box-sizing:border-box}
body{margin:0;color:var(--fg);background:radial-gradient(ellipse at 85% 0,#123052,transparent 36rem),var(--base);font:15px/1.85 Tahoma,Arial,sans-serif}
main{width:min(1160px,94%);margin:auto;padding:20px 0 42px}
h1,h2,p,ol{margin:0}h1{font-size:clamp(24px,3vw,34px);line-height:1.55}
h2{font-size:17px}p,small,footer{font-size:13px;color:var(--sub)}
svg{width:21px;height:21px;stroke:currentColor;fill:none;stroke-width:1.8;stroke-linecap:round;stroke-linejoin:round;flex:none}
a,button,summary,select{cursor:pointer;min-height:44px}
a{color:var(--b);text-decoration:none}
a:hover,summary:hover{color:var(--a)}
:focus-visible{outline:3px solid #ffc374;outline-offset:3px}
.row,.brand,a,button,.metric div,.brand i,.intro{display:flex;align-items:center;gap:10px}
.row,.intro{justify-content:space-between;flex-wrap:wrap}
header{border-bottom:1px solid var(--edge);padding-bottom:18px}
.brand strong{font:700 21px Arial;letter-spacing:-.7px}
.brand small{border-right:1px solid var(--edge);padding-right:12px}
.brand i{justify-content:center;width:40px;height:40px;border-radius:13px;background:linear-gradient(130deg,var(--a),var(--b));color:var(--base)}
.intro{margin:26px 0 20px}.intro p{color:var(--a)}
.card{min-width:0;background:var(--panel);padding:21px;border:1px solid var(--edge);border-radius:20px}
form{display:grid;grid-template-columns:1fr 1fr 1fr 1.65fr auto auto;gap:14px;align-items:end}
label{color:var(--sub);font-size:13px;min-width:0}
select,button{width:100%;margin-top:5px;border:1px solid var(--edge);background:#091728;color:var(--fg);font:inherit;border-radius:12px;padding:8px 10px}
button{color:#042335;background:var(--a);font-weight:bold;justify-content:center;padding-inline:16px;transition:transform .2s}
button:hover{transform:translateY(-2px)}
form a{font-size:13px;justify-content:center}
.metrics,.analysis{display:grid;gap:16px;margin-top:16px}
.metrics{grid-template-columns:repeat(4,minmax(0,1fr))}
.metric{background:linear-gradient(150deg,#122c44,var(--panel) 70%)}
.metric div{font-weight:bold;font-size:14px}.metric svg{color:var(--b)}
.metric strong{display:block;font-size:clamp(23px,3vw,32px);line-height:1.55;margin:9px 0 4px;overflow-wrap:anywhere}
.metric:last-child{background:linear-gradient(140deg,#10464c,var(--panel) 84%)}
.metric:last-child svg,.metric:last-child strong{color:var(--a)}
.analysis{grid-template-columns:1.15fr 1fr;align-items:start}
.chart{direction:ltr;display:flex;align-items:end;justify-content:space-evenly;gap:clamp(2px,.55vw,8px);height:188px;margin-top:20px;
  background:repeating-linear-gradient(0deg,#8296bc21 0 1px,transparent 1px 41px);border-bottom:1px solid #42637a;padding-top:24px}
.bin{display:grid;align-items:end;height:100%;flex:1;max-width:48px}
.chart i,.track i{display:block;position:relative;min-height:2px;transform-origin:bottom;background:linear-gradient(#64efdc,#278dcc);border-radius:7px 7px 1px 1px;animation:grow .48s ease-out}
.chart b{font:normal 12px Tahoma;position:absolute;bottom:calc(100% + 5px);left:50%;transform:translateX(-50%)}
.bin:hover i{background:var(--a)}.axis{margin:4px 0 12px}
ol{list-style:none;padding:0;max-height:340px;overflow:auto;scrollbar-color:#42637a transparent}
li{margin-top:16px;padding-inline:2px}li .row{font-size:14px}li span{color:var(--a)}
.track{margin-top:8px;height:6px;border-radius:12px;background:var(--edge)}
.track i{height:100%;border-radius:inherit;background:linear-gradient(90deg,#61c6ff,#52ead9);transform-origin:right;animation-name:fill}
details{margin-top:12px;border-top:1px solid var(--edge)}
summary{color:var(--b);font-size:14px;padding-top:12px}
table{width:100%;text-align:center;border-collapse:collapse;font-size:13px}
th,td{border-bottom:1px solid var(--edge);padding:8px 2px}
.empty{margin-top:16px;text-align:center;padding:42px 12px}
.empty svg{width:46px;height:46px;color:var(--a)}.empty a{justify-content:center}
footer{padding-top:18px;margin-top:18px;border-top:1px solid var(--edge)}
@keyframes grow{from{transform:scaleY(0)}}
@keyframes fill{from{transform:scaleX(0)}}
@media(min-width:881px) and (max-width:1060px){form{grid-template-columns:repeat(3,minmax(0,1fr))}}
@media(max-width:880px){
 .metrics,form{grid-template-columns:repeat(2,minmax(0,1fr))}
 .analysis{grid-template-columns:1fr}.card{padding:16px}.analysis,.metrics{gap:12px}
}
@media(max-width:540px){
 main{width:calc(100% - 24px);padding-top:12px}.brand strong{font-size:17px}.brand small{display:none}
 .intro{margin:17px 0}.card{padding:13px;border-radius:16px}.analysis,.metrics,form{gap:9px}
 .metric div{font-size:12px;gap:5px}.metric svg{width:17px;height:17px}
 .metric small{font-size:11px}h2{font-size:15px}.chart{height:154px}
 .row{gap:6px}li .row{font-size:13px}
}
@media(prefers-reduced-motion:reduce){*{animation:none!important;transition:none!important}}
`;
