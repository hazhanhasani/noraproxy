import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, mkdtempSync, writeFileSync, mkdirSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { spawnSync } from 'node:child_process';
const base = 'https://github.com/hazhanhasani/noraproxy/releases/download/';
const file = (tag, name, size=1_000_000) => ({
  name, state:'uploaded', size, browser_download_url:base+tag+'/'+name
});
function android(version, opts={}) {
  const tag='v'+version, name='NoraProxy-'+version+'.apk';
  return {tag_name:tag,draft:false,prerelease:false,assets:[file(tag,name),file(tag,name+'.sha256',90)],...opts};
}
function windows(version, preview=false, opts={}) {
  const tag='windows-'+(preview?'preview-':'')+'v'+version;
  const names=preview?['NoraProxy-Setup-'+version+'-win-x64.exe','NoraProxy-Xray-Setup-'+version+'-win-x64.exe']:
    ['NoraProxy-Setup-'+version+'-win-x64.msi'];
  return {tag_name:tag,draft:false,prerelease:preview,assets:names.flatMap(n=>[file(tag,n),file(tag,n+'.sha256',90)]),...opts};
}
function run(pages, root, extra=[]) {
  const input=join(root,'input.json');
  writeFileSync(input, JSON.stringify(pages));
  return spawnSync(process.execPath,['scripts/sync_readme_badges.mjs',input,join(root,'badges'),join(root,'README.md'),...extra],{encoding:'utf8'});
}
function fixture(t) {
  const root=mkdtempSync(join(tmpdir(),'nora-readme-test-'));
  t.after(()=>rmSync(root,{recursive:true,force:true}));
  mkdirSync(join(root,'badges'));
  writeFileSync(join(root,'README.md'),'outside-before\n<!-- nora-release-badges:start -->\nold\n<!-- nora-release-badges:end -->\noutside-after\n');
  for(const name of ['download-android.svg','download-windows.svg'])
    writeFileSync(join(root,'badges',name),'last known good');
  return root;
}
const readBadge=(root,name)=>readFileSync(join(root,'badges',name),'utf8');

test('select platform releases independently across pages; skip drafts and malformed assets', t=>{
  const root=fixture(t);
  const a=android('0.4.2'); a.assets[1].browser_download_url='https://invalid.example/a.sha256';
  const w=windows('0.2.9',true); w.assets.pop();
  const result=run([[windows('0.2.6',true),android('0.3.8'),a,w],
    [android('0.3.10'), android('0.4.0',{prerelease:true}),android('0.5.0',{draft:true}),windows('0.2.7',true)]],root);
  assert.equal(result.status,0,result.stderr);
  assert.match(readBadge(root,'download-android.svg'),/STABLE · v0\.3\.10/);
  assert.match(readBadge(root,'download-windows.svg'),/PREVIEW · v0\.2\.7/);
  const readme=readFileSync(join(root,'README.md'),'utf8');
  assert.match(readme,/alt="اندروید · نسخهٔ پایدار ۰٫۳٫۱۰"/);
  assert.match(readme,/alt="ویندوز x64 · پیش‌نمایش ۰٫۲٫۷"/);
  assert.ok(readme.startsWith('outside-before\n'));
  assert.ok(readme.endsWith('outside-after\n'));
});
test('Windows Stable takes precedence over Preview without conflating Android',t=>{
  const root=fixture(t);
  const result=run([[windows('1.0.0',true),windows('0.3.0'),android('0.3.9')]],root);
  assert.equal(result.status,0,result.stderr);
  assert.match(readBadge(root,'download-windows.svg'),/STABLE · v0\.3\.0/);
  assert.match(readBadge(root,'download-android.svg'),/STABLE · v0\.3\.9/);
  const before=readBadge(root,'download-windows.svg');
  assert.equal(run([[windows('0.3.0'),android('0.3.9')]],root,['--check']).status,0);
  assert.equal(before,readBadge(root,'download-windows.svg'));
});
test('malformed, incomplete or empty feed leaves both last known badges untouched',t=>{
  const root=fixture(t);
  for (const feed of [null,{},[],[[android('0.3.9')]],[[windows('0.2.7',true)]],
    [[android('0.3.9'),windows('0.2.7',true)],null]]) {
    const result=run(feed,root);
    assert.notEqual(result.status,0);
    assert.equal(readBadge(root,'download-android.svg'),'last known good');
    assert.equal(readBadge(root,'download-windows.svg'),'last known good');
    assert.match(readFileSync(join(root,'README.md'),'utf8'),/\nold\n/);
  }
});
test('README uses independent official platform links and a safe animated hero',()=>{
  const readme=readFileSync('README.md','utf8');
  assert.match(readme,/href="https:\/\/hazhanhasani\.github\.io\/noraproxy\/#download"/);
  assert.match(readme,/href="https:\/\/hazhanhasani\.github\.io\/noraproxy\/#windows-download"/);
  assert.doesNotMatch(readme,/releases\/(?:latest|tag\/windows-preview-v[0-9.]+)/);
  const hero=readFileSync('assets/readme/noraproxy-public.svg','utf8');
  assert.match(hero,/@media\s*\(prefers-reduced-motion:\s*reduce\)/);
  assert.match(hero,/@keyframes\s+/);
  assert.doesNotMatch(hero,/\binfinite\b|<script\b|<foreignObject\b|\bon(?:load|click|mouseover)\s*=|\b(?:href|src)\s*=/i);
  assert.match(hero,/<title[^>]*>NoraProxy<\/title>/);
  assert.match(hero,/<desc[^>]*>/);
});

test('ambiguous generated block fails closed',t=>{
  const root=fixture(t);
  writeFileSync(join(root,'README.md'),'<!-- nora-release-badges:start --><!-- nora-release-badges:start --><!-- nora-release-badges:end -->');
  const result=run([[android('0.3.8'),windows('0.2.6',true)]],root);
  assert.notEqual(result.status,0);
  assert.equal(readBadge(root,'download-android.svg'),'last known good');
});
test('workflow isolates untrusted PRs from main branch refresh and allows retries',()=>{
  const workflow=readFileSync('.github/workflows/readme-live.yml','utf8');
  assert.match(workflow,/release:\s*\n\s*types: \[published, edited, unpublished, deleted\]/);
  assert.match(workflow,/workflow_run:/);
  assert.match(workflow,/schedule:/);
  assert.match(workflow,/github\.event_name != 'pull_request'/);
  assert.match(workflow,/github\.event_name != 'workflow_dispatch' \|\| github\.ref == 'refs\/heads\/main'/);
  assert.match(workflow,/head_repository\.full_name == github\.repository/);
  assert.match(workflow,/head_branch == 'main'/);
  assert.match(workflow,/ref: main/);
  assert.match(workflow,/gh api --paginate --slurp/);
  assert.match(workflow,/git push origin HEAD:main/);
  assert.doesNotMatch(workflow,/git push .*--force|pull_request_target/);
});

test('README uses a real animated GIF supported by GitHub image rendering',()=>{
  const readme=readFileSync('README.md','utf8');
  assert.match(readme,/<img src="assets\/readme\/noraproxy-motion.gif"/);
  assert.match(readme,/<a href="assets\/readme\/noraproxy-static.png">/);
  const gif=readFileSync('assets/readme/noraproxy-motion.gif');
  assert.equal(gif.subarray(0,6).toString(),'GIF89a');
  assert.ok(gif.length < 1_500_000,'banner download must remain lightweight');
  let i=13;
  if(gif[10]&128) i+=3*(2**((gif[10]&7)+1));
  let frames=0, loops=false;
  while(i<gif.length){
    const tag=gif[i++];
    if(tag===0x3b) break;
    if(tag===0x21){
      const label=gif[i++];
      if(label===0xff && gif.subarray(i+1,i+12).toString()==='NETSCAPE2.0') loops=true;
    } else if(tag===0x2c){
      frames++;
      const flags=gif[i+8]; i+=9;
      if(flags&128) i+=3*(2**((flags&7)+1));
      i++;
    } else assert.fail('invalid GIF block');
    while(i<gif.length){const size=gif[i++];if(!size)break;i+=size;}
  }
  assert.ok(frames>=24,'expected many actual animation frames');
  assert.ok(loops,'GIF should include a looping animation');
});

test('cohesive README uses a compact visual hierarchy, with two animated brand panels',()=>{
  const readme=readFileSync('README.md','utf8');
  assert.match(readme,/<img src="assets\/readme\/noraproxy-motion.gif"/);
  assert.match(readme,/<img src="assets\/readme\/nora-product-motion.gif"/);
  assert.doesNotMatch(readme,/section-(intro|features|download|community)\.gif/);
  const files=['noraproxy-motion.gif','nora-product-motion.gif'];
  let total=0;
  for(const name of files){
    const gif=readFileSync('assets/readme/'+name);
    assert.equal(gif.subarray(0,6).toString(),'GIF89a');
    total+=gif.length;
    let i=13, frames=0, loop=false;
    if(gif[10]&128) i+=3*(2**((gif[10]&7)+1));
    while(i<gif.length){
      const tag=gif[i++];
      if(tag===0x3b) break;
      if(tag===0x21){
        const label=gif[i++];
        if(label===0xff && gif.subarray(i+1,i+12).toString()==='NETSCAPE2.0') loop=true;
      } else if(tag===0x2c){
        frames++;
        const flags=gif[i+8]; i+=9;
        if(flags&128) i+=3*(2**((flags&7)+1));
        i++;
      } else assert.fail('invalid GIF block');
      while(i<gif.length){const size=gif[i++];if(!size)break;i+=size;}
    }
    assert.ok(frames>=24 && loop,'not actually animated: '+name);
  }
  assert.ok(total<1_500_000,'artwork must stay lightweight');
  assert.match(readme,/## قابلیت‌های اصلی/);
  assert.match(readme,/## دریافت و نصب برنامه/);
  assert.match(readme,/## حریم خصوصی و گزارش مشکلات/);
  assert.match(readme,/<!-- nora-release-badges:start -->/);
});
