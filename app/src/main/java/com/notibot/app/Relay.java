package com.notibot.app;

import org.json.JSONObject;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Talks to the NotiBot relay backend (Vercel).
 *   POST /api/register  { code, fcmToken }   — receiver side
 *   POST /api/send      { code, app, title, body } — sender side
 */
public class Relay {

    /** Registers this device's FCM token under a pairing code. Returns null on success. */
    public static String register(String baseUrl, String secret, String code, String fcmToken) {
        JSONObject b = new JSONObject();
        try {
            b.put("code", code);
            b.put("fcmToken", fcmToken);
        } catch (Exception e) {
            return "Bad payload";
        }
        return post(baseUrl, "/api/register", secret, b.toString());
    }

    /** Sends one notification to the paired receiver(s). Returns null on success. */
    public static String send(String baseUrl, String secret, String code,
                              String app, String title, String body) {
        JSONObject b = new JSONObject();
        try {
            b.put("code", code);
            b.put("app", app == null ? "" : app);
            b.put("title", title == null ? "" : title);
            b.put("body", body == null ? "" : body);
        } catch (Exception e) {
            return "Bad payload";
        }
        return post(baseUrl, "/api/send", secret, b.toString());
    }

    private static String post(String baseUrl, String path, String secret, String json) {
        if (baseUrl == null || baseUrl.trim().isEmpty()) return "Relay URL missing";
        String base = baseUrl.trim();
        if (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(base + path).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            if (secret != null && !secret.trim().isEmpty()) {
                c.setRequestProperty("x-app-secret", secret.trim());
            }
            byte[] out = json.getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = c.getOutputStream()) {
                os.write(out);
            }
            int code = c.getResponseCode();
            if (code >= 200 && code < 300) return null;
            return "HTTP " + code;
        } catch (Exception e) {
            return e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }
}
