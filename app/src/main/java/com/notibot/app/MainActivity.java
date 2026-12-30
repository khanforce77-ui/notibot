package com.notibot.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.security.SecureRandom;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.google.firebase.messaging.FirebaseMessaging;

/**
 * NotiBot — transparent, user-owned notification forwarder.
 * Each user connects their OWN Telegram bot; notifications go only to that bot.
 */
public class MainActivity extends Activity {

    private EditText tokenEt, chatEt, filterEt;
    private EditText relayUrlEt, codeEt, secretEt;
    private Switch enabledSw;
    private TextView status, planStatus, relayStatus;
    private final ExecutorService exec = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (Prefs.consented(this)) showMain(); else showConsent();
    }

    /** First-run disclosure. Only a tap on "I agree" counts as consent. */
    private void showConsent() {
        int pad = dp(18);
        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, dp(40));
        scroll.addView(root);

        TextView h = new TextView(this);
        h.setText("Before you start");
        h.setTextColor(Color.parseColor("#2AABEE"));
        h.setTextSize(26);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(h);

        root.addView(disclosure());
        root.addView(privacyButton());

        Button agree = new Button(this);
        agree.setText("I agree");
        agree.setAllCaps(false);
        agree.setOnClickListener(v -> {
            Prefs.get(this).edit().putBoolean(Prefs.KEY_CONSENT, true).apply();
            showMain();
            updateStatus();
            updatePlan();
        });
        root.addView(space());
        root.addView(agree);

        Button no = new Button(this);
        no.setText("No thanks");
        no.setAllCaps(false);
        no.setOnClickListener(v -> finish());
        root.addView(no);

        setContentView(scroll);
    }

    private View privacyButton() {
        Button b = new Button(this);
        b.setText("Privacy policy");
        b.setAllCaps(false);
        b.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(Prefs.PRIVACY_URL)));
            } catch (Exception e) {
                toast(Prefs.PRIVACY_URL);
            }
        });
        return b;
    }

    private void showMain() {
        int pad = dp(18);
        ScrollView scroll = new ScrollView(this);
        // Android 15+ draws apps edge to edge; keep content clear of the system bars.
        scroll.setFitsSystemWindows(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, dp(40));
        scroll.addView(root);

        TextView h = new TextView(this);
        h.setText("NotiBot");
        h.setTextColor(Color.parseColor("#2AABEE"));
        h.setTextSize(26);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(h);

        TextView tag = new TextView(this);
        tag.setText("Get your phone's notifications on your own Telegram bot.");
        tag.setTextSize(14);
        root.addView(tag);

        root.addView(disclosure());
        root.addView(privacyButton());

        // Plan status + premium button
        planStatus = new TextView(this);
        planStatus.setTextSize(13);
        planStatus.setTypeface(Typeface.DEFAULT_BOLD);
        planStatus.setPadding(0, dp(8), 0, dp(4));
        root.addView(planStatus);

        Button premium = new Button(this);
        premium.setText("View plans / Premium");
        premium.setAllCaps(false);
        premium.setOnClickListener(v ->
                startActivity(new Intent(this, PaywallActivity.class)));
        root.addView(premium);

        // Guide button
        Button guide = new Button(this);
        guide.setText("How to create a Telegram bot (guide)");
        guide.setAllCaps(false);
        guide.setOnClickListener(v -> showGuide());
        root.addView(guide);

        // Step 1 — token
        root.addView(step("1", "Create your bot with @BotFather and copy the token."));
        root.addView(label("Bot Token"));
        tokenEt = new EditText(this);
        tokenEt.setHint("123456789:ABC-DEF...");
        tokenEt.setInputType(InputType.TYPE_CLASS_TEXT);
        tokenEt.setSingleLine(true);
        root.addView(tokenEt);

        // Step 2 — chat id
        root.addView(step("2", "Send a message to your bot in Telegram, then tap the button below."));
        root.addView(label("Chat ID"));
        chatEt = new EditText(this);
        chatEt.setHint("e.g. 123456789");
        chatEt.setInputType(InputType.TYPE_CLASS_TEXT);
        chatEt.setSingleLine(true);
        root.addView(chatEt);

        Button getId = new Button(this);
        getId.setText("Get Chat ID automatically");
        getId.setAllCaps(false);
        getId.setOnClickListener(v -> fetchChatId());
        root.addView(getId);

        // Step 3 — filter
        root.addView(step("3", "Filter (optional): leave empty for all apps, or type part of a package name."));
        filterEt = new EditText(this);
        filterEt.setHint("whatsapp,messaging,gm");
        filterEt.setInputType(InputType.TYPE_CLASS_TEXT);
        filterEt.setSingleLine(true);
        root.addView(filterEt);

        enabledSw = new Switch(this);
        enabledSw.setText("Forwarding ON");
        LinearLayout.LayoutParams swlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        swlp.topMargin = dp(14);
        enabledSw.setLayoutParams(swlp);
        root.addView(enabledSw);

        Button save = new Button(this);
        save.setText("Save");
        save.setAllCaps(false);
        save.setOnClickListener(v -> save());
        root.addView(space());
        root.addView(save);

        Button test = new Button(this);
        test.setText("Send test message");
        test.setAllCaps(false);
        test.setOnClickListener(v -> sendTest());
        root.addView(test);

        // Step 4 — access
        root.addView(step("4", "Grant notification access (required) so the app can read and forward notifications."));
        Button access = new Button(this);
        access.setText("Grant Notification Access");
        access.setAllCaps(false);
        access.setOnClickListener(v -> openAccess());
        root.addView(access);

        // ---- Pairing (phone-to-phone) section ----
        root.addView(pairingSection());

        status = new TextView(this);
        status.setPadding(0, dp(16), 0, 0);
        root.addView(status);

        setContentView(scroll);
        load();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateStatus();
        updatePlan();
        updateRelayStatus();
    }

    private View disclosure() {
        TextView t = new TextView(this);
        t.setText("NotiBot reads the notifications on this phone (app name, title and text, "
                + "which can include private messages, emails and one-time codes) and sends "
                + "them where you choose. This works even when the app is closed or not in use.\n\n"
                + "\u2022 Telegram mode: notifications are sent through Telegram to your own "
                + "bot. They do not pass through our server.\n\n"
                + "\u2022 Pairing mode: notifications are sent through our server and Google "
                + "(Firebase Cloud Messaging) to your paired phone. Our server passes them on "
                + "and does not save them. Google may hold a message until it is delivered. "
                + "The receiving phone's push token and your pairing code are stored for "
                + "about 30 days.\n\n"
                + "Use NotiBot only on phones that belong to you. You can turn forwarding off "
                + "or revoke notification access at any time.");
        t.setTextSize(13);
        t.setTextColor(0xFFCCCCCC);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF14303F);
        bg.setCornerRadius(dp(12));
        t.setBackground(bg);
        t.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(14);
        lp.bottomMargin = dp(8);
        t.setLayoutParams(lp);
        return t;
    }

    private void showGuide() {
        String msg =
                "1. Open Telegram and search for @BotFather, then tap Start.\n\n"
                + "2. Send /newbot.\n\n"
                + "3. Choose a name, then a username that ends with 'bot'.\n\n"
                + "4. BotFather sends you a TOKEN, e.g.\n   123456789:AAH...xyz\n   Copy that whole line.\n\n"
                + "5. Paste it into the 'Bot Token' field here.\n\n"
                + "6. Open your new bot in Telegram and tap Start (or send 'hi').\n\n"
                + "7. Tap 'Get Chat ID automatically' — it fills in for you.\n\n"
                + "8. Tap Save, then grant Notification Access.\n\n"
                + "Tip: never share your token with anyone.";
        new AlertDialog.Builder(this)
                .setTitle("Create a Telegram bot")
                .setMessage(msg)
                .setPositiveButton("Open BotFather", (d, w) -> {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW,
                                Uri.parse("https://t.me/BotFather")));
                    } catch (Exception ignored) { }
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private void load() {
        SharedPreferences p = Prefs.get(this);
        tokenEt.setText(p.getString(Prefs.KEY_TOKEN, ""));
        chatEt.setText(p.getString(Prefs.KEY_CHAT, ""));
        filterEt.setText(p.getString(Prefs.KEY_FILTER, ""));
        enabledSw.setChecked(p.getBoolean(Prefs.KEY_ENABLED, true));
        relayUrlEt.setText(p.getString(Prefs.KEY_RELAY_URL, Prefs.DEFAULT_RELAY_URL));
        codeEt.setText(p.getString(Prefs.KEY_PAIR_CODE, ""));
        secretEt.setText(p.getString(Prefs.KEY_APP_SECRET, ""));
        updateRelayStatus();
    }

    private void save() {
        Prefs.get(this).edit()
                .putString(Prefs.KEY_TOKEN, tokenEt.getText().toString().trim())
                .putString(Prefs.KEY_CHAT, chatEt.getText().toString().trim())
                .putString(Prefs.KEY_FILTER, filterEt.getText().toString().trim())
                .putBoolean(Prefs.KEY_ENABLED, enabledSw.isChecked())
                .apply();
        toast("Saved");
        updateStatus();
    }

    private void sendTest() {
        save();
        final String token = tokenEt.getText().toString().trim();
        final String chat = chatEt.getText().toString().trim();
        status.setText("Sending test...");
        exec.submit(() -> {
            String err = Telegram.sendMessage(token, chat,
                    "\u2705 NotiBot test message \u2014 everything is working.");
            runOnUiThread(() -> status.setText(err == null
                    ? "Test sent \u2705 Check your Telegram."
                    : "Test failed \u274C " + err));
        });
    }

    private void fetchChatId() {
        final String token = tokenEt.getText().toString().trim();
        if (TextUtils.isEmpty(token)) { toast("Enter the bot token first"); return; }
        status.setText("Looking up Chat ID...");
        exec.submit(() -> {
            String id = Telegram.fetchLatestChatId(token);
            runOnUiThread(() -> {
                if (id != null) {
                    chatEt.setText(id);
                    status.setText("Chat ID found: " + id + " (tap Save)");
                } else {
                    status.setText("Not found. Send your bot a message first, then try again.");
                }
            });
        });
    }

    private void openAccess() {
        try {
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        } catch (Exception e) {
            try {
                startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"));
            } catch (Exception ex) {
                toast("Could not open settings");
            }
        }
    }

    private boolean accessGranted() {
        String flat = Settings.Secure.getString(getContentResolver(),
                "enabled_notification_listeners");
        return flat != null && flat.contains(getPackageName());
    }

    private void updateStatus() {
        if (status == null) return;
        boolean g = accessGranted();
        status.setText(g
                ? "Notification access: ON \u2705"
                : "Notification access: OFF \u274C \u2014 use Step 4 to turn it on.");
    }

    private void updatePlan() {
        if (planStatus == null) return;
        if (Entitlement.subActive(this)) {
            planStatus.setText("Premium: Subscription active \u2705");
            planStatus.setTextColor(0xFF4CAF50);
        } else if (Entitlement.dayPassActive(this)) {
            planStatus.setText("Premium: Day pass active \u2705");
            planStatus.setTextColor(0xFF4CAF50);
        } else {
            int left = Entitlement.remainingFree(this);
            planStatus.setText("Free notifications left: " + left + " / " + Entitlement.FREE_LIMIT);
            planStatus.setTextColor(left > 0 ? 0xFFBBBBBB : 0xFFFFB300);
        }
    }

    // ---- pairing (phone-to-phone relay) ----
    private View pairingSection() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);

        TextView h = new TextView(this);
        h.setText("Pairing mode (no Telegram)");
        h.setTextSize(18);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setTextColor(Color.parseColor("#2AABEE"));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = dp(28);
        h.setLayoutParams(hlp);
        box.addView(h);

        TextView info = new TextView(this);
        info.setText("Send this phone's notifications to another phone running NotiBot. "
                + "Both phones use the same relay URL and pairing code. The receiver needs "
                + "only the app and the code — no Telegram, no bot.");
        info.setTextSize(13);
        info.setTextColor(0xFFBBBBBB);
        box.addView(info);

        box.addView(label("Relay URL (your Vercel app)"));
        relayUrlEt = new EditText(this);
        relayUrlEt.setHint("https://api.propforce.io");
        relayUrlEt.setInputType(InputType.TYPE_TEXT_VARIATION_URI);
        relayUrlEt.setSingleLine(true);
        box.addView(relayUrlEt);

        box.addView(label("Pairing code (same on both phones)"));
        codeEt = new EditText(this);
        codeEt.setHint("long random code");
        codeEt.setSingleLine(true);
        box.addView(codeEt);

        Button gen = new Button(this);
        gen.setText("Generate new code");
        gen.setAllCaps(false);
        gen.setOnClickListener(v -> codeEt.setText(generateCode()));
        box.addView(gen);

        box.addView(label("App secret (optional — only if set on the server)"));
        secretEt = new EditText(this);
        secretEt.setHint("leave empty if unused");
        secretEt.setSingleLine(true);
        box.addView(secretEt);

        Button sender = new Button(this);
        sender.setText("Use this phone as SENDER");
        sender.setAllCaps(false);
        sender.setOnClickListener(v -> setRole("send"));
        box.addView(sender);

        Button receiver = new Button(this);
        receiver.setText("Use this phone as RECEIVER");
        receiver.setAllCaps(false);
        receiver.setOnClickListener(v -> setRole("receive"));
        box.addView(receiver);

        Button off = new Button(this);
        off.setText("Turn pairing OFF");
        off.setAllCaps(false);
        off.setOnClickListener(v -> setRole("off"));
        box.addView(off);

        relayStatus = new TextView(this);
        relayStatus.setPadding(0, dp(8), 0, 0);
        relayStatus.setTextSize(13);
        box.addView(relayStatus);

        return box;
    }

    private void saveRelay(String role) {
        Prefs.get(this).edit()
                .putString(Prefs.KEY_RELAY_URL, relayUrlEt.getText().toString().trim())
                .putString(Prefs.KEY_PAIR_CODE, codeEt.getText().toString().trim())
                .putString(Prefs.KEY_APP_SECRET, secretEt.getText().toString().trim())
                .putString(Prefs.KEY_RELAY_ROLE, role)
                .apply();
    }

    private void setRole(String role) {
        if (("send".equals(role) || "receive".equals(role))) {
            if (codeEt.getText().toString().trim().isEmpty()) {
                codeEt.setText(generateCode());
            }
            if (relayUrlEt.getText().toString().trim().isEmpty()) {
                toast("Enter the relay URL first");
                return;
            }
        }
        final boolean wasReceiver = Prefs.isReceiver(this);
        saveRelay(role);
        if (wasReceiver && !"receive".equals(role)) {
            // Invalidate the push token so this phone really stops receiving; the
            // server drops the dead token on the next send, or after 30 days.
            FirebaseMessaging.getInstance().setAutoInitEnabled(false);
            FirebaseMessaging.getInstance().deleteToken();
            Prefs.get(this).edit().remove(Prefs.KEY_FCM_TOKEN).apply();
        }
        if ("off".equals(role)) {
            setRelayStatus("Pairing off.");
            return;
        }
        if ("send".equals(role)) {
            setRelayStatus("Sender ON \u2705 Forwarding to code:\n"
                    + codeEt.getText().toString().trim());
            return;
        }
        // receiver: make sure we can show notifications, then register our token
        requestPostNotifications();
        FcmService.ensureChannel(this);
        setRelayStatus("Registering this phone as receiver...");
        final String url = relayUrlEt.getText().toString().trim();
        final String secret = secretEt.getText().toString().trim();
        final String code = codeEt.getText().toString().trim();
        FirebaseMessaging.getInstance().setAutoInitEnabled(true);
        FirebaseMessaging.getInstance().getToken().addOnCompleteListener(task -> {
            if (!task.isSuccessful() || task.getResult() == null) {
                setRelayStatus("Could not get a push token. Check Firebase setup (google-services.json).");
                return;
            }
            final String fcm = task.getResult();
            Prefs.get(this).edit().putString(Prefs.KEY_FCM_TOKEN, fcm).apply();
            exec.submit(() -> {
                String err = Relay.register(url, secret, code, fcm);
                runOnUiThread(() -> setRelayStatus(err == null
                        ? "Receiver ON \u2705 This phone will get notifications for code:\n" + code
                        : "Register failed \u274C " + err));
            });
        });
    }

    private void setRelayStatus(String s) {
        if (relayStatus != null) relayStatus.setText(s);
    }

    private void updateRelayStatus() {
        if (relayStatus == null) return;
        String role = Prefs.relayRole(this);
        if ("send".equals(role)) {
            relayStatus.setText("Sender ON \u2705 code: " + Prefs.pairCode(this));
        } else if ("receive".equals(role)) {
            relayStatus.setText("Receiver ON \u2705 code: " + Prefs.pairCode(this));
        } else {
            relayStatus.setText("Pairing off.");
        }
    }

    private String generateCode() {
        final String alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789";
        SecureRandom r = new SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 16; i++) sb.append(alphabet.charAt(r.nextInt(alphabet.length())));
        return sb.toString();
    }

    private void requestPostNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 101);
            }
        }
    }

    // ---- helpers ----
    private View step(String n, String text) {
        TextView t = new TextView(this);
        t.setText("Step " + n + ": " + text);
        t.setTextSize(14);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(20);
        lp.bottomMargin = dp(4);
        t.setLayoutParams(lp);
        return t;
    }

    private TextView label(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setPadding(0, dp(8), 0, dp(2));
        return t;
    }

    private View space() {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(10)));
        return v;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
