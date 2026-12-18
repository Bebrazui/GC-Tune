package com.poc.gctune;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.accessibilityservice.GestureDescription;
import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * GC Tune AccessibilityService.
 *
 * Minimal mode (default): zero window-content events, used only to auto-start
 * and keep the process alive across reboots.
 * Full mode (pref "a11y_full"): enables screen tree dump, text/id search,
 * clicks, swipes and global actions via the authorized BridgeProvider.
 */
public class AutoStartAccessibilityService extends AccessibilityService {
    private static final String TAG = "GCTune";
    private static final String PREFS = "gctune_m3";
    public static final String COMPONENT =
            "com.poc.gctune/com.poc.gctune.AutoStartAccessibilityService";

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile AutoStartAccessibilityService sInstance;
    private static volatile String lastPkg = "";

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        sInstance = this;
        Log.i(TAG, "AutoStartAccessibilityService connected");
        applyServiceInfo(this);
        try {
            SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
            if (p.getBoolean("keep_alive", false)) {
                KeepAliveService.start(this);
            }
        } catch (Throwable ignored) {}
    }

    public static void refreshServiceInfo() {
        final AutoStartAccessibilityService svc = sInstance;
        if (svc == null) return;
        MAIN.post(new Runnable() {
            @Override public void run() { applyServiceInfo(svc); }
        });
    }

    private static void applyServiceInfo(AutoStartAccessibilityService svc) {
        try {
            AccessibilityServiceInfo info = svc.getServiceInfo();
            if (info == null) return;
            boolean full = fullEnabled(svc);
            if (full) {
                info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                        | AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
                        | AccessibilityEvent.TYPE_VIEW_CLICKED
                        | AccessibilityEvent.TYPE_VIEW_FOCUSED;
                info.flags = AccessibilityServiceInfo.DEFAULT
                        | AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
                        | AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
                        | AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS;
                info.notificationTimeout = 100;
            } else {
                info.eventTypes = AccessibilityEvent.TYPE_ANNOUNCEMENT;
                info.flags = AccessibilityServiceInfo.DEFAULT;
                info.notificationTimeout = 1000;
                lastPkg = "";
            }
            info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC;
            svc.setServiceInfo(info);
        } catch (Throwable t) {
            Log.w(TAG, "a11y setServiceInfo: " + t);
        }
    }

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        if (sInstance == this) sInstance = null;
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        if (sInstance == this) sInstance = null;
        super.onDestroy();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || !fullEnabled(this)) return;
        try {
            CharSequence p = event.getPackageName();
            if (p != null) lastPkg = p.toString();
        } catch (Throwable ignored) {}
    }

    @Override
    public void onInterrupt() {}

    // ------------------------------------------------------------ enable/status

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

    public static boolean isConnected() {
        return sInstance != null;
    }

    private static boolean fullEnabled(AutoStartAccessibilityService svc) {
        try {
            return svc.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("a11y_full", false);
        } catch (Throwable t) {
            return false;
        }
    }

    public static String status() {
        if (sInstance == null) return "не подключён";
        try {
            boolean full = fullEnabled(sInstance);
            String base = full ? "подключён · расширенный режим" : "подключён · только автозапуск";
            if (full && lastPkg != null && !lastPkg.isEmpty()) base += " · " + lastPkg;
            return base;
        } catch (Throwable t) {
            return "подключён";
        }
    }

    // ------------------------------------------------------------ public API

    public static String globalAction(final String name) {
        final AutoStartAccessibilityService svc = sInstance;
        if (svc == null) return "NOT_CONNECTED";
        if (!fullEnabled(svc)) return "A11Y_FULL_OFF";
        return onMain(new Callable<String>() {
            @Override public String call() {
                int action;
                String n = name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
                switch (n) {
                    case "back": action = GLOBAL_ACTION_BACK; break;
                    case "home": action = GLOBAL_ACTION_HOME; break;
                    case "recents": action = GLOBAL_ACTION_RECENTS; break;
                    case "notifications": action = GLOBAL_ACTION_NOTIFICATIONS; break;
                    case "quick_settings": case "qs": action = GLOBAL_ACTION_QUICK_SETTINGS; break;
                    case "power_dialog": action = GLOBAL_ACTION_POWER_DIALOG; break;
                    case "split_screen": case "split":
                        if (Build.VERSION.SDK_INT < 31) return "NEEDS_API31";
                        action = GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN; break;
                    case "lock": case "lock_screen":
                        if (Build.VERSION.SDK_INT < 28) return "NEEDS_API28";
                        action = GLOBAL_ACTION_LOCK_SCREEN; break;
                    case "screenshot":
                        if (Build.VERSION.SDK_INT < 31) return "NEEDS_API31";
                        action = GLOBAL_ACTION_TAKE_SCREENSHOT; break;
                    default: return "UNKNOWN_ACTION " + n;
                }
                return svc.performGlobalAction(action) ? "OK " + n : "FAILED " + n;
            }
        });
    }

    public static String clickAt(final float x, final float y) {
        final AutoStartAccessibilityService svc = sInstance;
        if (svc == null) return "NOT_CONNECTED";
        if (!fullEnabled(svc)) return "A11Y_FULL_OFF";
        return onMain(new Callable<String>() {
            @Override public String call() {
                Path path = new Path();
                path.moveTo(x, y);
                return dispatchPath(svc, path, 80L)
                        ? "OK click " + (int) x + "," + (int) y : "FAILED click";
            }
        });
    }

    public static String swipe(final float x1, final float y1,
                               final float x2, final float y2, final long durationMs) {
        final AutoStartAccessibilityService svc = sInstance;
        if (svc == null) return "NOT_CONNECTED";
        if (!fullEnabled(svc)) return "A11Y_FULL_OFF";
        return onMain(new Callable<String>() {
            @Override public String call() {
                Path path = new Path();
                path.moveTo(x1, y1);
                path.lineTo(x2, y2);
                long d = Math.max(50L, Math.min(5000L, durationMs));
                return dispatchPath(svc, path, d) ? "OK swipe" : "FAILED swipe";
            }
        });
    }

    public static String clickText(final String query) {
        return clickMatch(query, false);
    }

    public static String clickId(final String id) {
        return clickMatch(id, true);
    }

    public static String findText(final String query) {
        final AutoStartAccessibilityService svc = sInstance;
        if (svc == null) return "NOT_CONNECTED";
        if (!fullEnabled(svc)) return "A11Y_FULL_OFF";
        if (query == null || query.isEmpty()) return "EMPTY_QUERY";
        return onMain(new Callable<String>() {
            @Override public String call() {
                List<AccessibilityNodeInfo> matches = findMatches(svc, query, false);
                if (matches.isEmpty()) return "NOT_FOUND";
                Rect r = new Rect();
                matches.get(0).getBoundsInScreen(r);
                return "FOUND " + r.left + "," + r.top + "," + r.right + "," + r.bottom;
            }
        });
    }

    public static String dumpScreen() {
        final AutoStartAccessibilityService svc = sInstance;
        if (svc == null) return "NOT_CONNECTED";
        if (!fullEnabled(svc)) return "A11Y_FULL_OFF";
        return onMain(new Callable<String>() {
            @Override public String call() {
                StringBuilder sb = new StringBuilder();
                int[] count = new int[]{0};
                for (AccessibilityNodeInfo root : rootNodes(svc)) {
                    appendNodes(root, sb, 0, count);
                    if (sb.length() > 16000 || count[0] >= 400) break;
                }
                return sb.length() == 0 ? "(пустое дерево)" : sb.toString();
            }
        });
    }

    // ------------------------------------------------------------ internals

    private static String clickMatch(final String query, final boolean byId) {
        final AutoStartAccessibilityService svc = sInstance;
        if (svc == null) return "NOT_CONNECTED";
        if (!fullEnabled(svc)) return "A11Y_FULL_OFF";
        if (query == null || query.isEmpty()) return "EMPTY_QUERY";
        return onMain(new Callable<String>() {
            @Override public String call() {
                List<AccessibilityNodeInfo> matches = findMatches(svc, query, byId);
                if (matches.isEmpty()) return "NOT_FOUND";
                AccessibilityNodeInfo node = matches.get(0);
                Rect r = new Rect();
                node.getBoundsInScreen(r);
                AccessibilityNodeInfo cur = node;
                for (int i = 0; i < 6 && cur != null; i++) {
                    if (cur.isClickable()) {
                        try {
                            if (cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                                return "OK click_node " + r.left + "," + r.top;
                            }
                        } catch (Throwable ignored) {}
                    }
                    try {
                        cur = cur.getParent();
                    } catch (Throwable t) {
                        cur = null;
                    }
                }
                if (r.width() > 0 && r.height() > 0) {
                    Path path = new Path();
                    path.moveTo(r.centerX(), r.centerY());
                    if (dispatchPath(svc, path, 80L)) {
                        return "OK click_xy " + r.centerX() + "," + r.centerY();
                    }
                }
                return "FAILED click";
            }
        });
    }

    private static List<AccessibilityNodeInfo> findMatches(AutoStartAccessibilityService svc,
                                                           String query, boolean byId) {
        List<AccessibilityNodeInfo> out = new ArrayList<>();
        String q = query == null ? "" : query.trim();
        boolean exact = q.startsWith("=");
        if (exact) q = q.substring(1);
        String needle = q.toLowerCase(Locale.ROOT);
        for (AccessibilityNodeInfo root : rootNodes(svc)) {
            collectMatches(root, out, needle, byId, exact, 0);
            if (!out.isEmpty()) break;
        }
        return out;
    }

    private static void collectMatches(AccessibilityNodeInfo n, List<AccessibilityNodeInfo> out,
                                       String needle, boolean byId, boolean exact, int depth) {
        if (n == null || out.size() >= 5 || depth > 60) return;
        boolean hit = false;
        if (byId) {
            String id = n.getViewIdResourceName();
            if (id != null) {
                String s = id.toLowerCase(Locale.ROOT);
                hit = exact ? s.equals(needle) : s.contains(needle);
            }
        } else {
            CharSequence t = n.getText();
            CharSequence d = n.getContentDescription();
            String ts = t == null ? "" : t.toString().toLowerCase(Locale.ROOT);
            String ds = d == null ? "" : d.toString().toLowerCase(Locale.ROOT);
            hit = exact ? (ts.equals(needle) || ds.equals(needle))
                    : (ts.contains(needle) || ds.contains(needle));
        }
        if (hit) out.add(n);
        int count;
        try { count = n.getChildCount(); } catch (Throwable t) { return; }
        for (int i = 0; i < count; i++) {
            try {
                AccessibilityNodeInfo c = n.getChild(i);
                if (c != null) collectMatches(c, out, needle, byId, exact, depth + 1);
            } catch (Throwable ignored) {}
            if (out.size() >= 5) return;
        }
    }

    private static List<AccessibilityNodeInfo> rootNodes(AutoStartAccessibilityService svc) {
        List<AccessibilityNodeInfo> roots = new ArrayList<>();
        try {
            AccessibilityNodeInfo active = svc.getRootInActiveWindow();
            if (active != null) roots.add(active);
        } catch (Throwable ignored) {}
        if (roots.isEmpty()) {
            try {
                List<AccessibilityWindowInfo> wins = svc.getWindows();
                if (wins != null) {
                    for (AccessibilityWindowInfo w : wins) {
                        if (w == null) continue;
                        try {
                            AccessibilityNodeInfo r = w.getRoot();
                            if (r != null) roots.add(r);
                        } catch (Throwable ignored) {}
                    }
                }
            } catch (Throwable ignored) {}
        }
        return roots;
    }

    private static void appendNodes(AccessibilityNodeInfo n, StringBuilder sb,
                                    int depth, int[] count) {
        if (n == null || count[0] >= 400 || sb.length() > 16000) return;
        count[0]++;
        CharSequence t = null, d = null;
        String id = null;
        Rect r = new Rect();
        boolean clickable = false;
        try {
            t = n.getText();
            d = n.getContentDescription();
            id = n.getViewIdResourceName();
            n.getBoundsInScreen(r);
            clickable = n.isClickable();
        } catch (Throwable ignored) {}
        boolean hasText = (t != null && t.length() > 0) || (d != null && d.length() > 0);
        if (hasText || clickable || id != null) {
            for (int i = 0; i < Math.min(depth, 8); i++) sb.append(' ');
            try {
                CharSequence cls = n.getClassName();
                String cs = cls == null ? "?" : cls.toString();
                int p = cs.lastIndexOf('.');
                if (p >= 0) cs = cs.substring(p + 1);
                sb.append('[').append(cs);
                if (clickable) sb.append(" clickable");
                sb.append("] ");
                if (t != null && t.length() > 0) sb.append("text=\"").append(t).append("\" ");
                if (d != null && d.length() > 0) sb.append("desc=\"").append(d).append("\" ");
                if (id != null) sb.append("id=").append(id).append(' ');
                sb.append("bounds=").append(r.left).append(',').append(r.top)
                        .append(',').append(r.right).append(',').append(r.bottom).append('\n');
            } catch (Throwable ignored) {}
        }
        int cc;
        try { cc = n.getChildCount(); } catch (Throwable t2) { return; }
        for (int i = 0; i < cc; i++) {
            try {
                AccessibilityNodeInfo c = n.getChild(i);
                if (c != null) appendNodes(c, sb, depth + 1, count);
            } catch (Throwable ignored) {}
            if (count[0] >= 400 || sb.length() > 16000) return;
        }
    }

    private static boolean dispatchPath(AccessibilityService svc, Path path, long durationMs) {
        try {
            GestureDescription.StrokeDescription stroke =
                    new GestureDescription.StrokeDescription(path, 0L, durationMs);
            GestureDescription gd = new GestureDescription.Builder()
                    .addStroke(stroke).build();
            return svc.dispatchGesture(gd, null, null);
        } catch (Throwable t) {
            return false;
        }
    }

    private static String onMain(final Callable<String> c) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            try { return c.call(); } catch (Throwable t) { return "ERR " + t; }
        }
        final CountDownLatch latch = new CountDownLatch(1);
        final String[] out = new String[1];
        MAIN.post(new Runnable() {
            @Override public void run() {
                try { out[0] = c.call(); }
                catch (Throwable t) { out[0] = "ERR " + t; }
                finally { latch.countDown(); }
            }
        });
        try {
            if (!latch.await(5, TimeUnit.SECONDS)) return "TIMEOUT";
        } catch (InterruptedException ignored) {}
        return out[0] != null ? out[0] : "EMPTY";
    }
}
