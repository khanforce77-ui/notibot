# NotiBot

Android app that shows one phone's notifications on the same person's other phone
(or in a browser at receive.propforce.io).

## How it works

1. On the phone that should **receive**, tap "Receive on this phone". It shows an
   8-digit code that works once, for 10 minutes.
2. On the phone that should **send**, tap "Send from this phone", type the code and
   turn on notification access.

```
Sender phone  ──▶  server/ (Vercel)  ──▶  FCM  ──▶  Receiver phone
```

The sender only gets a send-only key, so a code never lets anyone read
notifications; see `server/lib/keys.js`. The backend is described in
[`server/README.md`](server/README.md).

### Firebase (required to build with FCM)

The `com.google.gms.google-services` plugin needs `app/google-services.json` at
build time. Create a free Firebase project (Spark plan, no card), add an Android
app with package `com.notibot.app`, download `google-services.json`, and place it
at `app/google-services.json`. A template is in `app/google-services.json.example`.

## Monetization

- **10 free notifications**, then a plan is required. The **receiving** phone has the
  count and the plan. If the receiver is a browser, or a phone set up in 1.0.x, the sending
  phone has them instead (`Prefs.paysHere`).
- Plans use **Google Play Billing** (product IDs must be created in Play Console):
  - `day_pass` — one-time product (consumable) → unlocks 24 hours
  - `weekly` — subscription
  - `monthly` — subscription
- Entitlement logic lives in `Entitlement.java`; billing in `BillingManager.java`;
  the paywall screen is `PaywallActivity.java`.

## Project layout

```
app/src/main/java/com/notibot/app/
  MainActivity.java         every setup and status screen
  Ui.java                   the building blocks of the screens
  NotiListenerService.java  reads notifications, applies the free limit, sends
  Relay.java                calls the server
  FcmService.java           shows received notifications
  Prefs.java, Entitlement.java, BillingManager.java, PaywallActivity.java
```

## Build and test

Requires Android SDK platform 36, JDK 17+, Gradle 8.13+.

```
gradle :app:assembleDebug           # debug APK
gradle :app:bundleRelease           # release AAB for Play (needs signing config)

node server/test/dev-server.js &    # taps through every screen against the real server code
gradle :app:testDebugUnitTest -PrelayUrl=http://127.0.0.1:3000 -PtestToken=test-token-of-this-phone
```

Never build a release with `-PrelayUrl` or `-PtestToken`.
