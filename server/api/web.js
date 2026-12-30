// POST /api/web   Body: { "action": "...", ... }
// Used only by the browser receiver page (public/receive.html).
// Every action except "start" needs "Authorization: Bearer <browser token>".

import { readJson } from '../lib/http.js';
import * as web from '../lib/web.js';

const actions = {
  async code(rx) {
    await web.limit('code', rx, 30, 3600);
    return { code: await web.newCode(rx), expiresIn: web.CODE_TTL };
  },
  async state(rx) {
    return { links: await web.listLinks(rx), pushKey: (await web.vapidKeys()).publicKey };
  },
  async approve(rx, b) { await web.approveLink(rx, b.id); },
  async remove(rx, b) { await web.removeLink(rx, b.id); },
  async subscribe(rx, b) {
    if (!b.sub) throw new web.HttpError(400, 'Missing push subscription');
    await web.saveSubscription(rx, b.sub);
  },
  async unsubscribe(rx) { await web.saveSubscription(rx, null); },
  async poll(rx) { return { items: await web.poll(rx) }; },
  async test(rx) {
    await web.limit('test', rx, 10, 600);
    const via = await web.deliver(rx, {
      device: 'This page', app: 'NotiBot', title: 'Test notification',
      body: 'It works. Notifications from your phone will look like this.',
    });
    return { delivered: Boolean(via) };
  },
  async forget(rx) { await web.deleteReceiver(rx); },
};

export default async function handler(req, res) {
  res.setHeader('Cache-Control', 'no-store');
  if (req.method !== 'POST') {
    res.status(405).json({ ok: false, error: 'Use POST' });
    return;
  }
  try {
    const body = await readJson(req);
    if (body.action === 'start') {
      await web.limit('start', web.clientIp(req), 20, 3600);
      res.status(200).json({ ok: true, token: await web.createReceiver() });
      return;
    }
    if (!Object.hasOwn(actions, body.action)) throw new web.HttpError(400, 'Unknown action');
    const rx = await web.authReceiver(req);
    res.status(200).json({ ok: true, ...(await actions[body.action](rx, body)) });
  } catch (e) {
    if (!e.status) console.error('web failed:', e.message);
    res.status(e.status || 500).json({ ok: false, error: e.status ? e.message : 'Server error' });
  }
}
