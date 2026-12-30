'use strict';
const $ = (id) => document.getElementById(id);
const TOKEN = 'notibot_token';
const canPush = 'serviceWorker' in navigator && 'PushManager' in window && 'Notification' in window;
const isIphone = /iPhone|iPad/.test(navigator.userAgent) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);

let links = [];
let codeEnds = 0;
let pushOn = false;
let timer = 0;

const token = () => localStorage.getItem(TOKEN);

async function api(action, extra) {
  const res = await fetch('/api/web', {
    method: 'POST',
    headers: { 'content-type': 'application/json', ...(token() && { authorization: 'Bearer ' + token() }) },
    body: JSON.stringify({ action, ...extra }),
  }).catch(() => { throw new Error('No connection. Check your internet and try again.'); });
  const data = await res.json().catch(() => ({}));
  if (res.status === 401 && action !== 'start') {
    localStorage.removeItem(TOKEN);
    links = [];
    codeEnds = 0;
    render();
    throw new Error('This browser was disconnected. Get a new code to connect again.');
  }
  if (!res.ok) throw new Error(data.error || 'Something went wrong. Please try again.');
  return data;
}

function showError(e) {
  $('error').textContent = e ? e.message : '';
  $('error').hidden = !e;
}

// Runs a button's action: blocks double taps and shows any error.
function onClick(id, fn) {
  const b = typeof id === 'string' ? $(id) : id;
  b.addEventListener('click', async () => {
    b.disabled = true;
    showError(null);
    try { await fn(); } catch (e) { showError(e); }
    b.disabled = false;
  });
}

function el(tag, cls, text) {
  const n = document.createElement(tag);
  if (cls) n.className = cls;
  if (text != null) n.textContent = text; // never HTML: this text comes from other apps
  return n;
}

// ---- push ----

const keyBytes = (s) =>
  Uint8Array.from(atob(s.replace(/-/g, '+').replace(/_/g, '/')), (c) => c.charCodeAt(0));

async function setUpPush(pushKey) {
  pushOn = false;
  if (!canPush || Notification.permission !== 'granted') return;
  try {
    await navigator.serviceWorker.register('/receive-sw.js');
    const reg = await navigator.serviceWorker.ready;
    let sub = await reg.pushManager.getSubscription();
    const want = keyBytes(pushKey);
    if (sub) {
      const have = new Uint8Array(sub.options.applicationServerKey || []);
      if (have.length !== want.length || have.some((b, i) => b !== want[i])) {
        await sub.unsubscribe();
        sub = null;
      }
    }
    sub ||= await reg.pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: want });
    await api('subscribe', { sub: sub.toJSON() });
    pushOn = true;
  } catch (e) {
    console.warn('push unavailable', e); // the page still works while it is open
  }
}

async function dropPush() {
  if (!canPush) return;
  const reg = await navigator.serviceWorker.getRegistration('/receive-sw.js');
  const sub = reg && (await reg.pushManager.getSubscription());
  if (sub) await sub.unsubscribe();
}

// ---- page ----

function render() {
  const on = Boolean(token());
  const approved = links.filter((l) => l.approved);
  const waiting = links.filter((l) => !l.approved);
  const pairing = on && codeEnds > Date.now();

  $('welcome').hidden = on;
  $('pairing').hidden = !pairing;
  // While the first phone is being connected, show only the code.
  $('feed').hidden = $('phones').hidden = !on || (pairing && !approved.length);
  $('state').hidden = !on;
  $('state').textContent = approved.length ? 'Connected' : 'Not connected yet';

  $('live').hidden = !on || pushOn || $('phones').hidden;
  if (!pushOn) {
    const denied = canPush && Notification.permission === 'denied';
    $('liveText').textContent =
      'Notifications arrive only while this page is open. ' +
      (isIphone && !canPush
        ? 'On iPhone, tap Share, then Add to Home Screen, and open NotiBot from there to get them all the time.'
        : denied
          ? "Notifications are blocked for this site. Allow them in your browser's site settings, then reload."
          : 'Turn on notifications to get them when it is closed too.');
    $('enable').hidden = !canPush || denied;
  }

  $('requests').replaceChildren(...waiting.map((l) => {
    const box = el('div', 'request');
    box.append(el('h2', '', `${l.device} wants to connect`),
      el('p', '', 'Allow it only if you just typed the code on this phone yourself.'));
    const row = el('div', 'actions');
    const yes = el('button', 'primary', 'Allow');
    const no = el('button', '', 'Reject');
    onClick(yes, async () => { await api('approve', { id: l.id }); codeEnds = 0; await refresh(); });
    onClick(no, async () => { await api('remove', { id: l.id }); await refresh(); });
    row.append(yes, no);
    box.append(row);
    return box;
  }));

  $('links').replaceChildren(...approved.map((l) => {
    const li = el('li');
    const b = el('button', 'quiet', 'Remove');
    b.setAttribute('aria-label', 'Remove ' + l.device);
    onClick(b, async () => { await api('remove', { id: l.id }); await refresh(); });
    li.append(el('span', '', l.device), b);
    return li;
  }));
}

let shown = '';
async function refresh() {
  const s = await api('state');
  links = s.links;
  // Redraw only on a change, so a button is not replaced while it is being pressed.
  const now = JSON.stringify([links, codeEnds > Date.now(), pushOn]);
  if (now !== shown) { shown = now; render(); }
  return s;
}

async function showFeed() {
  const items = token() ? await listItems() : [];
  $('empty').hidden = items.length > 0;
  $('clear').hidden = !items.length;
  $('items').replaceChildren(...items.map((n) => {
    const li = el('li');
    const meta = el('div', 'meta');
    meta.append(el('span', '', [n.app, n.device].filter(Boolean).join(' · ')),
      el('time', '', new Date(n.at).toLocaleString([], { dateStyle: 'medium', timeStyle: 'short' })));
    li.append(meta);
    if (n.title) li.append(el('div', 'title', n.title));
    if (n.body) li.append(el('div', 'body', n.body));
    return li;
  }));
}

async function getCode() {
  const { code, expiresIn } = await api('code');
  codeEnds = Date.now() + expiresIn * 1000;
  $('code').replaceChildren(el('span', '', code.slice(0, 4)), el('span', '', code.slice(4)));
  $('code').setAttribute('aria-label', code.split('').join(' '));
  render();
  schedule(0);
}

// One loop: asks often only while a code is on screen or push is not available.
function schedule(ms) {
  clearTimeout(timer);
  timer = setTimeout(tick, ms);
}

async function tick() {
  if (!token() || document.hidden) return; // resumes on visibilitychange
  const pairing = codeEnds > Date.now() || links.some((l) => !l.approved);
  try {
    if (pairing) await refresh();
    if (!pushOn && links.some((l) => l.approved)) await pollLive();
  } catch (e) { showError(e); }
  if (pairing) schedule(3000);
  else if (!pushOn && links.length) schedule(5000);
}

async function pollLive() {
  const { items } = await api('poll');
  for (const n of items) await saveItem(n);
  if (items.length) await showFeed();
}

setInterval(() => {
  if (!codeEnds) return;
  const s = Math.max(0, Math.round((codeEnds - Date.now()) / 1000));
  $('left').textContent = `Works once. Expires in ${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`;
  if (!s) { codeEnds = 0; render(); }
}, 1000);

async function askPermission() {
  if (canPush && Notification.permission === 'default') await Notification.requestPermission();
}

onClick('start', async () => {
  await askPermission(); // first, while the browser still counts this as a tap
  if (!token()) localStorage.setItem(TOKEN, (await api('start')).token);
  await setUpPush((await refresh()).pushKey);
  await getCode();
  await showFeed();
});
onClick('enable', async () => {
  await askPermission();
  await setUpPush((await refresh()).pushKey);
  render();
});
onClick('add', getCode);
onClick('fresh', getCode);
onClick('hide', async () => { codeEnds = 0; render(); });
onClick('clear', async () => { await clearItems(); await showFeed(); });
onClick('test', async () => {
  if (!pushOn) await api('poll'); // tells the server that this page is open
  const { delivered } = await api('test');
  if (!pushOn) await pollLive();
  $('notice').textContent = delivered ? 'Test sent.' : 'The test could not be delivered.';
});
onClick('forget', async () => {
  await api('forget');
  localStorage.removeItem(TOKEN);
  links = [];
  codeEnds = 0;
  pushOn = false;
  shown = '';
  await dropPush();
  await clearItems();
  render();
  await showFeed();
});

document.addEventListener('visibilitychange', () => {
  if (!document.hidden) { showFeed(); schedule(0); }
});
if (canPush) navigator.serviceWorker.addEventListener('message', showFeed);

(async () => {
  render();
  if (!token()) return;
  await showFeed();
  try {
    await setUpPush((await refresh()).pushKey);
    render();
    schedule(0);
  } catch (e) { showError(e); }
})();
