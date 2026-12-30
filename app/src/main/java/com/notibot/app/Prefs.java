package com.notibot.app;

import android.content.Context;
import android.content.SharedPreferences;

public class Prefs {
    private static final String NAME = "notibot";

    // Telegram mode
    public static final String KEY_TOKEN = "token";
    public static final String KEY_CHAT = "chat";
    public static final String KEY_ENABLED = "enabled";
    public static final String KEY_FILTER = "filter"; // comma-separated substrings; empty = all

    // Pairing (FCM relay) mode
    public static final String KEY_RELAY_ROLE = "relay_role"; // "off" | "send" | "receive"
    public static final String KEY_RELAY_URL = "relay_url";   // e.g. https://xxx.vercel.app
    public static final String KEY_PAIR_CODE = "pair_code";   // shared secret code
    public static final String KEY_APP_SECRET = "app_secret"; // optional x-app-secret
    public static final String KEY_FCM_TOKEN = "fcm_token";   // last known device token

    // Default relay backend: dedicated API subdomain for the relay. Users can change it.
    public static final String DEFAULT_RELAY_URL = "https://api.propforce.io";

    // Set only when the user taps "I agree" on the disclosure screen.
    public static final String KEY_CONSENT = "consent_v1";
    public static final String PRIVACY_URL = "https://api.propforce.io/privacy";

    public static SharedPreferences get(Context ctx) {
        return ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    /** Nothing may be read or sent until this is true (Play User Data policy). */
    public static boolean consented(Context c) { return get(c).getBoolean(KEY_CONSENT, false); }

    public static String token(Context c) { return get(c).getString(KEY_TOKEN, ""); }
    public static String chat(Context c) { return get(c).getString(KEY_CHAT, ""); }
    public static boolean enabled(Context c) { return get(c).getBoolean(KEY_ENABLED, true); }
    public static String filter(Context c) { return get(c).getString(KEY_FILTER, ""); }

    public static String relayRole(Context c) { return get(c).getString(KEY_RELAY_ROLE, "off"); }
    public static String relayUrl(Context c) { return get(c).getString(KEY_RELAY_URL, DEFAULT_RELAY_URL); }
    public static String pairCode(Context c) { return get(c).getString(KEY_PAIR_CODE, ""); }
    public static String appSecret(Context c) { return get(c).getString(KEY_APP_SECRET, ""); }
    public static String fcmToken(Context c) { return get(c).getString(KEY_FCM_TOKEN, ""); }

    public static boolean isSender(Context c) { return "send".equals(relayRole(c)); }
    public static boolean isReceiver(Context c) { return "receive".equals(relayRole(c)); }
}
