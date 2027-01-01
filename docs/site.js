'use strict';
const menu=document.querySelector('#menu'),links=document.querySelector('#links');
function toggle(open){
  links.classList.toggle('open',open);
  menu.setAttribute('aria-expanded',String(open));
}
menu.onclick=()=>toggle(!links.classList.contains('open'));
links.onclick=()=>toggle(false);
document.addEventListener('keydown',e=>{if(e.key==='Escape'&&links.classList.contains('open')){toggle(false);menu.focus()}});
const panels=Array.from(document.querySelectorAll('[data-title]'));
const choices=panels.map(panel=>{
  panel.querySelector('h3').hidden=true;
  const button=document.createElement('button');
  button.textContent=panel.dataset.title;
  document.querySelector('.options').append(button);
  button.onclick=()=>{
    panels.forEach((p,i)=>{
      p.hidden=panel!==p;
      choices[i].setAttribute('aria-pressed',String(panel===p));
    });
  };
  return button;
});
choices[0].click();

// A static, locally drawn alpine sunset for the TV screen.
function landscape(c){
  let seed=903;
  function rand(){seed=seed*16807%2147483647;return seed/2147483647}
  function gradient(y,end,colors){
    const g=c.createLinearGradient(0,y,0,end);
    colors.forEach((color,i)=>g.addColorStop(i/(colors.length-1),color));
    return g;
  }
  function dot(x,y,r,color){
    c.fillStyle=color;c.beginPath();c.arc(x,y,r,0,Math.PI*2);c.fill();
  }
  function shape(points,color){
    c.fillStyle=color;c.beginPath();
    for(const [x,y] of points)c.lineTo(x,y);
    c.closePath();c.fill();
  }
  c.fillStyle=gradient(0,510,['#123551','#306989','#8796aa','#fb958b','#ffca87','#ffdc99']);
  c.fillRect(0,0,1280,720);
  const xSun=778,ySun=324;
  const glow=c.createRadialGradient(xSun,ySun,20,xSun,ySun,475);
  glow.addColorStop(0,'#ffe9a8');glow.addColorStop(.24,'#ffb665aa');glow.addColorStop(1,'#ff816900');
  dot(xSun,ySun,475,glow);
  for(let i=0;i<145;i++)dot(rand()*1280,rand()*210,rand()*1.7,'#fffada99');
  for(let i=0;i<38;i++){
    const x=rand()*1350,y=120+rand()*190,w=50+rand()*210;
    shape([[x-w,y+8],[x-24,y-6],[x+w,y-11],[x+38,y-4]],'#ffc9ab26');
  }
  dot(xSun,ySun,70,'#fff3c4');
  function pine(x,y,h,color){
    c.fillStyle=color;c.fillRect(x-h*.014,y-h,h*.028,h);
    for(let i=0;i<6;i++){
      const mid=y-h+i*h*.123,w=(i+2)*h*.024;
      shape([[x,mid],[x+w,mid+h*.31],[x,mid+h*.25],[x-w,mid+h*.31]],color);
    }
  }
  function ridge(points,a,b,trees=0){
    const line=[];
    for(let j=1;j<points.length;j++){
      const [x0,y0]=points[j-1],[x1,y1]=points[j];
      for(let x=x0;x<x1;x+=3){
        const y=y0+(x-x0)/(x1-x0)*(y1-y0)+Math.sin(x*.068)*4+Math.sin(x*.19)*2+rand()*4;
        line.push([x,y]);
        if(trees&&y<503)pine(x,y+5,trees*(.12+rand()*.88)*Math.min(1,(505-y)/65),a);
      }
    }
    shape([...line,[1290,550],[-10,550]],gradient(270,520,[a,b]));
  }
  ridge([[-5,200],[355,242],[468,334],[588,276],[650,325],[719,348],[778,384],[865,322],[899,335],[1043,214],[1289,318]],'#946c85','#ffb984');
  ridge([[-5,160],[250,184],[390,271],[460,250],[623,387],[690,361],[811,432],[1060,291],[1160,258],[1289,181]],'#544e76','#e69284');
  ridge([[-5,251],[466,357],[542,340],[654,389],[754,455],[835,424],[970,361],[993,380],[1180,244],[1289,231]],'#303e69','#9b6c82');
  ridge([[-5,229],[376,320],[540,408],[645,420],[751,471],[855,451],[975,401],[1107,346],[1289,271]],'#143450','#565379',17);
  ridge([[-5,198],[348,331],[542,457],[763,493],[954,452],[1145,384],[1289,312]],'#11293f','#29455b',42);
  c.fillStyle=gradient(500,720,['#ffce98','#d38683','#566282','#173049']);c.fillRect(0,500,1280,220);
  c.save();c.beginPath();c.rect(0,500,1280,220);c.clip();c.translate(0,1000);c.scale(1,-1);c.globalAlpha=.41;c.drawImage(c.canvas,0,0);c.restore();
  for(let i=0;i<2000;i++){
    const x=rand()*1280,y=500+rand()*220;
    c.fillStyle=Math.abs(x-xSun)<rand()*(y-485)*.65?'#ffcd8099':rand()>.5?'#ffbbb028':'#14294936';
    c.fillRect(x,y,rand()*64,rand()*3);
  }
  for(let i=0;i<125;i++){
    const y=rand()*190;
    c.fillStyle='#ffedb9ad';c.fillRect(xSun+(rand()-.5)*(y*.85+15)-13,502+y,rand()*36,rand()*3);
  }
  shape([[0,370],[517,504],[663,511],[447,540],[0,599]],'#0c2638');
  shape([[1280,375],[1090,466],[887,513],[1280,533]],'#0a2536');
  for(let i=0;i<144;i++){
    const d=rand()*396;
    pine(888+d,512-d*.29,rand()*d*.38+4,'#0a2536');
  }
  shape([[1280,530],[965,689],[688,724],[1280,724]],'#071925');
  for(let i=0;i<79;i++){
    const x=904+rand()*390;
    pine(x,762-(x-904)*.38,(x-900)*(.12+rand()*.74),'#071925');
  }
  for(let i=0;i<5;i++){
    const x=493+rand()*170,y=148+rand()*97,w=6+rand()*11;
    shape([[x-w,y-5],[x,y],[x+w,y-7],[x,y+3]],'#313546');
  }
}
landscape(document.querySelector('canvas').getContext('2d'));
