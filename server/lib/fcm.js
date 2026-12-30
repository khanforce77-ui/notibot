// Firebase Cloud Messaging (HTTP v1) sender.
//
// Set ONE env var with the whole service-account JSON file content:
//   GOOGLE_SERVICE_ACCOUNT_JSON = { ... the JSON you download from Firebase ... }
//
// (Firebase Console -> Project settings -> Service accounts ->
//  "Generate new private key" -> paste the downloaded file's content.)

import { JWT } from 'google-auth-library';

let cachedClient = null;
let cachedProjectId = null;

function loadServiceAccount() {
  const raw = process.env.GOOGLE_SERVICE_ACCOUNT_JSON;
  if (!raw) {
    throw new Error('GOOGLE_SERVICE_ACCOUNT_JSON is not set');
  }
  let sa;
  try {
    sa = JSON.parse(raw);
  } catch {
    // Some dashboards escape newlines; try a base64 fallback too.
    try {
      sa = JSON.parse(Buffer.from(raw, 'base64').toString('utf8'));
    } catch {
      throw new Error('GOOGLE_SERVICE_ACCOUNT_JSON is not valid JSON');
    }
  }
  if (!sa.client_email || !sa.private_key || !sa.project_id) {
    throw new Error('Service account JSON is missing client_email/private_key/project_id');
  }
  // Env vars often turn real newlines into the two characters "\n".
  sa.private_key = String(sa.private_key).replace(/\\n/g, '\n');
  return sa;
}

function client() {
  if (cachedClient) return cachedClient;
  const sa = loadServiceAccount();
  cachedProjectId = sa.project_id;
  cachedClient = new JWT({
    email: sa.client_email,
    key: sa.private_key,
    scopes: ['https://www.googleapis.com/auth/firebase.messaging'],
  });
  return cachedClient;
}

async function accessToken() {
  const { token } = await client().getAccessToken();
  if (!token) throw new Error('Could not obtain FCM access token');
  return token;
}

// FCM refuses messages over 4096 bytes, so long texts are shortened to fit.
export function clip(text, maxBytes) {
  const buf = Buffer.from(String(text || ''), 'utf8');
  if (buf.length <= maxBytes) return buf.toString('utf8');
  let end = maxBytes - 3; // room for the ellipsis
  while (end > 0 && (buf[end] & 0xc0) === 0x80) end--; // never cut inside a character
  return buf.subarray(0, end).toString('utf8') + '\u2026';
}

/**
 * With showBy "app", the app itself shows the notification (it counts the free ones
 * first). Otherwise Android shows it as is, which app 1.0.x relies on.
 *
 * Push one notification to a single device token.
 * Returns { ok: true } or { ok: false, status, unregistered }.
 */
export async function sendToToken(fcmToken, { title, body, data, showBy }) {
  const projectId = cachedProjectId || loadServiceAccount().project_id;
  const bearer = await accessToken();

  const message = showBy === 'app' ? {
    message: {
      token: fcmToken,
      android: { priority: 'high' },
      data: { ...data, title: clip(title, 300), body: clip(body, 2500) },
    },
  } : {
    message: {
      token: fcmToken,
      notification: { title: clip(title, 300) || 'Notification', body: clip(body, 2500) },
      android: {
        priority: 'high',
        notification: { sound: 'default', channel_id: 'notibot_relay' },
      },
      data: data || {},
    },
  };

  const res = await fetch(
    `https://fcm.googleapis.com/v1/projects/${projectId}/messages:send`,
    {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${bearer}`,
        'Content-Type': 'application/json',
      },
      body: JSON.stringify(message),
    }
  );

  if (res.ok) return { ok: true };

  const errText = await res.text().catch(() => '');
  // A token that no longer exists should be dropped by the caller.
  const unregistered =
    res.status === 404 ||
    /UNREGISTERED|registration token/i.test(errText);
  return { ok: false, status: res.status, unregistered, error: errText };
}
