import {keyFor} from './adapters.mjs';

export async function webos(ip){
 const ws=new WebSocket('ws://'+ip+':3000/');
 const pending=new Map();
 let counter=0,buttons,apps=[];
 function request(uri,payload={}){
  return new Promise((resolve,reject)=>{
   if(ws.readyState!==WebSocket.OPEN)return reject(Error('Связь с LG потеряна'));
   const id='r'+(++counter);
   const timer=setTimeout(()=>{pending.delete(id);reject(Error('LG не ответил'))},3000);
   pending.set(id,msg=>{
    clearTimeout(timer);
    if(msg.type==='response'&&msg.payload&&msg.payload.returnValue!==false)resolve(msg.payload);
    else reject(Error('LG отклонил команду'));
   });
   ws.send(JSON.stringify({id,type:'request',uri:'ssap://'+uri,payload}));
  });
 }
 await new Promise((resolve,reject)=>{
  const timer=setTimeout(()=>{ws.close();reject(Error('LG не подтвердил доступ'))},45000);
  ws.onerror=ws.onclose=()=>{
   clearTimeout(timer);buttons?.close();
   for(const finish of pending.values())finish({});
   pending.clear();
   reject(Error('Нет связи с webOS на порту 3000'));
  };
  ws.onopen=()=>{
   console.log('Подтвердите доступ на LG');
   const permissions=['LAUNCH','CONTROL_AUDIO','CONTROL_POWER','CONTROL_INPUT_TV','CONTROL_INPUT_MEDIA_PLAYBACK','CONTROL_MOUSE_AND_KEYBOARD','READ_INSTALLED_APPS'];
   ws.send(JSON.stringify({id:'pair',type:'register',payload:{pairingType:'PROMPT',manifest:{manifestVersion:1,appVersion:'1.0',permissions}}}));
  };
  ws.onmessage=e=>{
   let m;try{m=JSON.parse(e.data)}catch{return}
   if(m.type==='registered'){clearTimeout(timer);resolve();return}
   if(m.type==='error'&&m.id==='pair'){ws.close();return}
   pending.get(m.id)?.(m);pending.delete(m.id);
  };
 });
 const {socketPath}=await request('com.webos.service.networkinput/getPointerInputSocket');
 const url=new URL(socketPath);
 if(url.protocol!=='ws:'||url.hostname!==ip||!['3000','3001'].includes(url.port)||url.username||url.password)throw Error('LG вернул неподдерживаемый адрес управления');
 buttons=new WebSocket(url);
 await new Promise((resolve,reject)=>{
  const timer=setTimeout(()=>reject(Error('LG не открыл канал кнопок')),5000);
  buttons.onopen=()=>{clearTimeout(timer);resolve()};
  buttons.onerror=()=>{clearTimeout(timer);reject(Error('Кнопки LG недоступны'))};
 });
 return {
  async inputs(){
   const list=await request('tv/getExternalInputList');
   return (list.devices||[]).filter(d=>d.id).map(d=>({id:d.id,title:d.label||d.id}));
  },
  async input(id){
   if(!(await this.inputs()).some(d=>d.id===id))throw Error('Обновите список входов');
   return request('tv/switchInput',{inputId:id});
  },
  async apps(){
   try{
    const reply=await request('com.webos.applicationManager/listLaunchPoints');
    apps=reply.launchPoints.filter(a=>a.visible!==false&&a.id&&a.title).map(({id,title})=>({id,title}));
   }catch{apps=[]}
   return apps;
  },
  launch(id){
   if(!apps.some(a=>a.id===id))throw Error('Обновите список приложений');
   return request('system.launcher/launch',{id});
  },
  key(key){
   const code=keyFor('lg',key);
   const actions=new Map([['POWER','system/turnOff'],['VOLUME_UP','audio/volumeUp'],['VOLUME_DOWN','audio/volumeDown'],
    ['CHANNEL_UP','tv/channelUp'],['CHANNEL_DOWN','tv/channelDown'],['PLAY','media.controls/play'],['PAUSE','media.controls/pause']]);
   if(actions.has(key))return request(actions.get(key));
   if(buttons.readyState!==WebSocket.OPEN)throw Error('Связь с LG потеряна. Перезапустите мост');
   buttons.send('type:button\nname:'+code+'\n\n');
  }
 };
}
