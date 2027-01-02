import {test} from 'node:test';
import assert from 'node:assert/strict';
import {once} from 'node:events';
import {server} from './server.mjs';
import {keyFor,homeAssistant} from './adapters.mjs';

for(const [mode,key,expected] of [['tizen','BACK','KEY_RETURN'],['yaos','ENTER','23'],['salut','VOLUME_UP','24'],['samsung','CHANNEL_UP','KEY_CHUP'],['vidaa','ENTER','ok'],['apple','ENTER','select'],['lg','VOLUME_DOWN','VOLUMEDOWN']]){
 test(mode,async()=>{
  assert.equal(keyFor(mode,key),expected);
  for(const bad of ['__proto__','HOME;','constructor',null,{}])assert.throws(()=>keyFor(mode,bad));
  if(['yaos','salut','tizen'].includes(mode))return;
  let call,body;
  const tv=homeAssistant(mode,{HA_TOKEN:'fixture',HA_URL:'http://127.0.0.1:8123',HA_PLAYER:'media_player.tv',HA_REMOTE:'remote.tv'},async(url,params)=>{
   call=url;body=params.body&&JSON.parse(params.body);
   return Response.json({state:'on',attributes:{source_list:['YouTube']}});
  });
  assert.deepEqual(await tv.apps(),[{id:'YouTube',title:'YouTube'}]);
  await tv.key(key);
  assert.equal(mode==='lg'?body.button:body.command[0],expected);
  assert.ok(call.endsWith(mode==='lg'?'webostv/button':'remote/send_command'));
  await assert.rejects(tv.launch('other'));
  await tv.launch('YouTube');
  assert.equal((await tv.inputs())[0].id,'YouTube');
  await tv.input('YouTube');
  assert.equal(body.source,'YouTube');
  await tv.key('POWER');assert.ok(call.endsWith('media_player/turn_off'));
 });
}
test('pairing, origin, tokens, static files and commands',async t=>{
 let pin,seen=[];
 const app=server({key:k=>seen.push(k),apps:async()=>[]},'apple',p=>pin=p);
 app.listen(0,'127.0.0.1');await once(app,'listening');
 t.after(()=>app.close());
 const origin='http://127.0.0.1:'+app.address().port;
 const post=(body,token='',from=origin)=>fetch(origin+'/api',{method:'POST',headers:{Origin:from,'Content-Type':'application/json','X-Remote-Token':token},body:JSON.stringify(body)}).then(r=>r.json());
 assert.match(await (await fetch(origin)).text(),/ТВ Пульт/);
 assert.equal((await fetch(origin+'/server.mjs')).status,403);
 const pair={op:'pair',pin};
 assert.equal((await post(pair,'','http://example.org')).ok,false);
 const {token}=await post(pair);assert.equal(token.length,64);
 assert.equal((await post(pair)).ok,false);
 const cmd={op:'key',key:'HOME'};
 assert.ok((await post(cmd)).auth);
 assert.deepEqual(seen,[]);
 assert.equal((await post({op:'apps'},token)).bridge,'Apple TV');
 assert.ok((await post(cmd,token)).ok);
 assert.deepEqual(seen,['HOME']);
 assert.equal((await post({op:'pointer'},token)).ok,false);
});
test('Samsung and LG socket handshake and remote key',async t=>{
 const sockets=[];
 class MockSocket{
  static OPEN=1;
  readyState=1;
  constructor(url){
   this.url=url;sockets.push(this);
   queueMicrotask(()=>{
    this.onopen?.();
    if(String(url).includes(':8001/'))this.receive({event:'ms.channel.connect'});
   });
  }
  receive(msg){this.onmessage({data:JSON.stringify(msg)})}
  send(raw){
   this.last=raw;
   if(!raw.startsWith('{'))return;
   const msg=JSON.parse(raw);
   if(msg.type==='register')this.receive({type:'registered'});
   else if(msg.uri)this.receive({type:'response',id:msg.id,payload:{socketPath:'ws://192.168.1.2:3000/input',devices:[{label:'PC',id:'HDMI_2'}],launchPoints:[{title:'App',id:'a'}]}});
  }
 }
 const old=globalThis.WebSocket;
 globalThis.WebSocket=MockSocket;
 t.after(()=>{globalThis.WebSocket=old});
 const {adapter}=await import('./adapters.mjs');
 const samsung=await adapter('tizen','192.168.1.2');
 await samsung.key('VOLUME_UP');
 assert.equal(JSON.parse(sockets[0].last).params.DataOfCmd,'KEY_VOLUP');
 const lg=await adapter('webos','192.168.1.2');
 await lg.key('ENTER');
 assert.equal(sockets.at(-1).last,'type:button\nname:ENTER\n\n');
 assert.equal((await lg.apps())[0].id,'a');
 assert.deepEqual(await lg.inputs(),[{title:'PC',id:'HDMI_2'}]);
 await assert.rejects(lg.input('HDMI_3'));
 await lg.input('HDMI_2');
 assert.equal(JSON.parse(sockets[1].last).payload.inputId,'HDMI_2');
 await lg.launch('a');
 assert.equal(JSON.parse(sockets[1].last).payload.id,'a');
});
