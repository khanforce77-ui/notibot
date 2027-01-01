package com.notibot.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Collections;
import java.util.Set;

public class Prefs {
    private static final String NAME = "notibot";

    public static final String KEY_ENABLED = "enabled";       // sender: forwarding on or paused
    public static final String KEY_APPS = "apps";             // sender: chosen packages; empty = all
    public static final String KEY_OLD_FILTER = "filter";     // typed in 1.0.x; kept until apps are chosen

    public static final String KEY_ROLE = "relay_role";       // "off" | "send" | "receive"
    public static final String KEY_PAIR_CODE = "pair_code";   // sender: key to send with (1.0.x: both sides)
    public static final String KEY_RECEIVER_KEY = "receiver_key"; // receiver: secret, never shown
    public static final String KEY_PEER = "peer_name";        // name(s) of the other phone
    public static final String KEY_PEER_STATE = "peer_state"; // sender: "" | "gone" | "waiting"
    public static final String KEY_CONNECTED = "connected";   // receiver: a sender has connected
    public static final String KEY_FCM_TOKEN = "fcm_token";
    public static final String KEY_PIN = "pin";               // receiver: code on screen
    public static final String KEY_PIN_UNTIL = "pin_until";

    // Anti-theft mode: keep running, auto-start on boot, show the ongoing notification.
    // Off by default; only the Protection screen turns it on.
    public static final String KEY_PROTECT = "protect_v1";

    // Set only when the user taps "I agree" on the disclosure screen.
    public static final String KEY_CONSENT = "consent_v1";
    public static final String PRIVACY_URL = "https://api.propforce.io/privacy";

    public static SharedPreferences get(Context ctx) {
        return ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    /** Nothing may be read or sent until this is true (Play User Data policy). */
    public static boolean consented(Context c) { return get(c).getBoolean(KEY_CONSENT, false); }

    public static boolean enabled(Context c) { return get(c).getBoolean(KEY_ENABLED, true); }

    /** Anti-theft mode on (keep-alive service + auto-start on boot). */
    public static boolean protect(Context c) { return get(c).getBoolean(KEY_PROTECT, false); }
    public static void setProtect(Context c, boolean on) {
        get(c).edit().putBoolean(KEY_PROTECT, on).apply();
    }
    public static String oldFilter(Context c) { return get(c).getString(KEY_OLD_FILTER, ""); }
    public static Set<String> apps(Context c) {
        return get(c).getStringSet(KEY_APPS, Collections.emptySet());
    }

    public static String role(Context c) { return get(c).getString(KEY_ROLE, "off"); }
    public static boolean isSender(Context c) { return "send".equals(role(c)); }
    public static boolean isReceiver(Context c) { return "receive".equals(role(c)); }

    public static String pairCode(Context c) { return get(c).getString(KEY_PAIR_CODE, ""); }
    public static String receiverKey(Context c) { return get(c).getString(KEY_RECEIVER_KEY, ""); }
    public static String fcmToken(Context c) { return get(c).getString(KEY_FCM_TOKEN, ""); }
    public static String peer(Context c) { return get(c).getString(KEY_PEER, ""); }
    public static String peerState(Context c) { return get(c).getString(KEY_PEER_STATE, ""); }
    public static boolean connected(Context c) { return get(c).getBoolean(KEY_CONNECTED, false); }

    /**
     * The receiving phone has the free count and the plan. The sending phone has them only
     * when the other side cannot buy: a browser, or a phone set up in 1.0.x.
     */
    public static boolean paysHere(Context c) {
        return isSender(c) ? !pairCode(c).startsWith("s_")
                : isReceiver(c) && !receiverKey(c).isEmpty();
    }

    /** Receiver side: a sending phone has connected. */
    public static synchronized void addSender(Context c, String name) {
        String old = peer(c);
        SharedPreferences.Editor e = get(c).edit().putBoolean(KEY_CONNECTED, true);
        if (name != null && !name.isEmpty() && !(", " + old + ", ").contains(", " + name + ", ")) {
            e.putString(KEY_PEER, old.isEmpty() ? name : old + ", " + name);
        }
        e.apply();
    }

    /** Forgets the connection. App choices, consent and the free count stay. */
    public static void disconnect(Context c) {
        get(c).edit().remove(KEY_ROLE).remove(KEY_PAIR_CODE).remove(KEY_RECEIVER_KEY)
                .remove(KEY_PEER).remove(KEY_PEER_STATE).remove(KEY_CONNECTED)
                .remove(KEY_FCM_TOKEN).remove(KEY_PIN).remove(KEY_PIN_UNTIL).apply();
    }

    /** Settings that 1.0.x stored and this version no longer uses, such as a bot token. */
    public static void removeOldSettings(Context c) {
        SharedPreferences p = get(c);
        if (p.contains("token") || p.contains("relay_url")) {
            p.edit().remove("token").remove("chat").remove("relay_url").remove("app_secret").apply();
        }
        // 1.0.x receivers have no "connected" flag but were set up by hand on both phones.
        if (isReceiver(c) && receiverKey(c).isEmpty() && !connected(c)) addSender(c, "");
    }
}
