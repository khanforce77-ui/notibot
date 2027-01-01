package com.notibot.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * After the phone restarts (or the app is updated), brings forwarding back by
 * itself when anti-theft protection is on, so the user does not have to re-open
 * the app. Notification-listener access normally survives a reboot; we also ask
 * Android to re-bind the listener and we start the visible foreground service.
 */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) return;
        Context ctx = context.getApplicationContext();
        if (!Prefs.protect(ctx)) return;
        if (!Prefs.consented(ctx) || !Prefs.isSender(ctx) || !Prefs.enabled(ctx)) return;
        ForwarderService.requestRebind(ctx);
        ForwarderService.start(ctx);
    }
}
