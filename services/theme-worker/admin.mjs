import {studioStyle,studioHtml,extraEditor,studioJs} from './studio.mjs';
export const adminHtml = `<!doctype html>
<html lang="fa" dir="rtl"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>مدیریت تم‌های نورا</title>
<style>
:root{color-scheme:dark;--base:#0b1524;--surface:#121f30;--raised:#182b3d;--ink:#eef6ff;--muted:#aac0d5;--line:#30465d;--action:#8de3cd;--alert:#ffbcb7;--shadow:0 12px 30px #040b1639}
*{box-sizing:border-box}html{scroll-behavior:smooth}body{margin:0;font:15px/1.8 Tahoma,"Segoe UI",system-ui,sans-serif;background:radial-gradient(ellipse at 92% 0%,#193649 0%,transparent 42%),var(--base);color:var(--ink)}
a{color:var(--action);text-decoration:none}a:hover{text-decoration:underline}button,input,select{font:inherit}button,a,input,select{-webkit-tap-highlight-color:transparent}
:focus-visible{outline:2px solid var(--action);outline-offset:3px}main{max-width:1390px;margin:auto;padding:clamp(.85rem,3vw,2.4rem)}h1,h2,h3,p{margin:0 0 .55rem}h1{font-size:clamp(1.7rem,4vw,2.55rem);line-height:1.4}h2{font-size:1.2rem}h3{font-size:1rem}small,.hint{color:var(--muted)}small{font-size:.77rem}code,bdi{direction:ltr;unicode-bidi:isolate}code{font: .77rem/1.7 ui-monospace,monospace;overflow-wrap:anywhere;color:var(--muted)}
.topbar{display:flex;align-items:center;justify-content:space-between;gap:1rem;flex-wrap:wrap;margin-bottom:1.2rem}.brand{display:flex;gap:.65rem;align-items:center;font-weight:800;letter-spacing:.015em}.brandmark{display:grid;place-items:center;width:44px;height:44px;border-radius:14px;background:#1a3e50;border:1px solid #4a8292;color:var(--action)}.links{display:flex;flex-wrap:wrap;gap:.5rem}.links a{background:#152638;padding:.5rem .85rem;border:1px solid var(--line);border-radius:11px;min-height:44px;display:grid;align-items:center;font-size:.86rem}
.hero{display:grid;grid-template-columns:1.2fr minmax(250px,.8fr);gap:1rem;align-items:stretch;margin-bottom:1.25rem}.intro{background:linear-gradient(120deg,#132739,#112031 64%);border:1px solid var(--line);border-radius:22px;padding:clamp(1.15rem,3vw,2rem);display:flex;flex-direction:column;justify-content:center;box-shadow:var(--shadow)}.eyebrow{display:flex;gap:.5rem;align-items:center;font-size:.8rem;color:var(--action);font-weight:700;letter-spacing:.015em}.eyebrow:before{content:"";width:8px;height:8px;border-radius:50%;background:var(--action);box-shadow:0 0 0 4px #8de3cd23}.intro .hint{max-width:55ch;margin-bottom:0}.hero-metrics{display:grid;grid-template-columns:1fr 1fr;gap:.65rem}.metric{background:var(--surface);border:1px solid var(--line);border-radius:16px;padding:.85rem 1rem;min-width:0}.metric strong{display:block;color:var(--action);font:bold 1.7rem/1.3 Tahoma,system-ui,sans-serif}.metric .mini{font-size:.85rem;color:var(--muted)}.metric-wide{grid-column:span 2;display:flex;gap:.65rem;align-items:center}.metric-wide svg{color:var(--action);flex-shrink:0}.metric-wide strong{font:inherit;color:var(--ink);font-weight:700}.status{border:1px solid var(--line);background:#102334;min-height:44px;border-radius:10px;padding:.55rem .85rem;color:var(--muted);margin:0 0 1.1rem;overflow-wrap:anywhere}.status:before{content:"";display:inline-block;width:7px;height:7px;background:var(--action);border-radius:50%;margin-inline-end:.65rem}
.dashboard{display:grid;grid-template-columns:minmax(0,1.65fr) minmax(280px,.85fr);gap:1rem;align-items:start}.stack{display:grid;gap:1rem;min-width:0}.module{min-width:0;background:var(--surface);border:1px solid var(--line);border-radius:20px;padding:clamp(1rem,2vw,1.4rem);box-shadow:var(--shadow)}.section-head{display:flex;align-items:start;gap:.65rem;justify-content:space-between;margin-bottom:.9rem}.section-head p{margin:0}.subheading{margin-top:1rem}.chip{display:inline-flex;align-items:center;background:#20384b;border:1px solid var(--line);color:var(--muted);font-size:.72rem;padding:.1rem .5rem;border-radius:999px;white-space:nowrap}.chip-accent{color:var(--action);border-color:#3e6e72;background:#183338}
.scene-gallery{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(150px,100%),1fr));gap:.65rem}.scene-card{display:flex;flex-direction:column;text-align:start;padding:0;gap:0;overflow:hidden;border:1px solid var(--line);border-radius:13px;background:#0d1928;min-width:0;cursor:pointer;transition:border-color .15s,transform .15s;min-height:44px}.scene-card:hover{border-color:var(--action);transform:translateY(-2px)}.scene-card[aria-pressed=true]{border:2px solid var(--action);box-shadow:0 0 0 2px #8de3cd22}.scene-card img{width:100%;height:auto;aspect-ratio:16/9;object-fit:cover;display:block;background:var(--raised)}.scene-card .scene-caption{display:flex;flex-direction:column;align-items:start;padding:.55rem .65rem;gap:.2rem;width:100%;font-size:.84rem;min-width:0}.scene-caption strong{overflow-wrap:anywhere}.scene-card small{font-size:.69rem;color:var(--muted)}.scene-card[aria-pressed=true] small{color:var(--action)}
.fields{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(165px,100%),1fr));gap:.75rem}.fields label{font-size:.85rem}label{display:block;margin:.2rem 0;color:var(--muted)}input,select{width:100%;min-width:0;background:#0c1928;padding:.5rem .65rem;margin-top:.25rem;border-radius:9px;border:1px solid var(--line);color:var(--ink);min-height:44px}button{color:var(--ink);background:#1b3245;border:1px solid var(--line);border-radius:10px;padding:.5rem .8rem;cursor:pointer;min-height:44px}button:hover:not([disabled]){border-color:var(--action)}button[disabled]{cursor:not-allowed;opacity:.5}.primary{background:var(--action);color:#08251d;border-color:var(--action);font-weight:800}.danger{color:var(--alert);background:#301e25;border-color:#603d47}.buttons{display:flex;flex-wrap:wrap;gap:.5rem;margin-top:.8rem}.buttons button{margin:0}.danger-zone{border-top:1px solid var(--line);margin-top:1rem;padding-top:1rem}.danger-zone button{width:100%;margin-top:.45rem}.summary{display:grid;gap:.5rem;margin-bottom:.9rem}.summary p{margin:0;padding:.6rem .75rem;border-radius:10px;background:#0e1c2b;color:var(--muted);font-size:.86rem;overflow-wrap:anywhere}
ol,ul{list-style:none;padding:0;margin:0}.entry{display:flex;flex-wrap:wrap;align-items:center;justify-content:space-between;gap:.6rem;border-top:1px solid var(--line);padding:.75rem 0}.entry:first-child{border-top:0}.entry-copy{display:grid;gap:.2rem;min-width:0;flex:1;overflow-wrap:anywhere}.entry-action{display:flex;gap:.4rem;flex-wrap:wrap;align-items:center}.entry-action button{font-size:.76rem;min-height:44px}.empty{color:var(--muted);padding:1rem;border:1px dashed var(--line);border-radius:12px;font-size:.85rem;text-align:center}.draft-thumb{width:72px;height:45px;object-fit:cover;border-radius:7px;flex-shrink:0;background:var(--raised)}
.preview-card{background:#0b1725;border:1px solid var(--line);border-radius:15px;overflow:hidden;position:relative;margin:1rem 0}.preview-card img{width:100%;height:auto;aspect-ratio:16/9;object-fit:cover;display:block;background:#193a52}.preview-info{padding:.75rem 1rem;display:grid;gap:.25rem}.preview-info strong{font-size:1.05rem}.preview-info output{font-size:.85rem;color:var(--muted);overflow-wrap:anywhere}.mini-app{display:flex;gap:.65rem;align-items:center;font-size:.8rem;color:var(--muted);margin:.55rem 0 0}.mini-app svg{flex-shrink:0;color:var(--action)}
footer{margin-top:1.5rem;color:var(--muted);font-size:.76rem;text-align:center}
@media (max-width:900px){.hero,.dashboard{grid-template-columns:1fr}.dashboard{gap:1rem}.hero-metrics{grid-template-columns:1fr 1fr}.scene-gallery{grid-template-columns:repeat(auto-fit,minmax(min(140px,100%),1fr))}}
@media (max-width:475px){main{padding:.75rem}.module{padding:.9rem;border-radius:16px}.topbar{gap:.65rem}.links{width:100%}.links a{flex:1;text-align:center}.scene-gallery{grid-template-columns:repeat(2,minmax(0,1fr));gap:.55rem}.metric{padding:.7rem}.entry{align-items:flex-start}.entry-action{width:100%}.buttons button{flex:1}.brand{font-size:.86rem}}
@media (prefers-reduced-motion:reduce){*{scroll-behavior:auto!important;transition:none!important;animation:none!important}}
${studioStyle}</style><script defer src="/admin/admin.js"></script>
<main>
<nav class="topbar" aria-label="ناوبری مدیریت"><div class="brand"><span class="brandmark" aria-hidden="true"><svg width="26" height="26" viewBox="0 0 26 26" fill="none"><circle cx="13" cy="13" r="9.6" stroke="currentColor" stroke-width="1.5"/><ellipse cx="13" cy="13" rx="4.8" ry="9.6" stroke="currentColor"/><path d="M4 13h18M6.5 8.5h13M6.5 17.5h13" stroke="currentColor"/></svg></span><span>NoraProxy <small>استودیوی تم</small></span></div><div class="links"><a href="#editor">استودیوی صحنه</a><a href="#publication">کنترل انتشار</a><a href="#simulator">پیش‌نمایش</a><a href="/admin/assets">کتابخانهٔ تصاویر</a></div></nav>
<header class="hero"><article class="intro"><span class="eyebrow">Nora Dynamic Themes</span><h1>استودیوی تم‌های نورا</h1><p class="hint">ظاهر برنامه را با صحنه‌ها، مناسبت‌ها و قواعد زمان‌بندی‌شده مدیریت کنید. اتصال VPN، حساب‌ها و موقعیت کاربران از این پنل قابل دسترسی نیستند.</p></article><aside class="hero-metrics" aria-label="وضعیت تم"><div class="metric"><strong id="active-count">—</strong><span class="mini">قواعد منتشرشده</span></div><div class="metric"><strong id="draft-count">—</strong><span class="mini">قواعد پیش‌نویس</span></div><div class="metric metric-wide"><svg width="28" height="28" viewBox="0 0 24 24" fill="none" aria-hidden="true"><path d="M12 3v3m0 12v3M3 12h3m12 0h3m-2.6-6.4-2.2 2.2m-8.4 8.4-2.2 2.2m0-12.8 2.2 2.2m8.4 8.4 2.2 2.2" stroke="currentColor" stroke-width="1.5" stroke-linecap="round"/><circle cx="12" cy="12" r="4" stroke="currentColor" stroke-width="1.5"/></svg><div><strong>انتخاب خودکار در دستگاه</strong><span class="mini" id="scene-count">براساس زمان و قواعد معتبر</span></div></div></aside></header>
<p id="status" class="status" role="status" aria-live="polite">در حال بارگذاری…</p>
<div class="dashboard"><div class="stack">
<section class="module" aria-labelledby="gallery-heading"><div class="section-head"><div><h2 id="gallery-heading">گالری صحنه‌ها</h2><p class="hint">روی تصویر بزنید تا صحنه در فرم انتخاب شود؛ بدون انتشار.</p></div><span class="chip chip-accent">نمونهٔ طراحی بومی</span></div><div id="scene-gallery" class="scene-gallery"><p class="hint">در حال بارگذاری صحنه‌ها…</p></div></section>
<section class="module"><div class="section-head"><div><h2>طراحی قواعد مناسبتی</h2><p class="hint">اولویت بالاتر در صورت هم‌پوشانی انتخاب می‌شود.</p></div><span class="chip">پیش‌نویس خصوصی</span></div>
<form id="editor"><div class="fields">
 <label>شناسه<input required name="id" pattern="[a-z][a-z0-9-]{0,47}" maxlength="48" dir="ltr"></label>
 <label>صحنه<select required name="sceneId" dir="ltr"></select></label>
 <label>اولویت<input required type="number" name="priority" min="0" max="100" value="50" dir="ltr"></label>
 <label>شروع (UTC)<input required type="datetime-local" name="startsAt" dir="ltr"></label>
 <label>پایان (UTC)<input required type="datetime-local" name="endsAt" dir="ltr"></label>
 <label>کشور (اختیاری)<input name="country" placeholder="IR" pattern="[A-Z]{2}" maxlength="2" dir="ltr"></label>
 <label>منطقه (اختیاری)<input name="region" pattern="[a-z0-9-]{1,40}" maxlength="40" dir="ltr"></label>
 <label>شهر (اختیاری)<input name="city" pattern="[a-z0-9-]{1,40}" maxlength="40" dir="ltr"></label>
${extraEditor}</div><div class="buttons"><button id="save" class="primary" disabled>ذخیرهٔ قاعده در پیش‌نویس</button><button id="new-rule" type="button">قاعدهٔ جدید</button></div></form>
<h3 class="subheading">زمان‌بندی پیش‌نویس</h3><ol id="draft"></ol></section>
</div><aside class="stack sidebar" aria-label="مدیریت انتشار">
<section class="module" id="publication"><div class="section-head"><div><h2>کنترل انتشار</h2><p class="hint">تغییرات تنها بعد از انتشار عمومی قابل دریافت هستند.</p></div><span class="chip chip-accent">بررسی نسخه</span></div><div class="summary"><p id="live">در حال بررسی…</p><p id="pending">در حال بررسی…</p></div>
 <button id="publish" class="primary" disabled style="width:100%">انتشار پیش‌نویس</button>
 <h3 class="subheading">زمان‌بندی انتشار</h3><label for="schedule">زمان (UTC)</label><input id="schedule" type="datetime-local" dir="ltr">
 <div class="buttons"><button id="schedule-save" disabled>ثبت زمان‌بندی</button><button id="cancel" disabled>لغو زمان‌بندی</button></div>
 <p class="hint">با زمان‌بندی، نسخه‌ای از همین پیش‌نویس نگه داشته می‌شود.</p>
 <div class="danger-zone"><h3>کنترل اضطراری</h3><p class="hint">صحنهٔ داخلی نورا پس از توقف قواعد آنلاین باقی می‌ماند.</p><button id="disable" class="danger" disabled>توقف همهٔ قواعد آنلاین</button></div></section>
<section class="module"><div class="section-head"><h2>قواعد منتشرشده</h2><span class="chip">فعال در نسخه</span></div><p class="hint">مطابقت در دستگاه با زمان و محدودهٔ هر کاربر سنجیده می‌شود.</p><ul id="active"></ul></section>
<section class="module"><h2>تاریخچهٔ نسخه‌ها</h2><p class="hint">بازیابی به شکل نسخهٔ امضاشدهٔ جدید است.</p><ol id="history"></ol></section>
</aside></div>${studioHtml}<footer>NoraProxy · مدیریت تم‌های پویا · زمان‌ها به UTC نمایش داده می‌شوند</footer></main>`;

export const adminJs = `"use strict";
const byId=(s)=>document.getElementById(s);
const editor=byId("editor");
let current=null, busy=false;
const fa=(n)=>Number(n).toLocaleString("fa-IR");
const sceneNames={nora:"نورا، افق پایه",yalda:"شب یلدا",nowruz:"نوروز", "new-year":"سال نوی میلادی",spring:"بهار",summer:"تابستان",autumn:"پاییز",winter:"زمستان",sanandaj:"سنندج",rasht:"رشت",tehran:"تهران",isfahan:"اصفهان",shiraz:"شیراز",tabriz:"تبریز",caspian:"ساحل خزر",gulf:"خلیج فارس",desert:"کویر"};
const sceneLabel=(id)=>sceneNames[id]??id;
const art=(id)=>"/admin/scene-preview/"+id;
const validScene=(id)=>Object.hasOwn(sceneNames,id);
function imageFor(rule,scene){return /^[a-f0-9]{64}$/.test(rule?.asset??"")?"/v1/themes/assets/"+rule.asset+".png":art(validScene(scene)?scene:"nora");}
function thumb(rule){const img=make("img","");img.className="draft-thumb";img.alt="";img.loading="lazy";img.src=imageFor(rule,rule.sceneId);img.onerror=()=>{img.onerror=null;img.src=art(validScene(rule.sceneId)?rule.sceneId:"nora");};return img;}
function sectionEmpty(el,text){if(!el.children.length){const li=make("li",text);li.className="empty";el.append(li);}}
function gallery(){
 const select=editor.elements.namedItem("sceneId"), holder=byId("scene-gallery");
 holder.replaceChildren();
 for(const scene of current.scenes.filter(validScene)){
  const card=make("button","");card.type="button";card.className="scene-card";card.dataset.scene=scene;card.setAttribute("aria-pressed",String(select.value===scene));
  const img=make("img","");img.src=art(scene);img.alt="";img.loading="lazy";img.width=320;img.height=180;
  const caption=make("span","");caption.className="scene-caption";caption.append(make("strong",sceneLabel(scene)),make("small",current.activeRules.some(r=>r.sceneId===scene)?"در نسخهٔ منتشرشده":current.draft.some(r=>r.sceneId===scene)?"در پیش‌نویس":"صحنهٔ داخلی"));
  card.append(img,caption);card.onclick=()=>{select.value=scene;syncSelection();};holder.append(card);
 }
}
function syncSelection(){const selected=editor.elements.namedItem("sceneId").value;for(const card of byId("scene-gallery").children)card.setAttribute("aria-pressed",String(card.dataset.scene===selected));}
function entry(text,sub){const li=make("li","");li.className="entry";const copy=make("div","");copy.className="entry-copy";copy.append(make("strong",text));if(sub)copy.append(sub);const actions=make("div","");actions.className="entry-action";li.append(copy,actions);return {li,actions};}
const status=(s)=>{byId("status").textContent=s;};
const make=(tag,text)=>{const el=document.createElement(tag);el.textContent=text;return el;};
const utc=(s)=>s?new Date(s+"Z").toISOString():"";
const badge={publish:"فوری",scheduled:"زمان‌بندی‌شده",rollback:"بازگشت",disable:"توقف اضطراری",renew:"تجدید اعتبار"};
const fields=["id","sceneId","priority","startsAt","endsAt","country","region","city","light","dark","effect","intensity","weather","asset"];
const overrideKeys=["light","dark","intensity"];
function syncAppearance(){
 for(const key of overrideKeys)editor.elements.namedItem(key).disabled=!editor.elements.namedItem(key+"Enabled").checked;
 byId("strength").textContent=fa(editor.elements.namedItem("intensity").value);
}
function editRule(item){
 editor.reset();
 for(const key of fields){
  const field=editor.elements.namedItem(key);
  if(overrideKeys.includes(key))editor.elements.namedItem(key+"Enabled").checked=Object.hasOwn(item,key);
  if(Object.hasOwn(item,key)){
   if(key==="asset" && /^[a-f0-9]{64}$/.test(item.asset) && !Array.from(field.options).some(o=>o.value===item.asset)){
    const o=make("option",item.asset.slice(0,9)+" · تصویر قاعده");o.value=item.asset;field.append(o);
   }
   field.value=key.endsWith("At")?item[key].slice(0,16):["light","dark"].includes(key)?"#"+item[key]:item[key];
  }
 }
 syncAppearance();syncSelection();editor.elements.namedItem("id").focus();
}
const messages={invalid_input:"داده‌ها معتبر نیستند. زمان‌ها و اولویت را بررسی کنید.",stale_version:"پیش‌نویس جای دیگری تغییر کرده است؛ آخرین نسخه بارگذاری می‌شود.",unavailable:"سرویس یا امضاکننده در دسترس نیست. هیچ تغییر نامعتبری منتشر نشد."};
function updateButtons(){
  for(const id of ["publish","schedule-save","disable","save"])byId(id).disabled=!current||busy;
  byId("cancel").disabled=!current?.pendingAt||busy;
}
async function refresh(){
 const r=await fetch("/admin/api/state",{cache:"no-store"});
 if(!r.ok)throw new Error("unavailable");
 current=await r.json();
 byId("live").textContent=current.revision?"نسخهٔ فعال: "+fa(current.revision)+"؛ قواعد: "+fa(current.activeRules.length):"هنوز تم آنلاین منتشر نشده است.";
 byId("active-count").textContent=fa(current.activeRules.length);
 byId("draft-count").textContent=fa(current.draft.length);
 byId("scene-count").textContent=fa(current.scenes.length)+" صحنهٔ داخلی · براساس زمان و قواعد معتبر";
 byId("pending").textContent=current.pendingAt?"زمان‌بندی: "+current.pendingAt:"زمان‌بندی فعالی وجود ندارد.";
 const select=editor.elements.namedItem("sceneId");
 if(select.options.length===0)for(const scene of current.scenes){const o=make("option",sceneLabel(scene));o.value=scene;select.append(o);}
 gallery();
 const h=byId("history"),d=byId("draft"),a=byId("active");
 h.replaceChildren();d.replaceChildren();a.replaceChildren();
 for(const item of current.history){
   const {li,actions}=entry("نسخهٔ "+fa(item.revision),make("small",badge[item.reason]??item.reason));
   const b=make("button","بازیابی");b.type="button";b.onclick=()=>{if(confirm("این نسخه با شمارهٔ انتشار جدید فعال شود؟"))action("rollback",{revision:item.revision});};actions.append(b);h.append(li);
 }
 for(const item of current.activeRules){
   const {li,actions}=entry(sceneLabel(item.sceneId),make("code",item.id));
   li.prepend(thumb(item));
   const b=make("button","توقف این قاعده");b.type="button";b.className="danger";b.onclick=()=>{if(confirm("این قاعده از تم آنلاین حذف شود؟"))action("disable",{id:item.id});};actions.append(b);a.append(li);
 }
 for(const item of [...current.draft].sort((a,b)=>Date.parse(a.startsAt)-Date.parse(b.startsAt))){
   const {li,actions}=entry(sceneLabel(item.sceneId)+" · "+item.id,make("code",item.startsAt+" — "+item.endsAt));
   li.prepend(thumb(item));
   const edit=make("button","ویرایش");edit.type="button";edit.onclick=()=>editRule(item);
   const remove=make("button","حذف از پیش‌نویس");remove.type="button";remove.onclick=()=>{if(confirm("قاعده از پیش‌نویس حذف شود؟"))action("draft",{rules:current.draft.filter(x=>x.id!==item.id)});};
   actions.append(edit,remove);d.append(li);
 }
 sectionEmpty(h,"هنوز نسخه‌ای ثبت نشده است.");sectionEmpty(a,"قواعد آنلاین منتشر نشده‌اند؛ صحنهٔ داخلی در دسترس است.");sectionEmpty(d,"برای شروع، صحنه و زمان قاعده را انتخاب کنید.");
 simulate();updateButtons();
}
async function action(op,body={}){
 if(!current||busy)return;
 busy=true;updateButtons();
 try{
   const r=await fetch("/admin/api/"+op,{method:"POST",headers:{"content-type":"application/json"},body:JSON.stringify({version:current.version,...body})});
   const result=await r.json();
   if(!r.ok){status(messages[result.error]??"عملیات انجام نشد.");if(r.status===409)await refresh();return;}
   await refresh();status(result.onRead?"تغییر ثبت شد. زمان‌بندی در نخستین دریافت پس از موعد اعمال می‌شود.":"تغییر با موفقیت ثبت شد.");
 }catch{status("پاسخ تأیید نشد؛ پیش از تکرار، وضعیت تازه را بررسی کنید.");}
 finally{busy=false;updateButtons();}
}
editor.onsubmit=(event)=>{
 event.preventDefault();if(!current||busy)return;
 const f=new FormData(editor), rule={};
 for(const key of fields){
  const input=editor.elements.namedItem(key);
  if(input.disabled)continue;
  const s=f.get(key);
  if(s!==""&&s!==null)rule[key]=key.endsWith("At")?utc(s):["priority","intensity"].includes(key)?Number(s):["light","dark"].includes(key)?s.slice(1).toUpperCase():s;
 }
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
 const out=byId("draft-preview-status");
 out.textContent=candidate?"قاعدهٔ منطبق: "+candidate.id+" · اولویت "+fa(candidate.priority):"قاعده‌ای منطبق نیست؛ صحنهٔ پایه به کار می‌رود.";
 byId("preview-title").textContent=sceneLabel(scene);
 const image=byId("preview-image");image.onerror=()=>{image.onerror=null;image.src=art(validScene(scene)?scene:"nora");};
 const src=imageFor(candidate,scene);if(image.getAttribute("src")!==src)image.src=src;
 drawStudio(at,candidate);
}
editor.elements.namedItem("sceneId").addEventListener("change",syncSelection);
byId("new-rule").onclick=()=>{editor.reset();syncSelection();syncAppearance();};
for(const key of overrideKeys)editor.elements.namedItem(key+"Enabled").addEventListener("change",syncAppearance);
byId("sim-clock").value=new Date().toISOString().slice(0,16);
${studioJs}
syncAppearance();
for(const item of simIds)byId("sim-"+item).addEventListener("input",simulate);
refresh().then(()=>status("آماده")).catch(()=>status("دسترسی یا سرویس تأیید نشد."));
`;
