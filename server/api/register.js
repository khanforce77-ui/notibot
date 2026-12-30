// POST /api/register
// Body: { "receiverKey": "<secret key>", "fcmToken": "<device FCM token>" }   app 1.1+
//   or: { "code": "<pairing code>", "fcmToken": "<device FCM token>" }        app 1.0.x
// Called by a RECEIVER phone so the relay knows where to push.

import { addReceiver } from '../lib/store.js';
import { readJson, requireSecret, isValidCode } from '../lib/http.js';
import { isWebKey } from '../lib/web.js';
import { isReceiverKey, isSendKey, sendKeyFor } from '../lib/keys.js';

export default async function handler(req, res) {
  if (req.method !== 'POST') {
    res.status(405).json({ ok: false, error: 'Use POST' });
    return;
  }
  if (!requireSecret(req, res)) return;

  try {
    const { code: oldCode, receiverKey, fcmToken } = await readJson(req);
    const code = isReceiverKey(receiverKey) ? sendKeyFor(receiverKey) : oldCode;
    // A send key only allows sending. Accepting it here would let the sender's side
    // read what other phones send, so a receiver must prove it has the receiver key.
    if (!isValidCode(code) || (code === oldCode && (isSendKey(oldCode) || isWebKey(oldCode.trim())))) {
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
