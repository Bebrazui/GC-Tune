package com.poc.gctune;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.os.Environment;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Theme XML/ZIP builder helpers extracted from Main. */
final class MainThemeHelper {
    private MainThemeHelper() {}

static int blendArgb(int base, int overlay, float ratio) {
        float inv = 1f - ratio;
        int r = Math.round(Color.red(base) * inv + Color.red(overlay) * ratio);
        int g = Math.round(Color.green(base) * inv + Color.green(overlay) * ratio);
        int b = Math.round(Color.blue(base) * inv + Color.blue(overlay) * ratio);
        return Color.argb(0xFF, r, g, b);
    }

static void appendXmlColor(StringBuilder sb, String name, int argb) {
        sb.append("  <color name=\"").append(name).append("\">#")
                .append(String.format(java.util.Locale.US, "%08x", argb))
                .append("</color>\n");
    }

static String escapeXmlText(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

static byte[] readFileBytes(File f) throws IOException {
        byte[] buf = new byte[(int) f.length()];
        try (java.io.FileInputStream fis = new java.io.FileInputStream(f)) {
            int off = 0;
            while (off < buf.length) {
                int r = fis.read(buf, off, buf.length - off);
                if (r < 0) break;
                off += r;
            }
        }
        return buf;
    }

static void putZipBytes(ZipOutputStream zos, java.util.Set<String> written,
                                   String entry, byte[] data) throws IOException {
        if (entry == null || entry.isEmpty() || !written.add(entry)) return;
        zos.putNextEntry(new ZipEntry(entry));
        zos.write(data);
        zos.closeEntry();
    }

static byte[] bytesForImageExt(String name, byte[] png, byte[] webp, byte[] jpg) {
        String l = name.toLowerCase(java.util.Locale.US);
        if (l.endsWith(".png")) return png;
        if (l.endsWith(".jpg") || l.endsWith(".jpeg")) return jpg != null ? jpg : png;
        return webp;
    }

static String buildSettingsThemeXml(Context ctx, android.content.SharedPreferences prefs, int stColor, java.util.LinkedHashMap<String, String> strMap) {
        boolean colorActive = prefs.getBoolean("st_theme_active", false);
                if (!colorActive && strMap.isEmpty()) return null;

        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<vivo_theme_values>\n");
        if (colorActive) {
            int rgb = prefs.getInt("st_color", stColor) & 0xFFFFFF;
            int cFull = 0xFF000000 | rgb;
            int c4d = 0x4D000000 | rgb;
            int c33 = 0x33000000 | rgb;
            int c66 = 0x66000000 | rgb;
            String[] fullNames = {
                    "primary_color_overlay", "primary_color_overlay_night",
                    "settings_theme_color", "settings_primary_color", "vivo_theme_primary_color",
                    "switch_accent_color", "theme_accent", "icon_accent",
                    "color_accent_selector", "preference_fallback_accent_color",
                    "accent_material_dark", "accent_material_light",
                    "settingslib_accent_device_default_dark", "settingslib_accent_device_default_light",
                    "settingslib_accent_primary_device_default", "settingslib_colorAccentPrimary", "settingslib_dialog_accent",
                    "m3_sys_color_dark_primary", "m3_sys_color_light_primary",
                    "m3_sys_color_dynamic_dark_primary", "m3_sys_color_dynamic_light_primary", "materialColorPrimary",
                    "originui_vcomponents_moveboolbutton_ring_endColor_rom15_0",
                    "originui_vcomponents_moveboolbutton_ring_endColor_day_mode_rom15_0",
                    "originui_vcomponents_moveboolbutton_ring_endColor_night_mode_rom15_0",
                    "originui_vcomponents_moveboolbutton_ring_endColor_rom14_0",
                    "originui_vcomponents_moveboolbutton_ring_endColor_day_mode_rom14_0",
                    "originui_vcomponents_moveboolbutton_ring_endColor_night_mode_rom14_0",
                    "originui_vcomponents_moveboolbutton_ring_endColor_rom13_5",
                    "originui_vcomponents_moveboolbutton_loading_ring_endColor_rom15_0",
                    "originui_vcomponents_vmoveboolbutton_ring_endColor_vos7_0",
                    "originui_vcomponents_vmoveboolbutton_ring_endColor_vos6_0",
                    "originui_vcomponents_vmoveboolbutton_material_color",
                    "originui_vcomponents_vmoveboolbutton_material_color_day",
                    "originui_vcomponents_vmoveboolbutton_material_color_night",
                    "originui_vmoveboolbutton_ring_end_color_rom13_5",
                    "originui_seekbar_color_seekbar_progress_rom13_5",
                    "originui_seekbar_color_seekbar_progress_vos5_0",
                    "originui_seekbar_progress_color_vos6_0",
                    "originui_seekbar_progress_color_vos7_0",
                    "originui_seekbar_color_seekbar_thumb_rom13_5",
                    "originui_seekbar_color_seekbar_thumb_rom16_0",
                    "originui_seekbar_color_seekbar_thumb_vos7_0",
                    "originui_seekbar_thumb_color_rom13_5",
                    "originui_seekbar_thumb_color_vos6_0",
                    "originui_seekbar_track_gradient_startColor_rom13_5",
                    "originui_seekbar_track_gradient_endColor_rom13_5",
                    "originui_seekbar_track_gradient_startColor_rom15_0",
                    "originui_seekbar_track_gradient_endColor_rom15_0",
                    "originui_seekbar_track_gradient_startColor_rom16_0",
                    "originui_seekbar_track_gradient_endColor_rom16_0",
                    "originui_seekbar_track_gradient_endColor_vos7_0",
                    "originui_progressbar_circle_color_rom14_0",
                    "originui_progressbar_circle_color_rom15_0",
                    "originui_progressbar_circle_color_rom16_0",
                    "originui_progressbar_circle_color_vos7_0",
                    "originui_progressbar_horizontal_progress_rom13_5",
                    "originui_progressbar_horizontal_progress_rom15_0",
                    "originui_progressbar_horizontal_progress_vos7_0",
                    "originui_selection_checkbox_frame_color_rom13_5",
                    "originui_selection_checkbox_frame_color_rom15_0",
                    "originui_selection_checkbox_frame_color_rom16_0",
                    "originui_selection_radio_frame_color_rom13_5",
                    "originui_selection_radio_frame_color_rom15_0",
                    "originui_selection_radio_frame_color_rom16_0",
                    "originui_dialog_btn_mark_text_color",
                    "originui_dialog_btn_mark_text_night_color",
                    "originui_vlistpopupwindow_item_mark_color_rom13_5",
                    "originui_vscrollbar_fastThumbDrawable_color_rom16_0",
                    "originui_vtablayout_button_item_select_color_rom15_0",
                    "originui_vtablayout_item_select_color_rom15_0",
                    "originui_vtablayout_item_select_color_rom16_0",
                    "originui_vtablayout_item_indicator_color_rom13_0",
                    "switch_ring_endColor"
            };
            for (String n : fullNames) appendXmlColor(sb, n, cFull);

            String[] alpha4dNames = {
                    "settings_theme_color_30",
                    "switch_bg_endColor",
                    "originui_vcomponents_moveboolbutton_bg_endColor_rom15_0",
                    "originui_vcomponents_moveboolbutton_bg_endColor_night_mode_rom15_0",
                    "originui_vcomponents_moveboolbutton_loading_endColor_rom15_0",
                    "originui_vcomponents_vmoveboolbutton_bg_endColor_vos7_0",
                    "originui_vcomponents_vmoveboolbutton_bg_endColor_vos6_0"
            };
            for (String n : alpha4dNames) appendXmlColor(sb, n, c4d);

            appendXmlColor(sb, "originui_vcomponents_moveboolbutton_bg_endColor_day_mode_rom15_0", c33);

            String[] alpha66Names = {
                    "originui_vcomponents_moveboolbutton_bg_endColor_rom14_0",
                    "originui_vcomponents_moveboolbutton_bg_endColor_day_mode_rom14_0",
                    "originui_vcomponents_moveboolbutton_bg_endColor_night_mode_rom14_0",
                    "originui_vcomponents_moveboolbutton_bg_endColor_rom13_5",
                    "originui_vmoveboolbutton_bg_end_color_rom13_5"
            };
            for (String n : alpha66Names) appendXmlColor(sb, n, c66);

            boolean night = (ctx.getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
            if (prefs.getBoolean("st_tint_bg", true)) {
                int bg = night ? blendArgb(0xFF000000, cFull, 0.11f) : blendArgb(0xFFF5F5F7, cFull, 0.10f);
                int card = night ? blendArgb(0xFF000000, cFull, 0.22f) : blendArgb(0xFFFFFFFF, cFull, 0.06f);
                for (String n : new String[]{
                        "origin_settings_bg", "origin_settings_bg_rom13",
                        "background_color_rom15_0", "dashboard_background_color",
                        "preference_card_background_rom15_0",
                        "settings_preference_card_background_color",
                        "settings_preference_card_background_color_overlay",
                        "settings_preference_card_background_color_overlay_night",
                        "originui_vtoolbar_background_color_black_style_rom15_0",
                        "originui_vtoolbar_background_color_black_style_nonight_rom15_0",
                        "originui_vtoolbar_background_color_black_style_nonight_cardstyle_rom15_0",
                        "vigour_shadow_dark_background",
                        "vivo_card_style_bg_root_view_color",
                        "originui_vsearchview_bg_card_style_color_rom13_0",
                        "originui_vsearchview_bg_color_rom13_0",
                        "originui_vsearchview_result_background_light_rom13_0",
                        "originui_bottomnavigationview_background_color_cardstyle_rom15_0",
                        "originui_bottomnavigationview_background_color_rom13_5",
                        "originui_bottomnavigationview_background_color_vos6_0",
                        "originui_vtoolbar_aiosbg_color_black_style_nonight_rom15_0",
                        "originui_vblur_linearlayout_background_color_black_style_nonight_rom15_0"
                }) {
                    appendXmlColor(sb, n, bg);
                }
                for (String n : new String[]{
                        "originui_vclickdrawable_card_default_background",
                        "settings_dashboard_preference_background",
                        "vivo_item_widget_background_color",
                        "vivo_item_widget_background_color_rom_14",
                        "originui_vsearchview_2_content_background_color_rom16_0"
                }) {
                    appendXmlColor(sb, n, card);
                }
            }
            if (prefs.getBoolean("st_tint_text", true)) {
                int textCol = night ? blendArgb(cFull, 0xFFFFFFFF, 0.45f) : blendArgb(cFull, 0xFF000000, 0.35f);
                for (String n : new String[]{
                        "originui_vlistitem_content_title_color_rom16_0",
                        "originui_vlistitem_content_title_color_rom14_0",
                        "originui_vlistitem_content_title_color_rom13_0",
                        "originui_vlistitem_content_title_color_vos7_0",
                        "settings_preference_title_color_overlay",
                        "settings_preference_title_color_overlay_night",
                        "vivo_title_color",
                        "origin_settings_content",
                        "origin_phone_title",
                        "originui_vtoolbar_title_text_color_rom16_0",
                        "originui_g2_color_rom16_0",
                        "originui_vsearchview_2_right_button_color_rom16_0",
                        "vivo_settings_icon_in_breathing"
                }) {
                    appendXmlColor(sb, n, textCol);
                }
                for (String n : new String[]{
                        "originui_vlistitem_arrow_color_rom16_0",
                        "originui_vlistitem_arrow_color_rom15_0",
                        "settings_preference_arrow_color_overlay",
                        "settings_preference_arrow_color_overlay_night",
                        "origin_vertical_split_line"
                }) {
                    appendXmlColor(sb, n, cFull);
                }
            }
        }
        for (java.util.Map.Entry<String, String> en : strMap.entrySet()) {
            sb.append("  <string name=\"").append(escapeXmlText(en.getKey())).append("\">")
                    .append(escapeXmlText(en.getValue())).append("</string>\n");
        }
        sb.append("</vivo_theme_values>\n");
        return sb.toString();
    }

/** Builds unified /data/bbkcore/theme/com.android.settings zip (values + photo if active), or returns null to remove it. */
    static String stageUnifiedSettingsThemeZip(Context ctx, android.content.SharedPreferences prefs, String stageDir, String xml) throws IOException {
        // xml provided by caller
        boolean imgActive = prefs.getBoolean("about_img_active", false);
        File actPng = new File(ctx.getFilesDir(), "about_card_active.png");
        File actWebp = new File(ctx.getFilesDir(), "about_card_active.webp");
        if (!actPng.exists() || !actWebp.exists()) imgActive = false;
        if (xml == null && !imgActive) return null;

        File dir = ctx.getExternalFilesDir(null);
        if (dir == null) {
            dir = new File(Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS), stageDir);
        }
        dir.mkdirs();
        File zipFile = new File(dir, "settings_theme.zip");
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zipFile))) {
            if (xml != null) {
                zos.putNextEntry(new ZipEntry("theme_values.xml"));
                zos.write(xml.getBytes("UTF-8"));
                zos.closeEntry();
            }
            if (imgActive) {
                byte[] pngBytes = readFileBytes(actPng);
                byte[] webpBytes = readFileBytes(actWebp);
                File actJpg = new File(ctx.getFilesDir(), "about_card_active.jpg");
                byte[] jpgBytes = actJpg.exists() ? readFileBytes(actJpg) : null;
                java.util.List<String[]> targets = MainDeployHelper.resolveAboutImgTargets(ctx);
                java.util.LinkedHashSet<String> written = new java.util.LinkedHashSet<>();
                String[] prefixes = {"", "res/", "drawable/", "res/drawable/",
                        "res/drawable-sw360dp-xxxhdpi/", "res/drawable-sw360dp-xxhdpi/",
                        "res/drawable-sw360dp-xhdpi/", "res/drawable-sw360dp-hdpi/",
                        "drawable-sw360dp-xxxhdpi/", "drawable-sw360dp-xxhdpi/",
                        "drawable-xxxhdpi/", "drawable-xxhdpi/"};
                for (String[] t : targets) {
                    String entryName = t[0];
                    String fullPath = t[1];
                    String shortName = t[2];
                    // Exact resource path from Settings.apk (e.g. res/bqd.webp)
                    putZipBytes(zos, written, fullPath,
                            bytesForImageExt(fullPath, pngBytes, webpBytes, jpgBytes));
                    for (String p : prefixes) {
                        String en = p + shortName;
                        putZipBytes(zos, written, en,
                                bytesForImageExt(en, pngBytes, webpBytes, jpgBytes));
                    }
                    for (String ext : new String[]{".png", ".webp"}) {
                        byte[] data = ".png".equals(ext) ? pngBytes : webpBytes;
                        for (String p : prefixes) {
                            putZipBytes(zos, written, p + entryName + ext, data);
                        }
                    }
                }
                // Legacy alias for old OriginOS versions where the drawable name
                // was about_phone_origin_os_img and the theme loader matched the name.
                for (String p : prefixes) {
                    putZipBytes(zos, written, p + "about_phone_origin_os_img.png", pngBytes);
                    putZipBytes(zos, written, p + "about_phone_origin_os_img.webp", webpBytes);
                }
                // Replace stock blurred glow (*_bg) with a transparent drawable
                // of the exact stock dimensions so Settings' yh.x.D() layout math
                // keeps the model title offset intact.
                java.util.List<String[]> bgTargets = MainDeployHelper.resolveAboutImgBgTargets(ctx);
                if (!bgTargets.isEmpty()) {
                    int bgW = 1440, bgH = 995;
                    try {
                        android.content.res.Resources sRes = ctx.getPackageManager()
                                .getResourcesForApplication("com.android.settings");
                        for (String[] t : bgTargets) {
                            int id = sRes.getIdentifier(t[0], "drawable", "com.android.settings");
                            if (id == 0) continue;
                            android.graphics.BitmapFactory.Options bo = new android.graphics.BitmapFactory.Options();
                            bo.inJustDecodeBounds = true;
                            android.graphics.BitmapFactory.decodeResource(sRes, id, bo);
                            if (bo.outWidth > 100 && bo.outHeight > 100) {
                                bgW = bo.outWidth;
                                bgH = bo.outHeight;
                                break;
                            }
                        }
                    } catch (Throwable ignored) {}
                    android.graphics.Bitmap blank = android.graphics.Bitmap.createBitmap(
                            bgW, bgH, android.graphics.Bitmap.Config.ARGB_8888);
                    java.io.ByteArrayOutputStream tPngOut = new java.io.ByteArrayOutputStream();
                    blank.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, tPngOut);
                    byte[] tPng = tPngOut.toByteArray();
                    java.io.ByteArrayOutputStream tWebpOut = new java.io.ByteArrayOutputStream();
                    android.graphics.Bitmap.CompressFormat tFmt = android.os.Build.VERSION.SDK_INT >= 30
                            ? android.graphics.Bitmap.CompressFormat.WEBP_LOSSLESS
                            : android.graphics.Bitmap.CompressFormat.WEBP;
                    blank.compress(tFmt, 100, tWebpOut);
                    byte[] tWebp = tWebpOut.toByteArray();
                    blank.recycle();
                    for (String[] t : bgTargets) {
                        String entryName = t[0];
                        String fullPath = t[1];
                        String shortName = t[2];
                        putZipBytes(zos, written, fullPath,
                                bytesForImageExt(fullPath, tPng, tWebp, null));
                        for (String p : prefixes) {
                            String en = p + shortName;
                            putZipBytes(zos, written, en,
                                    bytesForImageExt(en, tPng, tWebp, null));
                        }
                        for (String ext : new String[]{".png", ".webp"}) {
                            byte[] data = ".png".equals(ext) ? tPng : tWebp;
                            for (String p : prefixes) {
                                putZipBytes(zos, written, p + entryName + ext, data);
                            }
                        }
                    }
                    for (String p : prefixes) {
                        putZipBytes(zos, written, p + "about_phone_origin_os_img_bg.png", tPng);
                        putZipBytes(zos, written, p + "about_phone_origin_os_img_bg.webp", tWebp);
                    }
                }
            }
        }
        //noinspection ResultOfMethodCallIgnored
        zipFile.setReadable(true, false);
        return zipFile.getAbsolutePath();
    }

static String stagePackageThemeZip(Context ctx, String stageDir, String pkg, boolean includeTint, int stColor, android.content.SharedPreferences strPrefs, boolean modOverlayOverrideOn, String modOverlayOverrideId) throws IOException {
        java.util.LinkedHashMap<String, String> strs =
                ModuleManager.collectOverlayStrings(ctx, pkg, modOverlayOverrideId, modOverlayOverrideOn);
        for (java.util.Map.Entry<String, ?> en : strPrefs.getAll().entrySet()) {
            Object v = en.getValue();
            if (v instanceof String) {
                String trimmed = ((String) v).trim();
                if (!trimmed.isEmpty()) strs.put(en.getKey(), trimmed);
            }
        }
        if (strs.isEmpty() && !includeTint) return null;
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<vivo_theme_values>\n");
        if (includeTint) {
            String hex = String.format("#%06X", stColor & 0xFFFFFF);
            String[] colorKeys = {
                    "colorPrimary", "colorAccent", "accent_device_default_light",
                    "accent_device_default_dark", "vivo_theme_primary_color",
                    "primary_color", "theme_primary_color", "qs_tile_active_color"
            };
            for (String k : colorKeys) {
                sb.append("    <color name=\"").append(k).append("\">").append(hex).append("</color>\n");
            }
        }
        for (java.util.Map.Entry<String, String> en : strs.entrySet()) {
            sb.append("    <string name=\"").append(escapeXmlText(en.getKey())).append("\">")
                    .append(escapeXmlText(en.getValue())).append("</string>\n");
        }
        sb.append("</vivo_theme_values>\n");

        File dir = ctx.getExternalFilesDir(null);
        if (dir == null) {
            dir = new File(Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS), stageDir);
        }
        dir.mkdirs();
        File zipFile = new File(dir, "theme_" + pkg + ".zip");
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zipFile))) {
            zos.putNextEntry(new ZipEntry("theme_values.xml"));
            zos.write(sb.toString().getBytes("UTF-8"));
            zos.closeEntry();
        }
        //noinspection ResultOfMethodCallIgnored
        zipFile.setReadable(true, false);
        return zipFile.getAbsolutePath();
    }

}
