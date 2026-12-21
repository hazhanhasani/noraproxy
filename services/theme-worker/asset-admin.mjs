export const assetHtml=`<!doctype html>
<html lang="fa" dir="rtl"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>تصاویر تم نورا</title>
<style>
:root{color-scheme:dark;--base:#0a1726;--surface:#122436;--ink:#e9f5fa;--muted:#b4cad8;--line:#385269;--action:#91e7dc}
*{box-sizing:border-box}body{margin:0;background:var(--base);color:var(--ink);font:16px/1.65 system-ui,sans-serif}
main{max-width:1080px;margin:auto;padding:clamp(1rem,4vw,3rem)}h1,p{margin-block-start:0}
a{color:var(--action)}button,input{font:inherit;margin:.5rem;border:1px solid var(--line);border-radius:8px;padding:.4rem;background:var(--base);color:var(--ink)}
:focus-visible{outline:2px solid var(--action);outline-offset:3px}.hint{color:var(--muted)}
form,article{border:1px solid var(--line);background:var(--surface);border-radius:16px;padding:1rem;margin-block:1rem}
#list{display:grid;grid-template-columns:repeat(auto-fill,minmax(min(260px,100%),1fr));gap:1rem}
#list article{margin:0;min-width:0}img{display:block;width:100%;height:128px;object-fit:contain;background:var(--base);border-radius:8px}
code{font-size:.72rem;direction:ltr;unicode-bidi:isolate;overflow-wrap:anywhere}
</style><script defer src="/admin/assets.js"></script>
<main><a href="/admin">بازگشت به مدیریت تم‌ها</a><h1>کتابخانهٔ تصاویر</h1>
<p class="hint">فقط PNG سادهٔ RGB یا RGBA، بدون فراداده؛ حداکثر ۲۵۶ کیلوبایت و ۱۰۲۴×۱۰۲۴. بارگذاری خصوصی است؛ انتشار عمداً مرجع دائمی و عمومی می‌سازد.</p>
<form id="upload"><label for="file">تصویر PNG</label><input id="file" type="file" accept="image/png" required>
<button id="add" type="submit">بارگذاری خصوصی</button></form>
<p id="status" role="status">در حال بارگذاری…</p><div id="list"></div></main>`;

export const assetJs=`"use strict";
const id=(name)=>document.getElementById(name);
const report=(text)=>{id("status").textContent=text};
const make=(tag,text)=>{const el=document.createElement(tag);if(text)el.textContent=text;return el};
let busy=false;
async function reload(){
 const res=await fetch("/admin/api/assets",{cache:"no-store"});
 if(!res.ok)throw new Error("unavailable");
 const {assets}=await res.json();
 const list=id("list");list.replaceChildren();
 for(const asset of assets){
  const card=make("article");
  const pic=make("img");
  const name=asset.digest+".png";
  const url=asset.publish_ms?"/v1/themes/assets/"+name:"/admin/api/assets/"+name;
  pic.alt="دارایی گرافیکی تم";pic.src=url;pic.loading="lazy";
  card.append(pic,make("p",asset.width+" × "+asset.height+" · "+asset.bytes+" B"),make("code",asset.digest));
  if(asset.publish_ms){const a=make("a","باز کردن تصویر عمومی");a.href=url;card.append(make("p"),a)}
  else{
   card.append(make("p","پیش‌نویس خصوصی"));
   const go=make("button","انتشار مرجع تصویر");go.type="button";
   go.onclick=()=>{if(confirm("این تصویر برای عموم به‌صورت دائمی منتشر شود؟"))action(async()=>fetch("/admin/api/assets/"+asset.digest+"/publish",{method:"POST",headers:{"content-type":"application/json"},body:"{}"}));};
   card.append(go);
  }
  list.append(card);
 }
 return assets.length;
}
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
reload().then(n=>report(n?"دارایی‌ها: "+n:"کتابخانه خالی است.")).catch(()=>report("سرویس در دسترس نیست."));
`;
