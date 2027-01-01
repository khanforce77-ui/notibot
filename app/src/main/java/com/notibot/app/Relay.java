package com.notibot.app;

import android.content.Context;
import android.os.Build;
import android.provider.Settings;
import android.util.Base64;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Talks to the Force Lock server (see server/api). Call from a background thread. */
public class Relay {

    public static class Result {
        public int status;              // 0 = the server could not be reached
        public JSONObject body = new JSONObject();

        public boolean ok() { return status >= 200 && status < 300; }

        /** A sentence that can be shown to the user. */
        public String message() {
            if (status == 0) return "No connection. Check your internet and try again.";
            if (status == 404 || status == 429) {
                String e = body.optString("error");
                if (!e.isEmpty()) return e + ".".substring(e.endsWith(".") ? 1 : 0);
            }
            return "Something went wrong. Please try again.";
        }
    }

    /** Receiver: asks for a new 8-digit code, and registers this phone at the same time. */
    public static Result newCode(Context c, String receiverKey, String fcmToken) {
        return post("/api/pair", "action", "new", "receiverKey", receiverKey,
                "fcmToken", fcmToken, "name", phoneName(c));
    }

    public static Result status(String receiverKey) {
        return post("/api/pair", "action", "status", "receiverKey", receiverKey);
    }

    public static Result stopReceiving(String receiverKey, String fcmToken) {
        return post("/api/pair", "action", "off", "receiverKey", receiverKey, "fcmToken", fcmToken);
    }

    /** Sender: turns the 8-digit code into the key to send with. */
    public static Result claim(String pin) {
        return post("/api/pair", "action", "claim", "pin", pin);
    }

    public static Result done(Context c, String code) {
        return post("/api/pair", "action", "done", "code", code, "name", phoneName(c));
    }

    /** Receiver: keeps this phone's push token up to date. */
    public static Result register(Context c, String fcmToken) {
        String key = Prefs.receiverKey(c);
        return key.isEmpty()
                ? post("/api/register", "code", Prefs.pairCode(c), "fcmToken", fcmToken) // set up in 1.0.x
                : post("/api/register", "receiverKey", key, "fcmToken", fcmToken);
    }

    /** Asks whether this phone may use the subscription; see server/api/plan.js. */
    static Result plan(Context c, String purchaseToken, boolean move) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256")
                    .digest(purchaseToken.getBytes(StandardCharsets.UTF_8));
            return post("/api/plan",
                    "plan", Base64.encodeToString(h, Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP),
                    "phone", Entitlement.phoneId(c), "move", move);
        } catch (NoSuchAlgorithmException e) {
            return new Result();
        }
    }

    public static Result send(Context c, String app, String title, String body) {
        return send(c, app, title, body, "");
    }

    static Result sendTest(Context c) {
        return send(c, "Force Lock", "Test", "It works! Your phones are connected.", "test");
    }

    private static Result send(Context c, String app, String title, String body, String event) {
        Result r = post("/api/send", "code", Prefs.pairCode(c),
                "app", app, "title", title, "body", body, "event", event);
        String state = r.status == 404 ? "gone" : r.status == 202 ? "waiting" : r.ok() ? "" : null;
        if (state != null && !state.equals(Prefs.peerState(c))) {
            Prefs.get(c).edit().putString(Prefs.KEY_PEER_STATE, state).apply();
        }
        return r;
    }

    /** The name shown on the other phone, for example "Galaxy A54". */
    static String phoneName(Context c) {
        String n = Settings.Global.getString(c.getContentResolver(), Settings.Global.DEVICE_NAME);
        return n == null || n.trim().isEmpty() ? Build.MODEL : n.trim();
    }

    private static Result post(String path, Object... fields) {
        Result r = new Result();
        HttpURLConnection c = null;
        try {
            JSONObject b = new JSONObject();
            for (int i = 0; i < fields.length; i += 2) b.put((String) fields[i], fields[i + 1]);
            c = (HttpURLConnection) new URL(BuildConfig.RELAY_URL + path).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            try (OutputStream os = c.getOutputStream()) {
                os.write(b.toString().getBytes(StandardCharsets.UTF_8));
            }
            r.status = c.getResponseCode();
            try (InputStream in = r.ok() ? c.getInputStream() : c.getErrorStream()) {
                r.body = new JSONObject(read(in));
            } catch (JSONException ignored) { }
        } catch (IOException | JSONException ignored) {
            // status stays 0, or keeps the code the server already answered with
        } finally {
            if (c != null) c.disconnect();
        }
        return r;
    }

    private static String read(InputStream in) throws IOException {
        if (in == null) return "";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
        return out.toString("UTF-8");
    }
}
