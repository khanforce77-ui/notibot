package com.notibot.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.service.notification.NotificationListenerService;

/**
 * A small, always-visible foreground service for anti-theft mode.
 *
 * <p>It does two things: it shows a persistent, clearly-labelled notification so
 * the user (and anyone holding the phone) can see Force Lock is running, and it asks
 * Android to re-bind the notification listener. After a reboot the listener can be
 * slow to re-connect, so BootReceiver starts this service to wake it up again.
 *
 * <p>It runs only while the user has turned on anti-theft protection.
 */
public class ForwarderService extends Service {

    static final String CHANNEL = "notibot_guard";
    private static final int ID = 42;

    /** Starts the service if protection is on; safe to call any time. */
    static void start(Context ctx) {
        if (!Prefs.protect(ctx)) return;
        Intent i = new Intent(ctx, ForwarderService.class);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(i);
            else ctx.startService(i);
        } catch (Exception ignored) { }
    }

    static void stop(Context ctx) {
        try { ctx.stopService(new Intent(ctx, ForwarderService.class)); } catch (Exception ignored) { }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!Prefs.protect(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(ID, build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(ID, build());
        }
        requestRebind(this);
        // START_STICKY: if Android kills us, bring us back while protection is on.
        return START_STICKY;
    }

    /** Nudges Android to re-connect the notification listener. */
    static void requestRebind(Context ctx) {
        try {
            NotificationListenerService.requestRebind(
                    new ComponentName(ctx, NotiListenerService.class));
        } catch (Exception ignored) { }
    }

    private Notification build() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL, "Force Lock running", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            ch.setDescription("Shows that Force Lock is on and forwarding notifications.");
            nm.createNotificationChannel(ch);
        }
        PendingIntent tap = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_bell)
                .setContentTitle("Force Lock is on")
                .setContentText("Forwarding this phone's notifications to your other phone.")
                .setOngoing(true)
                .setContentIntent(tap);
        return b.build();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
