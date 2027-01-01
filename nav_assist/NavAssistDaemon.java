import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Point;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.Process;
import android.os.SystemClock;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructPollfd;
import android.view.InputChannel;
import android.view.InputEvent;
import android.view.InputEventReceiver;
import android.view.MotionEvent;

import java.io.File;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Unified lightweight uid 1000 system daemon running from tiny nav_assist.dex.
 * Hosts both:
 *   - Nav bar long-press gesture monitor (enabled by .gct_nav.on)
 *   - APK installer task-stack interceptor (enabled by .gct_apk.on)
 *
 * Keeps a single ART VM for both features to halve PSS/thread overhead.
 * Exits cleanly when neither flag file exists.
 */
public class NavAssistDaemon {
    // Nav bar monitor constants
    private static final long HOLD_MS = 380L;
    private static final float SLOP_PX_FALLBACK = 28f;
    private static final int BOTTOM_ZONE_PX_FALLBACK = 100;
    private static final String MONITOR_NAME = "gct-nav-assist";
    private static final String NAV_FLAG = "/data/bbkcore/theme/.gct_nav.on";
    private static final String NAV_PID = "/data/bbkcore/theme/.gct_nav.pid";
    private static final String UNFREEZE_UIDS = "/data/bbkcore/theme/.gct_unfreeze.uids";
    private static final String TARGET_FILE = "/data/bbkcore/theme/.gct_nav.target";
    private static final String LOCK_FILE = "/data/bbkcore/theme/.gct_nav.lock";

    // APK interceptor constants
    private static final String APK_FLAG = "/data/bbkcore/theme/.gct_apk.on";
    private static final String APK_PID = "/data/bbkcore/theme/.gct_apk.pid";
    private static final String INBOX_DIR = "/storage/emulated/0/Android/data/com.poc.gctune/files/apk_inbox";
    private static final String STOCK_PKG = "com.android.packageinstaller";
    private static final String TARGET_PKG = "com.poc.gctune";
    private static final String TARGET_ACT = "com.poc.gctune.ApkInstallerActivity";

    // Timings (tuned for minimal idle CPU)
    private static final long POLL_MS = 5000L;
    private static final long HEALTH_MS = 900000L; // 15 min, only while screen is on
    private static final long BEAT_MS = 30000L;
    private static final long HANG_MS = 120000L;

    private static final Object stateLock = new Object();

    // Strong refs for native InputEventReceiver
    private static Object inputMonitor;
    private static Method pilferMethod;
    private static InputChannel inputChannel;
    private static InputEventReceiver inputReceiver;
    private static volatile boolean navActive = false;

    // Voice interaction binder cache
    private static Object voiceSvc;
    private static Method voiceShowMethod;

    // PowerManager binder cache (for skipping health checks when screen is off)
    private static Object powerSvc;
    private static Method isInteractiveMethod;

    // APK interceptor state
    private static Object atm;
    private static Method getTasksMethod;
    private static Method removeTaskMethod;
    private static Method regTaskListenerMethod;
    private static Method unregTaskListenerMethod;
    private static Object taskListenerProxy;
    private static Binder taskListenerBinder;
    private static volatile boolean apkActive = false;
    private static int lastTaskId = -1;
    private static String lastUri = "";
    private static long lastHandleMs = 0L;

    // Shared daemon state
    private static FileChannel lockChannel;
    private static FileLock daemonLock;
    private static volatile Handler mainHandler;
    private static volatile long lastBeat;
    private static volatile boolean tracking = false;
    private static float downX, downY;
    private static long lastFireAt = 0L;
    private static Point cachedDisplaySize;
    private static int cachedDensityDpi = 0;

    private static void log(String msg) {
        try {
            System.out.println(System.currentTimeMillis() + " " + msg);
            System.out.flush();
        } catch (Throwable ignored) {}
    }

    private static String readTarget() {
        try (FileInputStream fis = new FileInputStream(TARGET_FILE)) {
            byte[] buf = new byte[256];
            int n = fis.read(buf);
            if (n > 0) return new String(buf, 0, n, "UTF-8").trim();
        } catch (Throwable ignored) {}
        return "system";
    }

    private static void execDetached(final String[] argv, final String label) {
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                java.lang.Process p = null;
                try {
                    ProcessBuilder pb = new ProcessBuilder(argv);
                    pb.redirectErrorStream(true);
                    p = pb.start();
                    StringBuilder out = new StringBuilder();
                    try (java.io.BufferedReader br = new java.io.BufferedReader(
                            new java.io.InputStreamReader(p.getInputStream(), "UTF-8"))) {
                        String line;
                        while ((line = br.readLine()) != null && out.length() < 400) {
                            if (out.length() > 0) out.append(" | ");
                            out.append(line.trim());
                        }
                    } catch (Throwable ignored) {}
                    boolean finished = p.waitFor(5, TimeUnit.SECONDS);
                    int rc = finished ? p.exitValue() : -1;
                    String msg = out.toString();
                    if (rc != 0 || msg.contains("Error") || msg.contains("Exception") || msg.contains("Permission Denial")) {
                        log("FIRE_FAIL " + label + " rc=" + rc + " " + msg);
                    } else {
                        log("FIRE " + label + " rc=" + rc + (msg.isEmpty() ? "" : " " + msg));
                    }
                } catch (Throwable e) {
                    log("FIRE_ERR " + e);
                } finally {
                    closeProc(p);
                }
            }
        }, "gct-fire");
        t.setDaemon(true);
        t.start();
    }

    private static void closeProc(java.lang.Process p) {
        if (p == null) return;
        try { p.getInputStream().close(); } catch (Throwable ignored) {}
        try { p.getErrorStream().close(); } catch (Throwable ignored) {}
        try { p.getOutputStream().close(); } catch (Throwable ignored) {}
    }

    private static Object getServiceInterface(String name, String stubClassName) {
        try {
            Class<?> sm = Class.forName("android.os.ServiceManager");
            IBinder b = (IBinder) sm.getMethod("getService", String.class).invoke(null, name);
            if (b == null) return null;
            Class<?> stub = Class.forName(stubClassName);
            return stub.getMethod("asInterface", IBinder.class).invoke(null, b);
        } catch (Throwable t) {
            return null;
        }
    }

    private static boolean isScreenInteractive() {
        try {
            if (powerSvc == null || isInteractiveMethod == null) {
                powerSvc = getServiceInterface("power", "android.os.IPowerManager$Stub");
                if (powerSvc == null) return true;
                isInteractiveMethod = powerSvc.getClass().getMethod("isInteractive");
            }
            Object r = isInteractiveMethod.invoke(powerSvc);
            return !(r instanceof Boolean) || (Boolean) r;
        } catch (Throwable t) {
            return true;
        }
    }

    private static void rebindAssistantRole() {
        java.lang.Process p = null;
        try {
            String gsaVis = "com.google.android.googlequicksearchbox/com.google.android.voiceinteraction.GsaVoiceInteractionService";
            String cmd = "h=$(cmd role get-role-holders --user 0 android.app.role.ASSISTANT 2>/dev/null | head -n1 | tr -d ' \\r\\n'); "
                    + "[ -z \"$h\" ] && h=com.google.android.googlequicksearchbox; "
                    + "cmd role remove-role-holder --user 0 android.app.role.ASSISTANT \"$h\" >/dev/null 2>&1; "
                    + "sleep 0.3; "
                    + "cmd role add-role-holder --user 0 android.app.role.ASSISTANT \"$h\" >/dev/null 2>&1; "
                    + "if [ \"$h\" = \"com.google.android.googlequicksearchbox\" ]; then "
                    + "app_process -Xms1m -Xmx16m -Xusejit:false -Djava.class.path=/data/bbkcore/theme/nav_assist.dex / SettingsHelper put secure assistant '" + gsaVis + "' >/dev/null 2>&1 || settings put secure assistant '" + gsaVis + "' >/dev/null 2>&1; "
                    + "app_process -Xms1m -Xmx16m -Xusejit:false -Djava.class.path=/data/bbkcore/theme/nav_assist.dex / SettingsHelper put secure voice_interaction_service '" + gsaVis + "' >/dev/null 2>&1 || settings put secure voice_interaction_service '" + gsaVis + "' >/dev/null 2>&1; "
                    + "fi; "
                    + "sleep 0.4; echo REBIND=$h";
            p = Runtime.getRuntime().exec(new String[]{"sh", "-c", cmd});
            p.waitFor(6, TimeUnit.SECONDS);
            log("VIS_REBIND done");
        } catch (Throwable t) {
            log("VIS_REBIND_ERR " + t);
        } finally {
            closeProc(p);
        }
    }

    // --------------------------------------------------------- nav bar assist
    private static boolean triggerVoiceSession(boolean gemini) {
        try {
            if (voiceSvc == null || voiceShowMethod == null) {
                voiceSvc = getServiceInterface("voiceinteraction",
                        "com.android.internal.app.IVoiceInteractionManagerService$Stub");
                if (voiceSvc == null) return false;
                Class<?> iface = Class.forName("com.android.internal.app.IVoiceInteractionManagerService");
                for (Method m : iface.getMethods()) {
                    if ("showSessionFromSession".equals(m.getName())) {
                        voiceShowMethod = m;
                        break;
                    }
                }
            }
            if (voiceSvc == null || voiceShowMethod == null) return false;
            Bundle b = new Bundle();
            b.putLong("invocation_time_ms", SystemClock.elapsedRealtime());
            int flags;
            String tag;
            if (gemini) {
                b.putInt("invocation_type", 6);
                flags = 3;
                tag = "voice_gemini";
            } else {
                b.putInt("omni.entry_point", 1);
                b.putBoolean("micts_trigger", true);
                flags = 7;
                tag = "voice_cts";
            }
            Object res;
            if (voiceShowMethod.getParameterCount() == 4) {
                res = voiceShowMethod.invoke(voiceSvc, null, b, flags, null);
                if (!Boolean.TRUE.equals(res)) {
                    res = voiceShowMethod.invoke(voiceSvc, null, b, flags, "android");
                }
            } else {
                res = voiceShowMethod.invoke(voiceSvc, null, b, flags);
            }
            if (Boolean.TRUE.equals(res)) {
                log("FIRE " + tag);
                return true;
            }
        } catch (Throwable t) {
            log((gemini ? "VOICE_GEMINI_ERR " : "VOICE_CTS_ERR ") + t);
            voiceSvc = null;
            voiceShowMethod = null;
        }
        return false;
    }

    private static final Runnable fireAssist = new Runnable() {
        @Override
        public void run() {
            try {
                if (!tracking) return;
                tracking = false;
                long now = SystemClock.uptimeMillis();
                if (now - lastFireAt < 250L) return;
                lastFireAt = now;
                try {
                    if (pilferMethod != null && inputMonitor != null) {
                        pilferMethod.invoke(inputMonitor);
                    }
                } catch (Throwable ignored) {}
                String target = readTarget();
                if ("none".equals(target)) {
                    return;
                } else if ("gemini".equals(target)) {
                    if (!triggerVoiceSession(true)) {
                        rebindAssistantRole();
                        if (!triggerVoiceSession(true)) {
                            execDetached(new String[]{"input", "keyevent", "219"}, "gemini_fallback");
                        }
                    }
                } else if (target == null || target.isEmpty() || "system".equals(target) || "cts".equals(target)) {
                    if (!triggerVoiceSession(false)) {
                        rebindAssistantRole();
                        if (!triggerVoiceSession(false)) {
                            execDetached(new String[]{"input", "keyevent", "219"}, "cts_fallback");
                        }
                    }
                } else if (target.startsWith("app:")) {
                    String comp = target.substring(4).trim();
                    if (!comp.isEmpty()) {
                        execDetached(new String[]{
                                "am", "start", "--user", "0", "-n", comp
                        }, "app:" + comp);
                    }
                } else if (target.startsWith("intent:")) {
                    String raw = target.substring(7).trim();
                    if (raw.startsWith("am start ")) {
                        raw = raw.substring(9).trim();
                    }
                    java.util.List<String> argv = new java.util.ArrayList<String>();
                    argv.add("am");
                    argv.add("start");
                    java.util.List<String> tokens = new java.util.ArrayList<String>();
                    appendShellTokens(raw, tokens);
                    if (!tokens.contains("--user")) {
                        argv.add("--user");
                        argv.add("0");
                    }
                    argv.addAll(tokens);
                    if (!tokens.isEmpty()) {
                        execDetached(argv.toArray(new String[0]), "custom_intent");
                    }
                } else {
                    execDetached(new String[]{
                            "am", "start", "--user", "0", "-a", "android.intent.action.ASSIST", "-n", target
                    }, target);
                }
            } catch (Throwable t) {
                log("FIRE_ERR " + t);
            }
        }
    };

    private static void appendShellTokens(String raw, java.util.List<String> out) {
        StringBuilder cur = new StringBuilder();
        boolean inSingle = false;
        boolean inDouble = false;
        boolean esc = false;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (esc) {
                cur.append(c);
                esc = false;
            } else if (c == '\\' && !inSingle) {
                esc = true;
            } else if (c == '\'' && !inDouble) {
                inSingle = !inSingle;
            } else if (c == '"' && !inSingle) {
                inDouble = !inDouble;
            } else if (Character.isWhitespace(c) && !inSingle && !inDouble) {
                if (cur.length() > 0) {
                    out.add(cur.toString());
                    cur.setLength(0);
                }
            } else {
                cur.append(c);
            }
        }
        if (cur.length() > 0) out.add(cur.toString());
    }

    private static Point getDisplaySize() {
        Point p = cachedDisplaySize;
        if (p != null) return p;
        try {
            Class<?> dmg = Class.forName("android.hardware.display.DisplayManagerGlobal");
            Object inst = dmg.getMethod("getInstance").invoke(null);
            Object info = dmg.getMethod("getDisplayInfo", int.class).invoke(inst, 0);
            if (info != null) {
                int w = info.getClass().getField("logicalWidth").getInt(info);
                int h = info.getClass().getField("logicalHeight").getInt(info);
                try {
                    cachedDensityDpi = info.getClass().getField("logicalDensityDpi").getInt(info);
                } catch (Throwable ignored) {}
                if (w > 0 && h > 0) {
                    cachedDisplaySize = new Point(w, h);
                    return cachedDisplaySize;
                }
            }
        } catch (Throwable ignored) {}
        try {
            java.lang.Process proc = Runtime.getRuntime().exec(new String[]{"wm", "size"});
            byte[] buf = new byte[256];
            int n = proc.getInputStream().read(buf);
            proc.waitFor(2, TimeUnit.SECONDS);
            closeProc(proc);
            if (n > 0) {
                String out = new String(buf, 0, n, "UTF-8");
                int colon = out.lastIndexOf(':');
                if (colon >= 0) {
                    String dim = out.substring(colon + 1).trim();
                    String[] parts = dim.split("x");
                    if (parts.length == 2) {
                        int w = Integer.parseInt(parts[0].trim());
                        int h = Integer.parseInt(parts[1].trim());
                        if (w > 0 && h > 0) {
                            cachedDisplaySize = new Point(w, h);
                            return cachedDisplaySize;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
        return new Point(1080, 2400);
    }

    private static int getBottomZonePx(int displayH) {
        return Math.max(48, Math.round(displayH * 0.042f));
    }

    private static float getSlopPx() {
        int dpi = cachedDensityDpi;
        if (dpi > 0) return Math.max(12f, 10f * (dpi / 160f));
        return SLOP_PX_FALLBACK;
    }

    private static Object openMonitor() throws Exception {
        Throwable last = null;
        try {
            Class<?> img = Class.forName("android.hardware.input.InputManagerGlobal");
            Object inst = img.getMethod("getInstance").invoke(null);
            Method m = img.getMethod("monitorGestureInput", String.class, int.class);
            Object im = m.invoke(inst, MONITOR_NAME, 0);
            if (im != null) return im;
        } catch (Throwable t) {
            last = t;
        }
        try {
            Class<?> im = Class.forName("android.hardware.input.InputManager");
            Object inst = im.getMethod("getInstance").invoke(null);
            Method m = im.getMethod("monitorGestureInput", String.class, int.class);
            Object imon = m.invoke(inst, MONITOR_NAME, 0);
            if (imon != null) return imon;
        } catch (Throwable t) {
            last = t;
        }
        throw new IllegalStateException("monitorGestureInput failed", last);
    }

    private static boolean handleMotion(InputEvent event) {
        if (!(event instanceof MotionEvent)) return false;
        MotionEvent ev = (MotionEvent) event;
        int action = ev.getActionMasked();
        Handler h = mainHandler;
        if (action == MotionEvent.ACTION_DOWN) {
            Point sz = getDisplaySize();
            float x = ev.getRawX();
            float y = ev.getRawY();
            boolean inBottom = y >= (sz.y - getBottomZonePx(sz.y));
            boolean inCenter = x >= (sz.x * 0.22f) && x <= (sz.x * 0.78f);
            if (inBottom && inCenter) {
                tracking = true;
                downX = x;
                downY = y;
                if (h != null) {
                    h.removeCallbacks(fireAssist);
                    h.postDelayed(fireAssist, HOLD_MS);
                }
                return true;
            }
            if (tracking) {
                tracking = false;
                if (h != null) h.removeCallbacks(fireAssist);
            }
        } else if (action == MotionEvent.ACTION_MOVE && tracking) {
            float dx = ev.getRawX() - downX;
            float dy = ev.getRawY() - downY;
            float slop = getSlopPx();
            if (dx * dx + dy * dy > slop * slop) {
                tracking = false;
                if (h != null) h.removeCallbacks(fireAssist);
            }
        } else if (action == MotionEvent.ACTION_UP
                || action == MotionEvent.ACTION_CANCEL
                || action == MotionEvent.ACTION_POINTER_DOWN) {
            if (tracking) {
                tracking = false;
                if (h != null) h.removeCallbacks(fireAssist);
            }
        }
        return false;
    }

    private static void disposeMonitor() {
        Handler h = mainHandler;
        if (h != null) {
            try { h.removeCallbacks(fireAssist); } catch (Throwable ignored) {}
        }
        tracking = false;
        try { if (inputReceiver != null) inputReceiver.dispose(); } catch (Throwable ignored) {}
        inputReceiver = null;
        try {
            if (inputChannel != null) {
                inputChannel.getClass().getMethod("dispose").invoke(inputChannel);
            }
        } catch (Throwable ignored) {}
        inputChannel = null;
        inputMonitor = null;
        pilferMethod = null;
        navActive = false;
    }

    private static boolean setupMonitor() {
        synchronized (stateLock) {
            disposeMonitor();
            try {
                Object monitor = openMonitor();
                Method pilfer = monitor.getClass().getMethod("pilferPointers");
                Object chObj = monitor.getClass().getMethod("getInputChannel").invoke(monitor);
                if (!(chObj instanceof InputChannel)) {
                    throw new IllegalStateException("bad InputChannel: " + chObj);
                }
                InputChannel ch = (InputChannel) chObj;
                InputEventReceiver recv = new InputEventReceiver(ch, Looper.getMainLooper()) {
                    @Override
                    public void onInputEvent(InputEvent event) {
                        boolean handled = false;
                        try {
                            handled = handleMotion(event);
                        } catch (Throwable t) {
                            log("EVENT_ERR " + t);
                        } finally {
                            try { finishInputEvent(event, handled); } catch (Throwable ignored) {}
                        }
                    }
                };
                inputMonitor = monitor;
                pilferMethod = pilfer;
                inputChannel = ch;
                inputReceiver = recv;
                navActive = true;
                log("MONITOR_UP pid=" + Process.myPid() + " name=" + MONITOR_NAME);
                return true;
            } catch (Throwable t) {
                log("MONITOR_ERR " + t);
                disposeMonitor();
                return false;
            }
        }
    }

    private static boolean monitorAlive(int pid) {
        java.lang.Process p = null;
        try {
            String cmd = "dumpsys input 2>/dev/null | grep 'ownerPid=" + pid
                    + ",' | grep -q '" + MONITOR_NAME + "'";
            p = Runtime.getRuntime().exec(new String[]{"sh", "-c", cmd});
            boolean finished = p.waitFor(4, TimeUnit.SECONDS);
            if (!finished) {
                try { p.destroyForcibly(); } catch (Throwable ignored) {}
                return true;
            }
            return p.exitValue() == 0;
        } catch (Throwable t) {
            return true;
        } finally {
            closeProc(p);
        }
    }

    // -------------------------------------------------------- apk interceptor
    private static boolean setupApkIntercept() {
        synchronized (stateLock) {
            if (apkActive) return true;
            try {
                if (atm == null) {
                    atm = getServiceInterface("activity_task", "android.app.IActivityTaskManager$Stub");
                    if (atm == null) {
                        log("APK_NO_ATM");
                        return false;
                    }
                    for (Method m : atm.getClass().getMethods()) {
                        String n = m.getName();
                        int pc = m.getParameterTypes().length;
                        if ("getTasks".equals(n) && pc >= 1) {
                            if (getTasksMethod == null || pc < getTasksMethod.getParameterTypes().length) {
                                getTasksMethod = m;
                            }
                        } else if ("removeTask".equals(n) && pc == 1) {
                            removeTaskMethod = m;
                        } else if ("registerTaskStackListener".equals(n) && pc == 1) {
                            regTaskListenerMethod = m;
                        } else if ("unregisterTaskStackListener".equals(n) && pc == 1) {
                            unregTaskListenerMethod = m;
                        }
                    }
                }
                if (regTaskListenerMethod == null) {
                    log("APK_NO_REG_METHOD");
                    return false;
                }
                if (taskListenerProxy == null) {
                    Class<?> listenerCls = Class.forName("android.app.ITaskStackListener");
                    Class<?> stubCls = Class.forName("android.app.ITaskStackListener$Stub");
                    final String descriptor = listenerCls.getName();
                    taskListenerBinder = new Binder() {
                        @Override
                        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
                            if (code == INTERFACE_TRANSACTION) {
                                if (reply != null) reply.writeString(descriptor);
                                return true;
                            }
                            if (apkActive) checkTopTask();
                            if (reply != null) reply.writeNoException();
                            return true;
                        }
                    };
                    taskListenerProxy = stubCls.getMethod("asInterface", IBinder.class)
                            .invoke(null, taskListenerBinder);
                }
                regTaskListenerMethod.invoke(atm, taskListenerProxy);
                apkActive = true;
                log("APK_INTERCEPT_READY pid=" + Process.myPid());
                return true;
            } catch (Throwable t) {
                log("APK_ERR " + t);
                apkActive = false;
                return false;
            }
        }
    }

    private static void disposeApkIntercept() {
        synchronized (stateLock) {
            if (!apkActive) return;
            apkActive = false;
            try {
                if (unregTaskListenerMethod != null && atm != null && taskListenerProxy != null) {
                    unregTaskListenerMethod.invoke(atm, taskListenerProxy);
                }
            } catch (Throwable ignored) {}
            log("APK_INTERCEPT_OFF");
        }
    }

    private static synchronized void checkTopTask() {
        try {
            if (getTasksMethod == null || !apkActive) return;
            if (!new File(APK_FLAG).exists()) {
                disposeApkIntercept();
                return;
            }
            List<ActivityManager.RunningTaskInfo> tasks = invokeGetTasks(6);
            if (tasks == null || tasks.isEmpty()) return;

            Uri matchedData = null;
            String matchedType = null;
            String matchedUriStr = null;
            boolean removedAny = false;

            for (ActivityManager.RunningTaskInfo ti : tasks) {
                if (ti == null || ti.baseIntent == null) continue;
                if (!isStockInstaller(ti.baseActivity) && !isStockInstaller(ti.topActivity)) continue;

                Intent src = ti.baseIntent;
                String action = src.getAction();
                Uri data = src.getData();
                if (data == null) continue;
                if (!Intent.ACTION_VIEW.equals(action) && !Intent.ACTION_INSTALL_PACKAGE.equals(action)) {
                    continue;
                }
                String scheme = data.getScheme();
                if (!"content".equals(scheme) && !"file".equals(scheme)) continue;

                String type = src.getType();
                String uriStr = data.toString();
                String lower = uriStr.toLowerCase();
                boolean looksApk = (type != null && (type.contains("package-archive") || type.contains("apk.1")))
                        || lower.endsWith(".apk") || lower.endsWith(".apks")
                        || lower.endsWith(".xapk") || lower.endsWith(".apkm")
                        || lower.contains(".apk?");
                if (!looksApk) continue;

                try {
                    if (removeTaskMethod != null) removeTaskMethod.invoke(atm, ti.taskId);
                } catch (Throwable ignored) {}
                removedAny = true;

                long now = System.currentTimeMillis();
                if (ti.taskId == lastTaskId && (now - lastHandleMs) < 3000L) continue;
                if (uriStr.equals(lastUri) && (now - lastHandleMs) < 3000L) continue;
                if (matchedData == null) {
                    lastTaskId = ti.taskId;
                    lastUri = uriStr;
                    lastHandleMs = now;
                    matchedData = data;
                    matchedType = type;
                    matchedUriStr = uriStr;
                }
            }

            if (!removedAny) return;
            killStockInstallerUi(true);
            if (matchedData == null) return;

            String origName = extractFileName(matchedData);
            String ext = detectExt(origName);
            String stagedPath = stageIncomingUri(matchedData, ext);

            if (stagedPath != null) {
                launchOverlay("file://" + stagedPath,
                        matchedType != null ? matchedType : "application/vnd.android.package-archive",
                        origName);
            } else {
                grantUriRead(matchedData);
                launchOverlay(matchedUriStr,
                        matchedType != null ? matchedType : "application/vnd.android.package-archive",
                        origName);
            }
            killStockInstallerUi(false);
        } catch (Throwable ignored) {}
    }

    private static boolean isStockInstaller(ComponentName cn) {
        if (cn == null || !STOCK_PKG.equals(cn.getPackageName())) return false;
        String cls = cn.getClassName();
        return cls.endsWith("InstallStart")
                || cls.endsWith("InstallStaging")
                || cls.endsWith("PackageInstallerActivity");
    }

    private static void killStockInstallerUi(boolean sync) {
        try {
            java.lang.Process p = Runtime.getRuntime().exec(new String[]{
                    "sh", "-c", "am force-stop " + STOCK_PKG + " >/dev/null 2>&1"
            });
            if (sync) {
                p.waitFor(1500L, TimeUnit.MILLISECONDS);
                closeProc(p);
            }
        } catch (Throwable ignored) {}
    }

    private static void cleanupOldIncoming(File dir, String keepName) {
        try {
            File[] files = dir.listFiles();
            if (files == null) return;
            for (File f : files) {
                String n = f.getName();
                if (!n.startsWith("incoming")) continue;
                if (n.equals(keepName)) continue;
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        } catch (Throwable ignored) {}
    }

    private static String resolveContentFilePath(Uri data) {
        java.lang.Process p = null;
        try {
            String cmd = "content query --user 0 --uri " + singleQuote(data.toString())
                    + " --projection _data 2>/dev/null";
            p = Runtime.getRuntime().exec(new String[]{"sh", "-c", cmd});
            byte[] buf = new byte[1024];
            int n = p.getInputStream().read(buf);
            p.waitFor(3, TimeUnit.SECONDS);
            if (n > 0) {
                String out = new String(buf, 0, n, "UTF-8");
                int idx = out.indexOf("_data=");
                if (idx >= 0) {
                    String path = out.substring(idx + 6).trim();
                    int nl = path.indexOf('\n');
                    if (nl >= 0) path = path.substring(0, nl).trim();
                    int cr = path.indexOf('\r');
                    if (cr >= 0) path = path.substring(0, cr).trim();
                    if (path.startsWith("/") && new File(path).isFile()) {
                        return path;
                    }
                }
            }
        } catch (Throwable t) {
            log("RESOLVE_PATH_ERR " + t);
        } finally {
            closeProc(p);
        }
        return null;
    }

    private static boolean copyJavaFile(String srcPath, String tmpPath, String dstPath) {
        try {
            try (FileInputStream fis = new FileInputStream(srcPath);
                 FileOutputStream fos = new FileOutputStream(tmpPath)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = fis.read(buf)) != -1) fos.write(buf, 0, n);
                fos.flush();
            }
            File tf = new File(tmpPath);
            File df = new File(dstPath);
            if (!tf.isFile() || tf.length() <= 100 || !tf.renameTo(df)) {
                //noinspection ResultOfMethodCallIgnored
                tf.delete();
                return false;
            }
            //noinspection ResultOfMethodCallIgnored
            df.setReadable(true, false);
            //noinspection ResultOfMethodCallIgnored
            df.setWritable(true, false);
            return true;
        } catch (Throwable t) {
            log("COPY_FILE_ERR " + t);
            //noinspection ResultOfMethodCallIgnored
            new File(tmpPath).delete();
            return false;
        }
    }

    private static String stageIncomingUri(Uri data, String ext) {
        try {
            File dir = new File(INBOX_DIR);
            if (!dir.exists()) {
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
            }
            //noinspection ResultOfMethodCallIgnored
            dir.setReadable(true, false);
            //noinspection ResultOfMethodCallIgnored
            dir.setWritable(true, false);
            //noinspection ResultOfMethodCallIgnored
            dir.setExecutable(true, false);

            String finalName = "incoming_" + System.currentTimeMillis() + ext;
            String dst = INBOX_DIR + "/" + finalName;
            String tmp = dst + ".part";
            String scheme = data.getScheme();
            if ("file".equals(scheme) && data.getPath() != null) {
                if (copyJavaFile(data.getPath(), tmp, dst)) {
                    cleanupOldIncoming(dir, finalName);
                    return dst;
                }
                return null;
            }
            // Fast path: resolve real filesystem path from MediaStore/content URI and copy directly
            String resolved = resolveContentFilePath(data);
            if (resolved != null) {
                if (copyJavaFile(resolved, tmp, dst)) {
                    cleanupOldIncoming(dir, finalName);
                    log("STAGE_RESOLVED " + resolved);
                    return dst;
                }
            }
            String qTmp = singleQuote(tmp);
            String qDst = singleQuote(dst);
            String qDir = singleQuote(INBOX_DIR);
            String copyCmd = "mkdir -p " + qDir
                    + " && chmod 777 " + qDir
                    + " && rm -f " + qTmp
                    + " && content read --user 0 --uri " + singleQuote(data.toString())
                    + " > " + qTmp
                    + " && test -s " + qTmp
                    + " && mv -f " + qTmp + " " + qDst
                    + " && chmod 666 " + qDst;
            java.lang.Process p = Runtime.getRuntime().exec(new String[]{"sh", "-c", copyCmd});
            int rc = p.waitFor();
            closeProc(p);
            if (rc != 0) {
                log("STAGE_READ_FAIL rc=" + rc + " uri=" + data);
                //noinspection ResultOfMethodCallIgnored
                new File(tmp).delete();
                return null;
            }
            File f = new File(dst);
            if (f.isFile() && f.length() > 100) {
                cleanupOldIncoming(dir, finalName);
                return dst;
            }
        } catch (Throwable t) {
            log("STAGE_ERR " + t);
        }
        return null;
    }

    private static void grantUriRead(Uri uri) {
        if (uri == null || !"content".equals(uri.getScheme())) return;
        try {
            java.lang.Process p = Runtime.getRuntime().exec(new String[]{
                    "sh", "-c",
                    "cmd activity grant-uri-permission " + TARGET_PKG + " " + singleQuote(uri.toString()) + " read >/dev/null 2>&1 || true"
            });
            p.waitFor();
            closeProc(p);
        } catch (Throwable ignored) {}
    }

    private static void launchOverlay(String uriStr, String type, String origName) {
        try {
            String cmd = "am start -n " + TARGET_PKG + "/" + TARGET_ACT
                    + " -a android.intent.action.VIEW"
                    + " -d " + singleQuote(uriStr)
                    + " -t " + singleQuote(type)
                    + " --es orig_name " + singleQuote(origName)
                    + " --ez overlay_mode true"
                    + " -f 0x14000001 >/dev/null 2>&1";
            Runtime.getRuntime().exec(new String[]{"sh", "-c", cmd});
        } catch (Throwable ignored) {}
    }

    private static String extractFileName(Uri uri) {
        String last = uri.getLastPathSegment();
        if (last != null && !last.isEmpty()) {
            int slash = last.lastIndexOf('/');
            return slash >= 0 ? last.substring(slash + 1) : last;
        }
        return "package.apk";
    }

    private static String detectExt(String name) {
        String lower = name.toLowerCase();
        if (lower.endsWith(".xapk")) return ".xapk";
        if (lower.endsWith(".apks")) return ".apks";
        if (lower.endsWith(".apkm")) return ".apkm";
        return ".apk";
    }

    private static String singleQuote(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }

    @SuppressWarnings("unchecked")
    private static List<ActivityManager.RunningTaskInfo> invokeGetTasks(int max) throws Exception {
        Class<?>[] pt = getTasksMethod.getParameterTypes();
        Object[] args = new Object[pt.length];
        args[0] = max;
        for (int i = 1; i < pt.length; i++) {
            if (pt[i] == boolean.class) args[i] = false;
            else if (pt[i] == int.class) args[i] = 0;
        }
        return (List<ActivityManager.RunningTaskInfo>) getTasksMethod.invoke(atm, args);
    }

    // ------------------------------------------------------------- supervisor
    private static final Runnable beat = new Runnable() {
        @Override
        public void run() {
            lastBeat = SystemClock.uptimeMillis();
            Handler h = mainHandler;
            if (h != null) h.postDelayed(this, BEAT_MS);
        }
    };

    private static void syncPidFile(String path, boolean want, int pid) {
        File f = new File(path);
        if (want) {
            writePid(path, pid);
        } else if (f.exists()) {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
    }

    private static long lastUnfreezeMtime = -1L;
    private static int[] cachedUnfreezeUids = new int[0];

    private static int[] loadUnfreezeUids() {
        File f = new File(UNFREEZE_UIDS);
        if (!f.isFile()) {
            lastUnfreezeMtime = -1L;
            cachedUnfreezeUids = new int[0];
            return cachedUnfreezeUids;
        }
        long mt = f.lastModified();
        if (mt == lastUnfreezeMtime) return cachedUnfreezeUids;
        java.util.ArrayList<Integer> list = new java.util.ArrayList<>();
        try (java.io.BufferedReader br = new java.io.BufferedReader(
                new java.io.InputStreamReader(new FileInputStream(f), "UTF-8"))) {
            String line;
            while ((line = br.readLine()) != null) {
                String s = line.trim();
                if (s.isEmpty()) continue;
                try {
                    int u = Integer.parseInt(s);
                    if (u > 0) list.add(u);
                } catch (Throwable badLine) {
                    log("UNFREEZE_UID_BAD line=" + s);
                }
            }
        } catch (Throwable t) {
            log("UNFREEZE_UIDS_ERR " + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
        int[] out = new int[list.size()];
        for (int i = 0; i < list.size(); i++) out[i] = list.get(i);
        lastUnfreezeMtime = mt;
        cachedUnfreezeUids = out;
        return out;
    }

    private static final int UNFREEZE_RESCAN_MS = 10_000;
    private static final byte[] ZERO_BYTE = new byte[] { '0' };
    private static final int EV_POLL_MASK = OsConstants.POLLPRI | OsConstants.POLLERR;
    private static final int EV_WAKE_MASK = EV_POLL_MASK | OsConstants.POLLHUP | OsConstants.POLLNVAL;
    private static volatile boolean unfreezeThreadStarted = false;
    private static String lastThawErr = "";

    private static final class CgroupWatch {
        final String dir;
        final int uid;
        final String tag;
        final FileDescriptor evFd;
        final byte[] buf = new byte[128];
        int burstCount;
        long burstWindowStart;

        CgroupWatch(String dir, int uid, String tag, FileDescriptor evFd) {
            this.dir = dir;
            this.uid = uid;
            this.tag = tag;
            this.evFd = evFd;
        }
    }

    private static void closeFdQuietly(FileDescriptor fd) {
        if (fd == null) return;
        try {
            Os.close(fd);
        } catch (Throwable ignored) {}
    }

    private static void logThawErrOnce(String key, Throwable t) {
        if (!key.equals(lastThawErr)) {
            lastThawErr = key;
            log(key + ": " + t.getMessage());
        }
    }

    private static boolean checkAndThaw(CgroupWatch w) {
        try {
            Os.lseek(w.evFd, 0, OsConstants.SEEK_SET);
            int n = Os.read(w.evFd, w.buf, 0, w.buf.length);
            if (n <= 0) return false;
            String text = new String(w.buf, 0, n, StandardCharsets.US_ASCII);
            if (text.contains("frozen 1")) {
                long now = SystemClock.uptimeMillis();
                if (now - w.burstWindowStart > 100L) {
                    w.burstWindowStart = now;
                    w.burstCount = 0;
                }
                w.burstCount++;
                FileDescriptor fz = Os.open(w.dir + "/cgroup.freeze", OsConstants.O_WRONLY, 0);
                try {
                    Os.write(fz, ZERO_BYTE, 0, ZERO_BYTE.length);
                } finally {
                    closeFdQuietly(fz);
                }
                lastThawErr = "";
                log("UNFROZE uid=" + w.uid + " " + w.tag);
                if (w.burstCount > 5) {
                    SystemClock.sleep(50L);
                }
            }
            return true;
        } catch (ErrnoException ex) {
            if (ex.errno != OsConstants.ENOENT && ex.errno != OsConstants.ENODEV && ex.errno != OsConstants.EBADF) {
                logThawErrOnce("UNFREEZE_POLL_ERR uid=" + w.uid + " " + w.tag + " errno=" + ex.errno, ex);
            }
            return false;
        } catch (Throwable t) {
            logThawErrOnce("UNFREEZE_POLL_ERR uid=" + w.uid + " " + w.tag + " " + t.getClass().getSimpleName(), t);
            return false;
        }
    }

    private static void addWatchIfMissing(Map<String, CgroupWatch> watches, HashSet<String> seen,
                                          String dir, int uid, String tag) {
        seen.add(dir);
        if (watches.containsKey(dir)) return;
        File evFile = new File(dir, "cgroup.events");
        if (!evFile.isFile()) return;
        FileDescriptor fd = null;
        try {
            fd = Os.open(evFile.getAbsolutePath(), OsConstants.O_RDONLY, 0);
            CgroupWatch w = new CgroupWatch(dir, uid, tag, fd);
            if (checkAndThaw(w)) {
                watches.put(dir, w);
            } else {
                closeFdQuietly(fd);
            }
        } catch (Throwable t) {
            closeFdQuietly(fd);
            logThawErrOnce("UNFREEZE_OPEN_ERR uid=" + uid + " " + tag + " " + t.getClass().getSimpleName(), t);
        }
    }

    private static void rescanUnfreezeWatches(Map<String, CgroupWatch> watches) {
        int[] uids = loadUnfreezeUids();
        HashSet<String> seen = new HashSet<>();
        for (int u : uids) {
            File uidDir = new File("/sys/fs/cgroup/apps/uid_" + u);
            if (!uidDir.isDirectory()) continue;
            addWatchIfMissing(watches, seen, uidDir.getAbsolutePath(), u, "uid");
            File[] children = uidDir.listFiles();
            if (children == null) continue;
            for (File ch : children) {
                if (ch.isDirectory() && ch.getName().startsWith("pid_")) {
                    addWatchIfMissing(watches, seen, ch.getAbsolutePath(), u, ch.getName());
                }
            }
        }
        ArrayList<String> drop = new ArrayList<>();
        for (String k : watches.keySet()) {
            if (!seen.contains(k)) drop.add(k);
        }
        for (String k : drop) {
            CgroupWatch w = watches.remove(k);
            if (w != null) closeFdQuietly(w.evFd);
        }
    }

    private static void ensureUnfreezeWatcher() {
        if (unfreezeThreadStarted) return;
        unfreezeThreadStarted = true;
        Thread wt = new Thread(new Runnable() {
            @Override
            public void run() {
                Map<String, CgroupWatch> watches = new LinkedHashMap<>();
                long nextScan = 0L;
                log("UNFREEZE_POLLPRI_UP");
                while (true) {
                    long now = SystemClock.uptimeMillis();
                    if (now >= nextScan) {
                        try {
                            rescanUnfreezeWatches(watches);
                        } catch (Throwable t) {
                            logThawErrOnce("UNFREEZE_RESCAN_ERR " + t.getClass().getSimpleName(), t);
                        }
                        nextScan = now + UNFREEZE_RESCAN_MS;
                    }
                    if (watches.isEmpty()) {
                        SystemClock.sleep(UNFREEZE_RESCAN_MS);
                        continue;
                    }
                    List<CgroupWatch> snap = new ArrayList<>(watches.values());
                    StructPollfd[] pfds = new StructPollfd[snap.size()];
                    for (int i = 0; i < snap.size(); i++) {
                        StructPollfd p = new StructPollfd();
                        p.fd = snap.get(i).evFd;
                        p.events = (short) EV_POLL_MASK;
                        pfds[i] = p;
                    }
                    int ready;
                    try {
                        int timeout = (int) Math.max(100L, Math.min(UNFREEZE_RESCAN_MS, nextScan - SystemClock.uptimeMillis()));
                        ready = Os.poll(pfds, timeout);
                    } catch (ErrnoException ex) {
                        if (ex.errno == OsConstants.EINTR) continue;
                        logThawErrOnce("UNFREEZE_OS_POLL_ERR errno=" + ex.errno, ex);
                        SystemClock.sleep(1000L);
                        continue;
                    } catch (Throwable t) {
                        logThawErrOnce("UNFREEZE_OS_POLL_ERR " + t.getClass().getSimpleName(), t);
                        SystemClock.sleep(1000L);
                        continue;
                    }
                    if (ready <= 0) continue;
                    for (int i = 0; i < pfds.length; i++) {
                        if ((pfds[i].revents & EV_WAKE_MASK) == 0) continue;
                        CgroupWatch w = snap.get(i);
                        if (!checkAndThaw(w)) {
                            closeFdQuietly(w.evFd);
                            watches.remove(w.dir);
                        }
                    }
                }
            }
        }, "gct-unfreeze");
        wt.setDaemon(true);
        wt.start();
    }

    private static void startSupervisor(final int pid) {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                long lastHealthAt = SystemClock.uptimeMillis();
                while (true) {
                    try {
                        Thread.sleep(POLL_MS);
                    } catch (Throwable ignored) {}
                    try {
                        boolean wantNav = new File(NAV_FLAG).exists();
                        boolean wantApk = new File(APK_FLAG).exists();
                        boolean wantUnfreeze = loadUnfreezeUids().length > 0;

                        syncPidFile(NAV_PID, wantNav, pid);
                        syncPidFile(APK_PID, wantApk, pid);

                        if (!wantNav && !wantApk && !wantUnfreeze) {
                            log("NO_FLAGS -> exit");
                            disposeApkIntercept();
                            Handler h = mainHandler;
                            if (h != null) h.post(new Runnable() {
                                @Override public void run() { disposeMonitor(); }
                            });
                            Runtime.getRuntime().halt(0);
                            return;
                        }

                        if (wantUnfreeze) {
                            ensureUnfreezeWatcher();
                        }

                        if (wantNav && !navActive) {
                            Handler h = mainHandler;
                            if (h != null) h.post(new Runnable() {
                                @Override public void run() { setupMonitor(); }
                            });
                        } else if (!wantNav && navActive) {
                            Handler h = mainHandler;
                            if (h != null) h.post(new Runnable() {
                                @Override public void run() { disposeMonitor(); }
                            });
                        }

                        if (wantApk && !apkActive) {
                            setupApkIntercept();
                        } else if (!wantApk && apkActive) {
                            disposeApkIntercept();
                        }

                        long now = SystemClock.uptimeMillis();
                        long b = lastBeat;
                        if (b > 0L && now - b > HANG_MS) {
                            log("MAIN_HUNG -> halt");
                            Runtime.getRuntime().halt(0);
                        }

                        if (wantNav && navActive && (now - lastHealthAt) >= HEALTH_MS) {
                            lastHealthAt = now;
                            if (isScreenInteractive() && !monitorAlive(pid)) {
                                log("MONITOR_LOST pid=" + pid);
                                Handler h = mainHandler;
                                if (h != null) h.post(new Runnable() {
                                    @Override public void run() { setupMonitor(); }
                                });
                            }
                        }
                    } catch (Throwable err) {
                        log("SUP_ERR " + err);
                    }
                }
            }
        }, "gct-sup");
        t.setDaemon(true);
        t.start();
    }

    private static boolean acquireLock() {
        try {
            lockChannel = FileChannel.open(Paths.get(LOCK_FILE),
                    StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            daemonLock = lockChannel.tryLock();
            return daemonLock != null;
        } catch (Throwable t) {
            log("LOCK_ERR " + t);
            return true;
        }
    }

    private static void writePid(String path, int pid) {
        try (FileOutputStream fos = new FileOutputStream(path)) {
            fos.write(Integer.toString(pid).getBytes());
        } catch (Throwable ignored) {}
    }

    private static void escapeCgroup(int pid) {
        String[] paths = {
                "/sys/fs/cgroup/system/uid_1000/cgroup.procs",
                "/sys/fs/cgroup/uid_1000/cgroup.procs",
                "/dev/cpuctl/cgroup.procs"
        };
        byte[] data = Integer.toString(pid).getBytes();
        for (String path : paths) {
            try (FileOutputStream fos = new FileOutputStream(path)) {
                fos.write(data);
                return;
            } catch (Throwable ignored) {}
        }
    }

    public static void main(String[] args) {
        int pid = Process.myPid();
        escapeCgroup(pid);
        if (!acquireLock()) {
            log("ALREADY_RUNNING keep pid=" + pid);
            return;
        }

        boolean wantNav = new File(NAV_FLAG).exists();
        boolean wantApk = new File(APK_FLAG).exists();
        boolean wantUnfreeze = loadUnfreezeUids().length > 0;
        if (!wantNav && !wantApk && !wantUnfreeze) {
            log("NO_FLAGS_ON_START exit");
            return;
        }
        if (wantUnfreeze) {
            ensureUnfreezeWatcher();
        }

        syncPidFile(NAV_PID, wantNav, pid);
        syncPidFile(APK_PID, wantApk, pid);

        Looper.prepareMainLooper();
        mainHandler = new Handler(Looper.getMainLooper());
        lastBeat = SystemClock.uptimeMillis();
        mainHandler.postDelayed(beat, BEAT_MS);

        if (wantNav) {
            setupMonitor();
            String bootTarget = readTarget();
            if (bootTarget == null || bootTarget.isEmpty()
                    || "system".equals(bootTarget) || "cts".equals(bootTarget) || "gemini".equals(bootTarget)) {
                new Thread(new Runnable() {
                    @Override public void run() { rebindAssistantRole(); }
                }, "gct-vis-boot").start();
            }
        }
        if (wantApk) {
            setupApkIntercept();
        }

        startSupervisor(pid);
        log("GCT_SYS_READY pid=" + pid + " nav=" + wantNav + " apk=" + wantApk);
        Looper.loop();
    }
}
