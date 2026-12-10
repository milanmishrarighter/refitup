// Offline support for the website. Code: network first (so updates show up), fonts/icons: cache first.
const C = 'refuup-v4';
const CORE = ['./', './index.html', './manifest.webmanifest', './js/engine.js', './js/draw.js', './js/store.js', './js/sync.js', './js/boot.js', './fonts/fonts.css', './icons/icon-192.png', './icons/favicon.svg'];
self.addEventListener('install', e => e.waitUntil(caches.open(C).then(c => c.addAll(CORE)).then(() => self.skipWaiting())));
self.addEventListener('activate', e => e.waitUntil(caches.keys().then(k => Promise.all(k.filter(x => x !== C).map(x => caches.delete(x)))).then(() => self.clients.claim())));
self.addEventListener('fetch', e => {
  const u = new URL(e.request.url);
  if (e.request.method !== 'GET' || u.origin !== location.origin) return; // GitHub API etc. go straight to the network
  const static_ = /\/(fonts|icons)\//.test(u.pathname);
  if (static_) { e.respondWith(caches.match(e.request).then(r => r || fetch(e.request).then(res => { const cl = res.clone(); caches.open(C).then(c => c.put(e.request, cl)); return res }))); return }
  e.respondWith(fetch(e.request).then(res => { if (res.ok) { const cl = res.clone(); caches.open(C).then(c => c.put(e.request, cl)) } return res }).catch(() => caches.match(e.request, { ignoreSearch: true })));
});
