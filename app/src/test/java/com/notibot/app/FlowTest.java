package com.notibot.app;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.app.Notification;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.os.Process;
import android.provider.Settings;
import android.service.notification.StatusBarNotification;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.Switch;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.URL;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * Taps through the real screens against the real server code. First run
 *   node server/test/dev-server.js
 * then
 *   gradle :app:testDebugUnitTest -PrelayUrl=http://127.0.0.1:3000 -PtestToken=test-token-of-this-phone
 * Pictures of each screen go to app/build/screens.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, qualifiers = "w411dp-h891dp-xxhdpi", application = Application.class)
public class FlowTest {
    private Application app;
    private ActivityController<MainActivity> c;

    @Before
    public void setUp() {
        Assume.assumeTrue("needs the local server", BuildConfig.RELAY_URL.startsWith("http://127."));
        app = RuntimeEnvironment.getApplication();
        Settings.Global.putString(app.getContentResolver(), Settings.Global.DEVICE_NAME, "Galaxy A54");
    }

    @Test
    public void receiverShowsCodeAndConnects() throws Exception {
        open();
        shot("1-consent");
        assertFalse(Prefs.consented(app));
        tap("I agree");
        shot("2-choose");
        tap("Receive on this phone");
        waitFor(() -> has("Works once"));
        shot("3-receive-code");
        String pin = Prefs.get(app).getString(Prefs.KEY_PIN, "");
        assertTrue(has(pin.substring(0, 4) + " " + pin.substring(4)));

        // Leaving and coming back keeps the same code.
        c.pause().resume();
        assertTrue(has(pin.substring(0, 4) + " " + pin.substring(4)));

        JSONObject claimed = post("pair", "action", "claim", "pin", pin);
        assertEquals("Galaxy A54", claimed.getString("name"));
        post("pair", "action", "done", "code", claimed.getString("code"), "name", "Redmi Note 12");
        waitFor(() -> has("Connected"));
        assertTrue(has("Notifications from Redmi Note 12"));
        shot("4-receive-connected");
        assertTrue(has("10 of 10 free"));

        for (int i = 1; i <= 12; i++) receive("app", "WhatsApp", "title", "Ali", "body", "Message " + i);
        List<Notification> shown = shadowOf(app.getSystemService(android.app.NotificationManager.class))
                .getAllNotifications();
        // 10 free ones, then one message saying the limit is reached. Nothing after.
        assertEquals(11, shown.size());
        assertTrue(shown.stream().anyMatch(n -> "Ali \u2014 Message 10".equals(text(n))));
        assertFalse(shown.stream().anyMatch(n -> text(n).contains("Message 11")));
        receive("app", "NotiBot", "title", "Test", "body", "x", "event", "test");
        assertEquals(12, shownCount()); // a test always arrives
        c.pause().resume();
        assertTrue(has("Free limit reached"));
        shot("8-receive-limit");
        Entitlement.grantDayPass(app, "purchase-1");
        receive("app", "WhatsApp", "title", "Ali", "body", "After paying");
        assertEquals(13, shownCount());
        c.pause().resume();
        assertTrue(has("Premium is on"));

        tap("Connect another phone");
        waitFor(() -> has("Works once"));
        assertNotEquals(pin, Prefs.get(app).getString(Prefs.KEY_PIN, ""));
        c.get().onBackPressed();
        assertTrue(has("Connected"));

        String code = claimed.getString("code");
        Prefs.get(app); // still registered
        assertEquals(200, status("send", "code", code, "title", "x"));
        tap("Disconnect");
        dialogButton(AlertDialog.BUTTON_POSITIVE);
        assertTrue(has("What should this phone do?"));
        waitFor(() -> status("send", "code", code, "title", "x") == 404);
    }

    @Test
    public void senderTypesCodeAndSends() throws Exception {
        Prefs.get(app).edit().putBoolean(Prefs.KEY_CONSENT, true).commit();
        String key = "K".repeat(20) + System.nanoTime() + "x".repeat(10);
        String token = "token-of-receiver-" + System.nanoTime();
        String pin = newPin(key, token);

        open();
        tap("Send from this phone");
        shot("5-send-type-code");
        EditText in = c.get().findViewById(R.id.code_input);
        assertFalse(view("Connect").isEnabled());
        in.setText(pin.equals("00000000") ? "00000001" : "00000000");
        tap("Connect");
        waitFor(() -> has("wrong or has expired"));
        shot("5b-send-wrong-code");
        in.setText(pin);
        shot("5c-send-code-typed");
        tap("Connect");
        waitFor(() -> ShadowDialog.getLatestDialog() != null);
        AlertDialog d = (AlertDialog) ShadowDialog.getLatestDialog();
        assertTrue(d.isShowing());
        assertTrue(shadowOf(d).getTitle().toString().contains("Redmi Note 12"));
        assertFalse(Prefs.isSender(app)); // nothing is sent before the user confirms
        dialogButton(AlertDialog.BUTTON_POSITIVE);
        waitFor(() -> has("One last step"));
        shot("6-send-access");

        allowAccess();
        c.pause().resume();
        assertTrue(has("go to Redmi Note 12"));
        assertFalse(has("free notifications"));
        shot("7-sending");

        NotiListenerService s = Robolectric.setupService(NotiListenerService.class);
        int before = pushesTo(token);
        s.onNotificationPosted(note("Music", "Song", Notification.FLAG_ONGOING_EVENT));
        s.onNotificationPosted(note("Ali", "2 new messages", Notification.FLAG_GROUP_SUMMARY));
        for (int i = 1; i <= 12; i++) s.onNotificationPosted(note("Ali", "Message " + i, 0));
        // The receiving phone pays, so the sender has no limit.
        waitFor(() -> pushesTo(token) - before == 12);
        assertEquals(0, Entitlement.count(app));
        c.pause().resume();
        assertFalse(has("free notifications"));

        ((Switch) view("Send notifications")).setChecked(false);
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue(has("Paused"));
        s.onNotificationPosted(note("Ali", "While paused", 0));
        Thread.sleep(300);
        assertEquals(12, pushesTo(token) - before);
        ((Switch) view("Send notifications")).setChecked(true);
        shadowOf(Looper.getMainLooper()).idle();

        post("pair", "action", "off", "receiverKey", key, "fcmToken", token);
        s.onNotificationPosted(note("Ali", "Nobody there", 0));
        waitFor(() -> "gone".equals(Prefs.peerState(app)));
        c.pause().resume();
        assertTrue(has("The other phone disconnected"));
        tap("Connect again");
        assertTrue(has("Type the 8-number code"));
    }

    @Test
    public void senderPaysWhenTheOtherSideCannot() throws Exception {
        String old = "Old" + Long.toString(System.nanoTime(), 36), token = "token-old-" + System.nanoTime();
        post("register", "code", old, "fcmToken", token);
        Prefs.get(app).edit().putBoolean(Prefs.KEY_CONSENT, true)
                .putString(Prefs.KEY_ROLE, "send").putString(Prefs.KEY_PAIR_CODE, old).commit();
        allowAccess();
        NotiListenerService s = Robolectric.setupService(NotiListenerService.class);
        for (int i = 1; i <= 12; i++) s.onNotificationPosted(note("Ali", "Message " + i, 0));
        waitFor(() -> Entitlement.lockNotified(app));
        Thread.sleep(500);
        assertEquals(11, pushesTo(token));
        assertTrue(last(token).contains("Free limit reached"));
        open();
        assertTrue(has("Free limit reached"));
        Entitlement.grantDayPass(app, "purchase-1");
        s.onNotificationPosted(note("Ali", "After paying", 0));
        waitFor(() -> pushesTo(token) == 12);
    }

    @Test
    public void nothingIsSentWithoutConsentOrPairing() throws Exception {
        String key = "N".repeat(20) + System.nanoTime() + "x".repeat(10);
        String token = "token-no-consent-" + System.nanoTime();
        String code = post("pair", "action", "claim", "pin", newPin(key, token)).getString("code");
        NotiListenerService s = Robolectric.setupService(NotiListenerService.class);
        Prefs.get(app).edit().putString(Prefs.KEY_ROLE, "send").putString(Prefs.KEY_PAIR_CODE, code).commit();
        s.onNotificationPosted(note("Ali", "secret", 0));
        Prefs.get(app).edit().putBoolean(Prefs.KEY_CONSENT, true).putString(Prefs.KEY_ROLE, "off").commit();
        s.onNotificationPosted(note("Ali", "secret 2", 0));
        Thread.sleep(500);
        assertEquals(0, pushesTo(token));
        assertEquals(0, Entitlement.count(app));
    }

    @Test
    public void upgradeFrom102KeepsPhonePairAndFilterAndDropsBotToken() throws Exception {
        String old = "Old" + Long.toString(System.nanoTime(), 36), token = "token-old-" + System.nanoTime();
        post("register", "code", old, "fcmToken", token);
        Prefs.get(app).edit().putBoolean(Prefs.KEY_CONSENT, true).putString("token", "123:ABC")
                .putString("chat", "1").putString("filter", "whatsapp")
                .putString(Prefs.KEY_ROLE, "send").putString(Prefs.KEY_PAIR_CODE, old).commit();
        allowAccess();
        open();
        assertFalse(Prefs.get(app).contains("token"));
        assertTrue(has("Send from: Some apps"));
        NotiListenerService s = Robolectric.setupService(NotiListenerService.class);
        s.onNotificationPosted(note("com.bank", "Bank", "not chosen", 0));
        s.onNotificationPosted(note("com.whatsapp", "Ali", "Salam", 0));
        waitFor(() -> pushesTo(token) == 1);
        assertTrue(last(token).contains("Salam"));
    }

    @Test
    public void plansScreen() throws Exception {
        ActivityController<PaywallActivity> p = Robolectric.buildActivity(PaywallActivity.class).setup();
        assertNotNull(find(p.get().getWindow().getDecorView(), "10 of 10 free"));
        assertNotNull(find(p.get().getWindow().getDecorView(), "Monthly"));
        assertNull(find(p.get().getWindow().getDecorView(), "Cancel or manage"));
        shot(p.get(), "9-plans");
    }

    /** Draws the notifications this app posts, exactly as Android lays them out. */
    @Test
    public void receivedNotifications() throws Exception {
        android.app.NotificationManager nm = app.getSystemService(android.app.NotificationManager.class);
        String[][] in = {{"WhatsApp", "Ali \u2014 Salam bhai, kal milte hain?"},
                {"Gmail", "Bank Alert \u2014 Your statement for December is ready"},
                {"Messages", "+971 50 000 0000 \u2014 Your code is 123456"}};
        Activity a = Robolectric.buildActivity(Activity.class).setup().get();
        for (int i = 0; i < in.length; i++) {
            FcmService.show(app, in[i][0], in[i][1], MainActivity.class);
            assertEquals(i + 1, shownCount());
            final String title = in[i][0];
            Notification n = shadowOf(nm).getAllNotifications().stream().filter(x ->
                    title.equals(x.extras.getString(Notification.EXTRA_TITLE))).findFirst().get();
            View v = Notification.Builder.recoverBuilder(app, n).createBigContentView()
                    .apply(app, new android.widget.FrameLayout(a));
            int w = Math.round(387 * a.getResources().getDisplayMetrics().density);
            v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            v.layout(0, 0, w, v.getMeasuredHeight());
            save(v, "note-" + i);
        }
    }

    @Test
    public void oneSubscriptionWorksOnOnePhone() throws Exception {
        List<String> bought = java.util.Collections.singletonList("purchase-token-" + System.nanoTime());
        File id = new File(app.getNoBackupFilesDir(), "phone-id");
        Entitlement.applySubscriptions(app, bought, true); // bought on the first phone
        assertTrue(Entitlement.subActive(app));
        shotPlans("9b-plans-subscribed", "Cancel or manage subscription");

        String first = Entitlement.phoneId(app);
        assertTrue(id.delete()); // from here on this is the second phone
        assertNotEquals(first, Entitlement.phoneId(app));
        Entitlement.applySubscriptions(app, bought, false);
        assertFalse(Entitlement.subActive(app));
        assertTrue(Entitlement.subElsewhere(app));
        shotPlans("9c-plans-elsewhere", "Use it on this phone");
        Entitlement.applySubscriptions(app, bought, true); // moved
        assertTrue(Entitlement.subActive(app));
        assertFalse(Entitlement.subElsewhere(app));

        java.nio.file.Files.write(id.toPath(), first.getBytes()); // the first phone again
        Entitlement.applySubscriptions(app, bought, false);
        assertFalse(Entitlement.subActive(app));
        Entitlement.applySubscriptions(app, new java.util.ArrayList<>(), false); // it ended
        assertFalse(Entitlement.subElsewhere(app));
    }

    private void shotPlans(String name, String mustShow) throws Exception {
        ActivityController<PaywallActivity> p = Robolectric.buildActivity(PaywallActivity.class).setup();
        assertNotNull(find(p.get().getWindow().getDecorView(), mustShow));
        assertNull(find(p.get().getWindow().getDecorView(), "Monthly"));
        shot(p.get(), name);
    }

    // ---- helpers ----

    private void receive(String... data) {
        android.os.Bundle b = new android.os.Bundle();
        for (int i = 0; i < data.length; i += 2) b.putString(data[i], data[i + 1]);
        Robolectric.setupService(FcmService.class)
                .onMessageReceived(new com.google.firebase.messaging.RemoteMessage(b));
    }

    private static String text(Notification n) { return "" + n.extras.getCharSequence(Notification.EXTRA_TEXT); }

    private int shownCount() {
        return shadowOf(app.getSystemService(android.app.NotificationManager.class))
                .getAllNotifications().size();
    }

    private void open() { c = Robolectric.buildActivity(MainActivity.class).setup(); }

    private void allowAccess() {
        Settings.Secure.putString(app.getContentResolver(), "enabled_notification_listeners",
                new ComponentName(app, NotiListenerService.class).flattenToString());
    }

    private StatusBarNotification note(String title, String text, int flags) {
        return note("com.whatsapp", title, text, flags);
    }

    private StatusBarNotification note(String pkg, String title, String text, int flags) {
        Notification n = new Notification.Builder(app, "x").setContentTitle(title).setContentText(text)
                .setSmallIcon(R.drawable.ic_bell).build();
        n.flags |= flags;
        return new StatusBarNotification(pkg, pkg, 1, null, 1, 1, 0, n, Process.myUserHandle(), 0L);
    }

    private static TextView find(View v, String s) {
        if (v.getVisibility() != View.VISIBLE) return null;
        if (v instanceof TextView && ((TextView) v).getText().toString().contains(s)) return (TextView) v;
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
            TextView t = find(((ViewGroup) v).getChildAt(i), s);
            if (t != null) return t;
        }
        return null;
    }

    private boolean has(String s) { return find(c.get().getWindow().getDecorView(), s) != null; }

    /** Exact text first, so "Connect" does not find "Connected". */
    private TextView view(String s) {
        View root = c.get().getWindow().getDecorView();
        java.util.ArrayList<View> all = new java.util.ArrayList<>();
        root.findViewsWithText(all, s, View.FIND_VIEWS_WITH_TEXT);
        for (View v : all) if (((TextView) v).getText().toString().equals(s)) return (TextView) v;
        throw new AssertionError("not on screen: " + s);
    }

    private void tap(String s) {
        View v = view(s);
        while (!v.isClickable()) v = (View) v.getParent(); // a card is one big button
        assertTrue(v.isEnabled());
        v.performClick();
        shadowOf(Looper.getMainLooper()).idle();
    }

    private void dialogButton(int which) {
        ((AlertDialog) ShadowDialog.getLatestDialog()).getButton(which).performClick();
        shadowOf(Looper.getMainLooper()).idle();
    }

    private void waitFor(BooleanSupplier ok) throws Exception {
        for (int i = 0; i < 100; i++) {
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200));
            if (ok.getAsBoolean()) return;
            Thread.sleep(50);
        }
        shot("failed");
        fail("timed out");
    }

    private void shot(String name) throws Exception { shot(c.get(), name); }

    private static void shot(Activity a, String name) throws Exception {
        shadowOf(Looper.getMainLooper()).idle();
        save(a.getWindow().getDecorView(), name);
    }

    private static void save(View v, String name) throws Exception {
        Bitmap b = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(b));
        File dir = new File("build/screens");
        dir.mkdirs();
        try (FileOutputStream o = new FileOutputStream(new File(dir, name + ".png"))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, o);
        }
    }

    private String newPin(String key, String token) throws Exception {
        return post("pair", "action", "new", "receiverKey", key, "fcmToken", token,
                "name", "Redmi Note 12").getString("pin");
    }

    private static java.net.HttpURLConnection request(String path, String... f) throws Exception {
        JSONObject b = new JSONObject();
        for (int i = 0; i < f.length; i += 2) b.put(f[i], f[i + 1]);
        java.net.HttpURLConnection h = (java.net.HttpURLConnection)
                new URL(BuildConfig.RELAY_URL + "/api/" + path).openConnection();
        h.setDoOutput(true);
        h.getOutputStream().write(b.toString().getBytes("UTF-8"));
        return h;
    }

    private static JSONObject post(String path, String... f) throws Exception {
        return new JSONObject(read(request(path, f).getInputStream()));
    }

    private static int status(String path, String... f) {
        try { return request(path, f).getResponseCode(); } catch (Exception e) { return -1; }
    }

    private static String read(InputStream in) throws Exception {
        return new String(in.readAllBytes(), "UTF-8");
    }

    private static JSONArray pushes(String token) {
        try {
            JSONArray all = new JSONArray(read(new URL(BuildConfig.RELAY_URL + "/pushes").openStream()));
            JSONArray mine = new JSONArray();
            for (int i = 0; i < all.length(); i++) {
                if (token.equals(all.getJSONObject(i).getString("token"))) mine.put(all.get(i));
            }
            return mine;
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    private static int pushesTo(String token) { return pushes(token).length(); }

    private static String last(String token) throws Exception {
        JSONArray a = pushes(token);
        return a.getJSONObject(a.length() - 1).toString();
    }
}
