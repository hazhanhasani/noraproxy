export const assetHtml=`<!doctype html>
<html lang="fa" dir="rtl"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>تصاویر تم نورا</title>
<style>
:root{color-scheme:dark;--base:#0b1524;--surface:#121f30;--raised:#182b3d;--ink:#eef6ff;--muted:#aac0d5;--line:#30465d;--action:#8de3cd;--alert:#ffbcb7;--shadow:0 12px 30px #040b1639}
*{box-sizing:border-box}body{margin:0;background:radial-gradient(ellipse at 92% 0%,#193649 0%,transparent 42%),var(--base);color:var(--ink);font:15px/1.8 Tahoma,"Segoe UI",system-ui,sans-serif}main{max-width:1390px;margin:auto;padding:clamp(.85rem,3vw,2.4rem)}h1,h2,p{margin:0 0 .55rem}h1{font-size:clamp(1.7rem,4vw,2.55rem)}h2{font-size:1.15rem}.hint{color:var(--muted)}a{color:var(--action);text-decoration:none}a:hover{text-decoration:underline}button,input,select{font:inherit;color:var(--ink);background:#0c1928;border:1px solid var(--line);border-radius:11px;padding:.5rem .75rem;min-height:44px;min-width:0}button{cursor:pointer;background:var(--raised)}button:disabled{opacity:.5;cursor:not-allowed}button:hover:not([disabled]){border-color:var(--action)}:focus-visible{outline:2px solid var(--action);outline-offset:3px}.primary{background:var(--action);border-color:var(--action);color:#08251d;font-weight:800}.topbar{display:flex;align-items:center;justify-content:space-between;gap:.6rem;flex-wrap:wrap;margin-bottom:1.1rem}.topbar strong{font-weight:800}.topbar a{display:grid;align-items:center;border:1px solid var(--line);padding:.5rem .85rem;border-radius:11px;min-height:44px;background:var(--surface)}.hero{background:linear-gradient(120deg,#132739,#112031 64%);border:1px solid var(--line);border-radius:22px;padding:clamp(1rem,3vw,2rem);display:grid;grid-template-columns:1.2fr 1fr;gap:1rem;margin-bottom:1.15rem;box-shadow:var(--shadow)}.eyebrow{font-size:.77rem;font-weight:700;color:var(--action)}.metric-row{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:.5rem;margin-top:.85rem}.metric{background:#0e1c2b;border:1px solid var(--line);border-radius:12px;padding:.7rem;overflow-wrap:anywhere}.metric strong{display:block;color:var(--action);font-size:1.4rem}.metric small{font-size:.74rem;color:var(--muted)}form{min-width:0;background:var(--base);border:1px solid var(--line);border-radius:16px;padding:1rem;align-self:start}form label{display:block;color:var(--muted);margin-bottom:.25rem}form input{width:100%;margin-bottom:.6rem}form input::file-selector-button{font:inherit;color:var(--ink);background:var(--raised);border:1px solid var(--line);border-radius:7px;padding:.35rem;cursor:pointer;margin-inline-end:.4rem}form button{width:100%}.status{border:1px solid var(--line);background:#102334;border-radius:10px;padding:.55rem .85rem;color:var(--muted);min-height:44px}.gallery-toolbar{display:flex;align-items:center;justify-content:space-between;gap:.7rem;flex-wrap:wrap;margin:1.1rem 0}.gallery-toolbar h2{margin:0}.gallery-toolbar label{font-size:.84rem;color:var(--muted)}.gallery-toolbar select{margin-inline-start:.5rem}#list{display:grid;grid-template-columns:repeat(auto-fill,minmax(min(255px,100%),1fr));gap:1rem}#list article{min-width:0;background:var(--surface);border:1px solid var(--line);border-radius:16px;overflow:hidden;box-shadow:var(--shadow)}article img{display:block;width:100%;aspect-ratio:16/10;object-fit:contain;background:#0b1725}article .asset-info{padding:.8rem;display:grid;gap:.5rem}.asset-info a{min-height:44px;display:grid;align-items:center;padding:.5rem .7rem;border:1px solid var(--line);border-radius:9px;text-align:center}.asset-info code{font:.72rem/1.6 ui-monospace,monospace;direction:ltr;unicode-bidi:isolate;overflow-wrap:anywhere;color:var(--muted)}.asset-state{display:flex;flex-wrap:wrap;gap:.55rem;justify-content:space-between;align-items:center}.badge{display:inline-flex;color:var(--muted);border:1px solid var(--line);border-radius:999px;padding:.1rem .5rem;font-size:.73rem}.badge.public{color:var(--action);background:#183338;border-color:#3e6e72}.badge.private{color:#f4c996;background:#32291e;border-color:#655340}.meta{font-size:.8rem;color:var(--muted)}.empty{grid-column:1/-1;color:var(--muted);text-align:center;border:1px dashed var(--line);border-radius:16px;padding:1.8rem}.locknote{font-size:.8rem;color:var(--muted)}
@media (max-width:760px){.hero{grid-template-columns:1fr}}@media(max-width:475px){main{padding:.75rem}.metric{padding:.5rem}.metric small{font-size:.68rem}.gallery-toolbar label{width:100%}.gallery-toolbar select{width:100%;margin-inline-start:0}}
@media(prefers-reduced-motion:reduce){*{scroll-behavior:auto!important;transition:none!important;animation:none!important}}
</style><script defer src="/admin/assets.js"></script>
<main><nav class="topbar" aria-label="ناوبری کتابخانه"><strong>NoraProxy · استودیوی تم</strong><a href="/admin">بازگشت به مدیریت تم‌ها</a></nav><header class="hero"><div><span class="eyebrow">Nora Dynamic Themes</span><h1>کتابخانهٔ تصاویر</h1><p class="hint">تصاویر آمادهٔ تم را پیش از انتشار بررسی و مدیریت کنید. حداکثر ۴۸ تصویر نگه داشته می‌شود.</p><div class="metric-row"><div class="metric"><strong id="asset-total">—</strong><small>همهٔ تصاویر</small></div><div class="metric"><strong id="asset-public">—</strong><small>عمومی</small></div><div class="metric"><strong id="asset-private">—</strong><small>خصوصی</small></div></div></div><form id="upload"><h2>افزودن تصویر</h2><p class="hint">فقط PNG سادهٔ RGB یا RGBA، بدون فراداده؛ حداکثر ۲۵۶ کیلوبایت و ۱۰۲۴×۱۰۲۴.</p><label for="file">تصویر PNG</label><input id="file" type="file" accept="image/png" required><button id="add" class="primary" type="submit">بارگذاری خصوصی</button><p class="locknote">تصویر تا تأیید انتشار فقط برای مالک قابل مشاهده است. انتشار دائمی و غیرقابل بازگشت است.</p></form></header>
<p id="status" class="status" role="status" aria-live="polite">در حال بارگذاری…</p><div class="gallery-toolbar"><h2>آرشیو تصویری</h2><label>نمایش <select id="asset-filter"><option value="all">همهٔ تصاویر</option><option value="public">فقط عمومی</option><option value="private">فقط خصوصی</option></select></label></div><div id="list"></div></main>`;

export const assetJs=`"use strict";
const id=(name)=>document.getElementById(name);
const report=(text)=>{id("status").textContent=text};
const make=(tag,text)=>{const el=document.createElement(tag);if(text)el.textContent=text;return el};
let busy=false, assets=[];
const fa=(n)=>Number(n).toLocaleString("fa-IR");
function render(){
 const count=assets.filter(x=>x.publish_ms).length;
 id("asset-total").textContent=fa(assets.length)+" / "+fa(48);id("asset-public").textContent=fa(count);id("asset-private").textContent=fa(assets.length-count);
 const list=id("list"),filter=id("asset-filter").value;list.replaceChildren();
 for(const asset of assets.filter(x=>filter==="all"||(filter==="public"?x.publish_ms:!x.publish_ms))){

  const card=make("article");
  const pic=make("img");
  const name=asset.digest+".png";
  const url=asset.publish_ms?"/v1/themes/assets/"+name:"/admin/api/assets/"+name;
  pic.alt="دارایی گرافیکی تم";pic.src=url;pic.loading="lazy";
  const info=make("div");info.className="asset-info";
  const state=make("div");state.className="asset-state";
  const badge=make("span",asset.publish_ms?"تصویر عمومی":"پیش‌نویس خصوصی");badge.className="badge "+(asset.publish_ms?"public":"private");
  const meta=make("span",fa(asset.width)+" × "+fa(asset.height)+" · "+fa(Math.ceil(asset.bytes/1024))+" کیلوبایت");meta.className="meta";state.append(badge,meta);
  card.append(pic,info);info.append(state,make("code",asset.digest));
  if(asset.publish_ms){const a=make("a","باز کردن تصویر عمومی");a.href=url;info.append(a)}
  else{
   const go=make("button","انتشار مرجع تصویر");go.type="button";
   go.onclick=()=>{if(confirm("این تصویر برای عموم به‌صورت دائمی منتشر شود؟"))action(async()=>fetch("/admin/api/assets/"+asset.digest+"/publish",{method:"POST",headers:{"content-type":"application/json"},body:"{}"}));};
   info.append(go);
  }
  list.append(card);
 }
 if(!list.children.length){const empty=make("p",assets.length?"تصویری مطابق فیلتر نیست.":"هنوز تصویری بارگذاری نشده است.");empty.className="empty";list.append(empty);}
}
async function reload(){
 const res=await fetch("/admin/api/assets",{cache:"no-store"});
 if(!res.ok)throw new Error("unavailable");
 assets=(await res.json()).assets;render();return assets.length;
}
id("asset-filter").addEventListener("change",render);
async function action(fn){
 if(busy)return;
 busy=true;id("add").disabled=true;
 try{
  const r=await fn();if(!r.ok){
   report(r.status===409?"سقف ۴۸ تصویر پر است.":r.status===400?"فایل PNG با محدودیت‌های کتابخانه سازگار نیست.":"عملیات انجام نشد.");
   return;
  }
  await reload();report("ثبت شد.");
 }catch{report("نتیجه تأیید نشد. قبل از تکرار، صفحه را تازه کنید.")}
 finally{busy=false;id("add").disabled=false;}
}
id("upload").onsubmit=(e)=>{
 e.preventDefault();
 const file=id("file").files[0];
 if(!file||file.size>262144){report("فایل مناسب انتخاب کنید.");return}
 action(async()=>fetch("/admin/api/assets",{method:"POST",headers:{"content-type":"image/png"},body:file}));
};
reload().then(n=>report(n?"دارایی‌ها: "+fa(n):"کتابخانه خالی است.")).catch(()=>report("سرویس در دسترس نیست."));
`;
