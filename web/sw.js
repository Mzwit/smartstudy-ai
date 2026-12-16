// Offline support: the app shell is cached; study data lives in IndexedDB.
// API calls (the AI server) and StudyOS downloads always go to the network.
const VERSION = 'v2';
const SHELL = ['./', 'index.html', 'styles.css?v=2', 'js/app.js?v=2', 'js/app.js', 'js/library.js', 'js/engines.js', 'js/store.js',
  'js/api.js', 'js/studyos.js', 'js/voice.js', 'manifest.webmanifest', 'icons/icon-192.png', 'icons/icon-512.png'];

self.addEventListener('install', e => {
  e.waitUntil(caches.open('shell-' + VERSION).then(c => c.addAll(SHELL)).then(() => self.skipWaiting()));
});
self.addEventListener('activate', e => {
  e.waitUntil(caches.keys().then(keys => Promise.all(keys.filter(k => k !== 'shell-' + VERSION && k !== 'libs').map(k => caches.delete(k))))
    .then(() => self.clients.claim()));
});
self.addEventListener('fetch', e => {
  const url = new URL(e.request.url);
  if (e.request.method !== 'GET') return;
  // Same-folder app files: network first (so updates arrive), cache when offline.
  if (url.origin === location.origin && url.pathname.startsWith(new URL('./', location).pathname)) {
    e.respondWith(fetch(e.request).then(r => {
      if (r.ok) { const copy = r.clone(); caches.open('shell-' + VERSION).then(c => c.put(e.request, copy)); }
      return r;
    }).catch(() => caches.match(e.request, { ignoreSearch: false }).then(r => r || caches.match('index.html'))));
    return;
  }
  // Fonts and file-reading libraries from CDNs: cache first.
  if (/fonts\.(googleapis|gstatic)\.com|cdnjs\.cloudflare\.com/.test(url.host)) {
    e.respondWith(caches.open('libs').then(async c => (await c.match(e.request)) || fetch(e.request).then(r => { if (r.ok) c.put(e.request, r.clone()); return r; })));
  }
});
