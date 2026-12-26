package com.poc.gctune;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Environment;
import android.util.Base64;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Magisk-style module manager for GC Tune (.zip / .gctmod).
 *
 * Module zip layout:
 *   module.json              (required: id, name, version, author, description)
 *   icon.png / icon.webp     (optional avatar)
 *   apply.sh                 (optional uid 1000 script on enable)
 *   revert.sh                (optional uid 1000 script on disable/remove)
 *   overlays/<pkg>/...       (optional theme_values.xml + res/* deployed to /data/bbkcore/theme/<pkg>)
 */
public final class ModuleManager {
    private static final String PREFS = "gctune_modules";
    private static final String DIR_NAME = "gct_modules";
    private static final int MAX_SCRIPT_BYTES = 128 * 1024;
    private static final int MAX_TOTAL_BYTES = 8 * 1024 * 1024;

    public static final class ModuleInfo {
        public final String id;
        public final String name;
        public final String version;
        public final String author;
        public final String description;
        public final boolean enabled;
        public final String applyCode;
        public final String revertCode;
        public final Bitmap icon;
        public final List<String> overlayPackages;

        public ModuleInfo(String id, String name, String version, String author, String description,
                          boolean enabled, String applyCode, String revertCode, Bitmap icon,
                          List<String> overlayPackages) {
            this.id = id;
            this.name = name;
            this.version = version;
            this.author = author;
            this.description = description;
            this.enabled = enabled;
            this.applyCode = applyCode;
            this.revertCode = revertCode;
            this.icon = icon;
            this.overlayPackages = overlayPackages;
        }
    }

    private ModuleManager() {}

    private static File rootDir(Context ctx) {
        File d = new File(ctx.getFilesDir(), DIR_NAME);
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isInstalled(Context ctx, String id) {
        return new File(new File(rootDir(ctx), sanitizeId(id)), "module.json").exists();
    }

    public static boolean isEnabled(Context ctx, String id) {
        return prefs(ctx).getBoolean("en_" + sanitizeId(id), false);
    }

    public static void setEnabledFlag(Context ctx, String id, boolean enabled) {
        prefs(ctx).edit().putBoolean("en_" + sanitizeId(id), enabled).apply();
    }

    public static List<ModuleInfo> listModules(Context ctx) {
        List<ModuleInfo> out = new ArrayList<>();
        File[] dirs = rootDir(ctx).listFiles();
        if (dirs == null) return out;
        Arrays.sort(dirs, new Comparator<File>() {
            @Override public int compare(File a, File b) {
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });
        for (File d : dirs) {
            if (!d.isDirectory()) continue;
            ModuleInfo m = loadDir(ctx, d);
            if (m != null) out.add(m);
        }
        return out;
    }

    public static ModuleInfo loadModule(Context ctx, String id) {
        File d = new File(rootDir(ctx), sanitizeId(id));
        return d.isDirectory() ? loadDir(ctx, d) : null;
    }

    private static ModuleInfo loadDir(Context ctx, File dir) {
        File metaFile = new File(dir, "module.json");
        if (!metaFile.exists()) return null;
        try {
            JSONObject obj = new JSONObject(readText(metaFile));
            String id = sanitizeId(obj.optString("id", dir.getName()));
            String name = obj.optString("name", id);
            String version = obj.optString("version", "1.0");
            String author = obj.optString("author", "");
            String desc = obj.optString("description", "");
            String applyCode = readTextIfExists(new File(dir, "apply.sh"));
            String revertCode = readTextIfExists(new File(dir, "revert.sh"));
            Bitmap icon = loadIcon(dir);
            List<String> overlays = new ArrayList<>();
            File ovDir = new File(dir, "overlays");
            if (ovDir.isDirectory()) {
                File[] pkgs = ovDir.listFiles();
                if (pkgs != null) {
                    for (File p : pkgs) {
                        if (p.isDirectory()) overlays.add(p.getName());
                    }
                }
            }
            return new ModuleInfo(id, name, version, author, desc, isEnabled(ctx, id),
                    applyCode, revertCode, icon, overlays);
        } catch (Throwable t) {
            return null;
        }
    }

    public static ModuleInfo installFromZip(Context ctx, InputStream is) throws IOException {
        File tmpDir = new File(ctx.getCacheDir(), "mod_stage_" + System.currentTimeMillis());
        if (!tmpDir.mkdirs()) throw new IOException("Cannot create staging dir");
        long totalBytes = 0L;
        try (ZipInputStream zis = new ZipInputStream(is)) {
            byte[] buf = new byte[8192];
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.isDirectory()) continue;
                String rel = entry.getName().replace('\\', '/');
                while (rel.startsWith("/")) rel = rel.substring(1);
                if (rel.contains("..") || rel.isEmpty()) continue;
                File dest = new File(tmpDir, rel);
                String canonBase = tmpDir.getCanonicalPath() + File.separator;
                if (!dest.getCanonicalPath().startsWith(canonBase)) continue;
                File parent = dest.getParentFile();
                if (parent != null && !parent.exists()) parent.mkdirs();
                try (FileOutputStream fos = new FileOutputStream(dest)) {
                    int n;
                    while ((n = zis.read(buf)) > 0) {
                        totalBytes += n;
                        if (totalBytes > MAX_TOTAL_BYTES) {
                            throw new IOException("Module archive exceeds 8 MB limit");
                        }
                        fos.write(buf, 0, n);
                    }
                }
            }
        } catch (IOException e) {
            deleteRecursive(tmpDir);
            throw e;
        }

        // Support zip wrapped in a single top-level folder
        File sourceDir = tmpDir;
        if (!new File(sourceDir, "module.json").exists()) {
            File[] children = tmpDir.listFiles();
            if (children != null && children.length == 1 && children[0].isDirectory()
                    && new File(children[0], "module.json").exists()) {
                sourceDir = children[0];
            }
        }
        File metaFile = new File(sourceDir, "module.json");
        if (!metaFile.exists()) {
            deleteRecursive(tmpDir);
            throw new IOException("module.json not found in archive");
        }

        String id;
        try {
            JSONObject obj = new JSONObject(readText(metaFile));
            id = sanitizeId(obj.optString("id", ""));
            if (id.isEmpty()) throw new IOException("module.json missing 'id'");
        } catch (IOException e) {
            deleteRecursive(tmpDir);
            throw e;
        } catch (Throwable t) {
            deleteRecursive(tmpDir);
            throw new IOException("Invalid module.json: " + t.getMessage());
        }

        File targetDir = new File(rootDir(ctx), id);
        if (targetDir.exists()) deleteRecursive(targetDir);
        copyRecursive(sourceDir, targetDir);
        deleteRecursive(tmpDir);
        ModuleInfo info = loadDir(ctx, targetDir);
        if (info == null) throw new IOException("Failed to parse installed module");
        return info;
    }

    public static ModuleInfo installBundledDebloat(Context ctx) throws IOException {
        try (InputStream is = ctx.getAssets().open("modules/cn_debloat.zip")) {
            return installFromZip(ctx, is);
        }
    }

    /** Seeds built-in modules once (or refreshes disabled bundled module on version bump). */
    public static void ensureBundledModules(Context ctx) {
        SharedPreferences sp = prefs(ctx);
        int ver = sp.getInt("bundled_debloat_ver", 0);
        if (ver >= 4) return;
        try {
            if (!isInstalled(ctx, "cn_debloat") || !isEnabled(ctx, "cn_debloat")) {
                installBundledDebloat(ctx);
            }
            sp.edit().putInt("bundled_debloat_ver", 4).apply();
        } catch (Throwable ignored) {}
    }

    public static void deleteModule(Context ctx, String id) {
        String safe = sanitizeId(id);
        prefs(ctx).edit().remove("en_" + safe).apply();
        deleteRecursive(new File(rootDir(ctx), safe));
    }

    /**
     * Builds the uid 1000 shell command to enable or disable a module.
     * Injects ui_print() and chooseport() helpers backed by ModuleSessionServer when streamPort > 0.
     */
    public static String buildToggleCommand(Context ctx, ModuleInfo mod, boolean enable, int streamPort) throws IOException {
        return buildToggleCommand(ctx, mod, enable, streamPort, false, null);
    }

    public static String buildToggleCommand(Context ctx, ModuleInfo mod, boolean enable,
                                            int streamPort, boolean skipSettingsOverlay) throws IOException {
        return buildToggleCommand(ctx, mod, enable, streamPort, skipSettingsOverlay, null);
    }

    public static String buildToggleCommand(Context ctx, ModuleInfo mod, boolean enable,
                                            int streamPort, boolean skipSettingsOverlay,
                                            String streamToken) throws IOException {
        StringBuilder sb = new StringBuilder();
        File modDir = new File(rootDir(ctx), mod.id);

        String preamble = "";
        if (streamPort > 0 && streamToken != null && !streamToken.isEmpty()) {
            preamble = "GCT_PORT=" + streamPort + "\n"
                    + "GCT_TOK=" + MainDeployHelper.singleQuote(streamToken) + "\n"
                    + "ui_print() { printf '%s\\n%s\\n' \"$GCT_TOK\" \"$*\" | toybox nc 127.0.0.1 $GCT_PORT 2>/dev/null || echo \"$*\"; }\n"
                    + "chooseport() { _r=$(printf '%s\\n__CHOOSEPORT__\\n' \"$GCT_TOK\" | toybox nc 127.0.0.1 $GCT_PORT 2>/dev/null); [ \"$_r\" = \"UP\" ] && return 0; return 1; }\n";
        } else {
            preamble = "ui_print() { echo \"$*\"; }\nchooseport() { return 0; }\n";
        }

        if (enable) {
            for (String pkg : mod.overlayPackages) {
                if (pkg == null || !pkg.matches("[a-zA-Z0-9._-]+")) continue;
                if (skipSettingsOverlay && "com.android.settings".equals(pkg)) continue;
                File pkgDir = new File(new File(modDir, "overlays"), pkg);
                if (!pkgDir.isDirectory()) continue;
                File stageDir = ctx.getExternalFilesDir(null);
                if (stageDir == null) {
                    stageDir = new File(Environment.getExternalStoragePublicDirectory(
                            Environment.DIRECTORY_DOWNLOADS), "gctune");
                }
                if (!stageDir.exists()) stageDir.mkdirs();
                File zipOut = new File(stageDir, "mod_" + mod.id + "_" + pkg + ".zip");
                zipDirectory(pkgDir, zipOut);
                String qZip = MainDeployHelper.singleQuote(zipOut.getAbsolutePath());
                String qDst = MainDeployHelper.singleQuote("/data/bbkcore/theme/" + pkg);
                sb.append("cp ").append(qZip)
                        .append(" ").append(qDst)
                        .append(" && chmod 644 ").append(qDst)
                        .append(" && rm -f ").append(qZip).append("; ");
                if ("com.android.systemui".equals(pkg)) {
                    sb.append("am crash com.android.systemui >/dev/null 2>&1; ");
                } else if (!"android".equals(pkg)) {
                    sb.append("am force-stop ").append(MainDeployHelper.singleQuote(pkg)).append(" >/dev/null 2>&1; ");
                }
            }
            if (!mod.applyCode.isEmpty()) {
                String full = preamble + mod.applyCode;
                String b64 = Base64.encodeToString(full.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
                sb.append("echo ").append(b64).append("|base64 -d|sh; ");
            }
            sb.append("echo MOD_OK:").append(mod.id).append(":ON");
        } else {
            for (String pkg : mod.overlayPackages) {
                if (pkg == null || !pkg.matches("[a-zA-Z0-9._-]+")) continue;
                if (skipSettingsOverlay && "com.android.settings".equals(pkg)) continue;
                sb.append("rm -f ").append(MainDeployHelper.singleQuote("/data/bbkcore/theme/" + pkg)).append("; ");
                if ("com.android.systemui".equals(pkg)) {
                    sb.append("am crash com.android.systemui >/dev/null 2>&1; ");
                } else if (!"android".equals(pkg)) {
                    sb.append("am force-stop ").append(MainDeployHelper.singleQuote(pkg)).append(" >/dev/null 2>&1; ");
                }
            }
            if (!mod.revertCode.isEmpty()) {
                String full = preamble + mod.revertCode;
                String b64 = Base64.encodeToString(full.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
                sb.append("echo ").append(b64).append("|base64 -d|sh; ");
            }
            sb.append("echo MOD_OK:").append(mod.id).append(":OFF");
        }
        return sb.toString();
    }

    /**
     * Collects &lt;string name="..."&gt; entries from overlays/&lt;pkg&gt;/theme_values.xml
     * of all enabled modules so they merge cleanly with Settings theme colors and About photo.
     */
    public static java.util.LinkedHashMap<String, String> collectOverlayStrings(
            Context ctx, String pkg, String overrideId, boolean overrideEnabled) {
        java.util.LinkedHashMap<String, String> out = new java.util.LinkedHashMap<>();
        File root = rootDir(ctx);
        File[] dirs = root.listFiles();
        if (dirs == null) return out;
        java.util.Arrays.sort(dirs, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        for (File dir : dirs) {
            if (!dir.isDirectory()) continue;
            String id = dir.getName();
            boolean enabled = (overrideId != null && overrideId.equals(id))
                    ? overrideEnabled : isEnabled(ctx, id);
            if (!enabled) continue;
            File xml = new File(new File(new File(dir, "overlays"), pkg), "theme_values.xml");
            if (!xml.isFile()) continue;
            parseThemeStrings(xml, out);
        }
        return out;
    }

    private static void parseThemeStrings(File xmlFile, java.util.Map<String, String> out) {
        try (FileInputStream fis = new FileInputStream(xmlFile)) {
            org.xmlpull.v1.XmlPullParser p = android.util.Xml.newPullParser();
            p.setInput(fis, "UTF-8");
            int ev = p.getEventType();
            while (ev != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                if (ev == org.xmlpull.v1.XmlPullParser.START_TAG && "string".equals(p.getName())) {
                    String name = p.getAttributeValue(null, "name");
                    if (name != null && !name.isEmpty()) {
                        String text = p.nextText();
                        if (text != null && !text.isEmpty()) {
                            out.put(name, text);
                        }
                    }
                }
                ev = p.next();
            }
        } catch (Throwable ignored) {}
    }

    private static Bitmap loadIcon(File dir) {
        for (String name : new String[]{"icon.png", "icon.webp", "icon.jpg"}) {
            File f = new File(dir, name);
            if (f.exists()) {
                Bitmap b = BitmapFactory.decodeFile(f.getAbsolutePath());
                if (b != null) return b;
            }
        }
        return null;
    }

    private static String sanitizeId(String raw) {
        if (raw == null) return "";
        return raw.replaceAll("[^a-zA-Z0-9._-]", "_");
    }

    private static String readTextIfExists(File f) {
        if (!f.exists() || f.length() > MAX_SCRIPT_BYTES) return "";
        try {
            return readText(f);
        } catch (Throwable t) {
            return "";
        }
    }

    private static String readText(File f) throws IOException {
        try (FileInputStream fis = new FileInputStream(f);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = fis.read(buf)) > 0) bos.write(buf, 0, n);
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static void zipDirectory(File dir, File outZip) throws IOException {
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(outZip))) {
            zipRec(dir, dir, zos);
        }
    }

    private static void zipRec(File root, File cur, ZipOutputStream zos) throws IOException {
        File[] list = cur.listFiles();
        if (list == null) return;
        byte[] buf = new byte[4096];
        for (File f : list) {
            if (f.isDirectory()) {
                zipRec(root, f, zos);
            } else {
                String rel = root.toURI().relativize(f.toURI()).getPath();
                zos.putNextEntry(new ZipEntry(rel));
                try (FileInputStream fis = new FileInputStream(f)) {
                    int n;
                    while ((n = fis.read(buf)) > 0) zos.write(buf, 0, n);
                }
                zos.closeEntry();
            }
        }
    }

    private static void copyRecursive(File src, File dst) throws IOException {
        if (src.isDirectory()) {
            if (!dst.exists()) dst.mkdirs();
            File[] kids = src.listFiles();
            if (kids != null) {
                for (File k : kids) copyRecursive(k, new File(dst, k.getName()));
            }
        } else {
            File p = dst.getParentFile();
            if (p != null && !p.exists()) p.mkdirs();
            try (FileInputStream in = new FileInputStream(src);
                 FileOutputStream out = new FileOutputStream(dst)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
        }
    }

    private static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) {
                for (File k : kids) deleteRecursive(k);
            }
        }
        f.delete();
    }
}
