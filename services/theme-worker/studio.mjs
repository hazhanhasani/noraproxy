import {data} from './studio-data.mjs';

export const studioStyle = `
.studio{display:grid;grid-template-columns:minmax(0,1.8fr) minmax(0,1fr);gap:1rem;margin-top:1rem;align-items:start}
.studio section{min-width:0}.studio .fields{grid-template-columns:repeat(3,minmax(0,1fr))}
.studio #screens{display:flex;align-items:center;justify-content:center;gap:3%;margin:16px 0;direction:ltr}
.studio #screens figure{margin:0;width:66%;text-align:center;min-width:0}
.studio #screens figure:first-child{width:31%}
.studio canvas{width:100%;height:auto;display:block;border-radius:6%;border:1px solid #53667c;box-shadow:0 8px 20px #0003}
.studio #screens figcaption{color:var(--muted);font:500 11px system-ui;letter-spacing:.7px;margin-top:8px}
.studio #scene-preview{min-height:44px;padding:.65rem;background:#1b344a;color:#c5eee8;font-size:.88rem;display:block;border-radius:10px;overflow-wrap:anywhere}
.studio #month{display:grid;grid-template-columns:repeat(7,minmax(0,1fr));gap:4px;text-align:center;direction:rtl}
.studio #month button{font:13px system-ui;margin:0;min-width:0;padding:7px 0;background:#14253b;position:relative}
.studio #month button[data-event=true]::after{content:"";position:absolute;bottom:2px;left:45%;background:#eda060;width:5px;height:5px;border-radius:100%}
.studio #month button[aria-pressed=true]{color:var(--base);background:var(--action);font-weight:bold}
.studio #month small{padding:10px 0}.studio .monthTitle{display:flex;align-items:center;justify-content:space-between;gap:.45rem}
.studio #chosen{padding-top:12px;font-size:.85rem;color:var(--action);overflow-wrap:anywhere}
.appearance-toggle{display:flex;align-items:center;gap:.45rem;color:var(--muted);font-size:.8rem}
.appearance-toggle input[type=checkbox]{width:20px;min-height:20px;margin:0;accent-color:var(--action)}
.appearance-field{min-width:0}.appearance-field input[type=color]{height:44px;padding:5px}
.appearance-field input[type=range]{accent-color:var(--action)}.appearance-field input:disabled{opacity:.45}
@media(max-width:850px){.studio{grid-template-columns:1fr}.studio .fields{grid-template-columns:repeat(2,minmax(0,1fr))}}
@media(max-width:475px){.studio #screens{flex-direction:column;gap:1rem}.studio #screens figure:first-child{width:64%;max-width:230px}.studio #screens figure{width:100%}}
`;

export const extraEditor = `
<div class="appearance-field"><label class="appearance-toggle"><input type="checkbox" name="lightEnabled">رنگ روز سفارشی</label><label>رنگ روز<input type="color" name="light" value="#289c98" disabled></label></div>
<div class="appearance-field"><label class="appearance-toggle"><input type="checkbox" name="darkEnabled">رنگ شب سفارشی</label><label>رنگ شب<input type="color" name="dark" value="#86eacc" disabled></label></div>
<label>جلوه<select name="effect">
<option value="">پیش‌فرض دستگاه</option><option value="auto">هماهنگ با فصل</option><option value="petals">شکوفه</option>
<option value="seeds">انار</option><option value="leaves">برگ</option><option value="stars">ستاره</option>
<option value="snow">برف</option><option value="sparks">جرقه</option><option value="dust">غبار</option>
<option value="still">ثابت و آرام</option></select></label>
<div class="appearance-field"><label class="appearance-toggle"><input type="checkbox" name="intensityEnabled">شدت سفارشی</label><label>شدت <output id="strength">۳۶</output><input type="range" min="0" max="100" name="intensity" value="36" disabled></label></div>
<label>آب‌وهوا<select name="weather"><option value="">پیش‌فرض دستگاه</option><option value="show">ترکیب با جلوه</option><option value="hide">فقط مناسبت</option></select></label>
<label>تصویر منتشرشده<select name="asset"><option value="">هنر داخلی</option></select></label>
`;

export const studioHtml = `
<div class="studio" id="simulator"><section class="module">
<div class="section-head"><div><h2>آزمایشگاه پیش‌نمایش</h2><p class="hint">تصویر پایهٔ پیش‌نویس و شبیه‌سازی تقریبی دستگاه؛ نه اتصال واقعی.</p></div><span class="chip">محلی</span></div>
<div class="fields">
<label>زمان به UTC<input id="sim-clock" type="datetime-local" dir="ltr"></label>
<label>منظره<select id="sim-place"><option value="">منطقهٔ دلخواه</option>
<option value="sanandaj">سنندج</option><option value="rasht">رشت</option><option value="tehran">تهران</option><option value="isfahan">اصفهان</option><option value="shiraz">شیراز</option><option value="tabriz">تبریز</option></select></label>
<label>وضعیت هوا<select id="sim-weather">
${Object.entries({'':'بدون داده',sunny:'آفتابی','partly-cloudy':'نیمه‌ابری',cloudy:'ابری','light-rain':'باران سبک','heavy-rain':'باران شدید',snow:'برف',blizzard:'کولاک',fog:'مه',thunder:'رعدوبرق',storm:'طوفان',dust:'گردوغبار',wind:'باد','very-hot':'گرمای شدید','very-cold':'سرمای شدید'}).map(([v,n])=>'<option value="'+v+'">'+n+'</option>').join('')}</select></label>
<label>کشور<input maxlength="2" id="sim-country" dir="ltr"></label>
<label>استان<input maxlength="40" id="sim-region" dir="ltr"></label>
<label>شهر<input maxlength="40" id="sim-city" dir="ltr"></label>
</div>
<figure class="preview-card"><img id="preview-image" alt="تصویر نمونهٔ صحنهٔ انتخابی" width="320" height="180"><figcaption class="preview-info"><strong id="preview-title">—</strong><output id="draft-preview-status" aria-live="polite"></output></figcaption></figure><div id="screens">
<figure><canvas id="phone" width="424" height="664" aria-label="شبیه‌ساز اندروید"></canvas><figcaption>اندروید</figcaption></figure>
<figure><canvas id="desktop" width="864" height="568" aria-label="شبیه‌ساز ویندوز"></canvas><figcaption>ویندوز</figcaption></figure>
</div>
<output id="scene-preview"></output>
<p class="hint">طرح تقریبی با داده‌های پیش‌نویس و مناظر داخلی نورا. ساعت تقویم ایران به وقت تهران است. مناطق دیگر با ساعت UTC شبیه‌سازی می‌شوند.</p>
<label>ظاهر پایه<select id="sim-mode"><option value="dark">تاریک</option><option value="light">روشن</option></select></label>
</section>
<section class="module"><h2>تقویم پیش‌نویس</h2>
<div class="monthTitle"><button id="prev" aria-label="ماه قبل">→</button><strong id="monthLabel"></strong><button id="next" aria-label="ماه بعد">←</button></div>
<div id="month"></div><div id="chosen"></div><ul id="occurrences"></ul>
<small>نقطهٔ نارنجی روزهای دارای قاعده در پیش‌نویس را نشان می‌دهد. برای بررسی همان روز، روی تاریخ بزنید.</small>
</section></div>`;

// Serialized into the owner-only external script. The simulator never requests a user's location.
function renderer(pack){
 const el=id=>document.getElementById(id);
 const controls=editor.elements;
 const fa=n=>n.toLocaleString('fa-IR');
 const day=86400000;
 const active=(r,t)=>Date.parse(r.startsAt)<=t && t<Date.parse(r.endsAt);
 const atTime=()=>Date.parse(el('sim-clock').value+'Z')||Date.now();
 function choose(t){
   el('sim-clock').value=new Date(t).toISOString().slice(0,16);
   simulate();
 }
 for(const [id,d] of [['prev',-1],['next',1]])el(id).onclick=()=>{
   const date=new Date(atTime());date.setUTCDate(1);date.setUTCMonth(date.getUTCMonth()+d);choose(date.getTime());
 };
 el('sim-place').onchange=()=>{
   const v=el('sim-place').value;
   el('sim-country').value=v?'IR':'';
   el('sim-city').value=v;
   el('sim-region').value=pack.regions[v]||'';
   simulate();
 };
 for(const name of ['weather','mode'])el('sim-'+name).onchange=()=>simulate();
 controls.intensity.oninput=()=>{el('strength').textContent=fa(+controls.intensity.value);};
 editor.addEventListener('reset',()=>queueMicrotask(()=>controls.intensity.oninput()));
 fetch('/admin/api/assets',{cache:'no-store'}).then(r=>r.json()).then(({assets})=>{
   for(const a of assets.filter(x=>x.publish_ms&&/^[a-f0-9]{64}$/.test(x.digest)&&!Array.from(controls.asset.options).some(o=>o.value===x.digest))){
     const o=make('option',a.digest.slice(0,9)+' · '+a.width+'×'+a.height);o.value=a.digest;controls.asset.append(o);
   }
 }).catch(()=>{el('status').textContent='خواندن تصاویر منتشرشده ممکن نشد.';});
 function dates(at){
   const date=new Date(at), first=Date.UTC(date.getUTCFullYear(),date.getUTCMonth(),1), end=Date.UTC(date.getUTCFullYear(),date.getUTCMonth()+1,1);
   const div=el('month');div.replaceChildren();
   const format=(cal,opts)=>new Intl.DateTimeFormat('fa-IR-u-ca-'+cal,{timeZone:'UTC',...opts}).format(date);
   el('monthLabel').textContent=format('gregory',{year:'numeric',month:'long'});
   for(const name of ['ش','ی','د','س','چ','پ','ج'])div.append(make('small',name));
   for(let i=0;i<(new Date(first).getUTCDay()+1)%7;i++)div.append(make('span',''));
   for(let t=first;t<end;t+=day){
     const n=new Date(t).getUTCDate(),btn=make('button',fa(n));btn.type='button';
     const items=current.draft.filter(r=>Date.parse(r.startsAt)<t+day && Date.parse(r.endsAt)>t);
     btn.dataset.event=String(items.length>0);btn.title=items.map(x=>x.id).join(' · ');
     btn.setAttribute('aria-pressed',String(n===date.getUTCDate()));
     btn.onclick=()=>choose(t+at%day);div.append(btn);
   }
   const opts={day:'numeric',month:'long',year:'numeric'};
   el('chosen').textContent=format('persian',opts)+' · '+format('islamic-civil',opts);
   el('occurrences').replaceChildren(...current.draft.filter(r=>active(r,at)).map(r=>make('li',r.id+' · '+fa(r.priority))));
 }
 function localRule(at,country,region){
   const z=new Date(at+(country==='IR'?12600000:0));
   function parts(cal,d=z){
     return Object.fromEntries(new Intl.DateTimeFormat('en-US',{calendar:cal,timeZone:'UTC',day:'numeric',month:'numeric'}).formatToParts(d).map(p=>[p.type,+p.value]));
   }
   const date={g:parts('gregory'),p:parts('persian'),h:parts('islamic-civil')};date.t=date.p;
   const min=z.getUTCHours()*60+z.getUTCMinutes();
   const rows=pack.events.filter(([,k,m,a,b,start,end,areas])=>{
     const x=date[k],targets=areas.split(',');
     return x.month===+m && x.day>=+a && x.day<=+b && min>=+start && min<+end &&
       (k!=='t'||(z.getUTCDay()===2 && parts('persian',new Date(+z+day)).month===12 && parts('persian',new Date(+z+8*day)).month===1)) &&
       (areas==='*'||targets.includes(country)||targets.includes(country+'/'+region));
   }).sort((a,b)=>+b[8]-a[8]||a[0].localeCompare(b[0]));
   const r=rows[0];
   return r?{id:r[0],priority:+r[8],sceneId:r[9],light:r[10],dark:r[11],effect:r[12],intensity:+r[13]}:null;
 }
 function paint(canvas,phone,scene,city,weather,night,light,art){
   const ctx=canvas.getContext('2d'),w=canvas.width,h=canvas.height;
   const fill=(x,y,b,d,r,c)=>{ctx.beginPath();ctx.roundRect(x,y,b,d,r);ctx.fillStyle=c;ctx.fill();};
   const dot=(x,y,r,c)=>{ctx.beginPath();ctx.arc(x,y,r,0,Math.PI*2);ctx.fillStyle=c;ctx.fill();};
   const type=(s,x,y,px,c,align='right')=>{ctx.fillStyle=c;ctx.textAlign=align;ctx.font='600 '+px+'px Tahoma, sans-serif';ctx.fillText(s,x,y);};
   const text=light?'#142d44':'#e5f3ff',card=light?'#fff':'#142b43',muted=light?'#52657c':'#a0b9d1';
   const tone='#'+((light?scene?.light:scene?.dark)||'6fe1d1');
   const cityScene=pack.artwork[scene?.sceneId]??pack.artwork[city]??pack.artwork.nora;
   const x=22,y=88,b=w-44,d=phone?305:274;
   fill(0,0,w,h,24,light?'#edf4f9':'#081422');
   type('NoraProxy',w-29,55,phone?25:29,text);dot(44,45,19,card);dot(44,45,6,tone);
   ctx.save();ctx.beginPath();ctx.roundRect(x,y,b,d,26);ctx.clip();
   const g=ctx.createLinearGradient(0,y,0,y+d);
   g.addColorStop(0,night?'#111e47':'#204e85');g.addColorStop(.68,scene?.sceneId==='yalda'?'#612342':'#163551');g.addColorStop(1,'#081931');
   fill(x,y,b,d,0,g);
   const glow=ctx.createRadialGradient(w*.31,y+105,3,w*.31,y+105,210);
   glow.addColorStop(0,tone+'85');glow.addColorStop(1,tone+'00');fill(x,y,b,d,0,glow);
   ctx.save();ctx.translate(x,y);ctx.scale(b/320,(d-26)/180);
   for(const l of cityScene.layers){ctx.fillStyle=({far:'#8bb0df55',mid:'#426899aa',near:'#0c2343dd',glow:'#ffda8f'})[l.role];ctx.fill(new Path2D(l.d));}
   ctx.restore();
   if(art){ctx.globalAlpha=.35;ctx.drawImage(art,x,y,b,d);ctx.globalAlpha=1;}
   const cx=x+b*.26,cy=y+108,r=phone?62:78;
   if(night)for(let i=1;i<28;i++)dot(x+(i*137)%b,y+14+(i*61)%140,(i%3)*.65,'#ffffffaa');
   const ocean=ctx.createRadialGradient(cx-r*.34,cy-r*.54,3,cx,cy,r);
   ocean.addColorStop(0,tone);ocean.addColorStop(.58,scene?.sceneId==='yalda'?'#a32952':'#225992');ocean.addColorStop(1,'#10204c');
   dot(cx,cy,r,ocean);ctx.lineWidth=1.5;ctx.strokeStyle='#c9feff66';
   for(const f of [.33,.67,1]){ctx.beginPath();ctx.ellipse(cx,cy,r*f,r,-.32,0,Math.PI*2);ctx.stroke();}
   ctx.strokeStyle='#99edf8';ctx.beginPath();ctx.ellipse(cx,cy,1.35*r,.42*r,-.51,0,Math.PI*2);ctx.stroke();
   for(const f of [0,1.7,3.8,5.4])dot(cx+r*.81*Math.cos(f),cy+r*.56*Math.sin(f),4,tone);
   if(weather==='cloudy'||weather==='partly-cloudy'||weather==='fog')for(let i=0;i<5;i++)dot(x+b*i*.22+12,y+30+(i%2)*30,56,'#deeeff20');
   if(weather==='sunny'&&!night)dot(x+45,y+40,16,'#ffe692');
   if(weather==='thunder'){ctx.fillStyle='#ffec87';ctx.fill(new Path2D('M72 102L47 150L65 148L58 179L91 130L73 133Z'));}
   if(scene?.effect!=='still' && (scene?.intensity??36)>0)
   for(let i=0;i<(scene?.intensity??36)+12;i++){
     const px=x+(i*107)%b,py=y+(i*83)%d;
     if(/rain|storm|thunder|wind/.test(weather)){ctx.strokeStyle='#b9defa55';ctx.beginPath();ctx.moveTo(px,py);ctx.lineTo(px+(weather==='wind'?20:-3),py+(weather==='light-rain'?6:14));ctx.stroke();}
     else if(/snow|blizzard|cold/.test(weather))dot(px,py,1.4+i%3,'#e1f4ff99');
     else if(/dust|hot/.test(weather))dot(px,py,2,'#fec17599');
     else if(scene?.effect==='seeds'||scene?.effect==='petals'||scene?.effect==='leaves')dot(px,py,1+i%3,tone+'a0');
   }
   type('آمادهٔ اتصال',w-42,y+96,phone?23:32,'white');
   type('شبکهٔ دستگاه',w-43,y+131,phone?15:19,'#c4d9f3');
   fill(x+16,y+d-71,b-32,53,24,'#77e4f6');type('اتصال',w/2,y+d-36,22,'#08244b','center');ctx.restore();
   const top=y+d+18;
   for(let i=0;i<2;i++){
     const left=phone?x:x+i*(b/2+6),width=phone?b:b/2-6,base=top+(phone?i*74:0);
     fill(left,base,width,64,16,card);type(i?'اشتراک‌ها':'انتخاب مسیر',left+width-18,base+40,19,text);
     dot(left+27,base+32,9,tone);
   }
   fill(x,h-82,b,62,20,card);
   ['تنظیمات','اشتراک','مکان‌ها','خانه'].forEach((name,i)=>type(name,x+b*(i+.5)/4,h-45,phone?15:18,i===3?(light?'#006a7f':'#83eadc'):muted,'center'));
 }
 let sequence=0;
 return function refreshView(at,rule){
    const token=++sequence,city=el('sim-city').value,country=el('sim-country').value;
    const local=localRule(at,country,el('sim-region').value);
    const chosen=rule && rule.priority>=(local?.priority??-1)?rule:local;
    const hour=new Date(at+(country==='IR'?12600000:0)).getUTCHours();
    const weather=chosen?.weather==='hide'?'':el('sim-weather').value;
    dates(at);
    const draw=img=>{if(token===sequence)for(const id of ['phone','desktop'])paint(el(id),id==='phone',chosen,city,weather,hour<6||hour>=18,el('sim-mode').value==='light',img);};
    draw(null);
    if(chosen?.asset){const img=new Image();img.onload=()=>draw(img);img.src='/v1/themes/assets/'+chosen.asset+'.png';}
    el('scene-preview').textContent=chosen?chosen.id+' · '+chosen.sceneId+' · '+fa(chosen.priority):'تقویم و فصل دستگاه';
 };
}
export const studioJs='const drawStudio=('+renderer.toString()+')('+JSON.stringify(data)+');';
