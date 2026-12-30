package com.notibot.app;

import android.content.Context;
import android.content.SharedPreferences;

public class Prefs {
    private static final String NAME = "notibot";
    public static final String KEY_TOKEN = "token";
    public static final String KEY_CHAT = "chat";
    public static final String KEY_ENABLED = "enabled";
    public static final String KEY_FILTER = "filter"; // comma-separated substrings; empty = all

    public static SharedPreferences get(Context ctx) {
        return ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    public static String token(Context c) { return get(c).getString(KEY_TOKEN, ""); }
    public static String chat(Context c) { return get(c).getString(KEY_CHAT, ""); }
    public static boolean enabled(Context c) { return get(c).getBoolean(KEY_ENABLED, true); }
    public static String filter(Context c) { return get(c).getString(KEY_FILTER, ""); }
}
