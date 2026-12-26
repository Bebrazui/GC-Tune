package com.poc.gctune;

import android.app.WallpaperColors;
import android.app.WallpaperManager;
import android.content.Context;
import android.os.Build;
import android.util.Log;
import android.util.TypedValue;

import java.util.List;

/** Pure/Context-only deployment and color helpers extracted from Main. */
final class MainDeployHelper {
    private static volatile List<String[]> sAboutImgTargetsCache;

    private MainDeployHelper() {}

/**
     * Extracts dynamic Monet accent color from the wallpaper or system theme.
     * Falls back to a stylish Vivo emerald if wallpaper colors are unavailable.
     */
    static int getMonetPrimaryColor(Context ctx) {
        if (Build.VERSION.SDK_INT >= 27) {
            try {
                android.app.WallpaperManager wm = android.app.WallpaperManager.getInstance(ctx);
                if (wm != null) {
                    android.app.WallpaperColors wc = wm.getWallpaperColors(android.app.WallpaperManager.FLAG_SYSTEM);
                    if (wc != null && wc.getPrimaryColor() != null) {
                        return wc.getPrimaryColor().toArgb();
                    }
                }
            } catch (Throwable t) {
                Log.w("GCTune", "WallpaperColors probe failed: " + t);
            }
        }
        // Fallback to framework system accent or Vivo emerald
        try {
            android.util.TypedValue tv = new android.util.TypedValue();
            if (ctx.getTheme().resolveAttribute(android.R.attr.colorAccent, tv, true)) {
                return tv.data;
            }
        } catch (Throwable ignored) {}
        return 0xFF3D7D56;
    }

static String buildSettingsDeployCommand(String stagedZip, String settingsAction, String marker) {
        if (stagedZip == null) {
            return "rm -f /data/bbkcore/theme/com.android.settings "
                    + "&& { am force-stop com.android.settings 2>&1; sleep 0.3; "
                    + "am start -a " + settingsAction + " >/dev/null 2>&1 && echo " + marker + " || echo START_FAIL; } "
                    + "|| echo DEPLOY_FAIL;";
        }
        return "SRC='" + stagedZip + "'; "
                + "if [ ! -s \"$SRC\" ]; then "
                + "  for alt in /storage/emulated/0/Download/gctune/settings_theme.zip /sdcard/Download/gctune/settings_theme.zip /storage/emulated/0/Android/data/com.poc.gctune/files/settings_theme.zip; do "
                + "    [ -s \"$alt\" ] && SRC=\"$alt\" && break; "
                + "  done; "
                + "fi; "
                + "if [ ! -s \"$SRC\" ]; then echo DEPLOY_FAIL; echo SRC_MISSING; exit 1; fi; "
                + "TMP=/data/bbkcore/theme/com.android.settings.tmp; "
                + "rm -f \"$TMP\"; "
                + "{ cp \"$SRC\" \"$TMP\" 2>&1 || cat \"$SRC\" > \"$TMP\" 2>&1; }; "
                + "if [ ! -s \"$TMP\" ]; then cat \"$SRC\" > \"$TMP\" 2>&1; fi; "
                + "if [ ! -s \"$TMP\" ]; then echo DEPLOY_FAIL; echo SRC_LS=$(ls -l \"$SRC\" 2>&1); echo TMP_LS=$(ls -l \"$TMP\" 2>&1); rm -f \"$TMP\"; exit 1; fi; "
                + "chmod 644 \"$TMP\" "
                + "&& mv -f \"$TMP\" /data/bbkcore/theme/com.android.settings "
                + "&& { rm -f \"$SRC\"; am force-stop com.android.settings 2>/dev/null; sleep 0.3; "
                + "am start -a " + settingsAction + " >/dev/null 2>&1; echo " + marker + "; } "
                + "|| { rm -f \"$TMP\"; echo DEPLOY_FAIL; }";
    }

    /** Safely kills running app_process daemons without ever matching sh -c cmdlines. */
    static final String KILL_NAV_DAEMON =
            "for _p in $(pidof app_process app_process64 2>/dev/null); do "
            + "grep -qa NavAssistDaemon /proc/$_p/cmdline 2>/dev/null && kill $_p 2>/dev/null; done; ";
    static final String KILL_APK_DAEMON =
            "for _p in $(pidof app_process app_process64 2>/dev/null); do "
            + "grep -qa ApkInterceptDaemon /proc/$_p/cmdline 2>/dev/null && kill $_p 2>/dev/null; done; ";

    /** Single-quotes a string safely for POSIX sh. */
    /** Direct uid 1000 SettingsProvider write (bypasses Android 17 `settings put` NPE). */
    static String settingsPutCmd(String ns, String key, String value) {
        return "{ [ -f /data/bbkcore/theme/nav_assist.dex ] && app_process -Xms1m -Xmx16m -Xusejit:false -Djava.class.path=/data/bbkcore/theme/nav_assist.dex / SettingsHelper put "
                + singleQuote(ns) + " " + singleQuote(key) + " " + singleQuote(value)
                + " || settings put " + singleQuote(ns) + " " + singleQuote(key) + " " + singleQuote(value) + "; }";
    }

    /** Direct uid 1000 SettingsProvider delete (bypasses Android 17 `settings delete` NPE). */
    static String settingsDeleteCmd(String ns, String key) {
        return "{ [ -f /data/bbkcore/theme/nav_assist.dex ] && app_process -Xms1m -Xmx16m -Xusejit:false -Djava.class.path=/data/bbkcore/theme/nav_assist.dex / SettingsHelper delete "
                + singleQuote(ns) + " " + singleQuote(key)
                + " || settings delete " + singleQuote(ns) + " " + singleQuote(key) + "; }";
    }

    static String singleQuote(String s) {
        return "'" + (s == null ? "" : s).replace("'", "'\\''") + "'";
    }

static String buildPackageDeployCommand(String pkg, String stagedZip, String marker) {
        String target = "/data/bbkcore/theme/" + pkg;
        String qTarget = singleQuote(target);
        String reload = "com.android.systemui".equals(pkg)
                ? "am crash com.android.systemui >/dev/null 2>&1"
                : ("am force-stop " + singleQuote(pkg) + " >/dev/null 2>&1");
        if (stagedZip == null) {
            return "rm -f " + qTarget + " && " + reload + "; echo " + marker + ";";
        }
        String fname = "theme_" + pkg + ".zip";
        return "SRC=" + singleQuote(stagedZip) + "; "
                + "if [ ! -s \"$SRC\" ]; then "
                + "  for alt in " + singleQuote("/storage/emulated/0/Download/gctune/" + fname) + " "
                + singleQuote("/sdcard/Download/gctune/" + fname) + " "
                + singleQuote("/storage/emulated/0/Android/data/com.poc.gctune/files/" + fname) + "; do "
                + "    [ -s \"$alt\" ] && SRC=\"$alt\" && break; "
                + "  done; "
                + "fi; "
                + "if [ ! -s \"$SRC\" ]; then echo DEPLOY_FAIL; echo SRC_MISSING; exit 1; fi; "
                + "TMP=" + singleQuote(target + ".tmp") + "; "
                + "rm -f \"$TMP\"; "
                + "{ cp \"$SRC\" \"$TMP\" 2>&1 || cat \"$SRC\" > \"$TMP\" 2>&1; }; "
                + "if [ ! -s \"$TMP\" ]; then cat \"$SRC\" > \"$TMP\" 2>&1; fi; "
                + "if [ ! -s \"$TMP\" ]; then echo DEPLOY_FAIL; echo SRC_LS=$(ls -l \"$SRC\" 2>&1); echo TMP_LS=$(ls -l \"$TMP\" 2>&1); rm -f \"$TMP\"; exit 1; fi; "
                + "chmod 644 \"$TMP\" "
                + "&& mv -f \"$TMP\" " + qTarget + " "
                + "&& { rm -f \"$SRC\"; " + reload + "; echo " + marker + "; } "
                + "|| { rm -f \"$TMP\"; echo DEPLOY_FAIL; }";
    }

    /** Best-effort command to revert overlays, font backups, daemon, assistant and GameCube flags. */
    static String buildResetAllChangesCommand(Context ctx) {
        StringBuilder sb = new StringBuilder();
        // 1. Revert enabled modules (best-effort)
        try {
            java.util.List<ModuleManager.ModuleInfo> mods = ModuleManager.listModules(ctx);
            for (ModuleManager.ModuleInfo m : mods) {
                if (m.enabled && m.revertCode != null && !m.revertCode.trim().isEmpty()) {
                    sb.append(m.revertCode.trim()).append("; ");
                }
            }
        } catch (Throwable ignored) {}
        // 2. Restore font backups if present
        sb.append("for b in /data/vfonts/*.gctune-*.bak; do ");
        sb.append("[ -f \"$b\" ] || continue; ");
        sb.append("orig=\"${b%%.gctune-*}\"; ");
        sb.append("[ -n \"$orig\" ] && cp -p \"$b\" \"$orig\" >/dev/null 2>&1 && rm -f \"$b\"; done; ");
        // 3. Disable custom APK installer & stop daemons (matches app_process only, never sh -c)
        sb.append(KILL_NAV_DAEMON);
        sb.append(KILL_APK_DAEMON);
        sb.append("gp=$(cat /data/bbkcore/theme/.gctw.pid 2>/dev/null); ");
        sb.append("case $gp in ''|*[!0-9]*) ;; *) grep -q gctw /proc/$gp/cmdline 2>/dev/null && (sleep 1; kill $gp 2>/dev/null) </dev/null >/dev/null 2>&1 & ;; esac; ");
        // 4. Remove GC Tune overlays & state files
        sb.append("rm -f /data/bbkcore/theme/com.android.settings /data/bbkcore/theme/com.android.settings.tmp ");
        sb.append("/data/bbkcore/theme/com.android.systemui /data/bbkcore/theme/com.android.systemui.tmp ");
        sb.append("/data/bbkcore/theme/com.bbk.launcher2 /data/bbkcore/theme/com.bbk.launcher2.tmp ");
        sb.append("/data/bbkcore/theme/android /data/bbkcore/theme/android.tmp ");
        sb.append("/data/bbkcore/theme/com.vivo.upslide /data/bbkcore/theme/com.vivo.upslide.tmp ");
        sb.append("/data/bbkcore/theme/.gct_nav.on /data/bbkcore/theme/.gct_nav.pid /data/bbkcore/theme/.gct_nav.target /data/bbkcore/theme/.gct_nav.log ");
        sb.append("/data/bbkcore/theme/.gct_unfreeze.uids ");
        sb.append("/data/bbkcore/theme/.gct_apk.on /data/bbkcore/theme/.gct_apk.pid ");
        sb.append("/data/bbkcore/theme/.gctw.pid /data/bbkcore/theme/.gctw.sh /data/bbkcore/theme/.gctw.last; ");
        // 5. Restore stock assistant & BlueLM/Jovi packages
        sb.append("cmd role clear-role-holders --user 0 android.app.role.ASSISTANT >/dev/null 2>&1; ");
        sb.append(settingsPutCmd("global", "system_navigation_wake_up_switch", "1")).append(" >/dev/null 2>&1; ");
        sb.append("for p in com.vivo.ai.copilot com.vivo.ai.copilot.shortcut.component com.vivo.ai.gptagent com.vivo.agent com.vivo.assistant com.vivo.launchercopilot com.vivo.voicewakeup com.vivo.voicerecognition; do ");
        sb.append("pm enable \"$p\" >/dev/null 2>&1; done; ");
        // 6. Restore Game Cube updater component & appops
        sb.append("pm enable com.vivo.gamecube/com.vivo.upgradelibrary.common.upgrademode.install.silenttiming.MyPackageInstallReceiver >/dev/null 2>&1; ");
        sb.append("cmd appops set com.vivo.gamecube REQUEST_INSTALL_PACKAGES default >/dev/null 2>&1; ");
        // 7. Clear pending channel settings while nav_assist.dex is still available
        sb.append(settingsDeleteCmd("secure", "gc_tune_cmd")).append(" >/dev/null 2>&1; ");
        sb.append(settingsDeleteCmd("system", "gc_tune_ack")).append(" >/dev/null 2>&1; ");
        sb.append("rm -f /data/bbkcore/theme/nav_assist.dex; ");
        // 8. Reload affected UI packages
        sb.append("am force-stop com.android.settings >/dev/null 2>&1; ");
        sb.append("am force-stop com.bbk.launcher2 >/dev/null 2>&1; ");
        sb.append("am crash com.android.systemui >/dev/null 2>&1; ");
        sb.append("echo GCTUNE_RESET_DONE");
        return sb.toString();
    }

    /**
     * Resolves the real About-card drawable(s) inside the installed Settings APK.
     * Resource names differ between OriginOS versions (e.g. about_phone_origin_os_img
     * on older ROMs, about_phone_origin_os_rom16 on OriginOS 6), and aapt2 shortens
     * file names (CJo.webp, bqd.webp, ...). Each target is {entryName, fullPath, shortName}.
     */
    static java.util.List<String[]> resolveAboutImgTargets(Context ctx) {
        java.util.List<String[]> cached = sAboutImgTargetsCache;
        if (cached != null && !cached.isEmpty()) return cached;
        java.util.List<String[]> out = new java.util.ArrayList<>();
        try {
            android.content.res.Resources sRes = ctx.getPackageManager()
                    .getResourcesForApplication("com.android.settings");
            java.util.LinkedHashSet<Integer> ids = new java.util.LinkedHashSet<>();
            String[] candidates = {
                    "about_phone_origin_os_rom16",
                    "about_phone_origin_os_rom17",
                    "about_phone_origin_os_rom18",
                    "about_phone_origin_os_img",
                    "about_phone_origin_os_rom15",
                    "about_phone_origin_os_rom14",
                    "about_phone_origin_os_rom13",
                    "about_phone_origin_os_rom13_0",
                    "about_phone_origin_os"
            };
            for (String n : candidates) {
                int id = sRes.getIdentifier(n, "drawable", "com.android.settings");
                if (id != 0) ids.add(id);
            }
            if (ids.isEmpty()) {
                // Unknown future/older name: scan all drawables of Settings for the family.
                int probe = 0;
                for (String pn : new String[]{
                        "about_phone_origin_os_rom16", "about_phone_origin_os_img",
                        "ic_about_phone", "vivo_about_phone_arrow", "ic_settings"
                }) {
                    probe = sRes.getIdentifier(pn, "drawable", "com.android.settings");
                    if (probe != 0) break;
                }
                if (probe != 0) {
                    int base = probe & 0xFFFF0000;
                    for (int i = 0; i < 0x10000; i++) {
                        int id = base | i;
                        String rn;
                        try {
                            rn = sRes.getResourceName(id);
                        } catch (Throwable t) {
                            continue;
                        }
                        int slash = rn.indexOf('/');
                        if (slash < 0) continue;
                        String type = rn.substring(0, slash);
                        String nm = rn.substring(slash + 1);
                        if (!type.endsWith("drawable")) continue;
                        boolean aboutOrigin = nm.startsWith("about_phone_origin_os")
                                || (nm.contains("about_phone") && nm.contains("origin"));
                        if (!aboutOrigin) continue;
                        if (nm.endsWith("_bg")) continue;
                        ids.add(id);
                    }
                }
            }
            for (int id : ids) {
                String rn = null;
                try {
                    rn = sRes.getResourceName(id);
                } catch (Throwable ignored) {}
                String entryName = rn;
                if (entryName != null) {
                    int slash = entryName.indexOf('/');
                    if (slash >= 0) entryName = entryName.substring(slash + 1);
                }
                if (entryName != null && entryName.endsWith("_bg")) continue;
                TypedValue tv = new TypedValue();
                try {
                    sRes.getValue(id, tv, true);
                } catch (Throwable ignored) {
                    continue;
                }
                if (tv.string == null) continue;
                String fullPath = tv.string.toString().replace('\\', '/');
                while (fullPath.startsWith("/")) fullPath = fullPath.substring(1);
                if (fullPath.isEmpty()) continue;
                int slash2 = fullPath.lastIndexOf('/');
                String shortName = slash2 >= 0 ? fullPath.substring(slash2 + 1) : fullPath;
                if (entryName == null || entryName.isEmpty()) entryName = shortName;
                boolean dup = false;
                for (String[] t : out) {
                    if (t[0].equals(entryName)) { dup = true; break; }
                }
                if (!dup) out.add(new String[]{entryName, fullPath, shortName});
            }
        } catch (Throwable ignored) {}
        if (out.isEmpty()) {
            out.add(new String[]{"about_phone_origin_os_img", "res/CJo.webp", "CJo.webp"});
        }
        sAboutImgTargetsCache = out;
        return out;
    }

    /** Resolves *_bg glow/blur drawable(s) behind the stock About-card banner. */
    static java.util.List<String[]> resolveAboutImgBgTargets(Context ctx) {
        java.util.List<String[]> out = new java.util.ArrayList<>();
        try {
            android.content.res.Resources sRes = ctx.getPackageManager()
                    .getResourcesForApplication("com.android.settings");
            java.util.LinkedHashSet<Integer> ids = new java.util.LinkedHashSet<>();
            for (String[] t : resolveAboutImgTargets(ctx)) {
                int id = sRes.getIdentifier(t[0] + "_bg", "drawable", "com.android.settings");
                if (id != 0) ids.add(id);
            }
            String[] candidates = {
                    "about_phone_origin_os_img_bg",
                    "about_phone_origin_os_rom16_bg",
                    "about_phone_origin_os_rom17_bg",
                    "about_phone_origin_os_rom18_bg",
                    "about_phone_origin_os_rom15_bg",
                    "about_phone_origin_os_rom14_bg",
                    "about_phone_origin_os_bg"
            };
            for (String n : candidates) {
                int id = sRes.getIdentifier(n, "drawable", "com.android.settings");
                if (id != 0) ids.add(id);
            }
            for (int id : ids) {
                String rn = null;
                try { rn = sRes.getResourceName(id); } catch (Throwable ignored) {}
                String entryName = rn;
                if (entryName != null) {
                    int slash = entryName.indexOf('/');
                    if (slash >= 0) entryName = entryName.substring(slash + 1);
                }
                TypedValue tv = new TypedValue();
                try { sRes.getValue(id, tv, true); } catch (Throwable ignored) { continue; }
                if (tv.string == null) continue;
                String fullPath = tv.string.toString().replace('\\', '/');
                while (fullPath.startsWith("/")) fullPath = fullPath.substring(1);
                if (fullPath.isEmpty()) continue;
                int slash2 = fullPath.lastIndexOf('/');
                String shortName = slash2 >= 0 ? fullPath.substring(slash2 + 1) : fullPath;
                if (entryName == null || entryName.isEmpty()) entryName = shortName;
                boolean dup = false;
                for (String[] t : out) {
                    if (t[0].equals(entryName)) { dup = true; break; }
                }
                if (!dup) out.add(new String[]{entryName, fullPath, shortName});
            }
        } catch (Throwable ignored) {}
        return out;
    }

}
