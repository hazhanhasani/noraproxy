export const adminHtml = `<!doctype html>
<html lang="fa" dir="rtl"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>مدیریت تم‌های نورا</title>
<style>
:root{color-scheme:dark;--base:#0a1726;--surface:#122436;--ink:#e9f5fa;--muted:#b4cad8;--line:#385269;--action:#91e7dc}
*{box-sizing:border-box}body{margin:0;font:16px/1.65 system-ui,sans-serif;background:var(--base);color:var(--ink)}
main{max-width:1120px;margin:auto;padding:clamp(1rem,4vw,3rem)}h1,h2,p{margin-block-start:0}
header,.module{margin-block-end:1rem}.module{background:var(--surface);border:1px solid var(--line);border-radius:16px;padding:1rem}
small,.hint{color:var(--muted)}.grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(280px,100%),1fr));gap:1rem}
label{display:block;margin-block:.45rem}.fields{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(165px,100%),1fr));gap:.6rem}
input,select,button{font:inherit;border:1px solid var(--line);border-radius:8px;padding:.45rem .7rem;color:var(--ink);background:var(--base)}
input,select{width:100%;margin-block:.2rem}button{cursor:pointer;margin:.15rem}button[disabled]{cursor:not-allowed;opacity:.6}
.primary{color:var(--base);background:var(--action);font-weight:700}.danger{color:#ffccc4}
:focus-visible{outline:2px solid var(--action);outline-offset:3px}ul,ol{padding-inline-start:1.4rem}li{margin-block:.4rem}
#scene-preview{min-height:6rem;border-radius:12px;display:grid;place-items:center;background:#193a52;color:white;overflow-wrap:anywhere;padding:.65rem}
#scene-preview[data-season=warm]{background:linear-gradient(135deg,#6c222f,#71551f)}
#scene-preview[data-season=cool]{background:linear-gradient(135deg,#1f364d,#315d79)}
#scene-preview[data-season=green]{background:linear-gradient(135deg,#143d3a,#1f665f)}
#scene-preview[data-season=light]{background:linear-gradient(135deg,#7d401a,#78351a)}
.status{min-height:1.75rem}code{direction:ltr;unicode-bidi:isolate}
</style><script defer src="/admin/admin.js"></script>
<main>
<header>
<small>Nora Dynamic Themes</small><h1>مدیریت تم‌های نورا</h1>
<p><a href="/admin/assets" style="color:var(--action)">کتابخانهٔ تصاویر</a></p>
<p class="hint">انتشار فقط دادهٔ تم را عوض می‌کند؛ اتصال، حساب‌ها و موقعیت کاربران از این پنل قابل دسترسی نیستند.</p>
<p id="status" class="status" role="status">در حال بارگذاری…</p>
</header>
<div class="grid">
<section class="module"><h2>وضعیت انتشار</h2><p id="live"></p><p id="pending"></p>
 <button id="publish" class="primary" disabled>انتشار پیش‌نویس</button>
 <label for="schedule">زمان‌بندی انتشار (UTC)</label><input id="schedule" type="datetime-local" dir="ltr">
 <button id="schedule-save" disabled>ثبت زمان‌بندی</button><button id="cancel" disabled>لغو زمان‌بندی</button>
 <p class="hint">با زمان‌بندی، نسخه‌ای از همین پیش‌نویس نگه داشته می‌شود.</p>
 <button id="disable" class="danger" disabled>توقف همهٔ قواعد آنلاین</button>
</section>
<section class="module"><h2>تاریخچه نسخه‌ها</h2><ol id="history"></ol><h3>قواعد فعالِ منتشرشده</h3><ul id="active"></ul></section>
</div>
<section class="module"><h2>قواعد مناسبتی</h2>
<form id="editor">
<div class="fields">
 <label>شناسه<input required name="id" pattern="[a-z][a-z0-9-]{0,47}" maxlength="48" dir="ltr"></label>
 <label>صحنه<select required name="sceneId" dir="ltr"></select></label>
 <label>اولویت<input required type="number" name="priority" min="0" max="100" value="50" dir="ltr"></label>
 <label>شروع (UTC)<input required type="datetime-local" name="startsAt" dir="ltr"></label>
 <label>پایان (UTC)<input required type="datetime-local" name="endsAt" dir="ltr"></label>
 <label>کشور (اختیاری)<input name="country" placeholder="IR" pattern="[A-Z]{2}" maxlength="2" dir="ltr"></label>
 <label>منطقه (اختیاری)<input name="region" pattern="[a-z0-9-]{1,40}" maxlength="40" dir="ltr"></label>
 <label>شهر (اختیاری)<input name="city" pattern="[a-z0-9-]{1,40}" maxlength="40" dir="ltr"></label>
</div><button id="save" class="primary" disabled>ذخیرهٔ قاعده در پیش‌نویس</button><button type="reset">قاعدهٔ جدید</button>
</form>
<h3>زمان‌بندی پیش‌نویس</h3><ol id="draft"></ol>
</section>
<section class="module"><h2>شبیه‌ساز انتخاب صحنه</h2><p class="hint">ساعت UTC و محدوده را فقط برای بررسی پیش‌نویس وارد کنید. این پیش‌نمایش، رنگ نمونه است، نه تصویر واقعی برنامه.</p>
<div class="fields">
<label>زمان شبیه‌سازی (UTC)<input id="sim-clock" type="datetime-local" dir="ltr"></label>
<label>کشور<input maxlength="2" id="sim-country" dir="ltr"></label>
<label>منطقه<input maxlength="40" id="sim-region" dir="ltr"></label>
<label>شهر<input maxlength="40" id="sim-city" dir="ltr"></label>
</div><output id="scene-preview"></output>
</section>
</main>`;

export const adminJs = `"use strict";
const byId=(s)=>document.getElementById(s);
const editor=byId("editor");
let current=null, busy=false;
const status=(s)=>{byId("status").textContent=s;};
const make=(tag,text)=>{const el=document.createElement(tag);el.textContent=text;return el;};
const utc=(s)=>s?new Date(s+"Z").toISOString():"";
const badge={publish:"فوری",scheduled:"زمان‌بندی‌شده",rollback:"بازگشت",disable:"توقف اضطراری",renew:"تجدید اعتبار"};
const fields=["id","sceneId","priority","startsAt","endsAt","country","region","city"];
const messages={invalid_input:"داده‌ها معتبر نیستند. زمان‌ها و اولویت را بررسی کنید.",stale_version:"پیش‌نویس جای دیگری تغییر کرده است؛ آخرین نسخه بارگذاری می‌شود.",unavailable:"سرویس یا امضاکننده در دسترس نیست. هیچ تغییر نامعتبری منتشر نشد."};
function updateButtons(){
  for(const id of ["publish","schedule-save","disable","save"])byId(id).disabled=!current||busy;
  byId("cancel").disabled=!current?.pendingAt||busy;
}
async function refresh(){
 const r=await fetch("/admin/api/state",{cache:"no-store"});
 if(!r.ok)throw new Error("unavailable");
 current=await r.json();
 byId("live").textContent=current.revision?"نسخهٔ فعال: "+current.revision+"؛ قواعد: "+current.activeRules.length:"هنوز تم آنلاین منتشر نشده است.";
 byId("pending").textContent=current.pendingAt?"زمان‌بندی: "+current.pendingAt:"زمان‌بندی فعالی وجود ندارد.";
 const select=editor.elements.namedItem("sceneId");
 if(select.options.length===0)for(const scene of current.scenes){const o=make("option",scene);o.value=scene;select.append(o);}
 const h=byId("history"),d=byId("draft"),a=byId("active");
 h.replaceChildren();d.replaceChildren();a.replaceChildren();
 for(const item of current.history){
   const li=make("li",item.revision+" · "+(badge[item.reason]??item.reason));
   const b=make("button","بازیابی");b.type="button";b.onclick=()=>{if(confirm("این نسخه با شمارهٔ انتشار جدید فعال شود؟"))action("rollback",{revision:item.revision});};li.append(" ",b);h.append(li);
 }
 for(const item of current.activeRules){
   const li=make("li",item.id+" · "+item.sceneId);
   const b=make("button","توقف این قاعده");b.type="button";b.className="danger";b.onclick=()=>{if(confirm("این قاعده از تم آنلاین حذف شود؟"))action("disable",{id:item.id});};li.append(" ",b);a.append(li);
 }
 for(const item of [...current.draft].sort((a,b)=>Date.parse(a.startsAt)-Date.parse(b.startsAt))){
   const li=make("li",item.id+" · "+item.sceneId+" · ");
   li.append(make("code",item.startsAt+" — "+item.endsAt));
   const edit=make("button","ویرایش");edit.type="button";edit.onclick=()=>{for(const key of fields)editor.elements.namedItem(key).value=key.endsWith("At")?item[key].slice(0,16):(item[key]??"");editor.elements.namedItem("id").focus();};
   const remove=make("button","حذف از پیش‌نویس");remove.type="button";remove.onclick=()=>{if(confirm("قاعده از پیش‌نویس حذف شود؟"))action("draft",{rules:current.draft.filter(x=>x.id!==item.id)});};
   li.append(" ",edit,remove);d.append(li);
 }
 simulate();updateButtons();
}
async function action(op,body={}){
 if(!current||busy)return;
 busy=true;updateButtons();
 try{
   const r=await fetch("/admin/api/"+op,{method:"POST",headers:{"content-type":"application/json"},body:JSON.stringify({version:current.version,...body})});
   const result=await r.json();
   if(!r.ok){status(messages[result.error]??"عملیات انجام نشد.");if(r.status===409)await refresh();return;}
   await refresh();status("تغییر با موفقیت ثبت شد.");
 }catch{status("پاسخ تأیید نشد؛ پیش از تکرار، وضعیت تازه را بررسی کنید.");}
 finally{busy=false;updateButtons();}
}
editor.onsubmit=(event)=>{
 event.preventDefault();if(!current||busy)return;
 const f=new FormData(editor), rule={};
 for(const key of fields){const s=f.get(key);if(s!==""&&s!==null)rule[key]=key.endsWith("At")?utc(s):key==="priority"?Number(s):s;}
 action("draft",{rules:[...current.draft.filter(r=>r.id!==rule.id),rule]});
};
byId("publish").onclick=()=>{if(confirm("این پیش‌نویس عمومی شود؟"))action("publish");};
byId("cancel").onclick=()=>action("cancel");
byId("disable").onclick=()=>{if(confirm("همهٔ قواعد آنلاین برداشته شوند؟ تم داخلی نورا باقی می‌ماند."))action("disable");};
byId("schedule-save").onclick=()=>{const publishAt=utc(byId("schedule").value);if(publishAt)action("schedule",{publishAt});else status("زمان انتشار را وارد کنید.");};
const simIds=["clock","country","region","city"];
function simulate(){
 if(!current)return;
 const at=byId("sim-clock").value?Date.parse(utc(byId("sim-clock").value)):Date.now();
 const dimensions=["country","region","city"];
 const candidate=[...current.draft].filter(r=>Date.parse(r.startsAt)<=at&&at<Date.parse(r.endsAt)&&
   dimensions.every(k=>!r[k]||r[k]===byId("sim-"+k).value))
   .sort((a,b)=>b.priority-a.priority||(a.id<b.id?-1:a.id>b.id?1:0))[0];
 const scene=candidate?.sceneId??"nora";
 const out=byId("scene-preview");
 out.textContent=scene+(candidate?" · "+candidate.id:" · صحنهٔ پایه");
 out.dataset.season=["yalda","autumn","desert"].includes(scene)?"warm":
   ["winter","tehran","sanandaj"].includes(scene)?"cool":
   ["nowruz","spring","rasht","caspian"].includes(scene)?"green":
   ["summer","gulf"].includes(scene)?"light":"base";
}
for(const item of simIds)byId("sim-"+item).addEventListener("input",simulate);
refresh().then(()=>status("آماده")).catch(()=>status("دسترسی یا سرویس تأیید نشد."));
`;
