package com.poc.gctune;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Lightweight GitHub Releases update checker and downloader.
 * Controlled by the "auto_update_check" SharedPreferences toggle (default true).
 */
public final class AppUpdater {

    private static final String PREFS = "gctune_m3";
    public static final String PREF_AUTO_CHECK = "auto_update_check";
    private static final String LATEST_API = "https://api.github.com/repos/Bebrazui/GC-Tune/releases/latest";

    public static final class ReleaseInfo {
        public final String version;
        public final String apkUrl;
        public final String pageUrl;
        public final String notes;

        public ReleaseInfo(String version, String apkUrl, String pageUrl, String notes) {
            this.version = version;
            this.apkUrl = apkUrl;
            this.pageUrl = pageUrl;
            this.notes = notes;
        }
    }

    public interface CheckCallback {
        void onResult(ReleaseInfo updateOrNull, String errorOrNull);
    }

    public interface DownloadCallback {
        void onDone(File apkOrNull, String errorOrNull);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private AppUpdater() {}

    public static boolean isAutoCheckEnabled(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(PREF_AUTO_CHECK, true);
    }

    public static void setAutoCheckEnabled(Context ctx, boolean enabled) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(PREF_AUTO_CHECK, enabled).apply();
    }

    public static boolean shouldAutoCheckNow(Context ctx) {
        cleanupDownloadedApk(ctx);
        return isAutoCheckEnabled(ctx);
    }

    public static void cleanupDownloadedApk(Context ctx) {
        try {
            File dir = ctx.getExternalFilesDir(null);
            if (dir == null) return;
            for (String n : new String[]{"gctune_update.apk", "gctune_update.apk.part"}) {
                File f = new File(dir, n);
                if (f.exists()) //noinspection ResultOfMethodCallIgnored
                    f.delete();
            }
        } catch (Throwable ignored) {}
    }

    public static String currentVersion(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return pi.versionName != null ? pi.versionName : "0";
        } catch (Throwable t) {
            return "0";
        }
    }

    public static boolean isNewer(String remote, String local) {
        return compareVersions(remote, local) > 0;
    }

    static int compareVersions(String a, String b) {
        String[] pa = splitVersion(a);
        String[] pb = splitVersion(b);
        int cmp = compareNums(parseNums(pa[0]), parseNums(pb[0]));
        if (cmp != 0) return cmp;
        int ra = suffixRank(pa[1]);
        int rb = suffixRank(pb[1]);
        if (ra != rb) return Integer.compare(ra, rb);
        if (pa[1].isEmpty()) return 0;
        cmp = compareNums(parseNums(pa[1]), parseNums(pb[1]));
        if (cmp != 0) return cmp;
        return pa[1].compareToIgnoreCase(pb[1]);
    }

    private static String[] splitVersion(String v) {
        if (v == null) return new String[]{"0", ""};
        String s = v.trim();
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1);
        int plus = s.indexOf('+');
        if (plus >= 0) s = s.substring(0, plus);
        int dash = s.indexOf('-');
        if (dash >= 0) {
            return new String[]{s.substring(0, dash), s.substring(dash + 1).trim()};
        }
        return new String[]{s, ""};
    }

    /** -4..-1 for pre-release, 0 for plain release, +1 for numeric/hotfix suffix (e.g. -2512). */
    private static int suffixRank(String suf) {
        if (suf == null || suf.isEmpty()) return 0;
        String low = suf.toLowerCase(java.util.Locale.ROOT);
        if (low.startsWith("alpha") || low.startsWith("dev")) return -4;
        if (low.startsWith("beta")) return -3;
        if (low.startsWith("pre")) return -2;
        if (low.startsWith("rc")) return -1;
        return 1;
    }

    private static int compareNums(int[] r, int[] l) {
        int max = Math.max(r.length, l.length);
        for (int i = 0; i < max; i++) {
            int rv = i < r.length ? r[i] : 0;
            int lv = i < l.length ? l[i] : 0;
            if (rv != lv) return Integer.compare(rv, lv);
        }
        return 0;
    }

    private static int[] parseNums(String s) {
        if (s == null || s.isEmpty()) return new int[0];
        String[] parts = s.split("[._\\-]+");
        int[] out = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            String digits = parts[i].replaceAll("[^0-9]", "");
            if (digits.isEmpty()) {
                out[i] = 0;
                continue;
            }
            try {
                out[i] = Integer.parseInt(digits);
            } catch (Throwable ignored) {
                out[i] = 0;
            }
        }
        return out;
    }

    public static void checkAsync(final Context ctx, final CheckCallback cb) {
        final Context app = ctx.getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                HttpURLConnection conn = null;
                try {
                    URL url = new URL(LATEST_API);
                    conn = (HttpURLConnection) url.openConnection();
                    conn.setConnectTimeout(10000);
                    conn.setReadTimeout(10000);
                    conn.setRequestProperty("Accept", "application/vnd.github+json");
                    conn.setRequestProperty("User-Agent", "GC-Tune-Updater");
                    int code = conn.getResponseCode();
                    if (code != 200) {
                        postCheck(cb, null, "HTTP " + code);
                        return;
                    }
                    if (!"https".equalsIgnoreCase(conn.getURL().getProtocol())) {
                        postCheck(cb, null, "insecure redirect");
                        return;
                    }
                    StringBuilder sb = new StringBuilder();
                    try (BufferedReader br = new BufferedReader(
                            new InputStreamReader(conn.getInputStream(), "UTF-8"))) {
                        String line;
                        while ((line = br.readLine()) != null) sb.append(line);
                    }
                    JSONObject obj = new JSONObject(sb.toString());
                    String tag = obj.optString("tag_name", "").trim();
                    String pageUrl = obj.optString("html_url", "");
                    String body = obj.optString("body", "");
                    String apkUrl = "";
                    JSONArray assets = obj.optJSONArray("assets");
                    if (assets != null) {
                        for (int i = 0; i < assets.length(); i++) {
                            JSONObject a = assets.optJSONObject(i);
                            if (a == null) continue;
                            String name = a.optString("name", "").toLowerCase();
                            if (name.endsWith(".apk")) {
                                apkUrl = a.optString("browser_download_url", "");
                                break;
                            }
                        }
                    }
                    String ver = tag.startsWith("v") || tag.startsWith("V") ? tag.substring(1) : tag;
                    if (!ver.isEmpty() && isNewer(ver, currentVersion(app))) {
                        postCheck(cb, new ReleaseInfo(ver, apkUrl, pageUrl, body), null);
                    } else {
                        postCheck(cb, null, null);
                    }
                } catch (Throwable t) {
                    postCheck(cb, null, t.getMessage() != null ? t.getMessage() : "error");
                } finally {
                    if (conn != null) conn.disconnect();
                }
            }
        }, "gct-update-check").start();
    }

    public static void downloadAndInstall(final Context ctx, final ReleaseInfo info,
                                          final DownloadCallback cb) {
        if (info == null || info.apkUrl == null || info.apkUrl.isEmpty()) {
            openReleasePage(ctx, info);
            if (cb != null) cb.onDone(null, null);
            return;
        }
        final Context app = ctx.getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                HttpURLConnection conn = null;
                try {
                    File dir = app.getExternalFilesDir(null);
                    if (dir == null) dir = app.getCacheDir();
                    dir.mkdirs();
                    File tmp = new File(dir, "gctune_update.apk.part");
                    File dst = new File(dir, "gctune_update.apk");
                    if (tmp.exists()) //noinspection ResultOfMethodCallIgnored
                        tmp.delete();

                    URL url = new URL(info.apkUrl);
                    conn = (HttpURLConnection) url.openConnection();
                    conn.setInstanceFollowRedirects(true);
                    conn.setConnectTimeout(15000);
                    conn.setReadTimeout(30000);
                    conn.setRequestProperty("User-Agent", "GC-Tune-Updater");
                    int code = conn.getResponseCode();
                    if (code != 200) {
                        postDownload(cb, null, "HTTP " + code);
                        return;
                    }
                    if (!"https".equalsIgnoreCase(conn.getURL().getProtocol())) {
                        postDownload(cb, null, "insecure redirect");
                        return;
                    }
                    try (InputStream in = conn.getInputStream();
                         FileOutputStream out = new FileOutputStream(tmp)) {
                        byte[] buf = new byte[32768];
                        int n;
                        while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
                        out.flush();
                    }
                    if (!matchesInstalledSignature(app, tmp)) {
                        //noinspection ResultOfMethodCallIgnored
                        tmp.delete();
                        postDownload(cb, null, "signature mismatch");
                        return;
                    }
                    if (!tmp.renameTo(dst)) {
                        postDownload(cb, null, "rename failed");
                        return;
                    }
                    //noinspection ResultOfMethodCallIgnored
                    dst.setReadable(true, false);
                    MAIN.post(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                Intent i = new Intent(ctx, ApkInstallerActivity.class);
                                i.setAction(Intent.ACTION_VIEW);
                                i.setDataAndType(Uri.fromFile(dst),
                                        "application/vnd.android.package-archive");
                                i.putExtra("orig_name", "gctune-" + info.version + ".apk");
                                i.putExtra("overlay_mode", true);
                                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                ctx.startActivity(i);
                            } catch (Throwable ignored) {
                                openReleasePage(ctx, info);
                            }
                            if (cb != null) cb.onDone(dst, null);
                        }
                    });
                } catch (Throwable t) {
                    postDownload(cb, null, t.getMessage() != null ? t.getMessage() : "download error");
                } finally {
                    if (conn != null) conn.disconnect();
                }
            }
        }, "gct-update-dl").start();
    }

    public static void openReleasePage(Context ctx, ReleaseInfo info) {
        String url = (info != null && info.pageUrl != null && !info.pageUrl.isEmpty())
                ? info.pageUrl
                : "https://github.com/Bebrazui/GC-Tune/releases/latest";
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Throwable ignored) {}
    }

    @SuppressWarnings("deprecation")
    private static boolean matchesInstalledSignature(Context ctx, File apk) {
        try {
            android.content.pm.PackageManager pm = ctx.getPackageManager();
            PackageInfo cur = pm.getPackageInfo(ctx.getPackageName(),
                    android.content.pm.PackageManager.GET_SIGNATURES);
            PackageInfo arch = pm.getPackageArchiveInfo(apk.getAbsolutePath(),
                    android.content.pm.PackageManager.GET_SIGNATURES);
            if (cur == null || arch == null) return false;
            if (!ctx.getPackageName().equals(arch.packageName)) return false;
            if (cur.signatures == null || arch.signatures == null
                    || cur.signatures.length == 0 || arch.signatures.length == 0) {
                return false;
            }
            return java.util.Arrays.equals(
                    cur.signatures[0].toByteArray(),
                    arch.signatures[0].toByteArray());
        } catch (Throwable t) {
            return false;
        }
    }

    private static void postCheck(final CheckCallback cb, final ReleaseInfo info, final String err) {
        if (cb == null) return;
        MAIN.post(new Runnable() {
            @Override public void run() { cb.onResult(info, err); }
        });
    }

    private static void postDownload(final DownloadCallback cb, final File f, final String err) {
        if (cb == null) return;
        MAIN.post(new Runnable() {
            @Override public void run() { cb.onDone(f, err); }
        });
    }
}
