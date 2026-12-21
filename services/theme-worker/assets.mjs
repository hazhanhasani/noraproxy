import { assetHtml, assetJs } from './asset-admin.mjs';

const LIMIT=262144, COUNT=48, DIM=1024;
const SIG=[137,80,78,71,13,10,26,10];
const types=new Map([[0x49484452,'IHDR'],[0x49444154,'IDAT'],[0x49454e44,'IEND']]);
const table=new Uint32Array(256);
for(let i=0;i<256;i++) {
 let x=i;for(let k=0;k<8;k++)x=(x>>>1)^((x&1) ? 0xedb88320 : 0);
 table[i]=x>>>0;
}
function crc32(bytes) {
 let c=0xffffffff;
 for(const b of bytes)c=table[(c^b)&255]^(c>>>8);
 return (c^0xffffffff)>>>0;
}
function hex(bytes) {return Array.from(bytes,b=>b.toString(16).padStart(2,'0')).join('');}
class Invalid extends Error {}
function require(ok) {if(!ok)throw new Invalid();}
async function stageBytes(req,lim) {
 const n=req.headers.get('content-length');
 require(n===null||(/^[0-9]{1,8}$/.test(n)&&Number(n)<=lim));
 require(req.body);
 let offset=0;
 const bytes=new Uint8Array(lim);
 const reader=req.body.getReader();
 try{
  for(;;){
   const item=await reader.read(); if(item.done)break;
   if(offset+item.value.byteLength>lim){await reader.cancel();throw new Invalid();}
   bytes.set(item.value,offset);offset+=item.value.byteLength;
  }
 }catch{throw new Invalid();}finally{reader.releaseLock();}
 return bytes.subarray(0,offset);
}
async function validate(bytes) {
 require(bytes.byteLength>=57 && SIG.every((v,i)=>bytes[i]===v));
 const view=new DataView(bytes.buffer,bytes.byteOffset,bytes.byteLength);
 let i=8,width=0,height=0,pixelSize=0,compressedSize=0,finished=false;
 const parts=[];
 while(i+12<=bytes.length) {
  const len=view.getUint32(i), from=i+8,to=from+len;
  require(to+4<=bytes.length);
  const name=types.get(view.getUint32(i+4));
  require(name && crc32(bytes.subarray(i+4,to))===view.getUint32(to));
  if(name==='IHDR') {
   require(i===8 && len===13);
   width=view.getUint32(from);height=view.getUint32(from+4);
   require(width>=1&&width<=DIM&&height>=1&&height<=DIM);
   require(bytes[from+8]===8 && (bytes[from+9]===2||bytes[from+9]===6));
   pixelSize=bytes[from+9]===2?3:4;
   require(bytes[from+10]===0&&bytes[from+11]===0&&bytes[from+12]===0);
  } else if(name==='IDAT'){
   require(width&&len&&parts.length<128);
   parts.push(bytes.subarray(from,to));compressedSize+=len;
  } else {
   require(parts.length && len===0 && to+4===bytes.length);
   finished=true;break;
  }
  i=to+4;
 }
 require(finished);
 const compressed=new Uint8Array(compressedSize);
 let j=0;
 for(const p of parts){compressed.set(p,j);j+=p.length;}
 // Feed small compressed chunks so validation can cancel before inflating the whole stream.
 let compressedOffset=0;
 const input=new ReadableStream({pull(controller){
   if(compressedOffset===compressed.byteLength){controller.close();return;}
   const end=Math.min(compressedOffset+1024,compressed.byteLength);
   controller.enqueue(compressed.subarray(compressedOffset,end));compressedOffset=end;
 }});
 const reader=input.pipeThrough(new DecompressionStream('deflate')).getReader();
 const line=1+width*pixelSize, expected=line*height;
 let size=0,nextFilter=0;
 try{
  for(;;) {
   const item=await reader.read();if(item.done)break;
   const end=size+item.value.length;
   if(end>expected){await reader.cancel();throw new Invalid();}
   while(nextFilter<end) {
    if(item.value[nextFilter-size]>4){await reader.cancel();throw new Invalid();}
    nextFilter+=line;
   }
   size=end;
  }
  require(size===expected);
 }catch{throw new Invalid();}finally{reader.releaseLock();}
 return {width,height,digest:hex(new Uint8Array(await crypto.subtle.digest('SHA-256',bytes)))};
}

const PROPS='digest, bytes, width, height, created_ms, publish_ms';
const mime=(req)=>req.headers.get('content-type')?.split(';')[0]?.trim().toLowerCase();
const sameOrigin=(req,url)=>req.headers.get('origin')===url.origin&&req.headers.get('sec-fetch-site')!=='cross-site';

async function upload(req,db,json) {
 require(mime(req)==='image/png');
 const data=await stageBytes(req,LIMIT);
 const {width,height,digest}=await validate(data);
 const requested=await db.prepare('INSERT OR IGNORE INTO theme_assets(digest,data,bytes,width,height,created_ms) SELECT ?,?,?,?,?,? WHERE (SELECT COUNT(*) FROM theme_assets)<?')
   .bind(digest,data.slice().buffer,data.length,width,height,Date.now(),COUNT).run();
 const asset=await db.prepare('SELECT '+PROPS+' FROM theme_assets WHERE digest=?').bind(digest).first();
 if(!asset)return json({error:'asset_library_full'},409);
 return json(asset,requested.meta.changes===1?201:200);
}
function rawData(value) {
 if(value instanceof ArrayBuffer)return new Uint8Array(value);
 if(ArrayBuffer.isView(value))return new Uint8Array(value.buffer,value.byteOffset,value.byteLength);
 if(Array.isArray(value) && value.length<=LIMIT)return Uint8Array.from(value);
 return null;
}
async function sendImage(req,db,digest,publicAsset,respond,json) {
 const row=await db.prepare('SELECT data, bytes FROM theme_assets WHERE digest=?'+(publicAsset?' AND publish_ms IS NOT NULL':'')).bind(digest).first();
 if(!row)return json({error:'not_found'},404);
 const data=rawData(row.data);
 if(!data||data.length!==row.bytes||data.length>LIMIT)return json({error:'unavailable'},503);
 const etag='"sha256-'+digest+'"';
 const headers={'content-type':'image/png','cache-control':publicAsset?'public, max-age=31536000, immutable':'no-store',etag};
 if(req.headers.get('if-none-match')===etag)return respond(null,304,headers);
 return respond(req.method==='HEAD'?null:data,200,{...headers,'content-length':String(data.length)});
}

// This branch is intentionally callable only after the shared owner guard for admin requests.
export async function assetRoute(req,env,url,{respond,json,admin=false}) {
 const p=url.pathname, method=req.method;
 const match=(admin? /^\/admin\/api\/assets\/([a-f0-9]{64})\.png$/ : /^\/v1\/themes\/assets\/([a-f0-9]{64})\.png$/).exec(p);
 const db=env.THEME_DB;
 if(match&&(method==='GET'||method==='HEAD'))return await sendImage(req,db,match[1],!admin,respond,json);
 if(!admin)return null;
 if(method==='GET'&&p==='/admin/assets')return respond(assetHtml,200,{'content-type':'text/html; charset=utf-8'});
 if(method==='GET'&&p==='/admin/assets.js')return respond(assetJs,200,{'content-type':'text/javascript; charset=utf-8'});
 if(method==='GET'&&p==='/admin/api/assets'){
  const r=await db.prepare('SELECT '+PROPS+' FROM theme_assets ORDER BY created_ms DESC LIMIT '+COUNT).all();
  return json({assets:r.results});
 }
 const publish=/^\/admin\/api\/assets\/([a-f0-9]{64})\/publish$/.exec(p);
 if(method!=='POST'||(!publish&&p!=='/admin/api/assets'))return null;
 if(!sameOrigin(req,url))return json({error:'origin'},403);
 try{
  if(!publish)return await upload(req,db,json);
  require(mime(req)==='application/json');
  const data=await stageBytes(req,64);
  require(new TextDecoder().decode(data)==='{}');
  const id=publish[1];
  await db.prepare('UPDATE theme_assets SET publish_ms=? WHERE digest=? AND publish_ms IS NULL').bind(Date.now(),id).run();
  const row=await db.prepare('SELECT '+PROPS+' FROM theme_assets WHERE digest=?').bind(id).first();
  return row?json(row):json({error:'not_found'},404);
 }catch(e){
  if(e instanceof Invalid)return json({error:'invalid_asset'},400);
  throw e;
 }
}
