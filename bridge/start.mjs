import {createInterface} from 'node:readline/promises';
import {networkInterfaces} from 'node:os';
import {Writable} from 'node:stream';
import {local,adapter} from './adapters.mjs';
import {server,names} from './server.mjs';

let muted=false;
const output=new Writable({write(chunk,encoding,done){if(!muted)process.stdout.write(chunk);done()}});
const rl=createInterface({input:process.stdin,output,terminal:!!process.stdin.isTTY,historySize:0});
async function ask(q){return (await rl.question(q+' ')).trim()}
try{
 console.log('ТВ Пульт • домашний мост\nОставьте ПК включённым. Только доверенная сеть Wi-Fi (HTTP).');
 const modes=['tizen','webos','yaos','salut','apple','vidaa','samsung','lg'];
 modes.forEach((mode,i)=>console.log(i+1,names[mode],['· порт 8001','· порт 3000','· ADB','· ADB'][i]||'· Home Assistant'));
 const mode=modes[Number(await ask('Номер платформы'))-1];
 if(!mode)throw Error('Неверный номер');
 const ips=Object.values(networkInterfaces()).flat().map(i=>i.address).filter(local);
 if(!ips.length)throw Error('Нет подключения к домашней сети');
 const ip=ips.length===1?ips[0]:await ask('Введите адрес ПК из списка '+ips.join(', '));
 if(!ips.includes(ip))throw Error('Проверьте адрес ПК');
 let target;
 if(['tizen','webos'].includes(mode))target=await ask('Введите IPv4 телевизора');
 else if(['yaos','salut'].includes(mode))target=await ask('Введите IP:порт уже подключённого ТВ из adb devices');
 else{
  process.env.HA_URL=await ask('Адрес Home Assistant, например http://192.168.0.10:8123');
  process.env.HA_PLAYER=await ask('Укажите media_player.xxx');
  if(mode!=='lg')process.env.HA_REMOTE=await ask('Укажите remote.xxx');
  console.log('Вставьте токен Home Assistant и нажмите Enter. Ввод скрыт.');
  muted=true;process.env.HA_TOKEN=await ask('');muted=false;
 }
 rl.close();
 const tv=await adapter(mode,target);
 delete process.env.HA_TOKEN;
 const app=server(tv,mode,pin=>console.log('Код на 5 минут для следующего устройства:',pin));
 app.on('error',e=>{console.error(e.message);process.exit(1)});
 app.listen(8787,ip,()=>{
  console.log(names[mode],'http://'+ip+':8787/ · Enter — новый код, Ctrl+C — остановить');
  process.stdin.on('data',()=>app.rotate());
 });
}catch(e){console.error(e.message);process.exit(1)}
