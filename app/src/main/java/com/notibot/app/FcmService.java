package com.notibot.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Receiver side of the pairing relay. Shows pushed notifications and keeps the
 * backend's record of this device's FCM token up to date.
 */
public class FcmService extends FirebaseMessagingService {

    public static final String CHANNEL_ID = "notibot_relay";
    private static int idSeq = 2000;
    private final ExecutorService exec = Executors.newSingleThreadExecutor();

    @Override
    public void onNewToken(String token) {
        Prefs.get(this).edit().putString(Prefs.KEY_FCM_TOKEN, token).apply();
        // If this phone is a receiver, re-register the fresh token.
        if (Prefs.isReceiver(this)) {
            exec.submit(() -> Relay.register(this, token));
        }
    }

    @Override
    public void onMessageReceived(RemoteMessage msg) {
        if (!Prefs.isReceiver(this)) return; // disconnected on this phone
        Prefs.addSender(this, "paired".equals(msg.getData().get("event"))
                ? msg.getData().get("name") : "");

        String title = "NotiBot";
        String body = "";

        Map<String, String> data = msg.getData();
        if (data != null && !data.isEmpty()) {
            if (data.get("app") != null && !data.get("app").isEmpty()) title = data.get("app");
            String t = data.get("title");
            String b = data.get("body");
            body = join(t, b);
        }
        if (msg.getNotification() != null) {
            if (msg.getNotification().getTitle() != null) title = msg.getNotification().getTitle();
            if (msg.getNotification().getBody() != null) body = msg.getNotification().getBody();
        }
        show(this, title, body.isEmpty() ? "(no content)" : body, MainActivity.class);
    }

    private static String join(String a, String b) {
        if (a == null) a = "";
        if (b == null) b = "";
        if (a.isEmpty()) return b;
        if (b.isEmpty()) return a;
        return a + " — " + b;
    }

    static void ensureChannel(Context ctx) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = ctx.getSystemService(NotificationManager.class);
            if (nm != null && nm.getNotificationChannel(CHANNEL_ID) == null) {
                NotificationChannel ch = new NotificationChannel(
                        CHANNEL_ID, "From your other phone",
                        NotificationManager.IMPORTANCE_HIGH);
                ch.setDescription("Notifications sent by your connected phone");
                nm.createNotificationChannel(ch);
            }
        }
    }

    static void show(Context ctx, String title, String body, Class<?> opens) {
        ensureChannel(ctx);
        Intent open = new Intent(ctx, opens);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getActivity(ctx, 0, open, flags);

        Notification.Builder nb = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                ? new Notification.Builder(ctx, CHANNEL_ID)
                : new Notification.Builder(ctx);
        nb.setSmallIcon(R.drawable.ic_bell)
                .setColor(ctx.getColor(R.color.brand))
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setAutoCancel(true)
                .setContentIntent(pi);

        NotificationManager nm = ctx.getSystemService(NotificationManager.class);
        if (nm != null) nm.notify(idSeq++, nb.build());
    }
}
