'use strict';
const $=s=>document.querySelector(s);
const icons={
 center:'M3 12h5m8 0h5M12 3v5m0 8v5M5 12a7 7 0 1 0 14 0a7 7 0 1 0-14 0',
 POWER:'M12 2v10 M6.5 5.5a9 9 0 1 0 11 0',
 keyboard:'M2 5h20v14H2z M6 9h.1 M10 9h.1 M14 9h.1 M18 9h.1 M6 12h.1 M10 12h.1 M14 12h.1 M18 12h.1 M8 15h8',
 UP:'M6 15l6-6 6 6',DOWN:'M6 9l6 6 6-6',LEFT:'M15 6l-6 6 6 6',RIGHT:'M9 6l6 6-6 6',
 HOME:'M3 10l9-8 9 8v11h-6v-7H9v7H3z',BACK:'M9 4L3 10l6 6M3 10h12q6 0 6 6v3',
 MUTE:'M3 9h4l5-5v16l-5-5H3z M16 10l5 5m0-5-5 5',
 PLAY_PAUSE:'M4 5l9 7-9 7z M16 6v12m4-12v12',PLAY:'M6 4l13 8-13 8z',PAUSE:'M8 5v14m8-14v14',
 STOP:'M5 5h14v14H5z',REWIND:'M21 5l-9 7 9 7zM12 5l-9 7 9 7z',FASTFORWARD:'M3 5l9 7-9 7zM12 5l9 7-9 7z'
};
for(const b of document.querySelectorAll('[data-key],[data-icon]')){
 const d=icons[b.dataset.key||b.dataset.icon];
 if(d)b.innerHTML='<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linejoin="round" stroke-linecap="round"><path d="'+d+'"/></svg>';
}
const local=location.protocol==='http:' && location.port==='8787';
const settings=$('#settings'),address=$('#address'),picker=$('#picker'),typing=$('#typing'),entry=$('#entry');
let token=localStorage.token||'',demo=false,apps=[],slots=[],field=0,online=false,timer,stop=()=>{};
function toast(message){
 const box=$('output'),parent=$('dialog[open]')||document.body;
 parent.append(box);box.textContent=message;box.hidden=false;
 clearTimeout(timer);timer=setTimeout(()=>box.hidden=true,2600);
}
function state(ok){
 online=ok;document.body.classList.toggle('online',ok);
 $('#status').textContent=demo?'Демо':ok?'Подключено · Wi-Fi':token?'Нет связи':'Подключить ТВ';
 $('#forget').hidden=!token;
}
function localIP(ip){
 return typeof ip==='string'&&/^(192\.168\.|10\.|172\.(1[6-9]|2\d|3[01])\.)/.test(ip)&&/^(\d{1,3}\.){3}\d{1,3}$/.test(ip)&&ip.split('.').every(s=>+s<=255&&String(+s)===s);
}
function tvList(){
 try{return Object.entries(JSON.parse(localStorage.televisions||'{}')).filter(([ip,name])=>localIP(ip)&&typeof name==='string')}catch{return []}
}
function saveTV(ip,title){
 const rows=new Map(tvList());
 if(title===null)rows.delete(ip);else rows.set(ip,title.trim().slice(0,40)||ip);
 localStorage.televisions=JSON.stringify(Object.fromEntries(rows));
}
function drawTVs(){
 const panel=$('#savedTVs');panel.replaceChildren();
 const rows=tvList();
 if(!rows.length)return;
 const head=document.createElement('h3');head.textContent='Мои ТВ';panel.append(head);
 for(const [ip,name] of rows){
  const row=document.createElement('div');row.style.display='flex';
  const open=document.createElement('button');open.style.flex='1';open.textContent=(location.hostname===ip?'✓ ':'')+name;
  open.onclick=()=>location.hostname===ip?settings.close():location.assign('http://'+ip+':8787/');
  const edit=document.createElement('button');edit.textContent='✎';edit.setAttribute('aria-label','Переименовать '+name);
  edit.onclick=()=>{const title=prompt('Название ТВ · '+ip,name);if(title!==null){saveTV(ip,title);drawTVs()}};
  const del=document.createElement('button');del.textContent='×';del.setAttribute('aria-label','Убрать '+name);
  del.onclick=()=>{if(confirm('Убрать '+name+' из списка?')){saveTV(ip,null);drawTVs()}};
  row.append(open,edit,del);panel.append(row);
 }
}
function setup(){
 drawTVs();
 $('#guide').textContent=local?'Введите одноразовый код с экрана ТВ или из окна моста на ПК.':'Введите IP приёмника Android TV или ПК с запущенным мостом для Samsung, LG, VIDAA, Apple TV, Яндекс ТВ и Салют ТВ.';
 $('#notice').textContent=local?'В Safari добавьте эту страницу на экран «Домой». При первом запуске с иконки может понадобиться код.':'Откроется локальная страница ТВ по HTTP. Используйте только доверенную домашнюю сеть.';
 address.placeholder=local?'8 цифр с ТВ или ПК':'192.168.0.…';
 address.inputMode=local?'numeric':'decimal';
 address.value=local?'':localStorage.tv||'';
 $('#go').textContent=local?'Подключить':'Открыть пульт';
 settings.showModal();
}
async function request(op,data={}){
 if(demo && op!=='pair'){
  if(op==='pointer')return {};
  if(op==='inputs')return {inputs:['ТВ · Каналы','HDMI 1','HDMI 2','HDMI 3','AV'].map(title=>({id:title,title}))};
  if(op==='apps')return {apps:['YouTube','Кинопоиск','VK Видео','Wink','Смотрим','Иви'].map(title=>({id:title,title}))};
  if(op==='focus')return {field:1};
  toast('Демо · '+(data.key||data.id||data.text||'Готово'));return {};
 }
 const ctrl=new AbortController(),timeout=setTimeout(()=>ctrl.abort(),4300);
 try{
  const res=await fetch('/api',{method:'POST',signal:ctrl.signal,headers:{'Content-Type':'application/json','X-Remote-Token':op==='pair'?'':token},body:JSON.stringify({op,...data})});
  const result=await res.json();
  if(result.auth && op!=='pair'){forget();throw Error('Введите новый код с ТВ')}
  if(!result.ok)throw Error(result.error||'Ошибка ТВ');
  return result;
 }catch(e){
  if(e instanceof TypeError || e.name==='AbortError'){state(false);stop();throw Error('Нет связи с ТВ. Проверьте Wi-Fi')}
  throw e;
 }finally{clearTimeout(timeout)}
}
function forget(){
 delete localStorage.token;token='';demo=false;apps=[];slots=[];field=0;state(false);render();
 picker.close();typing.close();setup();
}
function report(e){toast(e.message)}
async function loadApps(){
 const result=await request('apps');
 apps=result.apps;
 $('#device span').firstChild.nodeValue=result.bridge||'ТВ Пульт';
 $('#keyboard').hidden=$('#mouse').hidden=!!result.bridge;
 $('#apps').hidden=$('#library').hidden=!!result.bridge&&!apps.length;
 const saved=demo?null:localStorage.slots;
 const defaults=apps.slice(0,4).map(a=>a.id);
 slots=saved?JSON.parse(saved):defaults;
 if(result.bridge&&!slots.some(id=>apps.some(a=>a.id===id)))slots=defaults;
 render();state(true);
}
$('#connect').onsubmit=async e=>{
 e.preventDefault();
 if(!local){
  const ip=address.value.trim().replace(/^http:\/\//,'').replace(/(:8787)?\/?$/,'');
  if(!/^(192\.168\.|10\.|172\.(1[6-9]|2\d|3[01])\.)/.test(ip)||!/^(\d{1,3}\.){3}\d{1,3}$/.test(ip)||ip.split('.').some(s=>+s>255||String(+s)!==s))return toast('Введите локальный IPv4-адрес телевизора');
  if(!tvList().some(([host])=>host===ip))saveTV(ip,ip);
  localStorage.tv=ip;location.assign('http://'+ip+':8787/');return;
 }
 try{
  if(!/^\d{8}$/.test(address.value))return toast('Нужно 8 цифр');
  token=(await request('pair',{pin:address.value})).token;
  if(localIP(location.hostname)&&!tvList().some(([ip])=>ip===location.hostname))saveTV(location.hostname,location.hostname);
  localStorage.token=token;demo=false;await loadApps();settings.close();
 }catch(e){report(e)}
};
if(local){
 const add=document.createElement('button');add.textContent='Добавить ТВ по IP';
 add.onclick=()=>{
  const ip=prompt('IPv4 приёмника или ПК')?.trim();if(!ip)return;
  if(!localIP(ip))return toast('Нужен адрес в домашней сети');
  const name=prompt('Название ТВ',ip);if(name==null)return;
  saveTV(ip,name);drawTVs();
 };
 $('#notice').after(add);
}
$('#device').onclick=setup;$('#forget').onclick=forget;
$('#demo').onclick=()=>{demo=true;settings.close();loadApps().catch(report)};
for(const b of document.querySelectorAll('.close'))b.onclick=()=>b.closest('dialog').close();
function mode(full,mouse=false){
 if(!mouse&&document.body.classList.contains('mouse'))leavePad();
 document.body.classList.toggle('mouse',mouse);
 $('#mouse').setAttribute('aria-pressed',mouse);
 document.body.classList.toggle('full',full);
 $('#smart').setAttribute('aria-pressed',!full&&!mouse);$('#full').setAttribute('aria-pressed',full);
 window.scrollTo(0,0);
}
$('#smart').onclick=()=>mode(false);$('#full').onclick=()=>mode(true);
function hold(b,tap,long,repeat=false){
 b.oncontextmenu=e=>e.preventDefault();
 b.onpointerdown=e=>{
  if(!e.isPrimary||e.button!==0)return;
  stop();b.setPointerCapture(e.pointerId);b.classList.add('down');
  let held=false,active=true;
  const arrow=b.closest('#pad')&&document.body.classList.contains('mouse');
  const start=performance.now();
  const tick=async()=>{held=true;await long(performance.now()-start);if(active&&repeat)id=setTimeout(tick,arrow?30:105)};
  let id=setTimeout(tick,arrow?200:repeat?360:550);
  stop=()=>{active=false;clearTimeout(id);b.classList.remove('down');stop=()=>{}};
  b.onpointerup=()=>{if(!active)return;stop();if(!held&&!repeat)tap()};
  b.onpointercancel=b.onlostpointercapture=stop;
  if(repeat)tap();
 };
 b.onclick=e=>{if(e.detail===0)tap()};
}
window.addEventListener('blur',()=>stop());
document.addEventListener('visibilitychange',()=>stop());
const compact=matchMedia('(max-width:679px), (max-height:499px)');
function layout(){
 const keys=$('#keys');
 if(keys.open)keys.close();
 (compact.matches?keys:$('main')).append($('#numbers'),$('#functions'));
}
layout();compact.addEventListener('change',layout);
$('#more').onclick=()=>$('#keys').showModal();
const pairing=$('#pairing');
let pairTimer;
async function extended(action){
 clearTimeout(pairTimer);
 $('#pairStart').hidden=true;
 try{
  const {phase,problem}=await request('extended',{action,code:$('#pairCode').value.trim().toUpperCase()});
  if(!pairing.open)return;
  if(phase==='ready'){pairing.close();toast('Подключено. Нажмите нужную кнопку ещё раз');return}
  const retry=phase==='idle'||phase==='failed';
  $('#pairStart').hidden=!retry;
  $('#pairForm').hidden=phase!=='code';
  $('#pairInfo').textContent=retry?(problem||'Один раз подключите приёмник к службе Android TV для дополнительных кнопок.'):phase==='code'?'Введите шесть символов с экрана телевизора.':'Подключение к Android TV…';
  if(!retry)pairTimer=setTimeout(()=>extended('status'),1000);
 }catch(e){$('#pairStart').hidden=false;report(e)}
}
$('#pairStart').onclick=()=>extended('start');
$('#pairForm').onsubmit=e=>{e.preventDefault();extended('code')};
pairing.onclose=()=>{clearTimeout(pairTimer);$('#pairCode').value='';request('extended',{action:'cancel'}).catch(()=>{})};
function command(op,data){
 if(!demo&&!token){setup();return}
 return request(op,data).then(result=>{
  state(true);
  if(result.needsPair&&!pairing.open){
   stop();$('#pairForm').hidden=true;$('#pairStart').hidden=true;
   pairing.showModal();extended('status');
  }
 }).catch(report);
}
const sources=$('#sources'),sourceList=$('#sourceList'),sourceStatus=$('#sourceStatus');
let inputRequest=0;
sources.onclose=()=>{inputRequest++};
$('#tvInputs').onclick=()=>{sources.close();command('key',{key:'INPUT_HUB'})};
async function chooseInput(){
 if(!demo&&!token)return setup();
 if(keys.open)keys.close();
 const serial=++inputRequest;
 sourceList.replaceChildren();
 sourceStatus.textContent='Загрузка входов…';
 sources.showModal();
 try{
  const {inputs}=await request('inputs');
  if(serial!==inputRequest||!sources.open)return;
  for(const item of inputs||[]){
   if(!item.id||!item.title)continue;
   const b=document.createElement('button');
   b.textContent=item.title;
   b.onclick=async()=>{
    sourceList.inert=true;
    sourceStatus.textContent='Переключение…';
    try{
     await request('input',{id:item.id});
     if(serial===inputRequest)sources.close();
    }catch(e){if(serial===inputRequest)sourceStatus.textContent=e.message}
    finally{if(serial===inputRequest)sourceList.inert=false}
   };
   sourceList.append(b);
  }
  sourceList.inert=false;
  sourceStatus.textContent=sourceList.childElementCount?'Выберите вход':'Список недоступен. Используйте меню телевизора.';
 }catch(e){
  if(serial===inputRequest)sourceStatus.textContent='Нет списка входов. Проверьте обновление приёмника или откройте меню ТВ.';
 }
}
for(const b of document.querySelectorAll('[data-key]')){
 const key=b.dataset.key,press=(ms=0)=>{
  if(key==='INPUT_HUB')return chooseInput();
  if(document.body.classList.contains('mouse')&&b.closest('#pad')){
   if(key==='ENTER')return point('click');
   const step=ms===0 ? .004 : Math.min(.022,.005+ms/50000);
   moveBy(key==='LEFT'?-step:key==='RIGHT'?step:0,key==='UP'?-step:key==='DOWN'?step:0);
   return;
  }
  return command('key',{key});
 };
 if(/^(UP|DOWN|LEFT|RIGHT|VOLUME_UP|VOLUME_DOWN|CHANNEL_UP|CHANNEL_DOWN|DELETE|REWIND|FASTFORWARD)$/.test(key))hold(b,press,press,true);
 else b.onclick=press;
}
const brands=[["youtube music|youtube.tv.music|youtube.music|youtubemusic","32131E","FF8893"],["youtube","C60818","FFFFFF"],["netflix","100E12","FF4956"],["кинопоиск|kinopoisk","FF702D","201109"],["vk видео|vkvideo|vk.video|вконтакте|vk video","0064D8","FFFFFF"],["rutube|рутуб","192231","FFFFFF"],["ivi|иви","B70850","FFFFFF"],["wink","FF894A","231405"],["okko","5820AA","FFFFFF"],["premium.start|start.ru|ru.start|старт","C6193A","FFFFFF"],["spotify","1ED760","092311"],["twitch","6C30C6","FFFFFF"],["prime video|amazon.avod","0F2639","61D5FF"],["disney","173B83","FFFFFF"],["yandex.music|яндекс музыка|яндекс.музыка","FFDD45","191204"],["yandex.browser|яндекс браузер","FFF1EB","B71900"],["tcl.browser|browsehere","116357","FFFFFF"],["odinbrowser|hi browser","234A98","FFFFFF"],["google play|android.vending","E5F6F1","02584D"],["settings|настройки","394451","FFFFFF"],["telegram","106491","FFFFFF"],["кион|kion","31223B","EBB4FF"],["смотрим|smotrim","174A96","FFFFFF"]];
function autoColors(app){
 const name=(app.id+' '+app.title).toLowerCase();
 for(const [aliases,bg,fg] of brands)
  if(aliases.split('|').some(a=>name.includes(a)))return ['#'+bg,'#'+fg];
 const palette=["A9E9DA","FBBD9F","CEC0FA","A9D4FF","F4CCDA","F6DE91","A2DFEF","C7EBAC"];
 const index=new TextEncoder().encode(app.id).reduce((a,b)=>(a*31+b)%palette.length,0);
 return ['#'+palette[index],'#17202D'];
}
function appColors(app){
 const pair=localStorage.getItem('colors.'+app.id);
 return pair&&/^#[a-f0-9]{6},#[a-f0-9]{6}$/i.test(pair)?pair.split(','):autoColors(app);
}
function paintShortcut(button,pair){
 button.style.backgroundColor=pair[0];button.style.color=pair[1];
}
function editColors(app){
 $('#colors').hidden=!app;
 if(!app)return;
 let automatic=false;
 const fill=$('#fill'),ink=$('#ink');
 const luminance=hex=>hex.slice(1).match(/../g).reduce((sum,v,i)=>{
  const c=parseInt(v,16)/255;
  return sum+[.2126,.7152,.0722][i]*(c<=.04045?c/12.92:((c+.055)/1.055)**2.4);
 },.05);
 function preview(){
  paintShortcut($('#sample'),[fill.value,ink.value]);
  const ratio=luminance(fill.value)/luminance(ink.value);
  $('#contrast').hidden=Math.max(ratio,1/ratio)>=4.5;
 }
 $('#sample').textContent=app.title;
 [fill.value,ink.value]=appColors(app);preview();
 fill.oninput=ink.oninput=()=>{automatic=false;preview()};
 $('#resetColors').onclick=()=>{automatic=true;[fill.value,ink.value]=autoColors(app);preview()};
 $('#saveColors').onclick=()=>{
  if(automatic)localStorage.removeItem('colors.'+app.id);
  else localStorage.setItem('colors.'+app.id,[fill.value,ink.value].join(','));
  picker.close();render();
 };
}
function render(){
 $('#apps').replaceChildren();
 for(let i=0;i<4;i++){
  const app=apps.find(a=>a.id===slots[i]),b=document.createElement('button');
  b.textContent=app?app.title:'＋';b.className=app?'':'empty';
  if(app){
   paintShortcut(b,appColors(app));
   b.setAttribute('aria-label',app.title);
  }
  b.title=app?app.title+' · удерживайте для настройки цветов и замены':'Выбрать приложение';
  hold(b,()=>app?command('launch',{id:app.id}):choose(i),()=>choose(i));
  $('#apps').append(b);
 }
}
async function choose(i){
 if(!demo&&!token)return setup();
 try{await loadApps()}catch(e){return report(e)}
 $('#heading').textContent=i==null?'Приложения':'Ярлык '+(i+1);
 editColors(i==null?null:apps.find(a=>a.id===slots[i]));
 $('#list').replaceChildren();
 for(const a of i==null?apps:[{id:null,title:'Убрать ярлык'},...apps]){
  const b=document.createElement('button');b.textContent=a.title;
  b.onclick=()=>{
   picker.close();
   if(i==null)return command('launch',{id:a.id});
   slots[i]=a.id;if(!demo)localStorage.slots=JSON.stringify(slots);render();
  };$('#list').append(b);
 }
 picker.showModal();
 picker.scrollTop=0;
}
$('#library').onclick=()=>choose(null);
let pending,queue=Promise.resolve(),edited=false;
function pushText(){
 clearTimeout(pending);
 const data={field,text:entry.value};
 queue=queue.catch(()=>{}).then(()=>request('text',data));
 queue.catch(report);return queue;
}
entry.oninput=e=>{edited=true;clearTimeout(pending);if(!e.isComposing)pending=setTimeout(pushText,100)};
$('#send').onsubmit=async e=>{
 e.preventDefault();const target=field;
 try{if(edited)await pushText();await request('submit',{field:target});typing.close()}catch(e){report(e)}
};
function openKeyboard(){
 if(!demo&&!token)return setup();
 if(!field&&!demo)return toast('Выберите поле ввода на телевизоре');
 if(demo)field=1;
 typing.showModal();entry.focus();
}
$('#keyboard').onclick=openKeyboard;
async function poll(){
 if(!document.hidden&&token&&!demo&&!settings.open){
  try{
   const result=await request('focus');
   if(!online)await loadApps();
   if(field!==result.field){
    clearTimeout(pending);typing.close();field=result.field;entry.value='';edited=false;
    $('#keyboard').classList.toggle('ready',!!field);
    if(field&&!document.querySelector('dialog[open]'))openKeyboard();
   }
  }catch(e){if(online)report(e)}
 }
 setTimeout(poll,online?950:3000);
}
render();state(false);
if(!local||!token)setup();else loadApps().catch(report);
setTimeout(poll,1200);
if(location.protocol!=='file:'&&isSecureContext&&'serviceWorker' in navigator)navigator.serviceWorker.register('./sw.js');

const surface=$('#surface'),aim=$('#aim'),fingers=new Map();
let px=.5,py=.5,busy=false,pendingPoints=[],lastWarning=0;
function point(action,extra={}){
 aim.style.left=(px*100)+'%';aim.style.top=(py*100)+'%';
 const sample={action,x:px,y:py,...extra};
 const last=pendingPoints[pendingPoints.length-1];
 if(action==='move'&&last?.action==='move')pendingPoints.pop();
 if(action==='hide')pendingPoints=[];
 if(pendingPoints.length<10)pendingPoints.push(sample);
 flushPoints();
}
async function flushPoints(){
 if(busy)return;
 busy=true;
 try{
  while(pendingPoints.length){
   const sample=pendingPoints.shift();
   await request('pointer',sample);
   if(sample.action==='scroll')await new Promise(r=>setTimeout(r,255));
  }
 }catch(e){
  pendingPoints=[];stop();
  if(Date.now()-lastWarning>2500){lastWarning=Date.now();report(e)}
 }finally{busy=false}
}
function moveBy(dx,dy){
 px=Math.max(.002,Math.min(.998,px+dx));
 py=Math.max(.002,Math.min(.998,py+dy*16/9));
 point('move');
}
function leavePad(){stop();fingers.clear();surface.classList.remove('dragging');point('hide')}
$('#mouse').onclick=()=>{
 if(!demo&&!token)return setup();
 mode(false,true);point('move');
};
$('#centerAt').onclick=()=>{px=.5;py=.5;point('move')};
$('#clickAt').onclick=()=>point('click');
$('#pageUp').onclick=()=>point('scroll',{dy:.38});
$('#pageDown').onclick=()=>point('scroll',{dy:-.38});
let multi=false,scrollDelta=0,holdTimer,drag=false,origin,moved=false;
surface.oncontextmenu=e=>e.preventDefault();
surface.onpointerdown=e=>{
 if(e.button!==0)return;
 surface.setPointerCapture(e.pointerId);
 clearTimeout(holdTimer);
 if(!fingers.size){
  origin={fromX:px,fromY:py};multi=false;scrollDelta=0;moved=false;drag=false;
  holdTimer=setTimeout(()=>{if(fingers.size===1&&!moved){drag=true;surface.classList.add('dragging')}},490);
 }else{multi=true;drag=false;surface.classList.remove('dragging')}
 fingers.set(e.pointerId,{x:e.clientX,y:e.clientY});
};
surface.onpointermove=e=>{
 const prev=fingers.get(e.pointerId);
 if(!prev)return;
 const dx=e.clientX-prev.x,dy=e.clientY-prev.y;
 if(!moved&&!multi&&Math.hypot(dx,dy)<3)return;
 clearTimeout(holdTimer);moved=true;
 prev.x=e.clientX;prev.y=e.clientY;
 if(multi){
  if(fingers.size<2)return;
  scrollDelta+=dy/2;
  if(Math.abs(scrollDelta)>38){
   if(!pendingPoints.some(s=>s.action==='scroll'))point('scroll',{dy:Math.sign(scrollDelta)*.25});
   scrollDelta=0;
  }
 }else{
  const speed=Math.min(1.7,.58+Math.hypot(dx,dy)*.08)/Math.min(450,surface.clientWidth);
  moveBy(dx*speed,dy*speed);
 }
};
function release(e){
 if(!fingers.delete(e.pointerId))return;
 clearTimeout(holdTimer);surface.classList.remove('dragging');
 if(e.type!=='pointerup'||multi)return;
 if(drag)point(moved?'drag':'hold',origin);
 else if(!moved)point('click');
}
surface.onpointerup=surface.onpointercancel=surface.onlostpointercapture=release;
surface.onwheel=e=>{e.preventDefault();if(!busy)point('scroll',{dy:-Math.sign(e.deltaY)*.3})};
document.addEventListener('visibilitychange',()=>{if(document.hidden&&document.body.classList.contains('mouse'))leavePad()});

