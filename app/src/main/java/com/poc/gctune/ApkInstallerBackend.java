package com.poc.gctune;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.provider.OpenableColumns;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Parses .apk, .apks/.apkm and .xapk archives into a staging directory readable
 * by uid 1000 (external app files dir, covered by ext_data_rw) and builds the
 * pm install-create / install-write / install-commit shell command.
 */
public final class ApkInstallerBackend {

    public static final String STOCK_INSTALL_START = "com.android.packageinstaller/.InstallStart";
    public static final String STAGE_DIR_NAME = "apk_stage";

    public enum Format { APK, APKS, XAPK }
    public enum InstallKind { NEW, UPDATE, SAME, DOWNGRADE }

    public static final class ParsedPackage {
        public Format format = Format.APK;
        public String fileName = "";
        public String appLabel = "";
        public String packageName = "";
        public String versionName = "";
        public long versionCode = 0L;
        public String installedVersionName = "";
        public long installedVersionCode = 0L;
        public InstallKind installKind = InstallKind.NEW;
        public long totalBytes = 0L;
        public int splitCount = 1;
        public int obbCount = 0;
        public Bitmap icon = null;
        public List<String> permissions = new ArrayList<>();
        public File stageDir = null;
        public List<File> apkFiles = new ArrayList<>();
        public List<ObbEntry> obbFiles = new ArrayList<>();
    }

    public static final class ObbEntry {
        public final File stagedFile;
        public final String relativeDest;

        public ObbEntry(File stagedFile, String relativeDest) {
            this.stagedFile = stagedFile;
            this.relativeDest = relativeDest;
        }
    }

    public static final class InstallOptions {
        public boolean allowDowngrade = false;
        public boolean bypassLowTargetSdk = true;
        public boolean grantAllPermissions = false;
        public boolean allowTest = false;
    }

    private ApkInstallerBackend() {}

    public static File getStageRoot(Context ctx) {
        File ext = ctx.getExternalFilesDir(STAGE_DIR_NAME);
        if (ext != null) return ext;
        return new File(ctx.getCacheDir(), STAGE_DIR_NAME);
    }

    public static void clearStage(Context ctx) {
        deleteRecursive(getStageRoot(ctx));
    }

    public static ParsedPackage parse(Context ctx, Uri uri) throws IOException {
        return parse(ctx, uri, null);
    }

    public static ParsedPackage parse(Context ctx, Uri uri, String overrideName) throws IOException {
        File root = getStageRoot(ctx);
        deleteRecursive(root);
        if (!root.mkdirs() && !root.isDirectory()) {
            throw new IOException("Cannot create staging directory");
        }

        String displayName = (overrideName != null && !overrideName.isEmpty())
                ? overrideName : queryDisplayName(ctx, uri);
        String lower = displayName.toLowerCase(Locale.ROOT);
        Format fmt;
        if (lower.endsWith(".xapk")) {
            fmt = Format.XAPK;
        } else if (lower.endsWith(".apks") || lower.endsWith(".apkm") || lower.endsWith(".zip")) {
            fmt = Format.APKS;
        } else {
            fmt = Format.APK;
        }

        File inputFile = new File(root, fmt == Format.APK ? "base.apk" : "bundle.zip");
        long copiedBytes = copyUriToFile(ctx, uri, inputFile);
        if (copiedBytes <= 0) {
            throw new IOException("Empty file");
        }

        // Fallback format detection by checking zip contents if extension was missing/generic
        if (fmt == Format.APK && !isSingleApk(inputFile)) {
            fmt = detectZipFormat(inputFile);
            if (fmt != Format.APK) {
                File renamed = new File(root, "bundle.zip");
                if (inputFile.renameTo(renamed)) {
                    inputFile = renamed;
                }
            }
        }

        ParsedPackage pkg = new ParsedPackage();
        pkg.format = fmt;
        pkg.fileName = displayName;
        pkg.totalBytes = copiedBytes;
        pkg.stageDir = root;

        if (fmt == Format.APK) {
            pkg.apkFiles.add(inputFile);
            pkg.splitCount = 1;
            populateFromApk(ctx, pkg, inputFile);
        } else {
            extractBundle(ctx, pkg, inputFile);
            // Delete the raw zip after extraction to save disk space
            //noinspection ResultOfMethodCallIgnored
            inputFile.delete();
        }

        compareWithInstalled(ctx, pkg);
        return pkg;
    }

    private static boolean isSingleApk(File file) {
        try (ZipFile zf = new ZipFile(file)) {
            return zf.getEntry("AndroidManifest.xml") != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static Format detectZipFormat(File file) {
        try (ZipFile zf = new ZipFile(file)) {
            if (zf.getEntry("manifest.json") != null) return Format.XAPK;
            boolean hasApk = false;
            java.util.Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry ze = en.nextElement();
                if (!ze.isDirectory() && ze.getName().toLowerCase(Locale.ROOT).endsWith(".apk")) {
                    hasApk = true;
                    break;
                }
            }
            if (hasApk) return Format.APKS;
        } catch (Throwable ignored) {}
        return Format.APK;
    }

    private static void extractBundle(Context ctx, ParsedPackage pkg, File zipFile) throws IOException {
        File splitsDir = new File(pkg.stageDir, "splits");
        if (!splitsDir.mkdirs() && !splitsDir.isDirectory()) {
            throw new IOException("Cannot create splits directory");
        }
        File obbDir = new File(pkg.stageDir, "obb");

        JSONObject xapkManifest = null;
        Bitmap xapkIcon = null;
        File baseApk = null;

        try (ZipFile zf = new ZipFile(zipFile)) {
            ZipEntry me = zf.getEntry("manifest.json");
            if (me != null) {
                try {
                    xapkManifest = new JSONObject(readEntryText(zf, me));
                    pkg.format = Format.XAPK;
                } catch (Throwable ignored) {}
            }
            ZipEntry ie = zf.getEntry("icon.png");
            if (ie != null) {
                try (InputStream is = zf.getInputStream(ie)) {
                    xapkIcon = BitmapFactory.decodeStream(is);
                } catch (Throwable ignored) {}
            }

            List<? extends ZipEntry> entries = Collections.list(zf.entries());
            int idx = 0;
            for (ZipEntry ze : entries) {
                if (ze.isDirectory()) continue;
                String name = ze.getName();
                if (name.contains("..")) continue;
                String lower = name.toLowerCase(Locale.ROOT);

                if (lower.endsWith(".apk")) {
                    String safeName = sanitizeApkName(new File(name).getName(), idx++);
                    File out = new File(splitsDir, safeName);
                    copyEntryToFile(zf, ze, out);
                    pkg.apkFiles.add(out);
                    if (baseApk == null || safeName.equals("base.apk")
                            || safeName.equals("base-master.apk")) {
                        baseApk = out;
                    }
                } else if (lower.endsWith(".obb") && lower.contains("android/obb/")) {
                    int pos = lower.indexOf("android/obb/");
                    String rel = name.substring(pos + "android/obb/".length());
                    if (!rel.isEmpty() && !rel.contains("..")) {
                        File out = new File(obbDir, rel);
                        File parent = out.getParentFile();
                        if (parent != null && !parent.exists()) {
                            //noinspection ResultOfMethodCallIgnored
                            parent.mkdirs();
                        }
                        copyEntryToFile(zf, ze, out);
                        pkg.obbFiles.add(new ObbEntry(out, rel));
                    }
                }
            }
        }

        if (pkg.apkFiles.isEmpty()) {
            throw new IOException("No .apk files found in archive");
        }

        pkg.splitCount = pkg.apkFiles.size();
        pkg.obbCount = pkg.obbFiles.size();

        // Try base.apk first, then any split with AndroidManifest info
        if (baseApk != null) {
            populateFromApk(ctx, pkg, baseApk);
        }
        if (pkg.packageName.isEmpty()) {
            for (File f : pkg.apkFiles) {
                populateFromApk(ctx, pkg, f);
                if (!pkg.packageName.isEmpty()) break;
            }
        }

        // Fill fallback metadata from XAPK manifest.json if present
        if (xapkManifest != null) {
            if (pkg.packageName.isEmpty()) {
                pkg.packageName = xapkManifest.optString("package_name", "");
            }
            if (pkg.appLabel.isEmpty()) {
                pkg.appLabel = xapkManifest.optString("name", "");
            }
            if (pkg.versionName.isEmpty()) {
                pkg.versionName = xapkManifest.optString("version_name", "");
            }
            if (pkg.versionCode == 0L) {
                pkg.versionCode = xapkManifest.optLong("version_code", 0L);
            }
            if (pkg.icon == null && xapkIcon != null) {
                pkg.icon = xapkIcon;
            }
            // Note: XAPK expansions list already matches Android/obb/* entries extracted above.
            JSONArray perms = xapkManifest.optJSONArray("permissions");
            if (perms != null && pkg.permissions.isEmpty()) {
                for (int i = 0; i < perms.length(); i++) {
                    String p = perms.optString(i, "");
                    if (!p.isEmpty()) pkg.permissions.add(p);
                }
            }
        }
    }

    private static void populateFromApk(Context ctx, ParsedPackage pkg, File apk) {
        try {
            PackageManager pm = ctx.getPackageManager();
            int flags = PackageManager.GET_PERMISSIONS;
            PackageInfo pi = pm.getPackageArchiveInfo(apk.getAbsolutePath(), flags);
            if (pi == null) return;

            if (pi.packageName != null && !pi.packageName.isEmpty()) {
                pkg.packageName = pi.packageName;
            }
            if (pi.versionName != null) {
                pkg.versionName = pi.versionName;
            }
            pkg.versionCode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                    ? pi.getLongVersionCode() : pi.versionCode;

            ApplicationInfo ai = pi.applicationInfo;
            if (ai != null) {
                ai.sourceDir = apk.getAbsolutePath();
                ai.publicSourceDir = apk.getAbsolutePath();
                CharSequence lbl = pm.getApplicationLabel(ai);
                if (lbl != null && lbl.length() > 0) {
                    pkg.appLabel = lbl.toString();
                }
                Drawable d = pm.getApplicationIcon(ai);
                if (d != null) {
                    pkg.icon = drawableToBitmap(d);
                }
            }

            if (pi.requestedPermissions != null && pkg.permissions.isEmpty()) {
                for (String p : pi.requestedPermissions) {
                    if (p != null && !p.isEmpty()) pkg.permissions.add(p);
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void compareWithInstalled(Context ctx, ParsedPackage pkg) {
        if (pkg.packageName == null || pkg.packageName.isEmpty()) {
            pkg.installKind = InstallKind.NEW;
            return;
        }
        try {
            PackageInfo cur = ctx.getPackageManager().getPackageInfo(pkg.packageName, 0);
            pkg.installedVersionName = cur.versionName != null ? cur.versionName : "";
            pkg.installedVersionCode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                    ? cur.getLongVersionCode() : cur.versionCode;
            if (pkg.versionCode > pkg.installedVersionCode) {
                pkg.installKind = InstallKind.UPDATE;
            } else if (pkg.versionCode < pkg.installedVersionCode) {
                pkg.installKind = InstallKind.DOWNGRADE;
            } else {
                pkg.installKind = InstallKind.SAME;
            }
        } catch (PackageManager.NameNotFoundException e) {
            pkg.installKind = InstallKind.NEW;
        } catch (Throwable ignored) {
            pkg.installKind = InstallKind.NEW;
        }
    }

    public static String buildInstallCommand(ParsedPackage pkg, InstallOptions opts) {
        StringBuilder flags = new StringBuilder("-r");
        if (opts.allowDowngrade) flags.append(" -d");
        if (opts.allowTest) flags.append(" -t");
        if (opts.grantAllPermissions) flags.append(" -g");
        if (opts.bypassLowTargetSdk) flags.append(" --bypass-low-target-sdk-block");

        StringBuilder sb = new StringBuilder();
        sb.append("sid_out=$(pm install-create ").append(flags).append(" 2>&1); ");
        sb.append("sid=$(echo \"$sid_out\" | sed -n 's/.*\\[\\([0-9][0-9]*\\)\\].*/\\1/p'); ");
        sb.append("if [ -z \"$sid\" ]; then echo \"CREATE_FAIL:$sid_out\"; exit 1; fi; ");

        for (File apk : pkg.apkFiles) {
            String path = singleQuote(apk.getAbsolutePath());
            String name = singleQuote(apk.getName());
            long size = apk.length();
            // Pipe (cat |) is required: stdin redirect (<) on FUSE/sdcardfs fails Binder transaction (2147483646)
            sb.append("w=$(cat ").append(path).append(" | pm install-write -S ").append(size)
                    .append(' ').append("$sid ").append(name).append(" - 2>&1); ");
            sb.append("if [ $? -ne 0 ]; then echo \"WRITE_FAIL:$w\"; pm install-abandon $sid >/dev/null 2>&1; exit 2; fi; ");
        }

        sb.append("cm=$(pm install-commit $sid 2>&1); rc=$?; ");
        sb.append("echo \"$cm\"; ");
        sb.append("if [ $rc -ne 0 ]; then pm install-abandon $sid >/dev/null 2>&1; exit $rc; fi; ");

        // Copy OBB expansions if bundled inside XAPK
        for (ObbEntry obb : pkg.obbFiles) {
            String dst = "/sdcard/Android/obb/" + obb.relativeDest;
            String dstDir = new File(dst).getParent();
            if (dstDir != null) {
                sb.append("mkdir -p ").append(singleQuote(dstDir)).append(" >/dev/null 2>&1; ");
            }
            sb.append("cp -f ").append(singleQuote(obb.stagedFile.getAbsolutePath()))
                    .append(' ').append(singleQuote(dst)).append(" >/dev/null 2>&1; ");
        }
        return sb.toString();
    }

    public static String buildDefaultInstallerCommand(boolean enable) {
        return buildDefaultInstallerCommand(enable, null);
    }

    public static String buildDefaultInstallerCommand(boolean enable, String stagedDex) {
        if (!enable) {
            return "rm -f " + ApkInterceptDaemon.FLAG_FILE + " /data/bbkcore/theme/.gct_apk.pid; "
                    + "pm enable " + STOCK_INSTALL_START + " >/dev/null 2>&1; "
                    + "echo INTERCEPT_OFF";
        }
        String installDex = (stagedDex != null && !stagedDex.isEmpty())
                ? "if [ -s " + singleQuote(stagedDex) + " ]; then "
                  + "cp " + singleQuote(stagedDex) + " /data/bbkcore/theme/nav_assist.dex.tmp "
                  + "&& chmod 444 /data/bbkcore/theme/nav_assist.dex.tmp "
                  + "&& mv -f /data/bbkcore/theme/nav_assist.dex.tmp /data/bbkcore/theme/nav_assist.dex "
                  + "&& rm -f " + singleQuote(stagedDex) + "; fi; "
                : "";
        return "pm enable " + STOCK_INSTALL_START + " >/dev/null 2>&1; "
                + installDex
                + "touch " + ApkInterceptDaemon.FLAG_FILE + "; "
                + "p=$(cat /data/bbkcore/theme/.gct_nav.pid /data/bbkcore/theme/.gct_apk.pid 2>/dev/null | head -n 1); "
                + "if [ -n \"$p\" ] && grep -q NavAssist /proc/$p/cmdline 2>/dev/null; then "
                + "echo INTERCEPT_ON:$p; exit 0; fi; "
                + "if [ ! -f /data/bbkcore/theme/nav_assist.dex ]; then echo NO_DEX; exit 1; fi; "
                + "setsid app_process -Xms1m -Xmx16m -Xusejit:false -Djava.class.path=/data/bbkcore/theme/nav_assist.dex / NavAssistDaemon </dev/null >/data/bbkcore/theme/.gct_nav.log 2>&1 & "
                + "sleep 1; "
                + "p=$(cat /data/bbkcore/theme/.gct_apk.pid 2>/dev/null); "
                + "if [ -n \"$p\" ] && kill -0 $p 2>/dev/null; then echo INTERCEPT_ON:$p; else cat /data/bbkcore/theme/.gct_nav.log 2>&1; exit 1; fi";
    }

    public static boolean isDefaultInstallerEnabled(Context ctx) {
        return ctx.getSharedPreferences("gctune_m3", Context.MODE_PRIVATE)
                .getBoolean("apk_intercept_on", false);
    }

    public static void setDefaultInstallerPref(Context ctx, boolean enabled) {
        ctx.getSharedPreferences("gctune_m3", Context.MODE_PRIVATE)
                .edit().putBoolean("apk_intercept_on", enabled).apply();
    }

    private static String singleQuote(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }

    private static String sanitizeApkName(String raw, int idx) {
        String clean = raw.replaceAll("[^a-zA-Z0-9._-]", "_");
        if (clean.isEmpty() || clean.equals(".apk")) {
            clean = "split_" + idx + ".apk";
        }
        if (!clean.toLowerCase(Locale.ROOT).endsWith(".apk")) {
            clean = clean + ".apk";
        }
        return clean;
    }

    private static String queryDisplayName(Context ctx, Uri uri) {
        String name = null;
        if ("content".equals(uri.getScheme())) {
            try (Cursor c = ctx.getContentResolver().query(
                    uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (c != null && c.moveToFirst()) {
                    name = c.getString(0);
                }
            } catch (Throwable ignored) {}
        }
        if (name == null || name.isEmpty()) {
            String last = uri.getLastPathSegment();
            if (last != null && !last.isEmpty()) {
                int slash = last.lastIndexOf('/');
                name = slash >= 0 ? last.substring(slash + 1) : last;
            }
        }
        return name != null && !name.isEmpty() ? name : "package.apk";
    }

    private static long copyUriToFile(Context ctx, Uri uri, File dst) throws IOException {
        long total = 0;
        byte[] buf = new byte[65536];
        try (InputStream is = ctx.getContentResolver().openInputStream(uri);
             FileOutputStream fos = new FileOutputStream(dst)) {
            if (is == null) throw new IOException("Cannot open input stream");
            int n;
            while ((n = is.read(buf)) != -1) {
                fos.write(buf, 0, n);
                total += n;
            }
            fos.flush();
        }
        return total;
    }

    private static void copyEntryToFile(ZipFile zf, ZipEntry ze, File dst) throws IOException {
        byte[] buf = new byte[65536];
        try (InputStream is = zf.getInputStream(ze);
             FileOutputStream fos = new FileOutputStream(dst)) {
            int n;
            while ((n = is.read(buf)) != -1) {
                fos.write(buf, 0, n);
            }
            fos.flush();
        }
    }

    private static String readEntryText(ZipFile zf, ZipEntry ze) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        try (InputStream is = zf.getInputStream(ze)) {
            int n;
            while ((n = is.read(buf)) != -1) {
                bos.write(buf, 0, n);
            }
        }
        return bos.toString(StandardCharsets.UTF_8.name());
    }

    private static Bitmap drawableToBitmap(Drawable d) {
        if (d instanceof BitmapDrawable) {
            Bitmap b = ((BitmapDrawable) d).getBitmap();
            if (b != null) return b;
        }
        int w = d.getIntrinsicWidth() > 0 ? Math.min(d.getIntrinsicWidth(), 256) : 144;
        int h = d.getIntrinsicHeight() > 0 ? Math.min(d.getIntrinsicHeight(), 256) : 144;
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        d.setBounds(0, 0, w, h);
        d.draw(canvas);
        return bmp;
    }

    public static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) deleteRecursive(c);
            }
        }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    public static String formatSize(long bytes) {
        if (bytes < 1024L) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb);
        return String.format(Locale.US, "%.2f GB", mb / 1024.0);
    }
}
