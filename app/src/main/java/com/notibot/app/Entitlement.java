package com.notibot.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.UUID;

/** Tracks the free quota and premium entitlement (day pass / subscription). */
public class Entitlement {

    public static final int FREE_LIMIT = 10;

    // Play Console product IDs (create these exactly in Play Console)
    public static final String DAY_PASS = "day_pass";      // one-time (consumable), unlocks 24h
    public static final String SUB_WEEKLY = "weekly";       // subscription
    public static final String SUB_MONTHLY = "monthly";     // subscription

    // A code the user can enter to unlock the full version for good (their own use).
    public static final String REDEEM_CODE = "527443";

    private static final String NAME = "entitlement";
    private static final String K_COUNT = "free_count";
    private static final String K_DAYPASS_EXP = "daypass_exp";
    private static final String K_DAYPASS_TOKEN = "daypass_token";
    private static final String K_SUB = "sub_active";
    private static final String K_REDEEM = "redeemed";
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

    /** Full version permanently unlocked by a redeem code. Never expires. */
    public static boolean redeemed(Context c) { return sp(c).getBoolean(K_REDEEM, false); }

    /**
     * Checks a redeem code. On a match, unlocks the full version for good and returns true.
     * A wrong code changes nothing and returns false.
     */
    public static synchronized boolean tryRedeem(Context c, String code) {
        if (code == null || !REDEEM_CODE.equals(code.trim())) return false;
        sp(c).edit().putBoolean(K_REDEEM, true).putBoolean(K_LOCK_NOTIFIED, false).commit();
        return true;
    }

    public static void setSubActive(Context c, boolean v) {
        SharedPreferences.Editor e = sp(c).edit().putBoolean(K_SUB, v);
        if (v) e.putBoolean(K_LOCK_NOTIFIED, false);
        e.apply();
    }

    /** The Google account has a subscription, but it is in use on another phone. */
    public static boolean subElsewhere(Context c) { return sp(c).getBoolean("sub_elsewhere", false); }

    /**
     * Applies what Google Play said about subscriptions. One subscription works on one phone;
     * "move" takes it over from the other one. Call from a background thread.
     */
    static synchronized void applySubscriptions(Context c, List<String> purchaseTokens, boolean move) {
        boolean here = false, elsewhere = false;
        for (String token : purchaseTokens) {
            Relay.Result r = Relay.plan(c, token, move);
            // Someone who paid is never locked out because our server could not answer.
            if (!r.ok() ? !subElsewhere(c) : r.body.optBoolean("here", true)) here = true;
            else elsewhere = true;
        }
        sp(c).edit().putBoolean("sub_elsewhere", elsewhere && !here).commit();
        setSubActive(c, here);
    }

    /** A random name for this phone. Kept out of backups, so a new phone gets its own. */
    static synchronized String phoneId(Context c) {
        File f = new File(c.getNoBackupFilesDir(), "phone-id");
        try {
            if (f.length() > 0) {
                return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            }
            String id = UUID.randomUUID().toString();
            Files.write(f.toPath(), id.getBytes(StandardCharsets.UTF_8));
            return id;
        } catch (IOException e) {
            return "";
        }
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

    /** Any paid/unlocked entitlement: day pass, subscription, or redeemed full version. */
    public static boolean premium(Context c) {
        return dayPassActive(c) || subActive(c) || redeemed(c);
    }

    /** True if the user may forward notifications right now. */
    public static boolean isAllowed(Context c) {
        return count(c) < FREE_LIMIT || premium(c);
    }

    /** True once the free quota is used up and no premium is active. */
    public static boolean isLocked(Context c) {
        return count(c) >= FREE_LIMIT && !premium(c);
    }
}
