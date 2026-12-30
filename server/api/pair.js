// POST /api/pair — connects two phones with a short one-time code (app 1.1+).
//
//   receiver: { action:"new",    receiverKey, fcmToken, name } -> { pin, expiresIn }
//   sender:   { action:"claim",  pin }                         -> { code, name }
//   sender:   { action:"done",   code, name }                  -> tells the receiver
//   receiver: { action:"status", receiverKey }                 -> { connected, name }
//   receiver: { action:"off",    receiverKey, fcmToken }       -> stops receiving
//
// The short code works once and for 10 minutes. See lib/keys.js for why guessing it
// can never let anyone read notifications.

import { createHash, randomInt } from 'node:crypto';
import {
  addReceiver, getReceivers, removeReceiver, getValue, setValue, takeValue, deleteValue,
  countOf, bumpCount,
} from '../lib/store.js';
import { sendToToken } from '../lib/fcm.js';
import { readJson, requireSecret, isValidFcmToken } from '../lib/http.js';
import { isWebKey, senderReady } from '../lib/web.js';
import { isReceiverKey, isSendKey, sendKeyFor } from '../lib/keys.js';

const PIN_TTL = 10 * 60;
const DONE_TTL = 24 * 60 * 60;
const WINDOW = 10 * 60;
// Generous, because many phones on one mobile network can share an IP address.
const MAX_WRONG_CODES = 20;
const MAX_NEW_CODES = 60;

const cleanName = (n) =>
  String(n || '').replace(/[\u0000-\u001f\u007f]/g, ' ').trim().slice(0, 40) || 'Phone';

function limitKey(kind, req) {
  // Vercel sets x-real-ip itself, so a caller cannot forge it.
  const ip = req.headers['x-real-ip'] || req.socket?.remoteAddress || 'unknown';
  return `limit:${kind}:` + createHash('sha256').update(String(ip)).digest('base64url').slice(0, 22);
}

export default async function handler(req, res) {
  const fail = (status, error) => res.status(status).json({ ok: false, error });
  if (req.method !== 'POST') return fail(405, 'Use POST');
  if (!requireSecret(req, res)) return;

  try {
    const body = await readJson(req);
    const { action, receiverKey } = body;

    if (action === 'new') {
      if (!isReceiverKey(receiverKey)) return fail(400, 'Invalid receiver key');
      if (!isValidFcmToken(body.fcmToken)) return fail(400, 'Invalid fcmToken');
      if ((await bumpCount(limitKey('new', req), WINDOW)) > MAX_NEW_CODES) {
        return fail(429, 'Too many tries. Wait 10 minutes and try again.');
      }
      const code = sendKeyFor(receiverKey);
      await addReceiver(code, body.fcmToken.trim());
      await deleteValue('done:' + code);
      const value = JSON.stringify({ code, name: cleanName(body.name) });
      for (let i = 0; i < 5; i++) {
        const pin = String(randomInt(0, 100_000_000)).padStart(8, '0');
        if (await setValue('pin:' + pin, value, PIN_TTL, { onlyIfNew: true })) {
          return res.status(200).json({ ok: true, pin, expiresIn: PIN_TTL });
        }
      }
      return fail(503, 'Please try again');
    }

    if (action === 'claim') {
      const limit = limitKey('claim', req);
      if ((await countOf(limit)) >= MAX_WRONG_CODES) {
        return fail(429, 'Too many tries. Wait 10 minutes and try again.');
      }
      const pin = String(body.pin || '');
      const found = /^\d{8}$/.test(pin) ? await takeValue('pin:' + pin) : null;
      if (!found) {
        await bumpCount(limit, WINDOW);
        return fail(404, 'This code is wrong or has expired');
      }
      const { code, name } = JSON.parse(found);
      return res.status(200).json({ ok: true, code, name });
    }

    if (action === 'done') {
      if (isWebKey(body.code)) {
        // A browser receiver: the person there now sees this phone and approves it.
        if (await senderReady(body.code, cleanName(body.name))) {
          return res.status(200).json({ ok: true, pending: true });
        }
        return fail(404, 'No paired receiver for this code');
      }
      if (!isSendKey(body.code)) return fail(400, 'Invalid code');
      const code = body.code.trim();
      const tokens = await getReceivers(code);
      if (tokens.length === 0) return fail(404, 'No paired receiver for this code');
      const name = cleanName(body.name);
      await setValue('done:' + code, name, DONE_TTL);
      // Best effort: the receiver also asks for "status" while its code is on screen.
      await Promise.all(tokens.map((t) => sendToToken(t, {
        title: 'NotiBot is connected',
        body: `Notifications from ${name} will show up here.`,
        data: { event: 'paired', name },
      }).catch(() => {})));
      return res.status(200).json({ ok: true });
    }

    if (action === 'status') {
      if (!isReceiverKey(receiverKey)) return fail(400, 'Invalid receiver key');
      const name = await getValue('done:' + sendKeyFor(receiverKey));
      return res.status(200).json({ ok: true, connected: Boolean(name), name: name || '' });
    }

    if (action === 'off') {
      if (!isReceiverKey(receiverKey)) return fail(400, 'Invalid receiver key');
      const code = sendKeyFor(receiverKey);
      if (isValidFcmToken(body.fcmToken)) await removeReceiver(code, body.fcmToken.trim());
      await deleteValue('done:' + code);
      return res.status(200).json({ ok: true });
    }

    return fail(400, 'Unknown action');
  } catch (e) {
    console.error('pair failed:', e.message);
    return fail(500, 'Server error, please try again');
  }
}
