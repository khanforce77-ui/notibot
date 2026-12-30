import test from 'node:test';
import assert from 'node:assert/strict';
import { call, clock, db, fcm, pushes } from './helpers.js';

const pair = (await import('../api/pair.js')).default;
const send = (await import('../api/send.js')).default;
const register = (await import('../api/register.js')).default;
const planApi = (await import('../api/plan.js')).default;
const { clip } = await import('../lib/fcm.js');

const RK = 'R'.repeat(43);
const TOKEN = 'token-of-the-receiving-phone';
const DAY = 86400_000;
const newPin = (ip) => call(pair, { action: 'new', receiverKey: RK, fcmToken: TOKEN, name: 'Galaxy' }, ip);
test.beforeEach(() => { db.clear(); pushes.length = 0; fcm.reply = null; });

test('two phones connect and a notification arrives', async () => {
  const { pin, status } = await newPin();
  assert.equal(status, 200);
  assert.match(pin, /^\d{8}$/);
  assert.equal((await call(pair, { action: 'status', receiverKey: RK })).connected, false);
  const c = await call(pair, { action: 'claim', pin });
  assert.equal(c.name, 'Galaxy');
  assert.equal((await call(pair, { action: 'done', code: c.code, name: 'Pixel' })).status, 200);
  assert.deepEqual(pushes[0].data, { event: 'paired', name: 'Pixel' });
  const s = await call(pair, { action: 'status', receiverKey: RK });
  assert.deepEqual([s.connected, s.name], [true, 'Pixel']);
  const r = await call(send, { code: c.code, app: 'WhatsApp', title: 'Ali', body: 'Salam' });
  assert.equal(r.delivered, 1);
  assert.equal(pushes[1].token, TOKEN);
  // Only data: the receiving app counts free notifications before it shows one.
  assert.equal(pushes[1].notification, undefined);
  assert.equal(pushes[1].android.priority, 'high');
  assert.deepEqual(pushes[1].data, { app: 'WhatsApp', title: 'Ali', body: 'Salam' });
  await call(send, { code: c.code, app: 'NotiBot', title: 'Test', body: 'x', event: 'test' });
  assert.equal(pushes[2].data.event, 'test');
});

test('a code works once and expires after 10 minutes', async () => {
  const a = await newPin();
  assert.equal((await call(pair, { action: 'claim', pin: a.pin })).status, 200);
  assert.equal((await call(pair, { action: 'claim', pin: a.pin })).status, 404);
  const b = await newPin();
  clock.now += 10 * 60_000 + 1;
  assert.equal((await call(pair, { action: 'claim', pin: b.pin })).status, 404);
});

test('knowing the send key does not let anyone receive', async () => {
  const { pin } = await newPin();
  const { code } = await call(pair, { action: 'claim', pin });
  const spy = { fcmToken: 'token-of-someone-else-xxxx' };
  assert.equal((await call(register, { ...spy, code })).status, 400);
  assert.equal((await call(register, { ...spy, code: ` ${code} ` })).status, 400);
  assert.equal((await call(register, { ...spy, code, receiverKey: 'short' })).status, 400);
  await call(register, { ...spy, receiverKey: code }); // hashes to a different pairing
  await call(send, { code, app: 'X', title: 't', body: 'b' });
  assert.deepEqual(pushes.map((p) => p.token), [TOKEN]);
});

test('guessing is blocked after 20 wrong codes, per address', async () => {
  const { pin } = await newPin('9.9.9.9');
  const wrong = pin === '00000000' ? '00000001' : '00000000';
  for (let i = 0; i < 20; i++) assert.equal((await call(pair, { action: 'claim', pin: wrong })).status, 404);
  assert.equal((await call(pair, { action: 'claim', pin })).status, 429);
  assert.equal((await call(pair, { action: 'claim', pin }, '2.2.2.2')).status, 200);
});

test('disconnecting the receiver stops delivery', async () => {
  const { pin } = await newPin();
  const { code } = await call(pair, { action: 'claim', pin });
  await call(pair, { action: 'off', receiverKey: RK, fcmToken: TOKEN });
  assert.equal((await call(send, { code, title: 't' })).status, 404);
});

test('a pairing in use outlives 30 days, an unused one does not', async () => {
  const { pin } = await newPin();
  const { code } = await call(pair, { action: 'claim', pin });
  clock.now += 20 * DAY;
  assert.equal((await call(send, { code, title: 't' })).status, 200);
  clock.now += 20 * DAY;
  assert.equal((await call(send, { code, title: 't' })).status, 200);
  clock.now += 31 * DAY;
  assert.equal((await call(send, { code, title: 't' })).status, 404);
});

test('app 1.0.2 keeps working with its own long code', async () => {
  const code = '97TusgQeSVfT7Jsz';
  assert.equal((await call(register, { code, fcmToken: TOKEN })).status, 200);
  const r = await call(send, { code, app: 'WhatsApp', title: 'a', body: 'b' });
  assert.deepEqual([r.status, r.delivered, r.receivers], [200, 1, 1]);
  assert.deepEqual(pushes[0].data, { app: 'WhatsApp', code });
  assert.deepEqual(pushes[0].notification, { title: 'WhatsApp', body: 'a — b' });
});

test('long texts fit, and only a dead token is removed', async () => {
  assert.equal(clip('abc', 10), 'abc');
  const cut = clip('سلام'.repeat(2000), 2500);
  assert.ok(Buffer.byteLength(cut) <= 2500 && !cut.includes('\ufffd'));
  const code = 'legacy-code-1';
  await call(register, { code, fcmToken: TOKEN });
  fcm.reply = () => new Response('{"error":{"status":"INVALID_ARGUMENT","message":"Message too big"}}', { status: 400 });
  await call(send, { code, body: 'x' });
  fcm.reply = null;
  assert.equal((await call(send, { code, body: 'x' })).delivered, 1);
  fcm.reply = () => new Response('{"error":{"details":[{"errorCode":"UNREGISTERED"}]}}', { status: 404 });
  await call(send, { code, body: 'x' });
  assert.equal((await call(send, { code, body: 'x' })).status, 404);
});

test('one subscription works on one phone until it is moved', async () => {
  const plan = 'p'.repeat(43), a = 'phone-a-'.repeat(4), b = 'phone-b-'.repeat(4);
  const ask = async (phone, move) => (await call(planApi, { plan, phone, move })).here;
  assert.equal(await ask(a), true);
  assert.equal(await ask(b), false);
  assert.equal(await ask(a), true);
  assert.equal(await ask(b, true), true);
  assert.equal(await ask(a), false);
  clock.now += 41 * DAY; // phone b is gone for good
  assert.equal(await ask(a), true);
  assert.equal((await call(planApi, { plan: 'raw-token', phone: a })).status, 400);
});
