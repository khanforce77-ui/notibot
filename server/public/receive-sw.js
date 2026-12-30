// Shows pushed notifications, also when the page is closed.
importScripts('/receive-db.js');

self.addEventListener('install', () => self.skipWaiting());
self.addEventListener('activate', (e) => e.waitUntil(self.clients.claim()));

self.addEventListener('push', (e) => {
  e.waitUntil((async () => {
    let n;
    try { n = e.data.json(); } catch { n = { id: String(Date.now()), at: Date.now(), app: 'NotiBot', body: 'New notification' }; }
    await saveItem(n).catch(() => {}); // still show it if storage is full
    await self.registration.showNotification(n.app || 'NotiBot', {
      body: [n.title, n.body].filter(Boolean).join('\n'),
      icon: '/receive-icon.png',
      tag: n.id,
      timestamp: n.at,
    });
    for (const c of await self.clients.matchAll({ type: 'window' })) c.postMessage('new');
  })());
});

self.addEventListener('notificationclick', (e) => {
  e.notification.close();
  e.waitUntil((async () => {
    const open = await self.clients.matchAll({ type: 'window' });
    const page = open.find((c) => new URL(c.url).pathname === '/receive');
    return page ? page.focus() : self.clients.openWindow('/receive');
  })());
});
