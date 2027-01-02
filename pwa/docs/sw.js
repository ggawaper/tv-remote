const cache='tv-remote-v9';
const files=['./','./index.html','./style.css','./app.js','./manifest.webmanifest','./192.png','./512.png','./180.png'];
self.oninstall=e=>e.waitUntil(caches.open(cache).then(c=>c.addAll(files)).then(()=>self.skipWaiting()));
self.onactivate=e=>e.waitUntil(self.clients.claim());
self.onfetch=e=>{
 if(e.request.method!=='GET'||!files.some(f=>new URL(f,self.registration.scope).href===e.request.url))return;
 e.respondWith(fetch(e.request).catch(()=>caches.open(cache).then(c=>c.match(e.request))));
};

