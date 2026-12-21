import assert from 'node:assert/strict';
import {test} from 'node:test';
import {DatabaseSync} from 'node:sqlite';
import {deflateSync} from 'node:zlib';
import {readFileSync} from 'node:fs';
import worker from './worker.mjs';

const migration=readFileSync(new URL('./assets.sql',import.meta.url),'utf8');
function fixture() {
 const db=new DatabaseSync(':memory:');
 db.exec(migration);
 const env={ADMIN_AUD:'nora',OWNER_EMAIL:'owner@example.invalid',THEME_DB:{prepare(sql) {
  const stmt=db.prepare(sql);
  let args=[];
  return {bind(...p){args=p.map(x=>x instanceof ArrayBuffer ? new Uint8Array(x) : x);return this},async run(){return {meta:{changes:Number(stmt.run(...args).changes)}}},
  async first(){const row=stmt.get(...args);return row?.data ? {...row,data:Array.from(row.data)} : row??null},async all(){return {results:stmt.all(...args)}}};
 }}};
 const auth={access:{aud:'nora',getIdentity:async()=>({email:'owner@example.invalid'})}};
 const op=(path,{method='GET',body,ctx=auth,origin='https://nora.invalid',headers={}}={})=>
  worker.fetch(new Request('https://nora.invalid'+path,{method,body,headers:{...headers,origin}}),env,ctx);
 return {op,db};
}
const crcTab=Array.from({length:256},(_,i)=>{for(let j=0;j<8;j++)i=(i>>>1)^((i&1)?0xedb88320:0); return i;});
function chunk(tag,body) {
 const out=Buffer.alloc(12+body.length);
 out.writeUInt32BE(body.length);out.write(tag,4);body.copy(out,8);let crc=-1;
 for(const b of out.subarray(4,out.length-4))crc=crcTab[(crc^b)&255]^(crc>>>8);
 out.writeUInt32BE((crc^-1)>>>0,out.length-4);return out;
}
function png({width=1,height=1,pixels=Buffer.from([0,10,20,30,255]),extras=[]}={}) {
 const hdr=Buffer.alloc(13);hdr.writeUInt32BE(width);hdr.writeUInt32BE(height,4);hdr.set([8,6,0,0,0],8);
 return Buffer.concat([Buffer.from('89504e470d0a1a0a','hex'),chunk('IHDR',hdr),...extras,chunk('IDAT',deflateSync(pixels)),chunk('IEND',Buffer.alloc(0))]);
}
const upload={method:'POST',headers:{'content-type':'image/png'}};
const publish={method:'POST',headers:{'content-type':'application/json'},body:'{}'};
const storeAsset=(op,body=png())=>op('/admin/api/assets',{...upload,body});
test('never grants an unauthenticated user access to assets staging',async()=>{
 const {op}=fixture();
 for(const path of ['/admin/assets','/admin/assets.js','/admin/api/assets'])
  assert.equal((await op(path,{ctx:{}})).status,403);
 assert.equal((await op('/admin/api/assets',{...upload,body:png(),ctx:{}})).status,403);
 assert.equal((await op('/admin/api/assets',{...upload,body:png(),origin:'https://other.invalid'})).status,403);
});
test('content addressing, visibility promotion and immutable PNG reads',async()=>{
 const {op}=fixture();
 const bytes=png();
 const result=await storeAsset(op,bytes);
 assert.equal(result.status,201);
 const asset=await result.json();
 assert.match(asset.digest,/^[a-f0-9]{64}$/);
 assert.equal(asset.digest,Buffer.from(await crypto.subtle.digest('SHA-256',bytes)).toString('hex'));
 assert.equal(asset.width,1);
 const name=asset.digest+'.png';
 const pub='/v1/themes/assets/'+name;
 assert.equal((await op(pub,{ctx:{}})).status,404);
 const duplicate=await storeAsset(op,bytes);
 assert.equal(duplicate.status,200);
 assert.equal((await duplicate.json()).digest,asset.digest);
 const own='/admin/api/assets/'+name;
 assert.equal((await op(own)).headers.get('cache-control'),'no-store');
 assert.equal((await op(own,{ctx:{}})).status,403);
 assert.equal((await op('/admin/api/assets/'+asset.digest+'/publish',publish)).status,200);
 const response=await op(pub,{ctx:{}});
 assert.equal(response.headers.get('content-type'),'image/png');
 assert.match(response.headers.get('cache-control'),/immutable/);
 assert.deepEqual(Buffer.from(await response.arrayBuffer()),bytes);
 assert.equal((await op(pub,{ctx:{},headers:{'if-none-match':response.headers.get('etag')}})).status,304);
 assert.equal((await op(pub+'?coordinates=42',{ctx:{}})).status,404);
 const head=await op(pub,{ctx:{},method:'HEAD'});
 assert.equal(await head.text(),'');
 assert.equal(head.headers.get('content-length'),String(bytes.length));
});
test('invalid byte streams, wrong mime, metadata, checksum and decompression overflow are refused',async()=>{
 const {op}=fixture();
 const broken=png(); broken[broken.length-1]^=1;
 for(const value of [Buffer.from('<svg/>'),broken,png({width:1025}),png({pixels:Buffer.alloc(10000)}),png({pixels:Buffer.alloc(8*1024*1024)}),
   png({pixels:Buffer.from([5,10,20,30,255])}),png({extras:[chunk('tEXt',Buffer.from('secret'))]}),Buffer.alloc(262145)])
  assert.equal((await storeAsset(op,value)).status,400);
 assert.equal((await op('/admin/api/assets',{method:'POST',body:png(),headers:{'content-type':'image/jpeg'}})).status,400);
 assert.deepEqual((await (await op('/admin/api/assets')).json()).assets,[]);
});
test('capacity is enforced without dropping old graphics',async()=>{
 const {op,db}=fixture();
 const q=db.prepare("INSERT INTO theme_assets(digest, data, bytes, width, height, created_ms) VALUES(?, ?, ?, 1, 1, 1)");
 const bytes=png();
 for(let i=0;i<48;i++)q.run(i.toString(16).padStart(64,'0'),bytes,bytes.length);
 assert.equal((await storeAsset(op)).status,409);
 assert.equal((await (await op('/admin/api/assets')).json()).assets.length,48);
});
