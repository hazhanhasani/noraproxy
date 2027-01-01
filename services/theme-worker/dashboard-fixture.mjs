// Offline browser test server. No D1, signing key, network service or mutations.
import http from 'node:http';
import worker from './worker.mjs';
const env={ADMIN_AUD:'fixture',OWNER_EMAIL:'owner@example.invalid'};
const ctx={access:{aud:'fixture',getIdentity:async()=>({email:env.OWNER_EMAIL})}};
const scenes='nora yalda nowruz new-year spring summer autumn winter sanandaj rasht tehran isfahan shiraz tabriz caspian gulf desert'.split(' ');
const rule={id:'winter-sample',sceneId:'winter',priority:80,startsAt:'2026-12-01T00:00:00Z',endsAt:'2027-03-01T00:00:00Z'};
const custom={id:'custom-sample',sceneId:'nowruz',priority:90,startsAt:'2027-03-20T00:00:00Z',endsAt:'2027-03-24T00:00:00Z',country:'IR',light:'ABCDEF',dark:'112233',effect:'petals',intensity:73,weather:'hide'};
const state={version:2,revision:1,pendingAt:null,scenes,activeRules:[rule],draft:[rule,custom],history:[{revision:1,reason:'publish'}]};
const server=http.createServer(async(req,res)=>{
 try{
  const url=new URL(req.url,'http://127.0.0.1:8217');
  if(req.method!=='GET'){res.writeHead(405);res.end('read-only QA fixture');return;}
  if(url.pathname==='/admin/api/state'||url.pathname==='/admin/api/assets'){
   res.writeHead(200,{'content-type':'application/json','cache-control':'no-store'});
   res.end(JSON.stringify(url.pathname.endsWith('/state')?state:{assets:[]}));return;
  }
  const output=await worker.fetch(new Request(new URL(url.pathname, "https://nora.invalid")),env,ctx);
  res.writeHead(output.status,Object.fromEntries(output.headers));
  res.end(Buffer.from(await output.arrayBuffer()));
 }catch{res.writeHead(500);res.end('fixture error');}
});
server.listen(8217,'127.0.0.1',()=>console.log('read-only visual fixture ready'));
