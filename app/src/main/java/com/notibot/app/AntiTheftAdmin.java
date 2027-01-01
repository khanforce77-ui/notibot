package com.notibot.app;

import android.app.admin.DeviceAdminReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Device Admin for the anti-theft mode. Being an active admin stops the app from
 * being uninstalled until the user turns this off in Settings (which sits behind
 * the screen lock). It is fully visible, clearly labelled Force Lock, and the user
 * enables it on purpose. It does NOT wipe data or do anything hidden.
 */
public class AntiTheftAdmin extends DeviceAdminReceiver {

    @Override
    public CharSequence onDisableRequested(Context context, Intent intent) {
        // Shown when the user goes to turn protection off.
        return "If you turn this off, Force Lock can be uninstalled and your phone will stop "
                + "forwarding its notifications if it is lost or stolen.";
    }
}
