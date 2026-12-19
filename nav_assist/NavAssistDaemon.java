import android.graphics.Point;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.view.InputChannel;
import android.view.InputEvent;
import android.view.InputEventReceiver;
import android.view.MotionEvent;

import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.TimeUnit;

/**
 * Native uid 1000 Gesture Monitor for long-pressing the bottom navigation handle.
 * Keeps strong static refs to monitor/channel/receiver so GC cannot silently
 * dispose the native InputEventReceiver while the daemon stays alive.
 */
public class NavAssistDaemon {
    private static final long HOLD_MS = 380L;
    private static final float SLOP_PX = 28f;
    private static final int BOTTOM_ZONE_PX = 100;
    private static final String MONITOR_NAME = "gct-nav-assist";
    private static final String TARGET_FILE = "/data/bbkcore/theme/.gct_nav.target";
    private static final String PID_FILE = "/data/bbkcore/theme/.gct_nav.pid";
    private static final String LOCK_FILE = "/data/bbkcore/theme/.gct_nav.lock";
    private static final long HEALTH_MS = 120000L;
    private static final long BEAT_MS = 10000L;
    private static final long HANG_MS = 60000L;

    private static final Object monitorLock = new Object();

    // Strong references: Android native side holds only a weak ref to InputEventReceiver.
    private static Object inputMonitor;
    private static Method pilferMethod;
    private static InputChannel inputChannel;
    private static InputEventReceiver inputReceiver;
    private static FileChannel lockChannel;
    private static FileLock daemonLock;

    private static volatile Handler handler;
    private static volatile boolean inputThreadAlive;
    private static volatile long lastBeat;

    private static volatile boolean tracking = false;
    private static float downX, downY;
    private static long lastFireAt = 0L;

    private static void log(String msg) {
        try {
            System.out.println(Long.toString(System.currentTimeMillis()) + " " + msg);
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
                    p = Runtime.getRuntime().exec(argv);
                    p.waitFor(5, TimeUnit.SECONDS);
                    log("FIRE " + label);
                } catch (Throwable e) {
                    log("FIRE_ERR " + e);
                } finally {
                    if (p != null) {
                        try { p.getInputStream().close(); } catch (Throwable ignored) {}
                        try { p.getErrorStream().close(); } catch (Throwable ignored) {}
                        try { p.getOutputStream().close(); } catch (Throwable ignored) {}
                    }
                }
            }
        }, "nav-fire");
        t.setDaemon(true);
        t.start();
    }

    private static Object voiceSvc;
    private static Method voiceShowMethod;

    private static boolean triggerVoiceSession(boolean gemini) {
        try {
            if (voiceSvc == null || voiceShowMethod == null) {
                Class<?> sm = Class.forName("android.os.ServiceManager");
                IBinder binder = (IBinder) sm.getMethod("getService", String.class)
                        .invoke(null, "voiceinteraction");
                if (binder == null) return false;
                Class<?> stub = Class.forName("com.android.internal.app.IVoiceInteractionManagerService$Stub");
                voiceSvc = stub.getMethod("asInterface", IBinder.class).invoke(null, binder);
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
            Object res = voiceShowMethod.getParameterCount() == 4
                    ? voiceShowMethod.invoke(voiceSvc, null, b, flags, "hyperOS_home")
                    : voiceShowMethod.invoke(voiceSvc, null, b, flags);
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
                        execDetached(new String[]{"input", "keyevent", "219"}, "gemini_fallback");
                    }
                } else if (target == null || target.isEmpty() || "system".equals(target) || "cts".equals(target)) {
                    if (!triggerVoiceSession(false)) {
                        execDetached(new String[]{"input", "keyevent", "219"}, "cts_fallback");
                    }
                } else {
                    execDetached(new String[]{
                            "am", "start", "-a", "android.intent.action.ASSIST", "-n", target
                    }, target);
                }
            } catch (Throwable t) {
                log("FIRE_ERR " + t);
            }
        }
    };

    private static Point getDisplaySize() {
        try {
            Class<?> dmg = Class.forName("android.hardware.display.DisplayManagerGlobal");
            Object inst = dmg.getMethod("getInstance").invoke(null);
            Object info = dmg.getMethod("getDisplayInfo", int.class).invoke(inst, 0);
            if (info != null) {
                int w = info.getClass().getField("logicalWidth").getInt(info);
                int h = info.getClass().getField("logicalHeight").getInt(info);
                if (w > 0 && h > 0) return new Point(w, h);
            }
        } catch (Throwable ignored) {}
        return new Point(1260, 2800);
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
        if (action == MotionEvent.ACTION_DOWN) {
            Point sz = getDisplaySize();
            float x = ev.getRawX();
            float y = ev.getRawY();
            boolean inBottom = y >= (sz.y - BOTTOM_ZONE_PX);
            boolean inCenter = x >= (sz.x * 0.22f) && x <= (sz.x * 0.78f);
            if (inBottom && inCenter) {
                tracking = true;
                downX = x;
                downY = y;
                Handler h = handler;
                if (h != null) {
                    h.removeCallbacks(fireAssist);
                    h.postDelayed(fireAssist, HOLD_MS);
                }
                return true;
            }
            tracking = false;
            Handler h = handler;
            if (h != null) h.removeCallbacks(fireAssist);
        } else if (action == MotionEvent.ACTION_MOVE && tracking) {
            float dx = ev.getRawX() - downX;
            float dy = ev.getRawY() - downY;
            if (dx * dx + dy * dy > SLOP_PX * SLOP_PX) {
                tracking = false;
                Handler h = handler;
                if (h != null) h.removeCallbacks(fireAssist);
            }
        } else if (action == MotionEvent.ACTION_UP
                || action == MotionEvent.ACTION_CANCEL
                || action == MotionEvent.ACTION_POINTER_DOWN) {
            if (tracking) {
                tracking = false;
                Handler h = handler;
                if (h != null) h.removeCallbacks(fireAssist);
            }
        }
        return false;
    }

    private static void disposeMonitor() {
        try {
            Handler h = handler;
            if (h != null) h.removeCallbacks(fireAssist);
        } catch (Throwable ignored) {}
        tracking = false;
        try {
            if (inputReceiver != null) inputReceiver.dispose();
        } catch (Throwable ignored) {}
        inputReceiver = null;
        try {
            if (inputChannel != null) {
                Method d = inputChannel.getClass().getMethod("dispose");
                d.invoke(inputChannel);
            }
        } catch (Throwable ignored) {}
        inputChannel = null;
        inputMonitor = null;
        pilferMethod = null;
    }

    private static boolean setupMonitor() {
        synchronized (monitorLock) {
            disposeMonitor();
            try {
                Object monitor = openMonitor();
                if (monitor == null) throw new IllegalStateException("monitor is null");
                Method pilfer = monitor.getClass().getMethod("pilferPointers");
                Object chObj = monitor.getClass().getMethod("getInputChannel").invoke(monitor);
                if (!(chObj instanceof InputChannel)) {
                    throw new IllegalStateException("bad InputChannel: " + chObj);
                }
                InputChannel ch = (InputChannel) chObj;
                InputEventReceiver recv = new InputEventReceiver(ch, Looper.myLooper()) {
                    @Override
                    public void onInputEvent(InputEvent event) {
                        boolean handled = false;
                        try {
                            handled = handleMotion(event);
                        } catch (Throwable t) {
                            log("EVENT_ERR " + t);
                        } finally {
                            try {
                                finishInputEvent(event, handled);
                            } catch (Throwable ignored) {}
                        }
                    }
                };
                inputMonitor = monitor;
                pilferMethod = pilfer;
                inputChannel = ch;
                inputReceiver = recv;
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
            if (p != null) {
                try { p.getInputStream().close(); } catch (Throwable ignored) {}
                try { p.getErrorStream().close(); } catch (Throwable ignored) {}
                try { p.getOutputStream().close(); } catch (Throwable ignored) {}
            }
        }
    }

    private static final Runnable beat = new Runnable() {
        @Override
        public void run() {
            lastBeat = SystemClock.uptimeMillis();
            try {
                Handler h = handler;
                if (h != null) h.postDelayed(this, BEAT_MS);
            } catch (Throwable ignored) {}
        }
    };

    private static final Runnable recover = new Runnable() {
        @Override
        public void run() {
            try {
                log("MONITOR_RECOVER pid=" + Process.myPid());
                boolean ok = setupMonitor();
                log(ok ? "MONITOR_RECOVERED" : "MONITOR_RECOVER_FAILED");
            } catch (Throwable t) {
                log("RECOVER_ERR " + t);
            }
        }
    };

    private static void startInputThread() {
        synchronized (monitorLock) {
            if (inputThreadAlive) return;
            inputThreadAlive = true;
            lastBeat = 0L;
            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        Looper.prepare();
                        Looper looper = Looper.myLooper();
                        Handler h = new Handler(looper);
                        handler = h;
                        while (!setupMonitor()) {
                            try { Thread.sleep(1000L); } catch (Throwable ignored) {}
                        }
                        log("GCT_NAV_READY pid=" + Process.myPid());
                        h.post(beat);
                        Looper.loop();
                    } catch (Throwable t) {
                        log("INPUT_LOOP_ERR " + t);
                    } finally {
                        inputThreadAlive = false;
                    }
                }
            }, "nav-input");
            t.setDaemon(false);
            t.start();
        }
    }

    private static void startHealthThread() {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                long lastWarn = 0L;
                while (true) {
                    try {
                        Thread.sleep(HEALTH_MS);
                    } catch (Throwable ignored) {}
                    try {
                        if (!inputThreadAlive) continue;
                        int pid = Process.myPid();
                        if (!monitorAlive(pid)) {
                            Handler h = handler;
                            if (h != null) {
                                long now = SystemClock.uptimeMillis();
                                if (now - lastWarn > 5000L) {
                                    lastWarn = now;
                                    log("MONITOR_LOST pid=" + pid);
                                }
                                h.post(recover);
                            }
                        }
                    } catch (Throwable t) {
                        log("HEALTH_ERR " + t);
                    }
                }
            }
        }, "nav-health");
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

    private static void writePid(int pid) {
        try (FileOutputStream fos = new FileOutputStream(PID_FILE)) {
            fos.write(Integer.toString(pid).getBytes());
        } catch (Throwable ignored) {}
    }

    private static void escapeCgroup(int pid) {
        try (FileOutputStream fos = new FileOutputStream(
                "/sys/fs/cgroup/system/uid_1000/cgroup.procs")) {
            fos.write(Integer.toString(pid).getBytes());
        } catch (Throwable ignored) {}
    }

    public static void main(String[] args) {
        int pid = Process.myPid();
        escapeCgroup(pid);
        if (!acquireLock()) {
            log("ALREADY_RUNNING keep pid=" + pid);
            return;
        }
        writePid(pid);

        startInputThread();
        startHealthThread();

        while (true) {
            try {
                Thread.sleep(5000L);
            } catch (Throwable ignored) {}
            try {
                if (!inputThreadAlive) {
                    log("INPUT_THREAD_DEAD -> restart");
                    startInputThread();
                    continue;
                }
                long b = lastBeat;
                if (b > 0L && SystemClock.uptimeMillis() - b > HANG_MS) {
                    log("INPUT_THREAD_HUNG -> halt");
                    Runtime.getRuntime().halt(0);
                }
            } catch (Throwable t) {
                log("SUPERVISOR_ERR " + t);
            }
        }
    }
}
