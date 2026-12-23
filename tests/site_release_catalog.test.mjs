import test from 'node:test';
import assert from 'node:assert/strict';
import { selectReleases } from '../site/release-catalog.mjs';

const root = 'https://github.com/hazhanhasani/noraproxy/releases/download/';
const file = (tag, name, size=1_000_000) => ({
  name, state: 'uploaded', size, browser_download_url: root + tag + '/' + name
});
function android(version, opts={}) {
  const tag = 'v'+version, name = 'NoraProxy-'+version+'.apk';
  return {tag_name:tag, draft:false, prerelease:false, assets:[
    file(tag,name), file(tag,name+'.sha256',90),
    file(tag,'NoraLite-'+version+'-arm64-v8a.apk',500_000),
    file(tag,'NoraLite-'+version+'-arm64-v8a.apk.sha256',90)
  ], ...opts};
}
function windows(version, preview=false, opts={}) {
  const tag='windows-'+(preview?'preview-':'')+'v'+version;
  const names=preview?['NoraProxy-Xray-Setup-'+version+'-win-x64.exe','NoraProxy-Setup-'+version+'-win-x64.exe']:
    ['NoraProxy-Setup-'+version+'-win-x64.msi'];
  return {tag_name:tag,draft:false,prerelease:preview,assets:names.flatMap(n=>[file(tag,n),file(tag,n+'.sha256',90)]),...opts};
}

test('discovery selects newest stable Android even when Windows is latest overall',()=>{
  const results=selectReleases([windows('1.2.0'),android('0.4.0'),android('0.3.9'),android('999.0.0',{prerelease:true})]);
  assert.equal(results.android.version,'0.4.0');
  assert.equal(results.windows.version,'1.2.0');
  assert.equal(results.windows.channel,'stable');
  assert.equal(results.android.packages.length,2);
});
test('newer complete preview replaces static Windows fallback; stable takes precedence',()=>{
  let results=selectReleases([windows('0.2.7',true),windows('0.2.6',true)]);
  assert.equal(results.windows.version,'0.2.7');
  assert.equal(results.windows.channel,'preview');
  assert.ok(results.windows.desktop);
  results=selectReleases([windows('0.3.1',true),windows('0.3.0')]);
  assert.equal(results.windows.channel,'stable');
});
test('no downgrade, no missing hashes, no untrusted URLs or drafts',()=>{
  const a=android('0.4.1'); a.assets[1].browser_download_url='https://example.org/fake';
  const w=windows('0.2.9',true); w.assets.pop();
  const oversized=windows('0.3.0'); oversized.assets[1].size=5000;
  let result=selectReleases([a,w,oversized,android('0.3.7'),windows('0.2.5',true),android('0.5.0',{draft:true})]);
  assert.deepEqual(result,{android:null,windows:null});
});
test('invalid API shapes do not break fallbacks',()=>{
  for (const feed of [null,{},'bad', [null,{}, {tag_name:'v9007199254740993.0.0',draft:false,prerelease:false,assets:[]}]])
    assert.deepEqual(selectReleases(feed),{android:null,windows:null});
});
test('unsafe lite package omitted; valid full remains',()=>{
  const a=android('0.3.9');a.assets[3].size=99999;
  assert.equal(selectReleases([a]).android.packages.length,1);
});
