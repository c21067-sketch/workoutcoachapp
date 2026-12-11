/* 운동 코치 — 오프라인용 서비스 워커
   · 앱 화면(HTML)은 ‘네트워크 우선’: 온라인이면 늘 최신 파일을 받고, 오프라인이면 저장해 둔 사본으로 엽니다.
   · 아이콘·라이브러리 같은 정적 파일은 ‘저장본 우선 + 뒤에서 갱신’입니다.
   · 가민 중계·AI·지도 타일처럼 다른 서버로 가는 요청, GET이 아닌 요청, 같은 주소의 API 응답은 건드리지 않습니다(저장하지 않음). */
const CACHE = 'offline-apps-v1'; /* index.html 안의 OFFLINE_CACHE 와 같은 이름이어야 합니다 */
const CORE = ['./', 'index.html', 'manifest.webmanifest', 'icons/icon-192.png', 'icons/icon-512.png', 'icons/icon-maskable-512.png', 'icons/apple-touch-icon.png',
  'vendor/chart.umd.js', 'vendor/leaflet.js', 'vendor/leaflet.css'];
const LIB_HOSTS = ['cdnjs.cloudflare.com', 'cdn.jsdelivr.net'];
const STATIC = /\.(?:js|css|png|svg|webmanifest|woff2?|ico)$/i;

self.addEventListener('install', e => {
  e.waitUntil(caches.open(CACHE)
    .then(c => Promise.all(CORE.map(u => c.add(new Request(u, { cache: 'reload' })).catch(() => {}))))
    .then(() => self.skipWaiting()));
});
self.addEventListener('activate', e => {
  e.waitUntil(caches.keys()
    .then(ks => Promise.all(ks.filter(k => k.startsWith('offline-apps-') && k !== CACHE).map(k => caches.delete(k))))
    .then(() => self.clients.claim()));
});
self.addEventListener('fetch', e => {
  const req = e.request;
  if (req.method !== 'GET') return;
  const url = new URL(req.url), same = url.origin === self.location.origin, lib = LIB_HOSTS.includes(url.hostname);
  if (!same && !lib) return;
  const scope = new URL(self.registration.scope).pathname;
  if (same && !url.pathname.startsWith(scope)) return;
  const isDoc = req.mode === 'navigate' || (same && (url.pathname === scope || url.pathname === scope + 'index.html'));
  if (isDoc) {
    e.respondWith(fetch(req).then(r => {
      if (r.ok) { const cp = r.clone(); caches.open(CACHE).then(c => c.put(req, cp)).catch(() => {}); }
      return r;
    }).catch(() => caches.match(req, { ignoreSearch: true }).then(r => r || caches.match('index.html')).then(r => r || Response.error())));
    return;
  }
  if (!lib && !STATIC.test(url.pathname)) return;
  e.respondWith(caches.match(req).then(hit => {
    const net = fetch(req).then(r => {
      if (r && (r.ok || r.type === 'opaque')) { const cp = r.clone(); caches.open(CACHE).then(c => c.put(req, cp)).catch(() => {}); }
      return r;
    }).catch(() => hit || Response.error());
    return hit || net;
  }));
});
