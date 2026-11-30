package com.smarthome.tvbridge;

import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.provider.Settings;

/**
 * Self-repair: this TV's firmware clears the enabled accessibility services at boot, which
 * would switch TV Bridge off. On boot (and after an update) we put it back. Writing secure
 * settings needs WRITE_SECURE_SETTINGS, granted because the app is platform-signed.
 * Checks twice, because the firmware may clear the setting after BOOT_COMPLETED.
 */
public class BootReceiver extends BroadcastReceiver {

    static final String SERVICE = "com.smarthome.tvbridge/com.smarthome.tvbridge.BridgeService";

    @Override
    public void onReceive(Context context, Intent intent) {
        final Context app = context.getApplicationContext();
        final PendingResult result = goAsync();
        new Thread(() -> {
            try {
                ensureEnabled(app);
                SystemClock.sleep(8000);
                ensureEnabled(app);
            } finally {
                result.finish();
            }
        }, "tvbridge-boot").start();
    }

    static void ensureEnabled(Context c) {
        try {
            ContentResolver r = c.getContentResolver();
            String cur = Settings.Secure.getString(r, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (cur == null || !cur.contains("com.smarthome.tvbridge")) {
                String next = (cur == null || cur.trim().isEmpty()) ? SERVICE : cur + ":" + SERVICE;
                Settings.Secure.putString(r, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, next);
            }
            Settings.Secure.putInt(r, Settings.Secure.ACCESSIBILITY_ENABLED, 1);
        } catch (SecurityException ignored) {
            // Not platform-signed on this device: nothing we can do automatically.
        }
    }
}
