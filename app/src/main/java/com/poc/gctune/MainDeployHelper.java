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
                + "rm -f \"$TMP\" "
                + "&& cp \"$SRC\" \"$TMP\" "
                + "&& chmod 644 \"$TMP\" "
                + "&& test -s \"$TMP\" "
                + "&& mv -f \"$TMP\" /data/bbkcore/theme/com.android.settings "
                + "&& { rm -f \"$SRC\"; am force-stop com.android.settings 2>/dev/null; sleep 0.3; "
                + "am start -a " + settingsAction + " >/dev/null 2>&1; echo " + marker + "; } "
                + "|| { rm -f \"$TMP\"; echo DEPLOY_FAIL; }";
    }

static String buildPackageDeployCommand(String pkg, String stagedZip, String marker) {
        String target = "/data/bbkcore/theme/" + pkg;
        String reload = "com.android.systemui".equals(pkg)
                ? "am crash com.android.systemui >/dev/null 2>&1"
                : ("am force-stop " + pkg + " >/dev/null 2>&1");
        if (stagedZip == null) {
            return "rm -f '" + target + "' && " + reload + "; echo " + marker + ";";
        }
        String fname = "theme_" + pkg + ".zip";
        return "SRC='" + stagedZip + "'; "
                + "if [ ! -s \"$SRC\" ]; then "
                + "  for alt in '/storage/emulated/0/Download/gctune/" + fname + "' '/sdcard/Download/gctune/" + fname + "' '/storage/emulated/0/Android/data/com.poc.gctune/files/" + fname + "'; do "
                + "    [ -s \"$alt\" ] && SRC=\"$alt\" && break; "
                + "  done; "
                + "fi; "
                + "if [ ! -s \"$SRC\" ]; then echo DEPLOY_FAIL; echo SRC_MISSING; exit 1; fi; "
                + "TMP='" + target + ".tmp'; "
                + "rm -f \"$TMP\" "
                + "&& cp \"$SRC\" \"$TMP\" "
                + "&& chmod 644 \"$TMP\" "
                + "&& test -s \"$TMP\" "
                + "&& mv -f \"$TMP\" '" + target + "' "
                + "&& { rm -f \"$SRC\"; " + reload + "; echo " + marker + "; } "
                + "|| { rm -f \"$TMP\"; echo DEPLOY_FAIL; }";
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

}
