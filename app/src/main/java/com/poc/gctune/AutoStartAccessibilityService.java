package com.poc.gctune;

import android.accessibilityservice.AccessibilityService;
import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;

/**
 * Minimal AccessibilityService used solely to auto-start and keep the GC Tune
 * process alive across reboots without manual Settings navigation.
 * Reads no window content and ignores all accessibility events.
 */
public class AutoStartAccessibilityService extends AccessibilityService {
    private static final String TAG = "GCTune";
    public static final String COMPONENT =
            "com.poc.gctune/com.poc.gctune.AutoStartAccessibilityService";

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        Log.i(TAG, "AutoStartAccessibilityService connected");
        try {
            SharedPreferences p = getSharedPreferences("gctune_m3", MODE_PRIVATE);
            if (p.getBoolean("keep_alive", false)) {
                KeepAliveService.start(this);
            }
        } catch (Throwable ignored) {}
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // No-op: zero work, used only for process lifecycle.
    }

    @Override
    public void onInterrupt() {
    }

    public static boolean isEnabled(Context ctx) {
        try {
            String cur = Settings.Secure.getString(
                    ctx.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (cur == null || cur.isEmpty()) return false;
            for (String s : cur.split(":")) {
                if (COMPONENT.equals(s.trim())) return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    /** Self-enables or disables this service via WRITE_SECURE_SETTINGS without clobbering others. */
    public static boolean setEnabled(Context ctx, boolean enable) {
        try {
            ContentResolver cr = ctx.getContentResolver();
            String cur = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            StringBuilder sb = new StringBuilder();
            boolean found = false;
            if (cur != null && !cur.isEmpty()) {
                for (String s : cur.split(":")) {
                    String item = s.trim();
                    if (item.isEmpty()) continue;
                    if (COMPONENT.equals(item)) {
                        found = true;
                        if (!enable) continue;
                    }
                    if (sb.length() > 0) sb.append(':');
                    sb.append(item);
                }
            }
            if (enable && !found) {
                if (sb.length() > 0) sb.append(':');
                sb.append(COMPONENT);
            }
            Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, sb.toString());
            if (enable) {
                Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1);
            }
            return isEnabled(ctx) == enable;
        } catch (Throwable t) {
            Log.e(TAG, "AutoStartAccessibilityService.setEnabled failed: " + t);
            return false;
        }
    }
}
