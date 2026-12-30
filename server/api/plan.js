// POST /api/plan — keeps one subscription on one phone (app 1.1+).
// Body: { "plan": "<sha256 of the Play purchase token>", "phone": "<random id>", "move": false }
//
// Google Play offers a subscription on every phone with the same Google account. The first
// phone to ask gets it; another phone gets it only when the user chooses to move it.
// The server never sees the purchase token itself, only its hash.

import { getValue, setValue } from '../lib/store.js';
import { readJson, requireSecret } from '../lib/http.js';

const TTL = 60 * 60 * 24 * 40; // longer than a monthly plan; renewed on every check
const HASH = /^[A-Za-z0-9_-]{43}$/;
const PHONE = /^[A-Za-z0-9_-]{20,64}$/;

export default async function handler(req, res) {
  const answer = (status, body) => res.status(status).json(body);
  if (req.method !== 'POST') return answer(405, { ok: false, error: 'Use POST' });
  if (!requireSecret(req, res)) return;
  try {
    const { plan, phone, move } = await readJson(req);
    if (typeof plan !== 'string' || !HASH.test(plan) || typeof phone !== 'string' || !PHONE.test(phone)) {
      return answer(400, { ok: false, error: 'Invalid request' });
    }
    const key = 'plan:' + plan;
    const isNew = !move && (await setValue(key, phone, TTL, { onlyIfNew: true }));
    const here = Boolean(move) || isNew || (await getValue(key)) === phone;
    if (here && !isNew) await setValue(key, phone, TTL);
    return answer(200, { ok: true, here });
  } catch (e) {
    console.error('plan failed:', e.message);
    return answer(500, { ok: false, error: 'Server error, please try again' });
  }
}
