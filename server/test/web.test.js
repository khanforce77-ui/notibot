import test from 'node:test';
import assert from 'node:assert/strict';
import { createECDH, randomBytes } from 'node:crypto';
import webpush from 'web-push';
import { call, clock, db } from './helpers.js';

const pair = (await import('../api/pair.js')).default;
const send = (await import('../api/send.js')).default;
const register = (await import('../api/register.js')).default;
const web = (await import('../api/web.js')).default;
const { validSubscription } = await import('../lib/web.js');

const as = (token) => (action, extra) =>
  call(web, { action, ...extra }, '1.1.1.1', { authorization: 'Bearer ' + token });
async function browser() {
  const { token } = await call(web, { action: 'start' });
  return as(token);
}
async function connect(b) {
  const { code: pin } = await b('code');
  const { code: key, name } = await call(pair, { action: 'claim', pin });
  assert.equal(name, 'Website');
  const done = await call(pair, { action: 'done', code: key, name: 'Pixel' });
  assert.deepEqual([done.status, done.pending], [200, true]);
  return key;
}
const note = { app: 'WhatsApp', title: 'Ali', body: 'Salam' };
test.beforeEach(() => db.clear());

test('nothing arrives until the browser approves the phone', async () => {
  const b = await browser();
  const key = await connect(b);
  await b('poll');
  assert.equal((await call(send, { code: key, ...note })).status, 202);
  assert.deepEqual((await b('poll')).items, []);
  const [link] = (await b('state')).links;
  assert.deepEqual([link.device, link.approved], ['Pixel', false]);
  assert.equal((await b('approve', { id: link.id })).status, 200);
  assert.equal((await call(send, { code: key, ...note })).delivered, 1);
  const { items } = await b('poll');
  assert.deepEqual([items.length, items[0].title, items[0].device], [1, 'Ali', 'Pixel']);
  assert.deepEqual((await b('poll')).items, []);
});

test('the code and the send key cannot read or register', async () => {
  const b = await browser();
  const key = await connect(b);
  for (const t of [key, key.slice(2), '12345678', '']) {
    assert.equal((await as(t)('poll')).status, 401);
  }
  assert.equal((await call(register, { code: key, fcmToken: 'x'.repeat(30) })).status, 400);
  assert.equal((await call(register, { code: ` ${key} `, fcmToken: 'x'.repeat(30) })).status, 400);
});

test('one browser cannot approve or remove for another', async () => {
  const a = await browser();
  const other = await browser();
  await connect(a);
  const [{ id }] = (await a('state')).links;
  assert.equal((await other('approve', { id })).status, 404);
  assert.equal((await other('remove', { id })).status, 404);
  assert.deepEqual((await other('state')).links, []);
});

test('tokens and send keys are never stored in the clear', async () => {
  const { token } = await call(web, { action: 'start' });
  const key = await connect(as(token));
  const dump = JSON.stringify([...db].map(([k, e]) => [k, e.v instanceof Set ? [...e.v] : e.v]));
  assert.ok(!dump.includes(token) && !dump.includes(key));
});

test('a code works once and expires', async () => {
  const b = await browser();
  const { code: pin } = await b('code');
  clock.now += 601_000;
  assert.equal((await call(pair, { action: 'claim', pin })).status, 404);
  const { code: pin2 } = await b('code');
  assert.equal((await call(pair, { action: 'claim', pin: pin2 })).status, 200);
  assert.equal((await call(pair, { action: 'claim', pin: pin2 })).status, 404);
});

test('app 1.0.2 can type the code, and still needs approval', async () => {
  const b = await browser();
  const { code } = await b('code');
  assert.equal((await call(send, { code, ...note })).status, 202);
  assert.equal((await call(send, { code, ...note })).status, 202);
  const [link] = (await b('state')).links;
  await b('approve', { id: link.id });
  await b('poll');
  assert.equal((await call(send, { code, ...note })).delivered, 1);
  assert.equal((await call(pair, { action: 'claim', pin: code })).status, 404);
});

test('an 8-digit send does not use up a code made for a phone receiver', async () => {
  const { pin } = await call(pair, { action: 'new', receiverKey: 'R'.repeat(43), fcmToken: 'x'.repeat(30) });
  assert.equal((await call(send, { code: pin, ...note })).status, 404);
  assert.equal((await call(pair, { action: 'claim', pin })).status, 200);
});

test('guessing 8-digit codes through send is blocked', async () => {
  const b = await browser();
  const { code } = await b('code');
  const wrong = code === '00000000' ? '00000001' : '00000000';
  for (let i = 0; i < 20; i++) await call(send, { code: wrong, ...note }, '6.6.6.6');
  assert.equal((await call(send, { code, ...note }, '6.6.6.6')).status, 404);
  assert.equal((await call(send, { code, ...note }, '7.7.7.7')).status, 202);
});

test('removing a phone or the browser gives the sender 404', async () => {
  const b = await browser();
  const k1 = await connect(b);
  await b('remove', { id: (await b('state')).links[0].id });
  assert.equal((await call(send, { code: k1, ...note })).status, 404);
  const k2 = await connect(b);
  await b('forget');
  assert.equal((await call(send, { code: k2, ...note })).status, 404);
  assert.equal((await b('state')).status, 401);
});

test('content is not stored when the page is closed', async () => {
  const b = await browser();
  const key = await connect(b);
  await b('approve', { id: (await b('state')).links[0].id });
  assert.equal((await call(send, { code: key, ...note })).delivered, 0);
  assert.ok(!JSON.stringify([...db].map(([, e]) => e.v)).includes('Salam'));
});

test('push goes only to real push services, and a dead subscription is dropped', async () => {
  const ec = createECDH('prime256v1');
  const keys = { p256dh: ec.generateKeys('base64url'), auth: randomBytes(16).toString('base64url') };
  const at = (endpoint) => ({ endpoint, keys });
  assert.ok(validSubscription(at('https://fcm.googleapis.com/fcm/send/abc')));
  assert.ok(validSubscription(at('https://web.push.apple.com/abc')));
  for (const bad of ['http://fcm.googleapis.com/x', 'https://evil.com/x', 'https://fcm.googleapis.com.evil.com/x',
    'https://169.254.169.254/', 'https://u@fcm.googleapis.com/', 'https://evilpush.apple.com.x.io/']) {
    assert.ok(!validSubscription(at(bad)), bad);
  }
  const b = await browser();
  const key = await connect(b);
  await b('approve', { id: (await b('state')).links[0].id });
  assert.equal((await b('subscribe', { sub: at('https://evil.com/x') })).status, 400);
  assert.equal((await b('subscribe', { sub: at('https://fcm.googleapis.com/fcm/send/abc') })).status, 200);
  const real = webpush.sendNotification;
  const sent = [];
  try {
    webpush.sendNotification = async (sub, msg) => { sent.push(JSON.parse(msg)); };
    const long = { ...note, body: 'سلام'.repeat(3000) };
    assert.equal((await call(send, { code: key, ...long })).delivered, 1);
    assert.ok(Buffer.byteLength(JSON.stringify(sent[0])) < 3900);
    webpush.sendNotification = async () => { throw Object.assign(new Error('gone'), { statusCode: 410 }); };
    assert.equal((await call(send, { code: key, ...note })).delivered, 0);
  } finally {
    webpush.sendNotification = real;
  }
});
