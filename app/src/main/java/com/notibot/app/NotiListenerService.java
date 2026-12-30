package com.notibot.app;

import android.app.Notification;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class NotiListenerService extends NotificationListenerService {

    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private final SimpleDateFormat time = new SimpleDateFormat("HH:mm:ss", Locale.US);

    // small dedup cache: key -> last-sent time
    private final LinkedHashMap<String, Long> recent =
            new LinkedHashMap<String, Long>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Long> e) {
                    return size() > 200;
                }
            };

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            handle(sbn);
        } catch (Exception ignored) { }
    }

    private void handle(StatusBarNotification sbn) {
        if (sbn == null) return;
        if (!Prefs.consented(this)) return; // no consent, no access
        if (!Prefs.enabled(this)) return;

        final String pkg = sbn.getPackageName();
        if (pkg == null) return;
        if (pkg.equals(getPackageName())) return; // never forward our own notifications

        // optional per-app filter
        String filter = Prefs.filter(this);
        if (!TextUtils.isEmpty(filter)) {
            boolean match = false;
            for (String part : filter.toLowerCase(Locale.US).split(",")) {
                part = part.trim();
                if (!part.isEmpty() && pkg.toLowerCase(Locale.US).contains(part)) {
                    match = true;
                    break;
                }
            }
            if (!match) return;
        }

        Notification n = sbn.getNotification();
        if (n == null) return;
        Bundle ex = n.extras;
        if (ex == null) return;

        CharSequence title = ex.getCharSequence(Notification.EXTRA_TITLE);
        CharSequence text = ex.getCharSequence(Notification.EXTRA_TEXT);
        if (text == null) text = ex.getCharSequence(Notification.EXTRA_BIG_TEXT);

        String t = title == null ? "" : title.toString().trim();
        String b = text == null ? "" : text.toString().trim();
        if (t.isEmpty() && b.isEmpty()) return; // nothing useful

        String appName = appLabel(pkg);

        // dedup identical content within 4 seconds
        String key = pkg + "|" + t + "|" + b;
        long now = System.currentTimeMillis();
        synchronized (recent) {
            Long last = recent.get(key);
            if (last != null && (now - last) < 4000) return;
            recent.put(key, now);
        }

        final String token = Prefs.token(this);
        final String chat = Prefs.chat(this);

        // ---- Free-quota / premium gate ----
        boolean premium = Entitlement.dayPassActive(this) || Entitlement.subActive(this);
        if (!premium && Entitlement.count(this) >= Entitlement.FREE_LIMIT) {
            if (!Entitlement.lockNotified(this)) {
                Entitlement.setLockNotified(this, true);
                exec.submit(() -> Telegram.sendMessage(token, chat,
                        "\u26A0 NotiBot: your " + Entitlement.FREE_LIMIT
                        + " free notifications are used up. Open NotiBot and pick a plan "
                        + "to keep forwarding."));
            }
            return; // locked: stop forwarding
        }

        StringBuilder msg = new StringBuilder();
        msg.append("\uD83D\uDD14 ").append(appName).append("\n");
        if (!t.isEmpty()) msg.append(t).append("\n");
        if (!b.isEmpty()) msg.append(b).append("\n");
        msg.append("\u23F1 ").append(time.format(new Date(now)));

        final String payload = msg.toString();

        // Output 1 — Telegram bot (if configured).
        if (!token.isEmpty() && !chat.isEmpty()) {
            exec.submit(() -> Telegram.sendMessage(token, chat, payload));
        }

        // Output 2 — pairing relay (if this phone is a sender).
        if (Prefs.isSender(this)) {
            final String url = Prefs.relayUrl(this);
            final String code = Prefs.pairCode(this);
            final String secret = Prefs.appSecret(this);
            final String fApp = appName, fT = t, fB = b;
            if (!url.isEmpty() && !code.isEmpty()) {
                exec.submit(() -> Relay.send(url, secret, code, fApp, fT, fB));
            }
        }

        if (!premium) Entitlement.incCount(this);
    }

    private String appLabel(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            CharSequence label = pm.getApplicationLabel(ai);
            return label == null ? pkg : label.toString();
        } catch (Exception e) {
            return pkg;
        }
    }
}
