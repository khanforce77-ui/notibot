// Upstash Redis (REST) wrapper. Only needs two env vars:
//   UPSTASH_REDIS_REST_URL
//   UPSTASH_REDIS_REST_TOKEN
// Both are shown on the Upstash database page ("REST API" section),
// or injected automatically if you add Upstash via the Vercel Marketplace.

// Accept either the Upstash native names or the Vercel KV / Marketplace names
// (KV_REST_API_URL / KV_REST_API_TOKEN), so the Vercel "Add Upstash" flow works
// with no extra configuration.
const URL = process.env.UPSTASH_REDIS_REST_URL || process.env.KV_REST_API_URL;
const TOKEN = process.env.UPSTASH_REDIS_REST_TOKEN || process.env.KV_REST_API_TOKEN;

function assertConfig() {
  if (!URL || !TOKEN) {
    throw new Error(
      'Storage not configured: set UPSTASH_REDIS_REST_URL and UPSTASH_REDIS_REST_TOKEN'
    );
  }
}

// Run one Redis command, e.g. cmd("SADD", key, value).
export async function run(...cmd) {
  assertConfig();
  const res = await fetch(URL, {
    method: 'POST',
    headers: {
      Authorization: `Bearer ${TOKEN}`,
      'Content-Type': 'application/json',
    },
    body: JSON.stringify(cmd),
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok || data.error) {
    throw new Error('Redis error: ' + (data.error || res.status));
  }
  return data.result;
}

const PREFIX = 'pair:';
const TTL_SECONDS = 60 * 60 * 24 * 30; // 30 days; refreshed on every register

// A pairing code maps to a SET of receiver device tokens (supports >1 receiver).
export async function addReceiver(code, fcmToken) {
  const key = PREFIX + code;
  await run('SADD', key, fcmToken);
  await run('EXPIRE', key, TTL_SECONDS);
}

// Keeps a pairing alive while it is in use, so it does not end after 30 days.
export async function touchReceivers(code) {
  await run('EXPIRE', PREFIX + code, TTL_SECONDS);
}

export async function removeReceiver(code, fcmToken) {
  await run('SREM', PREFIX + code, fcmToken);
}

export async function getReceivers(code) {
  const members = await run('SMEMBERS', PREFIX + code);
  return Array.isArray(members) ? members : [];
}

// ---- short-lived values for connecting two phones (see api/pair.js) ----

/** Returns true if the value was stored. */
export async function setValue(key, value, ttlSeconds, { onlyIfNew = false } = {}) {
  const args = ['SET', key, value, 'EX', ttlSeconds];
  if (onlyIfNew) args.push('NX');
  return (await run(...args)) === 'OK';
}

export const getValue = (key) => run('GET', key);
export const takeValue = (key) => run('GETDEL', key); // read and delete in one step
export const deleteValue = (key) => run('DEL', key);

export const countOf = async (key) => Number(await run('GET', key)) || 0;

export async function bumpCount(key, windowSeconds) {
  await run('SET', key, 0, 'EX', windowSeconds, 'NX');
  return Number(await run('INCR', key));
}
