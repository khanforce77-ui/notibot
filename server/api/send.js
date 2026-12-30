// POST /api/send
// Body: { "code": "<pairing code>", "app": "WhatsApp", "title": "...", "body": "..." }
// Called by a SENDER phone for each notification it wants relayed.

import { getReceivers, removeReceiver, touchReceivers } from '../lib/store.js';
import { sendToToken } from '../lib/fcm.js';
import { readJson, requireSecret, isValidCode } from '../lib/http.js';
import { isSendKey } from '../lib/keys.js';
import { sendToWeb } from '../lib/web.js';

export default async function handler(req, res) {
  if (req.method !== 'POST') {
    res.status(405).json({ ok: false, error: 'Use POST' });
    return;
  }
  if (!requireSecret(req, res)) return;

  try {
    const { code, app, title, body, event } = await readJson(req);
    if (!isValidCode(code)) {
      res.status(400).json({ ok: false, error: 'Invalid pairing code' });
      return;
    }

    const receivers = await getReceivers(code.trim());
    if (receivers.length === 0) {
      // Not a phone receiver: it may be a browser (see lib/web.js).
      const web = await sendToWeb(req, code.trim(), { app, title, body });
      if (web) {
        res.status(web.status).json(web.json);
        return;
      }
      res.status(404).json({ ok: false, error: 'No paired receiver for this code' });
      return;
    }

    const notifTitle = app ? String(app) : 'NotiBot';
    const notifBody = [title, body].filter(Boolean).join(' — ') || '(no content)';

    // App 1.1+: the receiving phone has the plan, so the app decides what to show.
    const newApp = isSendKey(code);
    if (newApp) await touchReceivers(code.trim());

    let delivered = 0;
    await Promise.all(
      receivers.map(async (tok) => {
        const r = await sendToToken(tok, newApp ? {
          showBy: 'app',
          title,
          body,
          data: {
            app: String(app || '').slice(0, 100),
            ...(event === 'test' && { event }), // a test does not use up a free one
          },
        } : {
          title: notifTitle,
          body: notifBody,
          data: { app: String(app || '').slice(0, 100), code: String(code) },
        });
        if (r.ok) {
          delivered++;
        } else if (r.unregistered) {
          // Clean up stale tokens so the set stays healthy.
          await removeReceiver(code.trim(), tok).catch(() => {});
        }
      })
    );

    res.status(200).json({ ok: true, delivered, receivers: receivers.length });
  } catch (e) {
    res.status(500).json({ ok: false, error: String(e.message || e) });
  }
}
