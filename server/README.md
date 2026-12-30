# NotiBot relay server (Vercel + FCM)

A tiny serverless backend that relays notifications **phone-to-phone** using a
pairing code. No Telegram, no bot. A receiver phone never needs anything but the
NotiBot app and the sender's pairing code.

```
Sender phone  --(POST /api/send)-->  Vercel  --(FCM push)-->  Receiver phone(s)
Receiver phone --(POST /api/register)--> Vercel (stores code -> FCM token)
```

Everything here runs on free tiers (Vercel Hobby + Firebase FCM + Upstash Redis),
no credit card required.

## Endpoints

| Method | Path            | Who calls it   | Body                                   |
|--------|-----------------|----------------|----------------------------------------|
| POST   | `/api/pair`     | both (1.1+)    | see `api/pair.js`                      |
| POST   | `/api/plan`     | paying phone   | see `api/plan.js`                      |
| POST   | `/api/register` | receiver phone | `{ "code", "fcmToken" }`               |
| POST   | `/api/send`     | sender phone   | `{ "code", "app", "title", "body" }`   |
| GET    | `/api/health`   | you (debug)    | —                                      |

A pairing code maps to a **set** of receiver device tokens, so one sender can
fan out to several receivers. Entries expire 30 days after the last register.

## Environment variables (set in Vercel → Project → Settings → Environment Variables)

| Name                          | Required | What it is                                                                 |
|-------------------------------|----------|----------------------------------------------------------------------------|
| `GOOGLE_SERVICE_ACCOUNT_JSON` | yes      | The entire service-account JSON from Firebase (paste the file's contents). |
| `UPSTASH_REDIS_REST_URL`      | yes      | From the Upstash database page (REST API section).                         |
| `UPSTASH_REDIS_REST_TOKEN`    | yes      | From the same Upstash page.                                                |
| `APP_SECRET`                  | optional | If set, every request must send header `x-app-secret: <same value>`.       |

> Keep `GOOGLE_SERVICE_ACCOUNT_JSON` secret — it can send pushes for your Firebase
> project. It lives only in Vercel's env, never in the app.

## Get the Firebase service account

1. Firebase Console → your project → ⚙ **Project settings** → **Service accounts**.
2. **Generate new private key** → downloads a `.json` file.
3. Open it, copy the whole content, paste it as `GOOGLE_SERVICE_ACCOUNT_JSON` in Vercel.

## Get the Upstash Redis (free)

Either add **Upstash** from the Vercel Marketplace (Storage tab) — it injects the
two `UPSTASH_REDIS_REST_*` vars for you — or create a free database at
[upstash.com](https://upstash.com) and copy the REST URL + token.

## Deploy

```bash
cd server
npm install        # local only; Vercel installs automatically on deploy
vercel              # link + deploy (first run sets up the project)
vercel --prod       # production deploy
```

Set the **Root Directory** to `server` if you deploy this repo from the Vercel
dashboard, since the backend lives in a subfolder.

## Quick test

```bash
curl https://api.propforce.io/api/health
# {"ok":true,...,"configured":{"fcm":true,"redis":true,...}}

# register a fake receiver
curl -X POST https://api.propforce.io/api/register \
  -H 'content-type: application/json' \
  --data '{"code":"test-code-123456","fcmToken":"<a real device token>"}'

# send to it
curl -X POST https://api.propforce.io/api/send \
  -H 'content-type: application/json' \
  --data '{"code":"test-code-123456","app":"WhatsApp","title":"Hi","body":"It works"}'
```

## Browser receiver (`/receive`)

A browser can receive instead of a phone. The page shows an 8-digit code (10 minutes,
one use); the sender swaps it through `/api/pair` for a send-only `w_` key; nothing is
delivered until someone presses **Allow** on the page. Content goes out by Web Push and
is not stored. If the browser has no push, it waits in Redis for at most 2 minutes and
only while the page is open. `lib/web.js` explains the security model. The Web Push key
pair is created on first use and kept in Redis (`web:vapid`); deleting it breaks every
existing browser subscription until its page is opened again.
