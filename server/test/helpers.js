// Runs the real handlers against an in-memory Redis and a fake FCM.
import { generateKeyPairSync } from 'node:crypto';

export const pushes = [];
export const db = new Map(); // key -> { v, exp }
export let clock = { now: Date.now() };
export let fcm = { reply: null };

process.env.KV_REST_API_URL = 'https://redis.test';
process.env.KV_REST_API_TOKEN = 't';
const { privateKey } = generateKeyPairSync('rsa', { modulusLength: 2048 });
process.env.GOOGLE_SERVICE_ACCOUNT_JSON = JSON.stringify({
  client_email: 'a@b.c', project_id: 'p',
  private_key: privateKey.export({ type: 'pkcs8', format: 'pem' }),
});

const { JWT } = await import('google-auth-library');
JWT.prototype.getAccessToken = async () => ({ token: 'bearer' });

const live = (k) => {
  const e = db.get(k);
  if (e && e.exp && e.exp <= clock.now) { db.delete(k); return undefined; }
  return e;
};
function redis([op, k, ...a]) {
  const e = live(k);
  switch (op) {
    case 'EXISTS': return [k, ...a].filter(live).length;
    case 'SCARD': return e ? e.v.size : 0;
    case 'RPUSH': db.set(k, { v: [...(e?.v || []), a[0]], exp: e?.exp }); return 1;
    case 'LTRIM': if (e) e.v = e.v.slice(+a[0]); return 'OK';
    case 'LPOP': return e?.v.length ? e.v.splice(0, +a[0]) : null;
    case 'SADD': db.set(k, { v: new Set([...(e?.v || []), a[0]]), exp: e?.exp }); return 1;
    case 'SREM': e?.v.delete(a[0]); return 1;
    case 'SMEMBERS': return e ? [...e.v] : [];
    case 'EXPIRE': if (e) e.exp = clock.now + a[0] * 1000; return e ? 1 : 0;
    case 'SET':
      if ((a.includes('NX') && e) || (a.includes('XX') && !e)) return null;
      db.set(k, { v: String(a[0]), exp: a.includes('EX') ? clock.now + a[a.indexOf('EX') + 1] * 1000 : 0 }); return 'OK';
    case 'GET': return e ? e.v : null;
    case 'GETDEL': db.delete(k); return e ? e.v : null;
    case 'DEL': return [k, ...a].filter((x) => db.delete(x)).length;
    case 'INCR': if (e) e.v = String(+e.v + 1); else db.set(k, { v: '1' }); return +db.get(k).v;
    default: throw new Error('fake redis: ' + op);
  }
}
const json = (body, status = 200) => new Response(JSON.stringify(body), { status });
globalThis.fetch = async (url, init) => {
  if (String(url).startsWith('https://redis.test')) return json({ result: redis(JSON.parse(init.body)) });
  if (String(url).startsWith('https://fcm.googleapis.com')) {
    if (fcm.reply) return fcm.reply();
    pushes.push(JSON.parse(init.body).message);
    return json({ name: 'x' });
  }
  throw new Error('unexpected fetch ' + url);
};

export async function call(handler, body, ip = '1.1.1.1', headers = {}) {
  const out = {};
  const res = {
    setHeader() {},
    status(s) { out.status = s; return this; },
    json(b) { out.body = b; return this; },
  };
  await handler({ method: 'POST', headers: { 'x-real-ip': ip, ...headers }, body }, res);
  return { status: out.status, ...out.body };
}
