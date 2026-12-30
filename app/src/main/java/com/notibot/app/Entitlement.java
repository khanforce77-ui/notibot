package com.notibot.app;

import android.content.Context;
import android.content.SharedPreferences;

/** Tracks the free quota and premium entitlement (day pass / subscription). */
public class Entitlement {

    public static final int FREE_LIMIT = 10;

    // Play Console product IDs (create these exactly in Play Console)
    public static final String DAY_PASS = "day_pass";      // one-time (consumable), unlocks 24h
    public static final String SUB_WEEKLY = "weekly";       // subscription
    public static final String SUB_MONTHLY = "monthly";     // subscription

    private static final String NAME = "entitlement";
    private static final String K_COUNT = "free_count";
    private static final String K_DAYPASS_EXP = "daypass_exp";
    private static final String K_DAYPASS_TOKEN = "daypass_token";
    private static final String K_SUB = "sub_active";
    private static final String K_LOCK_NOTIFIED = "lock_notified";

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    public static int count(Context c) { return sp(c).getInt(K_COUNT, 0); }

    public static void incCount(Context c) {
        sp(c).edit().putInt(K_COUNT, count(c) + 1).apply();
    }

    public static int remainingFree(Context c) {
        int r = FREE_LIMIT - count(c);
        return Math.max(r, 0);
    }

    public static boolean dayPassActive(Context c) {
        return System.currentTimeMillis() < sp(c).getLong(K_DAYPASS_EXP, 0L);
    }

    public static long dayPassExpiry(Context c) {
        return sp(c).getLong(K_DAYPASS_EXP, 0L);
    }

    /** Unlocks 24 hours, once per purchase: the same token never grants a second day. */
    public static synchronized void grantDayPass(Context c, String purchaseToken) {
        if (purchaseToken.equals(sp(c).getString(K_DAYPASS_TOKEN, null))) return;
        long exp = System.currentTimeMillis() + 24L * 60 * 60 * 1000;
        sp(c).edit().putLong(K_DAYPASS_EXP, exp)
                .putString(K_DAYPASS_TOKEN, purchaseToken)
                .putBoolean(K_LOCK_NOTIFIED, false).commit();
    }

    public static boolean subActive(Context c) { return sp(c).getBoolean(K_SUB, false); }

    public static void setSubActive(Context c, boolean v) {
        SharedPreferences.Editor e = sp(c).edit().putBoolean(K_SUB, v);
        if (v) e.putBoolean(K_LOCK_NOTIFIED, false);
        e.apply();
    }

    /** True at most once per interval; used to limit checks with Google Play. */
    static synchronized boolean checkDue(Context c, long intervalMs) {
        long now = System.currentTimeMillis(), last = sp(c).getLong("sub_checked", 0);
        if (now >= last && now - last < intervalMs) return false;
        sp(c).edit().putLong("sub_checked", now).apply();
        return true;
    }

    public static boolean lockNotified(Context c) {
        return sp(c).getBoolean(K_LOCK_NOTIFIED, false);
    }

    public static void setLockNotified(Context c, boolean v) {
        sp(c).edit().putBoolean(K_LOCK_NOTIFIED, v).apply();
    }

    /** True if the user may forward notifications right now. */
    public static boolean isAllowed(Context c) {
        return count(c) < FREE_LIMIT || dayPassActive(c) || subActive(c);
    }

    /** True once the free quota is used up and no premium is active. */
    public static boolean isLocked(Context c) {
        return count(c) >= FREE_LIMIT && !dayPassActive(c) && !subActive(c);
    }
}
