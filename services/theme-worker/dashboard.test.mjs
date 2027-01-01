import assert from 'node:assert/strict';
import {test} from 'node:test';
import worker from './worker.mjs';
import {adminHtml,adminJs} from './admin.mjs';
import {assetHtml,assetJs} from './asset-admin.mjs';

const env={ADMIN_AUD:'nora',OWNER_EMAIL:'owner@example.invalid'};
const owner={access:{aud:'nora',getIdentity:async()=>({email:env.OWNER_EMAIL})}};
const fetchPage=(path,ctx=owner,method='GET')=>worker.fetch(new Request('https://nora.invalid'+path,{method}),env,ctx);

test('all 17 built-in scene thumbnails are authenticated, same-origin artwork',async()=>{
 for(const scene of 'nora yalda nowruz new-year spring summer autumn winter sanandaj rasht tehran isfahan shiraz tabriz caspian gulf desert'.split(' ')){
  const path='/admin/scene-preview/'+scene;
  assert.equal((await fetchPage(path,{})).status,403);
  const response=await fetchPage(path);
  assert.equal(response.status,200,scene);
  assert.match(response.headers.get('content-type'),/^image\/(jpeg|svg\+xml)$/);
  assert.equal(response.headers.get('cache-control'),'no-store');
  assert.equal(response.headers.get('x-content-type-options'),'nosniff');
  assert.ok((await response.arrayBuffer()).byteLength>100,scene);
 }
 assert.equal((await fetchPage('/admin/scene-preview/bogus')).status,404);
 assert.equal((await fetchPage('/admin/scene-preview/spring',owner,'POST')).status,404);
});
test('RTL scene studio and asset gallery preserve safe controls, status and non-external graphics',()=>{
 assert.match(adminHtml,/<html lang="fa" dir="rtl">/);
 for(const id of ['scene-gallery','preview-image','preview-title','active-count','draft-count','publish','schedule-save','cancel','disable','editor','history','active','draft','sim-clock','scene-preview'])
  assert.match(adminHtml,new RegExp('id="'+id+'"'));
 assert.match(adminJs,/\/admin\/scene-preview\//);
 assert.match(adminJs,/\/v1\/themes\/assets\//);
 assert.match(adminJs,/confirm\("این پیش‌نویس عمومی شود\؟"\)/);
 assert.match(adminJs,/JSON\.stringify\(\{version:current\.version,/);
 for(const id of ['asset-total','asset-public','asset-private','upload','list','status'])assert.match(assetHtml,new RegExp('id="'+id+'"'));
 assert.match(assetJs,/confirm\("این تصویر برای عموم به‌صورت دائمی منتشر شود\؟"\)/);
 for(const text of [adminHtml,adminJs,assetHtml,assetJs]){
  assert.doesNotMatch(text,/https?:\/\//);
  assert.doesNotMatch(text,/\.innerHTML\s*=/);
 }
 assert.match(adminHtml,/prefers-reduced-motion/);
 assert.match(assetHtml,/prefers-reduced-motion/);
});

// Run the actual browser JS in a minimal DOM contract harness; this is not a layout/browser test.
import vm from 'node:vm';
class Element {
 constructor(tag){this.tagName=tag;this.children=[];this.value='';this.dataset={};this.attributes={};this.events={};this.textContent='';this.checked=false;this.disabled=false;}
 append(...nodes){this.children.push(...nodes);if(this.tagName==='select'&&!this.value)this.value=this.children[0]?.value??'';}
 prepend(...nodes){this.children.unshift(...nodes);}
 replaceChildren(...nodes){this.children=nodes;}
 setAttribute(key,value){this.attributes[key]=String(value);}
 getAttribute(key){return key==='src'?this.src:this.attributes[key]??null;}
 addEventListener(name,fn){this.events[name]=fn;}
 focus(){}
 get options(){return this.children;}
}
function browserFixture(html,script,{state,assets=[],approve=false}){
 const nodes=Object.fromEntries([...html.matchAll(/\bid="([^"]+)"/g)].map(([,id])=>[id,new Element('div')]));
 const editor=new Element('form'),fields=Object.fromEntries(['id','sceneId','priority','startsAt','endsAt','country','region','city','light','dark','effect','intensity','weather','asset','lightEnabled','darkEnabled','intensityEnabled'].map(k=>[k,new Element(['sceneId','asset','effect','weather'].includes(k)?'select':'input')]));
 const defaults={light:'#289c98',dark:'#86eacc',intensity:'36',priority:'50'};
 editor.elements={...fields,namedItem:k=>fields[k]};editor.reset=()=>{for(const [k,f] of Object.entries(fields)){f.value=defaults[k]??f.children[0]?.value??'';f.checked=false;}editor.events.reset?.();};
 editor.reset();nodes.editor=editor;if(nodes['asset-filter'])nodes['asset-filter'].value='all';
 // Canvas drawing is covered by the real Chrome checks, not this DOM contract.
 const gradient={addColorStop(){}},canvasContext=new Proxy({}, {get:(_,key)=>key==='createLinearGradient'||key==='createRadialGradient'?()=>gradient:()=>{}});
 for(const id of ['phone','desktop'])if(nodes[id]){nodes[id].getContext=()=>canvasContext;nodes[id].width=424;nodes[id].height=664;}

 const posts=[];const document={getElementById:name=>nodes[name],createElement:tag=>new Element(tag)};
 const fixture={document,confirm:()=>approve,queueMicrotask,Path2D:class{},Image:class{},FormData:class{get(key){return fields[key].disabled?null:fields[key].value}},fetch:async(url,options={})=>{
  if(options.method==='POST'){posts.push({url,body:JSON.parse(options.body)});return {ok:true,json:async()=>({ok:true})};}
  return {ok:true,json:async()=>url==='/admin/api/assets'?{assets}:state};
 }};
 vm.runInNewContext(script,fixture);
 return {nodes,fields,posts};
}
const settle=()=>new Promise(resolve=>setImmediate(resolve));
test('dashboard selection and preview do not mutate public or private rules until owner saves',async()=>{
 const rule={id:'a',sceneId:'winter',priority:80,startsAt:'2020-01-01T00:00:00Z',endsAt:'2020-12-31T00:00:00Z',asset:'a'.repeat(64),effect:'snow',intensity:70};
 const state={version:2,revision:1,pendingAt:null,scenes:'nora yalda nowruz new-year spring summer autumn winter sanandaj rasht tehran isfahan shiraz tabriz caspian gulf desert'.split(' '),activeRules:[rule],draft:[rule],history:[]};
 const {nodes,fields,posts}=browserFixture(adminHtml,adminJs,{state,assets:[{digest:rule.asset,width:300,height:180,publish_ms:1}]});await settle();
 assert.equal(nodes['scene-gallery'].children.length,17);
 assert.equal(nodes['preview-image'].src,'/admin/scene-preview/nora');
 nodes['sim-clock'].value='2020-06-01T12:00';nodes['sim-clock'].events.input();
 assert.equal(nodes['preview-image'].src,'/v1/themes/assets/'+'a'.repeat(64)+'.png');
 const nowruz=nodes['scene-gallery'].children.find(card=>card.dataset.scene==='nowruz');nowruz.onclick();assert.equal(fields.sceneId.value,'nowruz');assert.equal(nowruz.getAttribute('aria-pressed'),'true');
 nodes.publish.onclick();assert.deepEqual(posts,[]);
 const edit=nodes.draft.children[0].children.at(-1).children[0];edit.onclick();assert.equal(fields.sceneId.value,'winter');
 fields.priority.value='77';nodes.editor.onsubmit({preventDefault(){}});await settle();
 assert.equal(posts.length,1);assert.equal(posts[0].url,'/admin/api/draft');assert.equal(posts[0].body.version,2);assert.equal(posts[0].body.rules[0].priority,77);assert.equal(posts[0].body.rules[0].asset,rule.asset);assert.equal(posts[0].body.rules[0].effect,'snow');assert.equal(posts[0].body.rules[0].intensity,70);assert.ok(!Object.hasOwn(posts[0].body.rules[0],'light'));assert.ok(!Object.hasOwn(posts[0].body.rules[0],'dark'));
 fields.lightEnabled.checked=true;fields.light.value='#abcdef';fields.lightEnabled.events.change(); fields.intensityEnabled.checked=false;fields.intensityEnabled.events.change();nodes.editor.onsubmit({preventDefault(){}});await settle();assert.equal(posts[1].body.rules[0].light,'ABCDEF');assert.ok(!Object.hasOwn(posts[1].body.rules[0],'intensity'));
 nodes['new-rule'].onclick();assert.equal(fields.lightEnabled.checked,false);assert.equal(fields.light.disabled,true);assert.equal(fields.intensity.disabled,true);assert.equal(fields.effect.value,'');
});
test('asset gallery filters public versus private images without publishing',async()=>{
 const assets=[{digest:'a'.repeat(64),width:300,height:180,bytes:10240,publish_ms:1},{digest:'b'.repeat(64),width:300,height:180,bytes:10240,publish_ms:null}];
 const {nodes,posts}=browserFixture(assetHtml,assetJs,{assets});await settle();
 assert.equal(nodes.list.children.length,2);
 assert.match(nodes.list.children[0].children[0].src,/^\/v1\/themes\/assets\//);
 assert.match(nodes.list.children[1].children[0].src,/^\/admin\/api\/assets\//);
 nodes['asset-filter'].value='private';nodes['asset-filter'].events.change();assert.equal(nodes.list.children.length,1);
 nodes.list.children[0].children[1].children.at(-1).onclick();assert.deepEqual(posts,[]);
});

test('graphical studio retains all deployed editor and simulator capabilities',()=>{
 for(const id of ['sim-place','sim-weather','sim-mode','phone','desktop','prev','next','month','chosen','occurrences','strength'])
   assert.equal([...adminHtml.matchAll(new RegExp('id="'+id+'"','g'))].length,1,id+' must exist exactly once');
 for(const name of ['light','dark','effect','intensity','weather','asset'])
   assert.match(adminHtml,new RegExp('name="'+name+'"'));
 assert.match(adminJs,/result\.onRead/);
 assert.match(adminJs,/drawStudio\(at,candidate\)/);
});

test('scene previews fit their native landscape aspect rather than fixed image height',()=>{
 assert.match(adminHtml,/\.scene-card img\{[^}]*height:auto[^}]*aspect-ratio:16\/9/);
 assert.match(adminHtml,/\.preview-card img\{[^}]*height:auto[^}]*aspect-ratio:16\/9/);
});
