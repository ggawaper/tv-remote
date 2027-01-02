import {execFile} from 'node:child_process';
import {promisify} from 'node:util';
import {isIPv4} from 'node:net';
import {join} from 'node:path';

export const local = ip => isIPv4(ip) && /^(10\.|192\.168\.|172\.(1[6-9]|2\d|3[01])\.)/.test(ip);
const android = {HOME:3,BACK:4,UP:19,DOWN:20,LEFT:21,RIGHT:22,ENTER:23,VOLUME_UP:24,VOLUME_DOWN:25,
 POWER:26,DELETE:67,MENU:82,PLAY_PAUSE:85,STOP:86,REWIND:89,FASTFORWARD:90,PLAY:126,PAUSE:127,
 MUTE:164,INFO:165,CHANNEL_UP:166,CHANNEL_DOWN:167,GUIDE:172,INPUT_HUB:178,RED:183,GREEN:184,YELLOW:185,BLUE:186};
for(let i=0;i<10;i++) android[i]=7+i;
const samsung = {BACK:'RETURN',VOLUME_UP:'VOLUP',VOLUME_DOWN:'VOLDOWN',CHANNEL_UP:'CHUP',CHANNEL_DOWN:'CHDOWN',
 INPUT_HUB:'SOURCE',FASTFORWARD:'FF',REWIND:'REWIND',PLAY_PAUSE:'PLAYPAUSE'};
const apple = {ENTER:'select',BACK:'menu',MENU:'top_menu',REWIND:'skip_backward',FASTFORWARD:'skip_forward'};
const unsupported=()=>{throw Error('Эта кнопка недоступна на выбранной платформе')};
export function keyFor(mode,key){
 if(typeof key!=='string'||!Object.hasOwn(android,key))return unsupported();
 if(mode==='yaos'||mode==='salut')return String(android[key]);
 if(mode==='samsung'||mode==='tizen')return key==='DELETE'?unsupported():'KEY_'+(samsung[key]||key);
 if(mode==='lg')return /^(DELETE|INPUT_HUB)$/.test(key)?unsupported():key.replaceAll('_','');
 if(mode==='apple')return apple[key]||(/^(HOME|UP|DOWN|LEFT|RIGHT|PLAY|PAUSE|VOLUME_UP|VOLUME_DOWN)$/.test(key)?key.toLowerCase():unsupported());
 if(mode==='vidaa')return key==='ENTER'?'ok':/^(HOME|BACK|UP|DOWN|LEFT|RIGHT|MENU|MUTE|PLAY|PAUSE)$/.test(key)?key.toLowerCase():'KEY_'+key;
 return unsupported();
}

export function homeAssistant(mode,env,request=fetch){
 const {HA_URL,HA_TOKEN,HA_PLAYER:player,HA_REMOTE:remote}=env;
 const url=new URL(HA_URL);
 if(!(url.protocol==='https:' || (url.protocol==='http:' && (local(url.hostname)||url.hostname==='127.0.0.1')))||
 !HA_TOKEN||!/^media_player\.\w+$/.test(player)||(mode!=='lg'&&!/^remote\.\w+$/.test(remote)))throw Error('Проверьте параметры Home Assistant');
 async function api(path,body){
  const res=await request(url.origin+'/api/'+path,{method:body?'POST':'GET',redirect:'error',signal:AbortSignal.timeout(3400),
   headers:{Authorization:'Bearer '+HA_TOKEN,'Content-Type':'application/json'},body:body?JSON.stringify(body):undefined});
  if(!res.ok)throw Error('Home Assistant · HTTP '+res.status);
  return res.json();
 }
 const media=(action,data={})=>api('services/media_player/'+action,{entity_id:player,...data});
 let sources=[];
 return {
  inputs(){return this.apps()},
  input(id){return this.launch(id)},
  async apps(){
   const state=await api('states/'+player);
   if(state.state==='unavailable')throw Error('Телевизор недоступен в Home Assistant');
   sources=(state.attributes?.source_list||[]).filter(s=>typeof s==='string'&&s.length);
   return sources.map(id=>({id,title:id}));
  },
  async launch(id){
   if(!sources.includes(id))throw Error('Обновите список источников');
   await media('select_source',{source:id});
  },
  async key(key){
   if(key==='POWER')return media('turn_off');
   if(key==='PLAY_PAUSE')return media('media_play_pause');
   if(mode==='vidaa'&&['VOLUME_UP','VOLUME_DOWN'].includes(key))return media(key.toLowerCase());
   if(mode==='apple'&&key==='MUTE'){
    const muted=(await api('states/'+player)).attributes.is_volume_muted;
    if(typeof muted!=='boolean')return unsupported();
    return media('volume_mute',{is_volume_muted:!muted});
   }
   const code=keyFor(mode,key);
   return mode==='lg'?api('services/webostv/button',{entity_id:player,button:code}):
    api('services/remote/send_command',{entity_id:remote,command:[code]});
  }
 };
}

export async function adapter(mode,target){
 if(mode==='webos'&&local(target))return (await import('./webos.mjs')).webos(target);
 if(['apple','lg','samsung','vidaa'].includes(mode)){
  const ha=homeAssistant(mode,process.env);
  await ha.apps();
  return ha;
 }
 const basic={apps:async()=>[],launch:unsupported};
 if(mode==='yaos'||mode==='salut'){
  if(!local(target?.split(':')[0])||!/^([\d.]+):\d{1,5}$/.test(target)||+target.split(':')[1]>65535)throw Error('Укажите IP:порт авторизованного ТВ');
  const adb=process.env.ADB||join(process.env.USERPROFILE,'AppData/Local/Android/Sdk/platform-tools/adb.exe');
  const run=(...args)=>promisify(execFile)(adb,['-s',target,...args],{windowsHide:true,timeout:3000});
  if((await run('get-state')).stdout.trim()!=='device')throw Error('Подключите ТВ через ADB');
  return {...basic,key:key=>run('shell','input','keyevent',keyFor(mode,key))};
 }
 if(mode==='tizen'&&local(target)){
  const name=encodeURIComponent(Buffer.from('TV Remote').toString('base64'));
  const ws=new WebSocket('ws://'+target+':8001/api/v2/channels/samsung.remote.control?name='+name);
  console.log('Разрешите TV Remote на телевизоре Samsung');
  await new Promise((resolve,reject)=>{
   const fail=()=>{clearTimeout(timer);reject(Error('Нет доступа к Tizen на порту 8001. Попробуйте samsung через Home Assistant'))};
   const timer=setTimeout(()=>{fail();ws.close()},45000);
   ws.onerror=ws.onclose=fail;
   ws.onmessage=e=>{
    let msg;try{msg=JSON.parse(e.data)}catch{return}
    if(msg.event==='ms.channel.connect'){clearTimeout(timer);resolve()}
    if(msg.event==='ms.channel.unauthorized')fail();
   };
  });
  return {...basic,key(key){
   if(ws.readyState!==WebSocket.OPEN)throw Error('Связь с Samsung потеряна. Перезапустите мост');
   ws.send(JSON.stringify({method:'ms.remote.control',params:{Cmd:'Click',DataOfCmd:keyFor(mode,key),Option:'false',TypeOfRemote:'SendRemoteKey'}}));
  }};
 }
 throw Error('Режимы: webos IP, tizen IP, yaos IP:порт, salut IP:порт, apple, lg, samsung, vidaa');
}
