package com.notibot.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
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

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * NotiBot — transparent, user-owned notification forwarder.
 * Each user connects their OWN Telegram bot; notifications go only to that bot.
 */
public class MainActivity extends Activity {

    private EditText tokenEt, chatEt, filterEt;
    private Switch enabledSw;
    private TextView status, planStatus;
    private final ExecutorService exec = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        int pad = dp(18);
        ScrollView scroll = new ScrollView(this);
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
    }

    private View disclosure() {
        TextView t = new TextView(this);
        t.setText("This app reads your notifications and sends them ONLY to your own Telegram bot. "
                + "No data is sent to any server or third party. You can turn forwarding off or "
                + "revoke notification access anytime.");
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
