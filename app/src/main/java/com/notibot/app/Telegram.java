package com.notibot.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/** Minimal Telegram Bot API client using only HttpURLConnection + org.json. */
public class Telegram {

    /** Sends a text message. Returns null on success, or an error string. */
    public static String sendMessage(String token, String chatId, String text) {
        if (token == null || token.trim().isEmpty()) return "Bot token missing";
        if (chatId == null || chatId.trim().isEmpty()) return "Chat ID missing";
        try {
            String urlStr = "https://api.telegram.org/bot" + token.trim() + "/sendMessage";
            String body = "chat_id=" + URLEncoder.encode(chatId.trim(), "UTF-8")
                    + "&disable_web_page_preview=true"
                    + "&text=" + URLEncoder.encode(text, "UTF-8");

            HttpURLConnection c = (HttpURLConnection) new URL(urlStr).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");

            byte[] out = body.getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = c.getOutputStream()) {
                os.write(out);
            }

            int code = c.getResponseCode();
            if (code == 200) {
                drain(c.getInputStream());
                return null;
            } else {
                String err = readAll(c.getErrorStream());
                return "HTTP " + code + ": " + err;
            }
        } catch (Exception e) {
            return e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }

    /**
     * Calls getUpdates and returns the chat id of the most recent message, or null.
     * The user must message the bot first for this to return anything.
     */
    public static String fetchLatestChatId(String token) {
        if (token == null || token.trim().isEmpty()) return null;
        try {
            String urlStr = "https://api.telegram.org/bot" + token.trim() + "/getUpdates";
            HttpURLConnection c = (HttpURLConnection) new URL(urlStr).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            c.setRequestMethod("GET");

            int code = c.getResponseCode();
            String resp = readAll(code == 200 ? c.getInputStream() : c.getErrorStream());
            if (code != 200) return null;

            JSONObject root = new JSONObject(resp);
            if (!root.optBoolean("ok", false)) return null;
            JSONArray result = root.optJSONArray("result");
            if (result == null || result.length() == 0) return null;

            // Walk from the newest update backwards to find a chat id.
            for (int i = result.length() - 1; i >= 0; i--) {
                JSONObject upd = result.optJSONObject(i);
                if (upd == null) continue;
                JSONObject msg = upd.optJSONObject("message");
                if (msg == null) msg = upd.optJSONObject("channel_post");
                if (msg == null) continue;
                JSONObject chat = msg.optJSONObject("chat");
                if (chat != null && chat.has("id")) {
                    return String.valueOf(chat.getLong("id"));
                }
            }
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    private static void drain(InputStream is) {
        try {
            if (is == null) return;
            byte[] buf = new byte[1024];
            while (is.read(buf) != -1) { /* ignore */ }
            is.close();
        } catch (Exception ignored) { }
    }

    private static String readAll(InputStream is) {
        if (is == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
        } catch (Exception ignored) { }
        return sb.toString();
    }
}
