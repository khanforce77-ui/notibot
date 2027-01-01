package com.notibot.app;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.google.firebase.messaging.FirebaseMessaging;

import java.security.SecureRandom;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Force Lock sends one phone's notifications to the same person's other phone.
 * The receiving phone shows an 8-digit code; it is typed once on the sending phone.
 */
public class MainActivity extends Activity {

    private static final String HOME = "home", ENTER = "enter", CODE = "code", PROTECT = "protect";
    private static final long POLL_MS = 3000;

    private String screen = HOME;
    private boolean resumed;

    // App-lock: unlocked for this process until it goes to the background for a while.
    private static final long RELOCK_MS = 30_000;
    private static boolean sUnlocked;
    private static long sBackgroundedAt;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService exec = Executors.newSingleThreadExecutor();

    // code screen
    private TextView codeTv, codeNote;
    private Button codeRetry;
    private boolean codeLoading;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (saved != null) screen = saved.getString("screen", HOME);
        Prefs.removeOldSettings(this);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("screen", screen);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        // Re-lock if the app has been in the background for a while.
        if (Lock.isSet(this) && sBackgroundedAt > 0
                && System.currentTimeMillis() - sBackgroundedAt > RELOCK_MS) sUnlocked = false;
        if (locked()) { render(); return; }
        // Coming back from Android's settings or the plans page can change what to show,
        // but must not wipe a half-typed code.
        if (!ENTER.equals(screen) || findViewById(R.id.code_input) == null) render();
        refreshReceiver();
        BillingManager.refreshIfOld(this);
        // If anti-theft is on, make sure the keep-alive service is running.
        if (Prefs.protect(this) && Prefs.isSender(this)) ForwarderService.start(this);
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        ui.removeCallbacksAndMessages(null);
    }

    @Override
    protected void onStop() {
        super.onStop();
        sBackgroundedAt = System.currentTimeMillis();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        exec.shutdown();
    }

    @Override
    public void onBackPressed() {
        if (HOME.equals(screen)) super.onBackPressed(); else leave();
    }

    private void go(String to) {
        screen = to;
        render();
    }

    /** Back from the code or enter screen. */
    private void leave() {
        // A receiver that never connected has nothing to keep.
        if (CODE.equals(screen) && !Prefs.connected(this)) disconnect(); else go(HOME);
    }

    private void render() {
        ui.removeCallbacksAndMessages(null);
        codeTv = null;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (locked()) { showLock(); return; }
        if (!Prefs.consented(this)) showConsent();
        else if (Prefs.isSender(this)) {
            if (!accessGranted()) showAccess();
            else if (PROTECT.equals(screen)) showProtect();
            else showSending();
        }
        else if (Prefs.isReceiver(this) && Prefs.connected(this) && !CODE.equals(screen)) showReceiving();
        else if (Prefs.isReceiver(this) || CODE.equals(screen)) { screen = CODE; showCode(); }
        else if (ENTER.equals(screen)) showEnter();
        else showChoose();
    }

    // ---- first run ----

    /** First-run disclosure. Only a tap on "I agree" counts as consent. */
    private void showConsent() {
        Ui u = new Ui(this, null);
        u.title("Before you start");
        LinearLayout c = u.card(16);
        u.text(c, "Force Lock reads the notifications on the phone you send from (app name, title "
                + "and text, which can include private messages, emails and one-time codes) and "
                + "sends them to your other phone, or to your web browser if you connect our "
                + "website. This works even when the app is closed or not in use.", 16, Ui.INK, 0);
        u.text(c, "They travel through our server and Google (Firebase Cloud Messaging). Our "
                + "server passes them on and does not save them. Google, or your browser's push "
                + "service, may hold a message until it is delivered.", 15, Ui.GREY, 12);
        u.text(c, "To keep your phones connected we store a connection key and the receiving "
                + "device's push address until 30 days after last use, and your devices' names for "
                + "up to 24 hours.", 15, Ui.GREY, 12);
        u.text(c, "Use Force Lock only on devices that belong to you. You can stop at any time.",
                15, Ui.GREY, 12);
        u.fill();
        u.primary(u.root, "I agree", 20, () -> {
            Prefs.get(this).edit().putBoolean(Prefs.KEY_CONSENT, true).apply();
            render();
        });
        u.link(u.root, "No thanks", 4, this::finish);
        u.link(u.root, "Privacy policy", 0, this::openPrivacy);
    }

    private void showChoose() {
        Ui u = new Ui(this, null);
        u.title("What should this phone do?");
        u.text(u.root, "Install Force Lock on both of your phones, then choose one option on each.",
                16, Ui.GREY, 8);
        u.choice(R.drawable.ic_bell, "Receive on this phone",
                "See your other phone's notifications here. Start with this phone.", () -> {
                    askToShowNotifications();
                    go(CODE);
                }).setLayoutParams(u.row(24));
        u.choice(R.drawable.ic_send, "Send from this phone",
                "This phone's notifications go to your other phone.", () -> go(ENTER));
        u.fill();
        u.link(u.root, "Privacy policy", 16, this::openPrivacy);
    }

    // ---- receiving phone ----

    private void showCode() {
        Ui u = new Ui(this, this::leave);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        u.title("Type this code on your other phone");
        LinearLayout c = u.card(20);
        c.setBackground(u.shape(Ui.PALE, 16, 0));
        codeTv = u.bold(c, "", 42, Ui.BLUE, 8);
        codeTv.setGravity(Gravity.CENTER);
        codeTv.setMinHeight(u.dp(58));
        codeNote = u.text(c, "", 15, Ui.GREY, 4);
        codeNote.setGravity(Gravity.CENTER);
        codeRetry = u.primary(c, "Get a new code", 12, this::loadCode);
        u.bold(u.root, "On your other phone", 17, Ui.INK, 28);
        u.text(u.root, "1.  Open Force Lock", 16, Ui.INK, 10);
        u.text(u.root, "2.  Tap \u201cSend from this phone\u201d", 16, Ui.INK, 8);
        u.text(u.root, "3.  Type the code above", 16, Ui.INK, 8);
        u.text(u.root, "This screen changes by itself when the phones are connected.",
                15, Ui.GREY, 20);

        if (codeLoading) showCodeMessage("Getting your code\u2026", false);
        else if (pinLeft() > 0) tick();
        else loadCode();
        ui.postDelayed(this::poll, POLL_MS);
    }

    private long pinLeft() {
        return Prefs.get(this).getLong(Prefs.KEY_PIN_UNTIL, 0) - System.currentTimeMillis();
    }

    private void showCodeMessage(String s, boolean retry) {
        if (codeTv == null) return;
        codeTv.setVisibility(View.GONE);
        codeNote.setText(s);
        codeRetry.setVisibility(retry ? View.VISIBLE : View.GONE);
    }

    private void tick() {
        if (codeTv == null) return;
        long left = pinLeft();
        if (left <= 0) { showCodeMessage("This code has expired.", true); return; }
        String pin = Prefs.get(this).getString(Prefs.KEY_PIN, "");
        codeTv.setVisibility(View.VISIBLE);
        codeTv.setText(pin.substring(0, 4) + " " + pin.substring(4));
        codeRetry.setVisibility(View.GONE);
        codeNote.setText(String.format(Locale.US, "Works once. Expires in %d:%02d",
                left / 60000, left / 1000 % 60));
        ui.postDelayed(this::tick, 1000);
    }

    private void loadCode() {
        if (codeLoading) return;
        codeLoading = true;
        showCodeMessage("Getting your code\u2026", false);
        FcmService.ensureChannel(this);
        withPushToken(token -> {
            if (token == null) {
                codeLoading = false;
                showCodeMessage("Could not get a code. Check your internet and try again.", true);
                return;
            }
            String k = Prefs.receiverKey(this);
            final String key = k.isEmpty() ? newReceiverKey() : k;
            run(() -> Relay.newCode(this, key, token), r -> {
                codeLoading = false;
                if (!CODE.equals(screen)) return; // the user went back
                String pin = r.body.optString("pin");
                if (!r.ok() || pin.length() != 8) {
                    showCodeMessage(r.message(), true);
                    return;
                }
                Prefs.get(this).edit()
                        .putString(Prefs.KEY_ROLE, "receive")
                        .putString(Prefs.KEY_RECEIVER_KEY, key)
                        .putString(Prefs.KEY_FCM_TOKEN, token)
                        .putString(Prefs.KEY_PIN, pin)
                        .putLong(Prefs.KEY_PIN_UNTIL, System.currentTimeMillis()
                                + r.body.optLong("expiresIn", 600) * 1000)
                        .apply();
                tick();
            });
        });
    }

    /** Asks every few seconds whether the other phone has typed the code. */
    private void poll() {
        String key = Prefs.receiverKey(this);
        if (key.isEmpty() || codeLoading || pinLeft() <= 0) {
            ui.postDelayed(this::poll, POLL_MS);
            return;
        }
        run(() -> Relay.status(key), r -> {
            if (!CODE.equals(screen) || !resumed) return;
            if (r.body.optBoolean("connected")) {
                Prefs.addSender(this, r.body.optString("name"));
                Prefs.get(this).edit().remove(Prefs.KEY_PIN).remove(Prefs.KEY_PIN_UNTIL).apply();
                go(HOME);
            } else {
                ui.postDelayed(this::poll, POLL_MS);
            }
        });
    }

    /** Renews this phone's registration, which otherwise ends after 30 unused days. */
    private void refreshReceiver() {
        if (!Prefs.isReceiver(this) || !Prefs.connected(this)) return;
        withPushToken(token -> {
            if (token != null && Prefs.isReceiver(this)) {
                Prefs.get(this).edit().putString(Prefs.KEY_FCM_TOKEN, token).apply();
                run(() -> Relay.register(this, token), r -> { });
            }
        });
    }

    private void showReceiving() {
        Ui u = new Ui(this, null);
        String who = Prefs.peer(this);
        if (who.isEmpty()) who = "your other phone";
        if (Prefs.paysHere(this) && Entitlement.isLocked(this)) {
            statusHeader(u, R.drawable.ic_bell, Ui.AMBER, "Free limit reached",
                    "Pick a plan to keep seeing notifications from " + who + ".");
        } else {
            statusHeader(u, R.drawable.ic_check, Ui.GREEN, "Connected",
                    "Notifications from " + who + " will show up on this phone.");
        }
        if (Prefs.paysHere(this)) planCard(u);
        if (!getSystemService(NotificationManager.class).areNotificationsEnabled()) {
            LinearLayout c = u.card(20);
            u.bold(c, "Notifications are off on this phone", 17, Ui.AMBER, 0);
            u.text(c, "Turn them on, or nothing will show up here.", 15, Ui.GREY, 4);
            u.primary(c, "Turn on", 14, this::openNotificationSettings);
        }
        u.fill();
        // A phone set up in 1.0.x must reconnect to use codes; its old key is shared.
        if (!Prefs.receiverKey(this).isEmpty()) {
            u.secondary(u.root, "Connect another phone", 24, () -> {
                Prefs.get(this).edit().remove(Prefs.KEY_PIN_UNTIL).apply();
                go(CODE);
            });
        }
        u.link(u.root, "Disconnect", 6, this::confirmDisconnect);
        u.link(u.root, "Privacy policy", 0, this::openPrivacy);
    }

    // ---- sending phone ----

    private void showEnter() {
        Ui u = new Ui(this, this::leave);
        u.title("Type the 8-number code");
        u.text(u.root, "On the other phone, open Force Lock and tap \u201cReceive on this "
                + "phone\u201d. No second phone with Force Lock? Open receive.propforce.io in a "
                + "browser. Either one shows 8 numbers.", 16, Ui.GREY, 8);

        EditText in = new EditText(this);
        in.setId(R.id.code_input);
        in.setInputType(InputType.TYPE_CLASS_NUMBER);
        in.setFilters(new InputFilter[]{new InputFilter.LengthFilter(9)});
        in.setHint("00000000");
        in.setHintTextColor(0xFFB9C7D0);
        in.setTextColor(Ui.INK);
        in.setTextSize(34);
        in.setTypeface(Typeface.DEFAULT_BOLD);
        in.setLetterSpacing(0.12f);
        in.setGravity(Gravity.CENTER);
        in.setBackground(u.shape(Ui.WHITE, 16, Ui.BLUE));
        in.setPadding(u.dp(12), u.dp(16), u.dp(12), u.dp(16));
        in.setContentDescription("8-number code");
        u.root.addView(in, u.row(24));

        TextView msg = u.text(u.root, "", 15, Ui.AMBER, 10);
        msg.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        Button[] go = new Button[1];
        go[0] = u.primary(u.root, "Connect", 10, () -> claim(u, in, msg, go[0]));
        u.enable(go[0], false);
        in.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                msg.setText("");
                u.enable(go[0], s.length() == 8);
            }
        });
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        in.requestFocus();
    }

    private void claim(Ui u, EditText in, TextView msg, Button go) {
        String pin = in.getText().toString();
        u.enable(go, false);
        go.setText("Connecting\u2026");
        Consumer<String> failed = why -> {
            in.setText("");
            go.setText("Connect");
            msg.setText(why);
        };
        run(() -> Relay.claim(pin), r -> {
            String code = r.body.optString("code"), name = r.body.optString("name", "your phone");
            if (!r.ok() || code.isEmpty()) {
                failed.accept(r.message());
                if (r.status != 404) in.setText(pin); // the code itself may be fine
                return;
            }
            // The name lets the user notice a mistyped code before anything is sent.
            new AlertDialog.Builder(this)
                    .setTitle("Connect to " + name + "?")
                    .setMessage("This phone's notifications will be sent there. Only connect a "
                            + "device that belongs to you.")
                    .setCancelable(false)
                    .setNegativeButton("Cancel", (d, w) -> failed.accept(
                            "Not connected. Get a new code on the other phone to try again."))
                    .setPositiveButton("Connect", (d, w) -> run(() -> Relay.done(this, code), r2 -> {
                        if (!r2.ok()) {
                            failed.accept("Could not connect. Get a new code on the other phone "
                                    + "and try again.");
                            return;
                        }
                        Prefs.disconnect(this);
                        Prefs.get(this).edit()
                                .putString(Prefs.KEY_ROLE, "send")
                                .putString(Prefs.KEY_PAIR_CODE, code)
                                .putString(Prefs.KEY_PEER, name)
                                .putBoolean(Prefs.KEY_ENABLED, true)
                                .apply();
                        go(HOME);
                    }))
                    .show();
        });
    }

    private void showAccess() {
        Ui u = new Ui(this, null);
        statusHeader(u, R.drawable.ic_bell, Ui.BLUE, "One last step",
                "Allow Force Lock to read this phone's notifications, so it can send them to "
                        + peerName() + ".");
        LinearLayout c = u.card(24);
        u.text(c, "1.  Tap the button below", 16, Ui.INK, 0);
        u.text(c, "2.  Find Force Lock and switch it on", 16, Ui.INK, 8);
        u.text(c, "3.  Tap Allow, then come back here", 16, Ui.INK, 8);
        u.primary(u.root, "Turn on access", 20, this::openAccess);
        u.fill();
        u.link(u.root, "Disconnect", 16, this::confirmDisconnect);
        u.link(u.root, "Privacy policy", 0, this::openPrivacy);
    }

    private void showSending() {
        Ui u = new Ui(this, null);
        boolean on = Prefs.enabled(this);
        boolean locked = Prefs.paysHere(this) && Entitlement.isLocked(this);
        String state = Prefs.peerState(this);
        boolean gone = "gone".equals(state);
        if (gone) {
            statusHeader(u, R.drawable.ic_bell, Ui.AMBER, "The other phone disconnected",
                    "Nothing is being sent. Connect again with a new code.");
            u.primary(u.root, "Connect again", 20, () -> {
                Prefs.disconnect(this);
                go(ENTER);
            });
        } else if (locked) {
            statusHeader(u, R.drawable.ic_bell, Ui.AMBER, "Free limit reached",
                    "Pick a plan to keep sending to " + peerName() + ".");
        } else if (!on) {
            statusHeader(u, R.drawable.ic_bell, Ui.GREY, "Paused", "Nothing is being sent.");
        } else if ("waiting".equals(state)) {
            statusHeader(u, R.drawable.ic_bell, Ui.AMBER, "Waiting for approval",
                    "Approve this phone on " + peerName() + " to start.");
        } else {
            statusHeader(u, R.drawable.ic_check, Ui.GREEN, "Sending",
                    "This phone's notifications go to " + peerName() + ".");
        }

        if (Prefs.paysHere(this)) planCard(u);

        LinearLayout set = u.card(14);
        Switch sw = new Switch(this);
        sw.setText("Send notifications");
        sw.setTextSize(17);
        sw.setTextColor(Ui.INK);
        sw.setMinHeight(u.dp(48));
        sw.setChecked(on);
        sw.setOnCheckedChangeListener((v, checked) -> {
            Prefs.get(this).edit().putBoolean(Prefs.KEY_ENABLED, checked).apply();
            ui.post(this::render);
        });
        set.addView(sw);
        int n = Prefs.apps(this).size();
        String which = n > 0 ? n + (n == 1 ? " app" : " apps")
                : Prefs.oldFilter(this).trim().isEmpty() ? "All apps" : "Some apps";
        u.secondary(set, "Send from: " + which, 10, this::chooseApps);

        u.secondary(u.root, Prefs.protect(this)
                ? "Anti-theft protection \u2714" : "Anti-theft protection", 14, () -> go(PROTECT));

        u.fill();
        if (!gone && !locked && on) {
            Button[] t = new Button[1];
            t[0] = u.secondary(u.root, "Send a test", 20, () -> sendTest(u, t[0]));
        }
        u.link(u.root, "Disconnect", 6, this::confirmDisconnect);
        u.link(u.root, "Privacy policy", 0, this::openPrivacy);
    }

    // ---- anti-theft protection (sender phone) ----

    private void showProtect() {
        Ui u = new Ui(this, this::leave);
        u.title("Anti-theft protection");
        u.text(u.root, "If this phone is lost or stolen, these keep it forwarding its "
                + "notifications to " + peerName() + ". Everything here is visible \u2014 Force Lock "
                + "keeps its own name and icon, and nothing is hidden.", 16, Ui.GREY, 8);

        LinearLayout lock = u.card(20);
        u.bold(lock, "Your screen lock is the real protection", 17, Ui.INK, 0);
        u.text(lock, "Set a strong PIN, pattern or fingerprint, and turn on Find My Device. "
                + "Without a screen lock, anyone holding the phone can undo the steps below.",
                15, Ui.GREY, 4);

        LinearLayout m = u.card(16);
        Switch sw = new Switch(this);
        sw.setText("Keep running & start on reboot");
        sw.setTextSize(17);
        sw.setTextColor(Ui.INK);
        sw.setMinHeight(u.dp(48));
        sw.setChecked(Prefs.protect(this));
        sw.setOnCheckedChangeListener((v, on) -> setProtect(on));
        m.addView(sw);
        u.text(m, "Shows an ongoing \u201cForce Lock is on\u201d notification and brings forwarding "
                + "back by itself after the phone restarts.", 14, Ui.GREY, 8);

        step(u, "Notification access", accessGranted(),
                accessGranted() ? "On." : "Needed so Force Lock can read this phone's notifications.",
                "Turn on", this::openAccess);

        boolean batt = ignoringBattery();
        step(u, "Ignore battery saver", batt,
                batt ? "On." : "Stops Android from shutting Force Lock down in the background.",
                "Allow", this::askBattery);

        boolean admin = adminActive();
        LinearLayout ad = u.card(14);
        u.bold(ad, "Uninstall protection (Device Admin)", 17, admin ? Ui.GREEN : Ui.INK, 0);
        u.text(ad, admin
                ? "On. To uninstall Force Lock, turn this off first \u2014 that sits behind your "
                + "screen lock."
                : "Stops someone from casually uninstalling Force Lock. You turn it off yourself "
                + "when you want to uninstall the app later.", 15, Ui.GREY, 4);
        if (admin) u.link(ad, "Turn off protection", 8, this::removeAdmin);
        else u.primary(ad, "Turn on", 10, this::addAdmin);

        boolean pin = Lock.isSet(this);
        LinearLayout lk = u.card(14);
        u.bold(lk, "App lock (PIN)", 17, pin ? Ui.GREEN : Ui.INK, 0);
        u.text(lk, pin
                ? "On. Force Lock asks for your PIN when it is opened. Forwarding keeps working "
                + "while it is locked."
                : "Ask for a PIN to open Force Lock, so nobody else can open it and change these "
                + "settings.", 15, Ui.GREY, 4);
        if (pin) {
            u.secondary(lk, "Change PIN", 10, () -> setPinDialog(true));
            u.link(lk, "Turn off app lock", 6, this::removePin);
        } else {
            u.primary(lk, "Set a PIN", 10, () -> setPinDialog(false));
        }

        u.fill();
        u.link(u.root, "Privacy policy", 16, this::openPrivacy);
    }

    // ---- app-open PIN lock ----

    private boolean locked() { return Lock.isSet(this) && !sUnlocked; }

    private void showLock() {
        Ui u = new Ui(this, null);
        u.root.addView(u.badge(R.drawable.ic_bell, Ui.BLUE, 64));
        u.title("Enter PIN").setLayoutParams(u.row(16));
        u.text(u.root, "Force Lock is locked on this phone.", 16, Ui.GREY, 6);

        EditText in = new EditText(this);
        in.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        in.setHint("PIN");
        in.setHintTextColor(0xFFB9C7D0);
        in.setTextColor(Ui.INK);
        in.setTextSize(30);
        in.setGravity(Gravity.CENTER);
        in.setLetterSpacing(0.2f);
        in.setBackground(u.shape(Ui.WHITE, 16, Ui.BLUE));
        in.setPadding(u.dp(12), u.dp(16), u.dp(12), u.dp(16));
        in.setContentDescription("PIN");
        u.root.addView(in, u.row(24));

        TextView msg = u.text(u.root, "", 15, Ui.AMBER, 10);
        msg.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        u.primary(u.root, "Unlock", 10, () -> {
            if (Lock.check(this, in.getText().toString())) {
                sUnlocked = true;
                in.setText("");
                render();
            } else {
                in.setText("");
                msg.setText("Wrong PIN. Try again.");
            }
        });
        u.link(u.root, "Forgot PIN?", 8, this::forgotPin);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        in.requestFocus();
    }

    private void setPinDialog(boolean change) {
        final EditText in = new EditText(this);
        in.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        in.setHint("PIN (at least 4 digits)");
        int pad = Math.round(20 * getResources().getDisplayMetrics().density);
        LinearLayout box = new LinearLayout(this);
        box.setPadding(pad, pad / 2, pad, 0);
        box.addView(in);
        new AlertDialog.Builder(this)
                .setTitle(change ? "Change PIN" : "Set a PIN")
                .setMessage("If you forget this PIN, the only way to reset it is to clear "
                        + "Force Lock's data in Android settings, which also clears its other "
                        + "settings. There is no other recovery.")
                .setView(box)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", (d, w) -> {
                    String p = in.getText().toString().trim();
                    if (p.length() < 4) {
                        toast("Use at least 4 digits");
                    } else {
                        Lock.setPin(this, p);
                        sUnlocked = true;
                        toast("App lock is on");
                        render();
                    }
                })
                .show();
    }

    private void removePin() {
        new AlertDialog.Builder(this)
                .setTitle("Turn off app lock?")
                .setMessage("Force Lock will open without a PIN.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Turn off", (d, w) -> { Lock.clear(this); render(); })
                .show();
    }

    private void forgotPin() {
        new AlertDialog.Builder(this)
                .setTitle("Forgot your PIN?")
                .setMessage("For your security there is no backdoor. To reset the PIN, open "
                        + "Android Settings \u2192 Apps \u2192 Force Lock \u2192 Storage \u2192 Clear "
                        + "data. This removes the PIN and Force Lock's other settings, so you set "
                        + "it up again.")
                .setPositiveButton("Open app settings", (d, w) -> open(
                        new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:" + getPackageName()))))
                .setNegativeButton("Close", null)
                .show();
    }

    /** A status card with an action button shown only until the step is done. */
    private void step(Ui u, String title, boolean done, String detail, String action, Runnable go) {
        LinearLayout c = u.card(14);
        u.bold(c, title, 17, done ? Ui.GREEN : Ui.INK, 0);
        u.text(c, detail, 15, Ui.GREY, 4);
        if (!done) u.primary(c, action, 10, go);
    }

    private void setProtect(boolean on) {
        Prefs.setProtect(this, on);
        if (on) ForwarderService.start(this); else ForwarderService.stop(this);
        ui.post(this::render);
    }

    private ComponentName adminComponent() { return new ComponentName(this, AntiTheftAdmin.class); }
    private DevicePolicyManager dpm() { return getSystemService(DevicePolicyManager.class); }
    private boolean adminActive() {
        DevicePolicyManager d = dpm();
        return d != null && d.isAdminActive(adminComponent());
    }

    private void addAdmin() {
        Intent i = new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent())
                .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                        "This stops someone from quietly uninstalling Force Lock. The app stays "
                        + "visible with its own name. To uninstall it later, turn Device Admin "
                        + "off here first.");
        if (!open(i)) toast("Could not open Device Admin settings");
    }

    private void removeAdmin() {
        new AlertDialog.Builder(this)
                .setTitle("Turn off uninstall protection?")
                .setMessage("Force Lock can then be uninstalled, and your notifications will stop "
                        + "forwarding if this phone is lost.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Turn off", (d, w) -> {
                    try {
                        DevicePolicyManager p = dpm();
                        if (p != null) p.removeActiveAdmin(adminComponent());
                    } catch (Exception ignored) { }
                    render();
                })
                .show();
    }

    private boolean ignoringBattery() {
        PowerManager pm = getSystemService(PowerManager.class);
        return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    @SuppressLint("BatteryLife")
    private void askBattery() {
        Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:" + getPackageName()));
        if (!open(i)) open(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
    }

    private void planCard(Ui u) {
        LinearLayout plan = u.card(20);
        if (Entitlement.redeemed(this)) {
            u.bold(plan, "Full version unlocked", 17, Ui.INK, 0);
            u.text(plan, "Unlocked with a redeem code. No limit.", 15, Ui.GREY, 4);
        } else if (Entitlement.subActive(this) || Entitlement.dayPassActive(this)) {
            u.bold(plan, "Premium is on", 17, Ui.INK, 0);
            u.text(plan, Entitlement.subActive(this) ? "Subscription active"
                    : "Day pass active", 15, Ui.GREY, 4);
            u.secondary(plan, Entitlement.subActive(this) ? "Cancel or manage subscription"
                    : "See plans", 12, this::openPlans);
        } else {
            u.bold(plan, Entitlement.remainingFree(this) + " of " + Entitlement.FREE_LIMIT
                    + " free notifications left", 17, Ui.INK, 0);
            if (Entitlement.subElsewhere(this)) {
                u.text(plan, "Your subscription is in use on another phone.", 15, Ui.GREY, 4);
            }
            if (Entitlement.isLocked(this)) u.primary(plan, "See plans", 12, this::openPlans);
            else u.secondary(plan, "See plans", 12, this::openPlans);
            u.link(plan, "Redeem a code", 4, this::redeemDialog);
        }
    }

    /** Lets the user type an unlock code to turn on the full version for good. */
    private void redeemDialog() {
        final EditText in = new EditText(this);
        in.setInputType(InputType.TYPE_CLASS_NUMBER);
        in.setHint("Enter code");
        int pad = Math.round(20 * getResources().getDisplayMetrics().density);
        LinearLayout box = new LinearLayout(this);
        box.setPadding(pad, pad / 2, pad, 0);
        box.addView(in);
        new AlertDialog.Builder(this)
                .setTitle("Redeem a code")
                .setMessage("Enter your unlock code to turn on the full version on this phone.")
                .setView(box)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Redeem", (d, w) -> {
                    if (Entitlement.tryRedeem(this, in.getText().toString())) {
                        toast("Full version unlocked.");
                        render();
                    } else {
                        toast("That code did not work.");
                    }
                })
                .show();
    }

    private void sendTest(Ui u, Button b) {
        u.enable(b, false);
        run(() -> Relay.sendTest(this), r -> {
            toast(r.status == 202 ? "Waiting for approval on the other side"
                    : r.status == 404 ? "The other phone disconnected"
                    : !r.ok() ? r.message()
                    : r.body.optInt("delivered", 1) > 0 ? "Sent. Check your other phone."
                    : "The other phone could not be reached. Try again soon.");
            render();
        });
    }

    private void chooseApps() {
        PackageManager pm = getPackageManager();
        exec.submit(() -> {
            Map<String, String> byLabel = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            List<ResolveInfo> found = pm.queryIntentActivities(
                    new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0);
            Set<String> seen = new HashSet<>();
            for (ResolveInfo i : found) {
                String pkg = i.activityInfo.packageName;
                if (pkg.equals(getPackageName()) || !seen.add(pkg)) continue;
                String label = i.activityInfo.applicationInfo.loadLabel(pm).toString();
                byLabel.put(byLabel.containsKey(label) ? label + " (" + pkg + ")" : label, pkg);
            }
            String[] labels = byLabel.keySet().toArray(new String[0]);
            String[] pkgs = byLabel.values().toArray(new String[0]);
            Set<String> chosen = new HashSet<>(Prefs.apps(this));
            chosen.retainAll(seen); // forget apps that were uninstalled
            boolean[] ticks = new boolean[pkgs.length];
            for (int i = 0; i < pkgs.length; i++) ticks[i] = chosen.contains(pkgs[i]);
            runOnUiThread(() -> {
                if (isFinishing()) return;
                new AlertDialog.Builder(this)
                        .setTitle("Send notifications from")
                        .setMultiChoiceItems(labels, ticks, (d, i, on) -> {
                            if (on) chosen.add(pkgs[i]); else chosen.remove(pkgs[i]);
                        })
                        .setPositiveButton("Only these", (d, w) -> {
                            if (chosen.isEmpty()) toast("Tick at least one app");
                            else saveApps(chosen);
                        })
                        .setNegativeButton("All apps", (d, w) -> saveApps(new HashSet<>()))
                        .show();
            });
        });
    }

    private void saveApps(Set<String> apps) {
        Prefs.get(this).edit().putStringSet(Prefs.KEY_APPS, apps)
                .remove(Prefs.KEY_OLD_FILTER).apply();
        render();
    }

    // ---- shared ----

    private String peerName() {
        String p = Prefs.peer(this);
        return p.isEmpty() ? "your other phone" : p;
    }

    private void statusHeader(Ui u, int icon, int color, String title, String detail) {
        u.root.addView(u.badge(icon, color, 64));
        u.title(title).setLayoutParams(u.row(16));
        u.text(u.root, detail, 16, Ui.GREY, 6);
    }

    private void confirmDisconnect() {
        new AlertDialog.Builder(this)
                .setTitle("Disconnect?")
                .setMessage(Prefs.isSender(this)
                        ? "This phone will stop sending its notifications."
                        : "This phone will stop receiving notifications.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Disconnect", (d, w) -> disconnect())
                .show();
    }

    private void disconnect() {
        if (Prefs.isReceiver(this)) {
            String key = Prefs.receiverKey(this), token = Prefs.fcmToken(this);
            if (!key.isEmpty()) exec.submit(() -> Relay.stopReceiving(key, token));
            // Deleting the push token stops delivery even if the server was not reached.
            if (BuildConfig.TEST_PUSH_TOKEN.isEmpty()) {
                FirebaseMessaging.getInstance().setAutoInitEnabled(false);
                FirebaseMessaging.getInstance().deleteToken();
            }
        }
        Prefs.disconnect(this);
        go(HOME);
    }

    private static String newReceiverKey() {
        byte[] b = new byte[32];
        new SecureRandom().nextBytes(b);
        return Base64.encodeToString(b, Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP);
    }

    /** Gives this phone's push token, or null, on the main thread. */
    private void withPushToken(Consumer<String> then) {
        if (!BuildConfig.TEST_PUSH_TOKEN.isEmpty()) { then.accept(BuildConfig.TEST_PUSH_TOKEN); return; }
        FirebaseMessaging.getInstance().setAutoInitEnabled(true);
        FirebaseMessaging.getInstance().getToken().addOnCompleteListener(this, task ->
                then.accept(task.isSuccessful() ? task.getResult() : null));
    }

    /** Runs a server call in the background and hands the answer to the main thread. */
    private void run(Supplier<Relay.Result> call, Consumer<Relay.Result> then) {
        if (exec.isShutdown()) return;
        exec.submit(() -> {
            Relay.Result r = call.get();
            runOnUiThread(() -> { if (!isFinishing() && !isDestroyed()) then.accept(r); });
        });
    }

    private boolean accessGranted() {
        String flat = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        return flat != null && flat.contains(getPackageName() + "/");
    }

    private void openAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Opens Force Lock's own switch, so there is no list to search.
            if (open(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                    Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                    new ComponentName(this, NotiListenerService.class).flattenToString()))) return;
        }
        if (!open(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))) {
            toast("Open Android settings and search for \u201cnotification access\u201d");
        }
    }

    private void askToShowNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 101);
        }
    }

    private void openNotificationSettings() {
        open(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
    }

    private void openPlans() { open(new Intent(this, PaywallActivity.class)); }

    private void openPrivacy() {
        if (!open(new Intent(Intent.ACTION_VIEW, Uri.parse(Prefs.PRIVACY_URL)))) toast(Prefs.PRIVACY_URL);
    }

    private boolean open(Intent i) {
        try { startActivity(i); return true; } catch (Exception e) { return false; }
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
