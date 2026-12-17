import android.graphics.Point;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.view.InputChannel;
import android.view.InputEvent;
import android.view.InputEventReceiver;
import android.view.MotionEvent;

import java.lang.reflect.Method;

/**
 * Native uid 1000 Gesture Monitor for long-pressing the bottom navigation handle.
 * Triggers KEYCODE_ASSIST (219) to open the active system assistant (Gemini, etc.)
 * without AccessibilityService.
 */
public class NavAssistDaemon {
    private static final long HOLD_MS = 380L;
    private static final float SLOP_PX = 28f;
    private static final int BOTTOM_ZONE_PX = 100;

    private static Object inputMonitor;
    private static Method pilferMethod;
    private static Handler handler;

    private static boolean tracking = false;
    private static float downX, downY;

    private static String readTarget() {
        try (java.io.FileInputStream fis = new java.io.FileInputStream("/data/bbkcore/theme/.gct_nav.target")) {
            byte[] buf = new byte[256];
            int n = fis.read(buf);
            if (n > 0) return new String(buf, 0, n, "UTF-8").trim();
        } catch (Throwable ignored) {}
        return "system";
    }

    private static final Runnable fireAssist = new Runnable() {
        @Override
        public void run() {
            if (!tracking) return;
            tracking = false;
            try {
                if (pilferMethod != null && inputMonitor != null) {
                    pilferMethod.invoke(inputMonitor);
                }
            } catch (Throwable ignored) {}
            try {
                String target = readTarget();
                if (target.isEmpty() || "system".equals(target)) {
                    Runtime.getRuntime().exec(new String[]{"input", "keyevent", "219"});
                } else {
                    Runtime.getRuntime().exec(new String[]{
                            "am", "start", "-a", "android.intent.action.ASSIST", "-n", target
                    });
                }
            } catch (Throwable t) {
                t.printStackTrace();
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
        // Android 14+: InputManagerGlobal.getInstance().monitorGestureInput(name, displayId)
        try {
            Class<?> img = Class.forName("android.hardware.input.InputManagerGlobal");
            Object inst = img.getMethod("getInstance").invoke(null);
            Method m = img.getMethod("monitorGestureInput", String.class, int.class);
            return m.invoke(inst, "gct-nav-assist", 0);
        } catch (Throwable ignored) {}
        // Fallback: InputManager.getInstance().monitorGestureInput(name, displayId)
        Class<?> im = Class.forName("android.hardware.input.InputManager");
        Object inst = im.getMethod("getInstance").invoke(null);
        Method m = im.getMethod("monitorGestureInput", String.class, int.class);
        return m.invoke(inst, "gct-nav-assist", 0);
    }

    public static void main(String[] args) {
        try {
            // Write PID and escape to /system/uid_1000 cgroup
            int pid = Process.myPid();
            try (java.io.FileOutputStream fos = new java.io.FileOutputStream("/data/bbkcore/theme/.gct_nav.pid")) {
                fos.write(String.valueOf(pid).getBytes());
            } catch (Throwable ignored) {}
            try (java.io.FileOutputStream fos = new java.io.FileOutputStream("/sys/fs/cgroup/system/uid_1000/cgroup.procs")) {
                fos.write(String.valueOf(pid).getBytes());
            } catch (Throwable ignored) {}

            Looper.prepareMainLooper();
            handler = new Handler(Looper.getMainLooper());

            inputMonitor = openMonitor();
            pilferMethod = inputMonitor.getClass().getMethod("pilferPointers");
            InputChannel ch = (InputChannel) inputMonitor.getClass().getMethod("getInputChannel").invoke(inputMonitor);

            new InputEventReceiver(ch, Looper.myLooper()) {
                @Override
                public void onInputEvent(InputEvent event) {
                    boolean handled = false;
                    try {
                        if (event instanceof MotionEvent) {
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
                                    handler.removeCallbacks(fireAssist);
                                    handler.postDelayed(fireAssist, HOLD_MS);
                                    handled = true;
                                }
                            } else if (action == MotionEvent.ACTION_MOVE && tracking) {
                                float dx = ev.getRawX() - downX;
                                float dy = ev.getRawY() - downY;
                                if (dx * dx + dy * dy > SLOP_PX * SLOP_PX) {
                                    tracking = false;
                                    handler.removeCallbacks(fireAssist);
                                }
                            } else if (action == MotionEvent.ACTION_UP
                                    || action == MotionEvent.ACTION_CANCEL
                                    || action == MotionEvent.ACTION_POINTER_DOWN) {
                                if (tracking) {
                                    tracking = false;
                                    handler.removeCallbacks(fireAssist);
                                }
                            }
                        }
                    } finally {
                        finishInputEvent(event, handled);
                    }
                }
            };

            System.out.println("GCT_NAV_READY pid=" + pid);
            Looper.loop();
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }
}
