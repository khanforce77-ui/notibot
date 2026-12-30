# NotiBot

Android app that forwards your phone's notifications to **your own Telegram bot**.
No root, no third-party server — notifications go directly from the phone to the
user's own Telegram bot via the Telegram Bot API.

## How it works

- Uses Android `NotificationListenerService` (the user grants "Notification access").
- Each user creates their own Telegram bot with @BotFather and enters the bot token.
- The app reads the bot's chat ID automatically via `getUpdates`.
- Every notification (app name + title + text + time) is sent to that chat.
- Optional per-app filter (match on package name substring).

## Pairing mode (phone-to-phone, no Telegram)

As an alternative to Telegram, NotiBot can forward notifications straight to
**another phone** running NotiBot, via a tiny relay backend and Firebase Cloud
Messaging (FCM). The receiver needs only the app and a pairing code.

```
Sender phone  ──▶  Relay (Vercel)  ──▶  FCM  ──▶  Receiver phone
```

- **Sender**: set the relay URL + pairing code, pick "Use as SENDER". Each
  notification is POSTed to `/api/send`.
- **Receiver**: enter the same relay URL + code, pick "Use as RECEIVER". The app
  registers its FCM token via `/api/register` and shows pushes as notifications.
- Telegram and pairing can be used together or separately.

The backend lives in [`server/`](server/) — deploy it to Vercel (free). It needs
a Firebase service account and a free Upstash Redis; see `server/README.md`.

Client classes: `Relay.java` (calls the backend), `FcmService.java` (receives
pushes). Config keys are in `Prefs.java`.

### Firebase (required to build with FCM)

The `com.google.gms.google-services` plugin needs `app/google-services.json` at
build time. Create a free Firebase project (Spark plan, no card), add an Android
app with package `com.notibot.app`, download `google-services.json`, and place it
at `app/google-services.json`. A template is in `app/google-services.json.example`.

## Monetization

- **10 free notifications**, then a plan is required to keep forwarding.
- Plans use **Google Play Billing** (product IDs must be created in Play Console):
  - `day_pass` — one-time product (consumable) → unlocks 24 hours
  - `weekly` — subscription
  - `monthly` — subscription
- Entitlement logic lives in `Entitlement.java`; billing in `BillingManager.java`;
  the paywall screen is `PaywallActivity.java`.

## Project layout

```
app/src/main/java/com/notibot/app/
  MainActivity.java         setup screen + in-app bot guide
  NotiListenerService.java  reads notifications, applies gate, forwards to Telegram
  Telegram.java             Telegram Bot API (sendMessage, getUpdates) via HttpURLConnection
  Prefs.java                token / chat id / filter / enabled
  Entitlement.java          free quota + premium entitlement
  BillingManager.java       Google Play Billing wrapper
  PaywallActivity.java      plans screen
```

## Build

Requires Android SDK (platform 35, build-tools 35.0.0), JDK 17+, Gradle 8.x.

```
gradle :app:assembleDebug           # debug APK -> app/build/outputs/apk/debug/
gradle :app:bundleRelease           # release AAB for Play (needs signing config)
```

## Play Store checklist

1. Create the three products in Play Console with the exact IDs above.
2. Add a Privacy Policy URL (required — notification access is sensitive).
3. Complete the Data safety form (declare notification access + what is sent).
4. Upload a signed AAB to a testing track; billing only works from Play.
5. Prominent in-app disclosure is already shown on the main screen.

## Privacy

The app only sends notifications to the user's own Telegram bot. It does not
collect, store, or transmit data to the developer or any third party.
