// Browser ("web") receivers.
//
// Security model:
//  - A browser holds a random 256-bit token. Only that token can read
//    notifications; the pairing code never can.
//  - The browser shows an 8-digit code: valid 10 minutes, usable once.
//  - A sender swaps the code (api/pair.js) for its own random key (w_...), which
//    can only send.
//  - Nothing is delivered until the person at the browser approves the sender.
//  - Tokens and keys are stored only as SHA-256 hashes.
//  - Content goes out by Web Push and is not stored. Only when a browser cannot
//    use push and its page is open does it wait in Redis, for at most 2 minutes.

import crypto from 'node:crypto';
import webpush from 'web-push';
import { run, getValue, setValue, takeValue, countOf, bumpCount } from './store.js';
import { clip } from './fcm.js';

const DAY = 86400;
export const CODE_TTL = 600;
const LINK_TTL = 30 * DAY; // refreshed whenever the browser checks in
const PENDING_TTL = 600;
const BOX_TTL = 120;
const LIVE_TTL = 30;
const MAX_LINKS = 10;

const hash = (s) => crypto.createHash('sha256').update(s).digest('hex');
const kKey = (id) => 'web:key:' + id; // unclaimed send key -> receiver
const kRx = (id) => 'web:rx:' + id;
const kLinks = (id) => 'web:links:' + id;
const kLink = (id) => 'web:link:' + id;
const kBox = (id) => 'web:box:' + id;
const kLive = (id) => 'web:live:' + id;

export class HttpError extends Error {
  constructor(status, message) {
    super(message);
    this.status = status;
  }
}

// Vercel sets x-real-ip itself, so a caller cannot forge it.
export const clientIp = (req) => String(req.headers['x-real-ip'] || 'unknown');

const limitKey = (name, who) => `limit:${name}:` + hash(who).slice(0, 22);

export async function limit(name, who, max, seconds) {
  if ((await bumpCount(limitKey(name, who), seconds)) > max) {
    throw new HttpError(429, 'Too many tries. Please wait and try again.');
  }
}

// ---- receiver (browser) ----

export async function createReceiver() {
  const token = crypto.randomBytes(32).toString('base64url');
  await run('SET', kRx(hash(token)), '{}', 'EX', LINK_TTL);
  return token;
}

/** Returns the receiver id for a browser's token, or throws 401. */
export async function authReceiver(req) {
  const m = /^Bearer ([A-Za-z0-9_-]{43})$/.exec(req.headers.authorization || '');
  if (!m) throw new HttpError(401, 'Not signed in');
  const id = hash(m[1]);
  if (!(await run('EXPIRE', kRx(id), LINK_TTL))) throw new HttpError(401, 'Session expired');
  return id;
}

/** Makes an 8-digit code that api/pair.js "claim" swaps for a one-off send key. */
export async function newCode(rx) {
  if (Number(await run('SCARD', kLinks(rx))) >= MAX_LINKS) {
    throw new HttpError(409, `You can connect up to ${MAX_LINKS} phones. Remove one first.`);
  }
  const key = 'w_' + crypto.randomBytes(32).toString('base64url');
  const value = JSON.stringify({ code: key, name: 'Website' });
  for (let i = 0; i < 5; i++) {
    const code = String(crypto.randomInt(0, 1e8)).padStart(8, '0');
    // An older app may still be sending with this code (see claimFromOldApp).
    if (await run('EXISTS', kLink(hash(code)))) continue;
    if (await setValue('pin:' + code, value, CODE_TTL, { onlyIfNew: true })) {
      // Lives longer than the code, so a claim in the last minute can finish.
      await setValue(kKey(hash(key)), rx, CODE_TTL * 2);
      return code;
    }
  }
  throw new HttpError(503, 'Could not make a code. Please try again.');
}

async function readLink(id) {
  const raw = await run('GET', kLink(id));
  return raw ? JSON.parse(raw) : null;
}

/** Lists senders and extends the approved ones. */
export async function listLinks(rx) {
  const ids = (await run('SMEMBERS', kLinks(rx))) || [];
  await run('EXPIRE', kLinks(rx), LINK_TTL);
  const out = await Promise.all(
    ids.map(async (id) => {
      const link = await readLink(id);
      if (!link || link.rx !== rx) {
        await run('SREM', kLinks(rx), id);
        return null;
      }
      if (link.ok) await run('EXPIRE', kLink(id), LINK_TTL);
      return { id, device: link.device, approved: link.ok, at: link.at };
    })
  );
  return out.filter(Boolean).sort((a, b) => a.at - b.at);
}

export async function approveLink(rx, id) {
  const link = await ownLink(rx, id);
  link.ok = true;
  // XX: do not bring back a request that expired or was removed meanwhile.
  if (!(await run('SET', kLink(id), JSON.stringify(link), 'EX', LINK_TTL, 'XX'))) {
    throw new HttpError(404, 'That request has expired');
  }
}

export async function removeLink(rx, id) {
  await ownLink(rx, id);
  await run('DEL', kLink(id));
  await run('SREM', kLinks(rx), id);
}

async function ownLink(rx, id) {
  const link = /^[0-9a-f]{64}$/.test(String(id)) ? await readLink(id) : null;
  if (!link || link.rx !== rx) throw new HttpError(404, 'That request has expired');
  return link;
}

export async function deleteReceiver(rx) {
  const ids = (await run('SMEMBERS', kLinks(rx))) || [];
  await run('DEL', kRx(rx), kLinks(rx), kBox(rx), kLive(rx), ...ids.map(kLink));
}

// ---- push subscription ----

// The server POSTs to this address, so accept only the browsers' push services.
const PUSH_HOSTS = [
  /^fcm\.googleapis\.com$/,
  /^updates\.push\.services\.mozilla\.com$/,
  /^([a-z0-9-]+\.)*push\.apple\.com$/,
  /^([a-z0-9-]+\.)*notify\.windows\.com$/,
];

export function validSubscription(sub) {
  try {
    const u = new URL(sub.endpoint);
    return (
      u.protocol === 'https:' && !u.port && !u.username &&
      sub.endpoint.length < 1024 &&
      PUSH_HOSTS.some((h) => h.test(u.hostname)) &&
      /^[A-Za-z0-9_-]{80,100}={0,2}$/.test(sub.keys.p256dh) &&
      /^[A-Za-z0-9_-]{20,30}={0,2}$/.test(sub.keys.auth)
    );
  } catch {
    return false;
  }
}

export async function saveSubscription(rx, sub) {
  if (sub && !validSubscription(sub)) throw new HttpError(400, 'Invalid push subscription');
  const value = sub
    ? { sub: { endpoint: sub.endpoint, keys: { p256dh: sub.keys.p256dh, auth: sub.keys.auth } } }
    : {};
  await run('SET', kRx(rx), JSON.stringify(value), 'EX', LINK_TTL, 'XX');
}

let vapid = null;
/** The key pair is made once and kept in Redis, so there is no secret to configure. */
export async function vapidKeys() {
  if (vapid) return vapid;
  await run('SET', 'web:vapid', JSON.stringify(webpush.generateVAPIDKeys()), 'NX');
  vapid = JSON.parse(await run('GET', 'web:vapid'));
  return vapid;
}

// ---- delivery ----

/** Returns 'push', 'live' or null (browser is not reachable now). */
export async function deliver(rx, note) {
  const raw = await run('GET', kRx(rx));
  if (!raw) return null;
  const { sub } = JSON.parse(raw);
  const msg = JSON.stringify({
    id: crypto.randomUUID(),
    at: Date.now(),
    device: clip(note.device, 60),
    app: clip(note.app, 80),
    title: clip(note.title, 300),
    body: clip(note.body, 1200),
  });
  if (sub) {
    const keys = await vapidKeys();
    try {
      await webpush.sendNotification(sub, msg, {
        TTL: DAY,
        urgency: 'high',
        timeout: 8000,
        vapidDetails: {
          subject: 'https://api.propforce.io/privacy',
          publicKey: keys.publicKey,
          privateKey: keys.privateKey,
        },
      });
      return 'push';
    } catch (e) {
      if (e.statusCode !== 404 && e.statusCode !== 410) {
        throw new Error('Push service error ' + (e.statusCode || ''));
      }
      await saveSubscription(rx, null); // the browser dropped it
    }
  }
  if (!(await run('EXISTS', kLive(rx)))) return null;
  await run('RPUSH', kBox(rx), msg);
  await run('LTRIM', kBox(rx), -50, -1);
  await run('EXPIRE', kBox(rx), BOX_TTL);
  return 'live';
}

export async function poll(rx) {
  await run('SET', kLive(rx), 1, 'EX', LIVE_TTL);
  const items = await run('LPOP', kBox(rx), 50);
  return (items || []).map((s) => JSON.parse(s));
}

// ---- sender ----

const isCode = (c) => /^\d{8}$/.test(c);
export const isWebKey = (c) => /^w_[A-Za-z0-9_-]{43}$/.test(c);

/** Files a sender's request for the person at the browser to approve. */
async function askApproval(rx, key, device) {
  if (!(await run('EXISTS', kRx(rx)))) return null;
  if (Number(await run('SCARD', kLinks(rx))) >= MAX_LINKS) return null;
  const link = { rx, ok: false, device: clip(device, 60) || 'Android phone', at: Date.now() };
  await run('SET', kLink(hash(key)), JSON.stringify(link), 'EX', PENDING_TTL, 'NX');
  await run('SADD', kLinks(rx), hash(key));
  await run('EXPIRE', kLinks(rx), LINK_TTL);
  return link;
}

/** /api/pair "done" for a browser key. Returns false if the key is unknown. */
export async function senderReady(key, device) {
  const rx = await takeValue(kKey(hash(key)));
  if (rx) return Boolean(await askApproval(rx, key, device));
  return Boolean(await readLink(hash(key))); // a repeated "done" is fine
}

/**
 * Handles /api/send for browser receivers. Returns { status, json }, or null
 * when the code is not a browser code, so the caller answers as it always has.
 *
 * App 1.0.x cannot claim a code, so it sends the 8-digit code itself. Its first
 * send then acts as the claim, and still needs approval at the browser.
 */
export async function sendToWeb(req, code, note) {
  if (!isWebKey(code) && !isCode(code)) return null;
  let link = await readLink(hash(code));
  if (!link && isCode(code)) link = await claimFromOldApp(req, code);
  if (!link) return null;
  if (!link.ok) {
    return { status: 202, json: { ok: true, delivered: 0, receivers: 1, pending: true } };
  }
  if ((await bumpCount(limitKey('websend', code), 60)) > 120) {
    return { status: 429, json: { ok: false, error: 'Too many notifications' } };
  }
  const via = await deliver(link.rx, { ...note, device: link.device });
  return { status: 200, json: { ok: true, delivered: via ? 1 : 0, receivers: 1 } };
}

async function claimFromOldApp(req, code) {
  const misses = limitKey('websend-miss', clientIp(req));
  if ((await countOf(misses)) >= 20) return null; // guessing
  const raw = await getValue('pin:' + code);
  const key = raw && JSON.parse(raw).code;
  if (!isWebKey(key)) {
    await bumpCount(misses, 600);
    return null;
  }
  if (!(await takeValue('pin:' + code))) return null; // someone else was first
  const rx = await takeValue(kKey(hash(key)));
  return rx ? askApproval(rx, code, 'Android phone') : null;
}
