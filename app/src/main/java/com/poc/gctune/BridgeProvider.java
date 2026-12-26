package com.poc.gctune;

import android.content.BroadcastReceiver;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Base64;
import android.util.Log;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Bridge ContentProvider: exported on purpose; callerAllowed() permits
 * root (uid 0), adb shell (uid 2000), or callers holding
 * {@link #PERMISSION_API} (com.poc.gctune.permission.UID1000_API).
 * Identity check happens per transaction in {@link #call}.
 *
 * Protocol (all through the `content` shell tool):
 *
 *   # send a command through the uid1000 channel, wait up to 8 s for the result
 *   adb shell content call --uri content://com.poc.gctune.bridge \
 *       --method exec --arg "id" --extra wait:i:8
 *
 *   # same call without waiting (async) - ack comes back immediately
 *   adb shell content call --uri content://com.poc.gctune.bridge \
 *       --method exec --arg "getprop ro.product.model" --extra wait:i:0
 *   adb shell settings get secure gc_tune_adb_out     # ack|STATUS|rc|base64
 *
 *   # bridge state (main alive / busy / toggles)
 *   adb shell content call --uri content://com.poc.gctune.bridge --method status
 *
 * The mirror key `Settings.Secure.gc_tune_adb_out` is written by Main:
 * "PENDING" while the channel runs, then "OK"/"FAIL" with rc + base64 output,
 * so scripts can poll a single stable line instead of parsing Bundle dumps.
 *
 * exec() blocks its binder thread on a latch (max ~20 s) while Main runs the
 * command on the UI thread and releases it from finishRun(); a timeout just
 * returns status=pending - the settings mirror still completes later.
 */
public class BridgeProvider extends ContentProvider {

    public static final String AUTHORITY = "com.poc.gctune.bridge";
    public static final String OUT_KEY = "gc_tune_adb_out";
    public static final String PERMISSION_API = "com.poc.gctune.permission.UID1000_API";

    /** Implemented by Main while its UI is alive. */
    public interface Bridge {
        Bundle exec(String cmd, int waitSec);
        Bundle status();
    }

    /** Registered by Main in onCreate, cleared in onDestroy. */
    public static volatile Bridge bridgeImpl;

    private static final String TAG = "GCTune";

    @Override
    public boolean onCreate() {
        return true;
    }

    /** Allows adb shell (2000), root (0), or apps granted com.poc.gctune.permission.UID1000_API. */
    private boolean callerAllowed() {
        int uid = Binder.getCallingUid();
        if (uid == 0 || uid == 2000) return true;
        Context ctx = getContext();
        return ctx != null
                && ctx.checkCallingPermission(PERMISSION_API)
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Bundle out = new Bundle();
        if (!callerAllowed()) {
            out.putString("status", "denied");
            out.putString("msg", "нет разрешения " + PERMISSION_API
                    + " (uid " + Binder.getCallingUid() + " отклонён)");
            Log.w(TAG, "bridge denied uid=" + Binder.getCallingUid());
            return out;
        }

        if ("ping".equals(method)) {
            out.putString("status", "ok");
            out.putString("pkg", "com.poc.gctune");
            return out;
        }

        if ("a11y".equals(method)) {
            return a11yCall(arg);
        }

        Bridge b = bridgeImpl;
        if (b == null) {
            if ("status".equals(method)) {
                out.putString("status", "ok");
                out.putBoolean("main_alive", false);
                out.putBoolean("daemon_alive", ChannelService.wakeSocket());
                return out;
            }
            if ("exec".equals(method)) {
                int wait = extras != null ? extras.getInt("wait", 8) : 8;
                if (wait < 0) wait = 0;
                if (wait > 20) wait = 20;
                return execHeadless(getContext(), arg, wait);
            }
            out.putString("status", "unknown_method");
            out.putString("msg", "методы: exec, status, ping");
            return out;
        }

        if ("status".equals(method)) {
            try {
                return b.status();
            } catch (Throwable t) {
                out.putString("status", "error");
                out.putString("msg", String.valueOf(t));
                return out;
            }
        }

        if ("exec".equals(method)) {
            int wait = extras != null ? extras.getInt("wait", 8) : 8;
            if (wait < 0) wait = 0;
            if (wait > 20) wait = 20;
            try {
                Bundle res = b.exec(arg, wait);
                return res != null ? res : pendingOut(arg);
            } catch (Throwable t) {
                Log.e(TAG, "bridge exec failed: " + t);
                out.putString("status", "error");
                out.putString("msg", String.valueOf(t));
                return out;
            }
        }

        out.putString("status", "unknown_method");
        out.putString("msg", "методы: exec, status, ping, a11y");
        return out;
    }

    private Bundle a11yCall(String arg) {
        Bundle out = new Bundle();
        out.putString("status", "ok");
        out.putBoolean("connected", AutoStartAccessibilityService.isConnected());
        String a = arg == null ? "status" : arg.trim();
        String low = a.toLowerCase(Locale.ROOT);
        String res;
        try {
            if (low.isEmpty() || low.equals("status")) {
                res = AutoStartAccessibilityService.status();
            } else if (low.equals("dump")) {
                res = AutoStartAccessibilityService.dumpScreen();
            } else if (low.startsWith("global ")) {
                res = AutoStartAccessibilityService.globalAction(a.substring(7).trim());
            } else if (low.startsWith("click_text ")) {
                res = AutoStartAccessibilityService.clickText(a.substring(11).trim());
            } else if (low.startsWith("click_id ")) {
                res = AutoStartAccessibilityService.clickId(a.substring(9).trim());
            } else if (low.startsWith("find_text ")) {
                res = AutoStartAccessibilityService.findText(a.substring(10).trim());
            } else if (low.startsWith("click_xy ")) {
                String[] p = a.substring(9).trim().split("\\s+");
                if (p.length < 2) res = "USAGE click_xy X Y";
                else res = AutoStartAccessibilityService.clickAt(
                        Float.parseFloat(p[0]), Float.parseFloat(p[1]));
            } else if (low.startsWith("swipe ")) {
                String[] p = a.substring(6).trim().split("\\s+");
                if (p.length < 4) res = "USAGE swipe X1 Y1 X2 Y2 [MS]";
                else res = AutoStartAccessibilityService.swipe(
                        Float.parseFloat(p[0]), Float.parseFloat(p[1]),
                        Float.parseFloat(p[2]), Float.parseFloat(p[3]),
                        p.length >= 5 ? Long.parseLong(p[4]) : 300L);
            } else {
                res = "UNKNOWN_ACTION";
            }
        } catch (Throwable t) {
            res = "ERR " + t;
        }
        out.putString("out", res);
        return out;
    }

    private static final Pattern RC_PAT = Pattern.compile("__RC__(-?\\d+)\\s*$");
    private static final Object HEADLESS_LOCK = new Object();

    /** Runs a command via the uid1000 wake socket without requiring Main Activity. */
    private Bundle execHeadless(Context ctx, String arg, int waitSec) {
        synchronized (HEADLESS_LOCK) {
            return execHeadlessLocked(ctx, arg, waitSec);
        }
    }

    private Bundle execHeadlessLocked(Context ctx, String arg, int waitSec) {
        Bundle out = new Bundle();
        if (ctx == null) {
            out.putString("status", "error");
            out.putString("msg", "no context");
            return out;
        }
        String c = arg == null ? "" : arg.trim();
        if (c.isEmpty()) {
            out.putString("status", "error");
            out.putString("msg", "empty command");
            return out;
        }
        if (!c.endsWith(";") && !c.endsWith("&")) c = c + ";";

        final int ack = (int) (System.currentTimeMillis() & 0x3fffffff) + 100000;
        final String nonce = ChannelService.newNonce();
        // Truncate command output BEFORE base64 so base64 is valid and __RC__ is never cut off.
        String body = "b=$({ __raw=$({ " + c
                + " } 2>&1); __r=$?; printf '%s' \"$__raw\" | head -c 5500; echo; echo __RC__$__r; } | base64 -w 0);"
                + "b=${b:-Cg==};"
                + "am broadcast -p com.poc.gctune -a com.poc.gctune.ACK --ei n " + ack
                + " --es t " + nonce + " --es o $b >/dev/null 2>&1";

        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicReference<String> b64Out = new AtomicReference<>(null);
        BroadcastReceiver rx = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c2, Intent i) {
                if (i.getIntExtra("n", 0) == ack && nonce.equals(i.getStringExtra("t"))) {
                    b64Out.set(i.getStringExtra("o"));
                    latch.countDown();
                }
            }
        };

        boolean registered = false;
        try {
            if (waitSec > 0) {
                ctx.registerReceiver(rx, new IntentFilter("com.poc.gctune.ACK"), 2);
                registered = true;
            }
            Settings.Secure.putString(ctx.getContentResolver(), "gc_tune_cmd", body);
            if (!ChannelService.wakeSocket()) {
                try {
                    Intent i = new Intent(ctx, Main.class);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(i);
                } catch (Throwable ignored) {}
                out.putString("status", "daemon_down");
                out.putString("msg", "демон uid 1000 не запущен — откройте GC Tune и шторку Game Cube");
                return out;
            }
            if (waitSec == 0) {
                out.putString("status", "ok");
                out.putInt("ack", ack);
                out.putBoolean("headless", true);
                return out;
            }
            boolean got = latch.await(waitSec, TimeUnit.SECONDS);
            if (!got) {
                return pendingOut(arg);
            }
            String rawB64 = b64Out.get();
            String decoded = "";
            if (rawB64 != null) {
                try {
                    decoded = new String(Base64.decode(rawB64, Base64.DEFAULT), "UTF-8");
                } catch (Throwable ignored) {
                    decoded = rawB64;
                }
            }
            int rc = 0;
            Matcher m = RC_PAT.matcher(decoded);
            if (m.find()) {
                try { rc = Integer.parseInt(m.group(1)); } catch (Throwable ignored) {}
                decoded = decoded.substring(0, m.start()).trim();
            }
            try {
                String cleanB64 = Base64.encodeToString(decoded.getBytes("UTF-8"), Base64.NO_WRAP);
                Settings.Secure.putString(ctx.getContentResolver(), OUT_KEY, ack + "|OK|" + rc + "|" + cleanB64);
            } catch (Throwable ignored) {}
            out.putString("status", "ok");
            out.putInt("ack", ack);
            out.putInt("rc", rc);
            out.putString("out", decoded);
            out.putBoolean("headless", true);
            return out;
        } catch (SecurityException se) {
            out.putString("status", "error");
            out.putString("msg", "нет WRITE_SECURE_SETTINGS");
            return out;
        } catch (Throwable t) {
            Log.e(TAG, "headless exec failed: " + t);
            out.putString("status", "error");
            out.putString("msg", String.valueOf(t));
            return out;
        } finally {
            if (registered) {
                try { ctx.unregisterReceiver(rx); } catch (Throwable ignored) {}
            }
        }
    }

    private Bundle pendingOut(String cmd) {
        Bundle b = new Bundle();
        b.putString("status", "pending");
        b.putString("cmd", cmd);
        return b;
    }

    // ------------------------------------------------------- unused CRUD
    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection,
                      String[] selectionArgs) {
        return 0;
    }
}
