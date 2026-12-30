package com.notibot.app;

import android.app.Notification;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class NotiListenerService extends NotificationListenerService {

    private final ExecutorService exec = Executors.newSingleThreadExecutor();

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
        if (!Prefs.isSender(this) || !Prefs.enabled(this)) return;

        final String pkg = sbn.getPackageName();
        if (pkg == null) return;
        if (pkg.equals(getPackageName())) return; // never forward our own notifications

        if (!appChosen(pkg)) return;

        Notification n = sbn.getNotification();
        if (n == null) return;
        // Music players, downloads and "3 new messages" group headers would only repeat
        // themselves and use up free notifications. Calls are ongoing too, but wanted.
        boolean call = Notification.CATEGORY_CALL.equals(n.category);
        if (!call && (n.flags & (Notification.FLAG_ONGOING_EVENT
                | Notification.FLAG_GROUP_SUMMARY)) != 0) return;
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

        // One at a time, so the free count is right even when many arrive together.
        exec.submit(() -> forward(appName, t, b));
    }

    private void forward(String app, String title, String body) {
        if (!Prefs.paysHere(this)) {
            Relay.send(this, app, title, body); // the receiving phone keeps the count
            return;
        }
        BillingManager.refreshIfOld(this);
        boolean premium = Entitlement.dayPassActive(this) || Entitlement.subActive(this);
        if (!premium && Entitlement.count(this) >= Entitlement.FREE_LIMIT) {
            tellLimitReached();
            return; // locked: stop forwarding
        }
        Relay.Result r = Relay.send(this, app, title, body);
        // Only a notification that reached the other phone uses up a free one.
        if (!premium && r.ok() && r.status != 202) {
            Entitlement.incCount(this);
            if (Entitlement.count(this) >= Entitlement.FREE_LIMIT) tellLimitReached();
        }
    }

    /** Tells both phones once, so the notifications do not just stop. */
    private void tellLimitReached() {
        if (Entitlement.lockNotified(this)) return;
        String title = "Free limit reached";
        Relay.Result r = Relay.send(this, "NotiBot", title, "Your " + Entitlement.FREE_LIMIT
                + " free notifications are used up. Open NotiBot on " + Relay.phoneName(this)
                + " and pick a plan to keep going.");
        if (r.ok()) Entitlement.setLockNotified(this, true);
        FcmService.show(this, title, "Open NotiBot and pick a plan to keep sending.",
                PaywallActivity.class);
    }

    private boolean appChosen(String pkg) {
        Set<String> apps = Prefs.apps(this);
        if (!apps.isEmpty()) return apps.contains(pkg);
        // 1.0.x let the user type parts of package names; respect that until apps are chosen.
        String old = Prefs.oldFilter(this).trim();
        if (old.isEmpty()) return true;
        for (String part : old.toLowerCase(Locale.US).split(",")) {
            part = part.trim();
            if (!part.isEmpty() && pkg.toLowerCase(Locale.US).contains(part)) return true;
        }
        return false;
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
