package com.poc.gctune;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.os.Process;
import android.provider.Settings;

import com.poc.gctune.ui.CompatProbeState;
import com.poc.gctune.ui.CompatSnapshot;
import com.poc.gctune.ui.ConsoleLogItem;
import com.poc.gctune.ui.DeviceCompat;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Local-only diagnostic log collector. Never sends anything over the network;
 * only builds a plain-text report when the user explicitly exports logs to a file.
 */
public final class DiagLogger {
    private static final int MAX_EVENTS = 200;
    private static final String CRASH_FILE = "last_crash.txt";
    private static final ArrayDeque<String> EVENTS = new ArrayDeque<>();
    private static volatile boolean crashHandlerInstalled = false;

    private DiagLogger() {}

    public static void installCrashHandler(Context ctx) {
        if (crashHandlerInstalled) return;
        crashHandlerInstalled = true;
        final File crashFile = new File(ctx.getApplicationContext().getFilesDir(), CRASH_FILE);
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            try {
                StringWriter sw = new StringWriter();
                PrintWriter pw = new PrintWriter(sw);
                pw.println("Time: " + nowIso());
                pw.println("Thread: " + thread.getName());
                throwable.printStackTrace(pw);
                pw.flush();
                try (FileOutputStream fos = new FileOutputStream(crashFile)) {
                    fos.write(sw.toString().getBytes(StandardCharsets.UTF_8));
                }
            } catch (Throwable ignored) {}
            if (prev != null) prev.uncaughtException(thread, throwable);
        });
    }

    public static void log(String tag, String message) {
        String ts = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(new Date());
        String line = "[" + ts + "] [" + tag + "] " + message;
        synchronized (EVENTS) {
            if (EVENTS.size() >= MAX_EVENTS) EVENTS.removeFirst();
            EVENTS.addLast(line);
        }
    }

    public static String suggestedFileName() {
        String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        return "gctune_logs_" + ts + ".txt";
    }

    public static String buildReport(Context ctx, List<ConsoleLogItem> consoleLogs) {
        StringBuilder sb = new StringBuilder(16384);
        sb.append("=== GC Tune Diagnostic Report ===\n");
        sb.append("Generated: ").append(nowIso()).append('\n');

        // 1. App version
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            long vc = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                    ? pi.getLongVersionCode() : pi.versionCode;
            sb.append("App: ").append(pi.versionName).append(" (").append(vc).append(")\n");
        } catch (Throwable t) {
            sb.append("App: ? (").append(t.getMessage()).append(")\n");
        }

        // 2. Device & ROM
        sb.append("\n--- Device & ROM ---\n");
        sb.append("Brand/Manuf: ").append(Build.BRAND).append(" / ").append(Build.MANUFACTURER).append('\n');
        sb.append("Model/Device: ").append(Build.MODEL).append(" / ").append(Build.DEVICE)
                .append(" (").append(Build.PRODUCT).append(")\n");
        sb.append("Android: ").append(Build.VERSION.RELEASE)
                .append(" (SDK ").append(Build.VERSION.SDK_INT).append(")\n");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            sb.append("Security Patch: ").append(Build.VERSION.SECURITY_PATCH).append('\n');
        }
        sb.append("Build Display: ").append(Build.DISPLAY).append('\n');
        sb.append("ro.vivo.os.build.display.id: ").append(getProp("ro.vivo.os.build.display.id")).append('\n');
        sb.append("ro.vivo.product.version: ").append(getProp("ro.vivo.product.version")).append('\n');
        sb.append("ro.vivo.rom.version: ").append(getProp("ro.vivo.rom.version")).append('\n');
        sb.append("ABI: ").append(Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "?").append('\n');

        // 3. Channel & Compatibility
        sb.append("\n--- Channel & Compatibility ---\n");
        try {
            CompatSnapshot snap = DeviceCompat.INSTANCE.inspect(ctx, CompatProbeState.IDLE, "");
            sb.append("GameCube installed: ").append(snap.getGameCubeInstalled()).append('\n');
            sb.append("GameCube version: ").append(snap.getGameCubeVersion())
                    .append(" (code=").append(snap.getGameCubeVersionCode())
                    .append(", uid=").append(snap.getGameCubeUid()).append(")\n");
            sb.append("In game mode: ").append(snap.getInGameMode()).append('\n');
            sb.append("Daemon alive: ").append(snap.getDaemonAlive()).append('\n');
            sb.append("daemon_on: ").append(snap.getDaemonEnabled())
                    .append(", require_game: ").append(snap.getRequireGame()).append('\n');
            sb.append("WRITE_SECURE_SETTINGS: ").append(snap.getHasWriteSecure()).append('\n');
            sb.append("gc_tune_cmd present: ").append(snap.getHasGcTuneCmd())
                    .append(", gc_tune_ack present: ").append(snap.getHasGcTuneAck()).append('\n');
            if (snap.getHasGcTuneAck()) {
                String ack = snap.getGcTuneAckRaw();
                if (ack.length() > 64) ack = ack.substring(0, 64) + "...";
                sb.append("gc_tune_ack: ").append(ack).append('\n');
            }
            sb.append("Ignoring battery optimizations: ").append(snap.getIgnoringBatteryOpt()).append('\n');
            sb.append("Notifications enabled: ").append(snap.getNotificationsEnabled()).append('\n');
            sb.append("MANAGE_EXTERNAL_STORAGE: ").append(snap.getHasAllFilesAccess()).append('\n');
            sb.append("Staging writable: ").append(snap.getStagingWritable()).append('\n');
            sb.append("Accessibility auto-start: ").append(snap.getAccessibilityEnabled()).append('\n');
            sb.append("Last verified uid1000 ms: ").append(snap.getLastVerifiedMs()).append('\n');
            sb.append("Verdict: ").append(DeviceCompat.INSTANCE.resolveVerdict(snap)).append('\n');
            sb.append("Primary blocker: ").append(snap.getPrimaryBlocker()).append('\n');
            sb.append("Blockers: ").append(snap.getBlockers()).append('\n');
        } catch (Throwable t) {
            sb.append("Compat inspect error: ").append(t).append('\n');
        }
        try {
            String curGame = Settings.System.getString(ctx.getContentResolver(), "current_game_package");
            sb.append("current_game_package: ").append(curGame).append('\n');
        } catch (Throwable t) {
            sb.append("current_game_package error: ").append(t.getMessage()).append('\n');
        }

        // 3b. Capability Probe (staging dirs, About photo cache, assistant)
        sb.append("\n--- Capability Probe ---\n");
        try {
            File dl = new File(android.os.Environment.getExternalStoragePublicDirectory(
                    android.os.Environment.DIRECTORY_DOWNLOADS), "gctune");
            sb.append("Download/gctune: exists=").append(dl.exists())
                    .append(" dir=").append(dl.isDirectory())
                    .append(" rw=").append(dl.canRead()).append('/').append(dl.canWrite()).append('\n');
            File dlZip = new File(dl, "settings_theme.zip");
            if (dlZip.exists()) sb.append("  settings_theme.zip bytes=").append(dlZip.length()).append('\n');
        } catch (Throwable t) {
            sb.append("Download/gctune err: ").append(t.getMessage()).append('\n');
        }
        try {
            File ext = ctx.getExternalFilesDir(null);
            sb.append("ExternalFilesDir: ").append(ext != null ? ext.getAbsolutePath() : "null")
                    .append(ext != null ? (" rw=" + ext.canRead() + "/" + ext.canWrite()) : "").append('\n');
        } catch (Throwable t) {
            sb.append("ExternalFilesDir err: ").append(t.getMessage()).append('\n');
        }
        try {
            File fd = ctx.getFilesDir();
            for (String n : new String[]{"about_card_active.png", "about_card_active.webp", "about_card_active.jpg"}) {
                File f = new File(fd, n);
                sb.append("  ").append(n).append(": ").append(f.exists() ? (f.length() + "B") : "missing").append('\n');
            }
        } catch (Throwable ignored) {}
        try {
            android.content.ContentResolver cr = ctx.getContentResolver();
            sb.append("assistant: ").append(Settings.Secure.getString(cr, "assistant")).append('\n');
            sb.append("voice_interaction_service: ").append(Settings.Secure.getString(cr, "voice_interaction_service")).append('\n');
            sb.append("nav_wake_up_switch: ").append(Settings.Global.getString(cr, "system_navigation_wake_up_switch")).append('\n');
        } catch (Throwable t) {
            sb.append("assistant read err: ").append(t.getMessage()).append('\n');
        }

        // 4. Settings & Modules
        sb.append("\n--- Settings & Modules ---\n");
        try {
            SharedPreferences sp = ctx.getSharedPreferences("gctune_m3", Context.MODE_PRIVATE);
            sb.append("require_game=").append(sp.getBoolean("require_game", true))
                    .append(", daemon_on=").append(sp.getBoolean("daemon_on", true))
                    .append(", timeout_sec=").append(sp.getInt("timeout_sec", 60))
                    .append(", lang=").append(LocaleHelper.getLang(ctx)).append('\n');
        } catch (Throwable ignored) {}
        try {
            List<ModuleManager.ModuleInfo> mods = ModuleManager.listModules(ctx);
            sb.append("Modules (").append(mods.size()).append("):\n");
            for (ModuleManager.ModuleInfo m : mods) {
                sb.append("  - ").append(m.id).append(" v").append(m.version)
                        .append(" enabled=").append(m.enabled)
                        .append(" apply=").append(m.applyCode != null && !m.applyCode.isEmpty())
                        .append(" revert=").append(m.revertCode != null && !m.revertCode.isEmpty()).append('\n');
            }
        } catch (Throwable t) {
            sb.append("Modules list error: ").append(t.getMessage()).append('\n');
        }

        // 5. Last Crash
        File crashFile = new File(ctx.getFilesDir(), CRASH_FILE);
        if (crashFile.isFile()) {
            sb.append("\n--- Last Uncaught Crash ---\n");
            sb.append(readSmallFile(crashFile, 16384)).append('\n');
        }

        // 6. App Events
        sb.append("\n--- App Events ---\n");
        synchronized (EVENTS) {
            if (EVENTS.isEmpty()) {
                sb.append("(none)\n");
            } else {
                for (String e : EVENTS) sb.append(e).append('\n');
            }
        }

        // 7. Console History
        sb.append("\n--- Console History ---\n");
        if (consoleLogs == null || consoleLogs.isEmpty()) {
            sb.append("(empty)\n");
        } else {
            for (ConsoleLogItem item : consoleLogs) {
                sb.append('[').append(item.getTimestamp()).append("] ");
                if (item.isStatus()) {
                    sb.append("STATUS: ").append(item.getOutput()).append('\n');
                } else {
                    sb.append("$ ").append(item.getCommand());
                    if (item.getHasExitCode()) sb.append(" (rc=").append(item.getExitCode()).append(')');
                    if (item.getFailed()) sb.append(" [FAILED]");
                    sb.append('\n');
                    String out = item.getOutput();
                    if (out != null && !out.isEmpty()) {
                        sb.append(out.length() > 1500 ? out.substring(0, 1500) + "\n...(truncated)" : out)
                                .append('\n');
                    }
                }
            }
        }

        // 8. Process Logcat (own PID only, no root required)
        sb.append("\n--- Process Logcat (last 300 lines) ---\n");
        sb.append(readOwnLogcat()).append('\n');

        return sb.toString();
    }

    private static String getProp(String key) {
        try {
            ProcessBuilder pb = new ProcessBuilder("getprop", key);
            java.lang.Process p = pb.start();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line = br.readLine();
                return line != null ? line.trim() : "";
            } finally {
                p.destroy();
            }
        } catch (Throwable t) {
            return "";
        }
    }

    private static String readOwnLogcat() {
        try {
            ProcessBuilder pb = new ProcessBuilder(
                    "logcat", "-d", "-v", "time", "-t", "300", "--pid=" + Process.myPid());
            pb.redirectErrorStream(true);
            java.lang.Process p = pb.start();
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line;
                while ((line = br.readLine()) != null) {
                    sb.append(line).append('\n');
                    if (sb.length() > 32768) {
                        sb.append("...(truncated)\n");
                        break;
                    }
                }
            } finally {
                p.destroy();
            }
            return sb.length() == 0 ? "(empty)" : sb.toString();
        } catch (Throwable t) {
            return "(logcat unavailable: " + t.getMessage() + ")";
        }
    }

    private static String readSmallFile(File f, int maxBytes) {
        try (FileInputStream fis = new FileInputStream(f)) {
            byte[] buf = new byte[(int) Math.min(f.length(), maxBytes)];
            int n = fis.read(buf);
            return n > 0 ? new String(buf, 0, n, StandardCharsets.UTF_8) : "";
        } catch (Throwable t) {
            return "(read error: " + t.getMessage() + ")";
        }
    }

    private static String nowIso() {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(new Date());
    }
}
