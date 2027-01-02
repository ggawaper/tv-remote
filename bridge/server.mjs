import {createServer} from 'node:http';
import {randomBytes,randomInt} from 'node:crypto';

import {readFile} from 'node:fs/promises';



export const names={webos:'LG webOS',apple:'Apple TV',lg:'LG webOS',samsung:'Samsung',tizen:'Samsung',vidaa:'VIDAA',yaos:'Яндекс ТВ',salut:'Салют ТВ'};
const files={'/index.html':'text/html','/style.css':'text/css','/app.js':'text/javascript','/sw.js':'text/javascript',
 '/manifest.webmanifest':'application/manifest+json','/180.png':'image/png','/192.png':'image/png','/512.png':'image/png'};
export function server(tv,mode,issue){
 const tokens=new Set();
 let failures=0,expires,pin,queued=0,chain=Promise.resolve();
 function rotate(){
  failures=0;expires=Date.now()+300000;
  pin=String(randomInt(100000000)).padStart(8,'0');issue(pin);
 }
 rotate();
 const app=createServer({requestTimeout:6000},async(req,res)=>{
  res.setHeader('Cache-Control','no-store');
  res.setHeader('X-Frame-Options','DENY');
  const host=req.socket.localAddress+':'+req.socket.localPort;
  const reply=(obj,status=200)=>{
   res.writeHead(status,{'Content-Type':'application/json'});
   res.end(JSON.stringify(obj));
  };
  if(req.headers.host!==host)return reply({ok:false},403);
  const path=req.url==='/'?'/index.html':req.url;
  if(req.method==='GET'&&Object.hasOwn(files,path)){
   try{
    const bytes=await readFile(new URL('../pwa/docs'+path,import.meta.url));
    res.setHeader('Content-Type',files[path]);return res.end(bytes);
   }catch{return reply({ok:false},404)}
  }
  if(req.method!=='POST'||path!=='/api'||req.headers.origin!=='http://'+host||
   req.headers['content-type']?.split(';')[0]!=='application/json')return reply({ok:false},403);
  try{
   const chunks=[];let size=0;
   for await(const part of req){size+=part.length;if(size>4096)return reply({ok:false},413);chunks.push(part)}
   const data=JSON.parse(Buffer.concat(chunks).toString());
   const ok=extra=>reply({ok:true,bridge:names[mode],...extra});
   if(data.op==='pair'){
    if(Date.now()>expires||data.pin!==pin){
     if(++failures>=5||Date.now()>expires)rotate();
     return reply({ok:false,error:'Проверьте текущий код на ПК'});
    }
    const token=randomBytes(32).toString('hex');
    tokens.add(token);rotate();return ok({token});
   }
   if(!tokens.has(req.headers['x-remote-token']))return reply({ok:false,auth:true,error:'Введите код с ПК'},401);
   if(data.op==='focus')return ok({field:0});
   if(data.op==='apps')return ok({apps:await tv.apps()});
   if(data.op==='inputs')return ok({inputs:tv.inputs?await tv.inputs():[]});
   if(data.op==='input'&&typeof tv.input!=='function')return reply({ok:false,error:'Выберите источник на ТВ'});
   if(!['key','launch','input'].includes(data.op))return reply({ok:false,error:'Функция недоступна через мост'});
   if(queued>=6)throw Error('Дождитесь ответа ТВ');
   queued++;
   const run=chain.then(()=>data.op==='key'?tv.key(data.key):data.op==='input'?tv.input(data.id):tv.launch(data.id));
   chain=run.catch(()=>{});
   try{await run;return ok({})}finally{queued--}
  }catch(e){reply({ok:false,error:/^(Home Assistant|Эта кнопка|Связь с (Samsung|LG)|LG |Обновите список|Телевизор недоступен)/.test(e.message)?e.message:'Ошибка команды. Проверьте подключение ТВ на ПК'})}
 });
 app.rotate=rotate;
 return app;
}
