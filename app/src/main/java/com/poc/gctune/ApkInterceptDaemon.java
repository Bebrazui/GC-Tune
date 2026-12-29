package com.poc.gctune;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;
import android.os.Binder;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.util.List;

/**
 * Lightweight uid 1000 daemon launched via:
 *   CLASSPATH=<gctune.apk> setsid app_process / com.poc.gctune.ApkInterceptDaemon
 *
 * Keeps com.android.packageinstaller/.InstallStart ENABLED so adb install / pm install
 * never hangs on OriginOS. Watches task stack via IActivityTaskManager; when a user
 * taps an .apk and InstallStart/InstallStaging/PackageInstallerActivity opens:
 *   1. Stages the APK bytes into apk_inbox (readable by GC Tune without URI grant issues).
 *   2. Removes the stock installer task and force-stops com.android.packageinstaller.
 *   3. Opens GC Tune's compact floating ApkInstallerActivity with the staged file:// URI.
 */
public final class ApkInterceptDaemon {

    private static final String PID_FILE = "/data/bbkcore/theme/.gct_apk.pid";
    public static final String FLAG_FILE = "/data/bbkcore/theme/.gct_apk.on";
    private static final String INBOX_DIR = "/storage/emulated/0/Android/data/com.poc.gctune/files/apk_inbox";
    private static final String STOCK_PKG = "com.android.packageinstaller";
    private static final String TARGET_PKG = "com.poc.gctune";
    private static final String TARGET_ACT = "com.poc.gctune.ApkInstallerActivity";

    private static final String ACTION_CONFIRM_INSTALL = "android.content.pm.action.CONFIRM_INSTALL";
    private static final String EXTRA_SESSION_ID = "android.content.pm.extra.SESSION_ID";
    private static final String SHELL_PKG = "com.android.shell";

    private static Object atm;
    private static Object pkgInstaller;
    private static Method getTasksMethod;
    private static Method removeTaskMethod;
    private static int lastTaskId = -1;
    private static int lastSessionId = -1;
    private static long lastSessionMs = 0L;
    private static String lastUri = "";
    private static long lastHandleMs = 0L;
    private static long lastPollMs = 0L;
    private static int stageSeq = 0;

    public static void main(String[] args) {
        try {
            Looper.prepareMainLooper();
            writePid();

            atm = getServiceInterface("activity_task", "android.app.IActivityTaskManager$Stub");
            if (atm == null) {
                System.err.println("NO_ATM");
                System.exit(1);
            }

            for (Method m : atm.getClass().getMethods()) {
                if ("getTasks".equals(m.getName()) && m.getParameterTypes().length >= 1) {
                    if (getTasksMethod == null || m.getParameterTypes().length < getTasksMethod.getParameterTypes().length) {
                        getTasksMethod = m;
                    }
                } else if ("removeTask".equals(m.getName()) && m.getParameterTypes().length == 1) {
                    removeTaskMethod = m;
                }
            }

            Class<?> listenerCls = Class.forName("android.app.ITaskStackListener");
            Class<?> stubCls = Class.forName("android.app.ITaskStackListener$Stub");
            final String descriptor = listenerCls.getName();

            Binder listenerBinder = new Binder() {
                @Override
                protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
                    if (code == INTERFACE_TRANSACTION) {
                        if (reply != null) reply.writeString(descriptor);
                        return true;
                    }
                    long now = System.currentTimeMillis();
                    if (now - lastPollMs >= 150L) {
                        lastPollMs = now;
                        checkTopTask();
                    }
                    if (reply != null) reply.writeNoException();
                    return true;
                }
            };

            Object listenerProxy = stubCls.getMethod("asInterface", IBinder.class)
                    .invoke(null, listenerBinder);
            Method reg = atm.getClass().getMethod("registerTaskStackListener", listenerCls);
            reg.invoke(atm, listenerProxy);

            new Thread(() -> {
                while (true) {
                    try {
                        Thread.sleep(2500L);
                        if (!new File(FLAG_FILE).exists()) {
                            System.exit(0);
                        }
                    } catch (Throwable ignored) {}
                }
            }, "gct-apk-watchdog").start();

            System.out.println("APK_INTERCEPT_READY");
            Looper.loop();
        } catch (Throwable t) {
            t.printStackTrace(System.err);
            System.exit(1);
        }
    }

    private static synchronized void checkTopTask() {
        try {
            if (!new File(FLAG_FILE).exists()) {
                System.exit(0);
            }
            if (getTasksMethod == null) return;
            List<ActivityManager.RunningTaskInfo> tasks = invokeGetTasks(6);
            if (tasks == null || tasks.isEmpty()) return;

            for (ActivityManager.RunningTaskInfo ti : tasks) {
                if (ti == null || ti.baseIntent == null) continue;
                boolean isStock = isStockInstaller(ti.baseActivity) || isStockInstaller(ti.topActivity);
                if (!isStock) continue;

                Intent src = ti.baseIntent;
                String action = src.getAction();
                if (ACTION_CONFIRM_INSTALL.equals(action)) {
                    int sessionId = src.getIntExtra(EXTRA_SESSION_ID, -1);
                    if (sessionId >= 0 && handleAdbConfirmSession(ti.taskId, sessionId)) {
                        break;
                    }
                    continue;
                }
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

                long now = System.currentTimeMillis();
                if (ti.taskId == lastTaskId && (now - lastHandleMs) < 1500L) return;
                if (uriStr.equals(lastUri) && (now - lastHandleMs) < 1000L) return;
                lastTaskId = ti.taskId;
                lastUri = uriStr;
                lastHandleMs = now;

                // 1. Dismiss stock installer task & stop its process immediately
                try {
                    if (removeTaskMethod != null) {
                        removeTaskMethod.invoke(atm, ti.taskId);
                    }
                } catch (Throwable ignored) {}
                killStockInstallerUi();

                // 2. Stage bytes directly as uid 1000 so GC Tune has zero URI permission issues
                String origName = extractFileName(data);
                String ext = detectExt(origName);
                String stagedPath = stageIncomingUri(data, ext);

                // 3. Launch GC Tune's compact floating ApkInstallerActivity
                if (stagedPath != null) {
                    launchOverlay("file://" + stagedPath,
                            type != null ? type : "application/vnd.android.package-archive",
                            origName);
                } else {
                    // Fallback: pass original URI directly with read grant attempt
                    grantUriRead(data);
                    launchOverlay(uriStr,
                            type != null ? type : "application/vnd.android.package-archive",
                            origName);
                }
                break;
            }
        } catch (Throwable ignored) {}
    }

    private static boolean isStockInstaller(ComponentName cn) {
        if (cn == null || !STOCK_PKG.equals(cn.getPackageName())) return false;
        String cls = cn.getClassName();
        return cls.endsWith("InstallStart")
                || cls.endsWith("InstallStaging")
                || cls.endsWith("PackageInstallerActivity");
    }

    private static void killStockInstallerUi() {
        try {
            Runtime.getRuntime().exec(new String[]{
                    "sh", "-c", "am force-stop " + STOCK_PKG + " >/dev/null 2>&1"
            });
        } catch (Throwable ignored) {}
    }

    private static String stageIncomingUri(Uri data, String ext) {
        try {
            File dir = new File(INBOX_DIR);
            if (!dir.exists()) {
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
            }
            String unique = "incoming_" + System.currentTimeMillis() + "_" + (++stageSeq) + ext;
            String dst = INBOX_DIR + "/" + unique;
            String qDst = singleQuote(dst);
            String qDir = singleQuote(INBOX_DIR);
            String permFix = "chmod 711 " + qDir + " 2>/dev/null; "
                    + "ug=$(stat -c %u:%g /data/data/" + TARGET_PKG + " 2>/dev/null); "
                    + "if [ -n \"$ug\" ] && chown \"$ug\" " + qDst + " 2>/dev/null; then "
                    + "chmod 600 " + qDst + "; else chmod 644 " + qDst + "; fi";
            String scheme = data.getScheme();
            if ("file".equals(scheme) && data.getPath() != null) {
                // Fast Java copy (no subprocess spawn)
                try (java.io.FileInputStream fis = new java.io.FileInputStream(data.getPath());
                     FileOutputStream fos = new FileOutputStream(dst)) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = fis.read(buf)) != -1) fos.write(buf, 0, n);
                    fos.flush();
                }
                Runtime.getRuntime().exec(new String[]{"sh", "-c", permFix}).waitFor();
            } else {
                String copyCmd = "mkdir -p " + qDir
                        + " && content read --uri " + singleQuote(data.toString())
                        + " > " + qDst
                        + " && " + permFix;
                Process p = Runtime.getRuntime().exec(new String[]{"sh", "-c", copyCmd});
                int rc = p.waitFor();
                if (rc != 0) return null;
            }
            File f = new File(dst);
            if (f.isFile() && f.length() > 100) {
                return dst;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static void grantUriRead(Uri uri) {
        if (uri == null || !"content".equals(uri.getScheme())) return;
        try {
            Runtime.getRuntime().exec(new String[]{
                    "sh", "-c",
                    "cmd activity grant-uri-permission " + TARGET_PKG + " " + singleQuote(uri.toString()) + " read >/dev/null 2>&1 || true"
            }).waitFor();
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

    /**
     * Auto-approves PackageInstaller confirmation sessions created by ADB
     * (installInitiatingPackageName == com.android.shell or installerUid == 2000).
     * Non-ADB sessions are left untouched for the normal confirmation UI.
     */
    private static boolean handleAdbConfirmSession(int taskId, int sessionId) {
        long now = System.currentTimeMillis();
        if (sessionId == lastSessionId && (now - lastSessionMs) < 3000L) {
            return true;
        }
        try {
            Object pi = getPackageInstaller();
            if (pi == null) {
                System.err.println("ADB_CONFIRM_FAIL sid=" + sessionId + " no_ipackageinstaller");
                return false;
            }
            Object info = pi.getClass().getMethod("getSessionInfo", int.class).invoke(pi, sessionId);
            if (!isAdbSession(info)) {
                return false;
            }
            lastSessionId = sessionId;
            lastSessionMs = now;
            try {
                if (removeTaskMethod != null) {
                    removeTaskMethod.invoke(atm, taskId);
                }
            } catch (Throwable ignored) {}
            killStockInstallerUi();
            pi.getClass().getMethod("setPermissionsResult", int.class, boolean.class)
                    .invoke(pi, sessionId, Boolean.TRUE);
            System.out.println("ADB_CONFIRM_OK sid=" + sessionId);
            return true;
        } catch (Throwable t) {
            Throwable cause = t.getCause() != null ? t.getCause() : t;
            System.err.println("ADB_CONFIRM_ERR sid=" + sessionId + " " + cause);
            return false;
        }
    }

    private static boolean isAdbSession(Object info) {
        if (info == null) return false;
        try {
            Object initPkg = info.getClass().getField("installInitiatingPackageName").get(info);
            if (SHELL_PKG.equals(initPkg)) return true;
        } catch (Throwable ignored) {}
        try {
            Method m = info.getClass().getMethod("getInstallerPackageName");
            if (SHELL_PKG.equals(m.invoke(info))) return true;
        } catch (Throwable ignored) {}
        try {
            int uid = info.getClass().getField("mInstallerUid").getInt(info);
            if (uid == 2000) return true;
        } catch (Throwable ignored) {}
        try {
            int uid = info.getClass().getField("installerUid").getInt(info);
            if (uid == 2000) return true;
        } catch (Throwable ignored) {}
        return false;
    }

    private static Object getPackageInstaller() {
        if (pkgInstaller != null) return pkgInstaller;
        try {
            Object pm = getServiceInterface("package", "android.content.pm.IPackageManager$Stub");
            if (pm != null) {
                pkgInstaller = pm.getClass().getMethod("getPackageInstaller").invoke(pm);
            }
        } catch (Throwable t) {
            System.err.println("GET_PI_ERR " + t);
        }
        return pkgInstaller;
    }

    private static void writePid() {
        try (FileOutputStream fos = new FileOutputStream(PID_FILE)) {
            int pid = android.os.Process.myPid();
            fos.write(String.valueOf(pid).getBytes());
        } catch (Throwable ignored) {}
    }
}
