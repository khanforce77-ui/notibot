// POST /api/register
// Body: { "code": "<pairing code>", "fcmToken": "<device FCM token>" }
// Called by a RECEIVER phone so the relay knows where to push.

import { addReceiver } from '../lib/store.js';
import { readJson, requireSecret, isValidCode } from '../lib/http.js';

export default async function handler(req, res) {
  if (req.method !== 'POST') {
    res.status(405).json({ ok: false, error: 'Use POST' });
    return;
  }
  if (!requireSecret(req, res)) return;

  try {
    const { code, fcmToken } = await readJson(req);
    if (!isValidCode(code)) {
      res.status(400).json({ ok: false, error: 'Invalid pairing code' });
      return;
    }
    if (!fcmToken || typeof fcmToken !== 'string' || fcmToken.length < 20) {
      res.status(400).json({ ok: false, error: 'Invalid fcmToken' });
      return;
    }
    await addReceiver(code.trim(), fcmToken.trim());
    res.status(200).json({ ok: true });
  } catch (e) {
    res.status(500).json({ ok: false, error: String(e.message || e) });
  }
}
