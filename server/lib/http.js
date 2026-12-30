// Small shared helpers for the API routes.

// Read and parse a JSON body whether or not the platform pre-parsed it.
export async function readJson(req) {
  if (req.body) {
    if (typeof req.body === 'string') {
      try { return JSON.parse(req.body); } catch { return {}; }
    }
    return req.body;
  }
  const chunks = [];
  for await (const c of req) chunks.push(c);
  const raw = Buffer.concat(chunks).toString('utf8');
  if (!raw) return {};
  try { return JSON.parse(raw); } catch { return {}; }
}

// Optional shared secret. If APP_SECRET is set in the environment, every
// request must send the same value in the "x-app-secret" header. This is a
// light anti-abuse measure — the real access control is the pairing code.
export function requireSecret(req, res) {
  const expected = process.env.APP_SECRET; // optional shared secret
  if (!expected) return true;
  const got = req.headers['x-app-secret'];
  if (got === expected) return true;
  res.status(401).json({ ok: false, error: 'Unauthorized' });
  return false;
}

export function isValidFcmToken(t) {
  return typeof t === 'string' && t.trim().length >= 20 && t.length <= 4096;
}

// A pairing code: 6–64 chars, letters/digits/dash/underscore. Keep it long
// and random (the app generates one) so others cannot guess it.
export function isValidCode(code) {
  return typeof code === 'string' && /^[A-Za-z0-9_-]{6,64}$/.test(code.trim());
}
