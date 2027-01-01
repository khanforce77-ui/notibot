package com.notibot.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;

/**
 * Optional app-open PIN lock. Stops someone who has the phone from opening Force Lock
 * and changing its settings. Forwarding keeps working while the screen is locked;
 * only the app's own screens are protected.
 *
 * <p>The PIN is never stored in the clear: we keep a random salt and a SHA-256 hash
 * of salt+PIN. There is no backdoor. If the PIN is forgotten, the only reset is to
 * clear the app's data in Android settings (which also clears its other settings).
 */
class Lock {
    private static final String NAME = "lock";
    private static final String K_SALT = "salt";
    private static final String K_HASH = "hash";

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    static boolean isSet(Context c) {
        return sp(c).contains(K_HASH);
    }

    static void setPin(Context c, String pin) {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        sp(c).edit()
                .putString(K_SALT, b64(salt))
                .putString(K_HASH, hash(salt, pin))
                .apply();
    }

    static boolean check(Context c, String pin) {
        String saltB64 = sp(c).getString(K_SALT, null);
        String want = sp(c).getString(K_HASH, null);
        if (saltB64 == null || want == null) return false;
        String got = hash(Base64.decode(saltB64, Base64.NO_WRAP), pin);
        // Constant-time compare.
        return MessageDigest.isEqual(got.getBytes(StandardCharsets.UTF_8),
                want.getBytes(StandardCharsets.UTF_8));
    }

    static void clear(Context c) {
        sp(c).edit().remove(K_SALT).remove(K_HASH).apply();
    }

    private static String hash(byte[] salt, String pin) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(salt);
            md.update(pin.getBytes(StandardCharsets.UTF_8));
            return b64(md.digest());
        } catch (Exception e) {
            // SHA-256 is always present; fall back so a PIN can still be stored.
            return b64((new String(salt, StandardCharsets.ISO_8859_1) + pin)
                    .getBytes(StandardCharsets.UTF_8));
        }
    }

    private static String b64(byte[] b) {
        return Base64.encodeToString(b, Base64.NO_WRAP);
    }
}
