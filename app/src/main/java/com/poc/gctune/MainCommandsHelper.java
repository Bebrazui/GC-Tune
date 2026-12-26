package com.poc.gctune;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;

/** File staging and shell command builders extracted from Main. */
final class MainCommandsHelper {
    private MainCommandsHelper() {}

/** API 29+: public Download/gctune/theme.itz via MediaStore (no storage permission). */
    static String copyToDownloads(Context ctx, Uri src, String name, String stageDir, long[] outBytes) throws Exception {
        ContentResolver r = ctx.getContentResolver();
        String rel = Environment.DIRECTORY_DOWNLOADS + "/" + stageDir;

        Cursor old = r.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                new String[]{MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME,
                        MediaStore.MediaColumns.RELATIVE_PATH},
                MediaStore.MediaColumns.DISPLAY_NAME + "=? AND "
                        + MediaStore.MediaColumns.RELATIVE_PATH + "=?",
                new String[]{name, rel + "/"}, null);
        if (old != null) {
            while (old.moveToNext()) {
                try {
                    r.delete(ContentUris.withAppendedId(
                            MediaStore.Downloads.EXTERNAL_CONTENT_URI, old.getLong(0)), null, null);
                } catch (Throwable ignored) {}
            }
            old.close();
        }

        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        v.put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream");
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, rel);
        Uri out = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
        if (out == null) throw new Exception("MediaStore insert failed");

        outBytes[0] = 0;
        InputStream in = r.openInputStream(src);
        if (in == null) throw new Exception("источник недоступен");
        OutputStream os = r.openOutputStream(out);
        if (os == null) {
            in.close();
            throw new Exception("хранилище недоступно");
        }
        try {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                os.write(buf, 0, n);
                outBytes[0] += n;
            }
            os.flush();
        } finally {
            try { os.close(); } catch (Throwable ignored) {}
            try { in.close(); } catch (Throwable ignored) {}
        }

        String path = null;
        Cursor q = r.query(out, new String[]{MediaStore.MediaColumns.DATA}, null, null, null);
        if (q != null) {
            if (q.moveToFirst()) path = q.getString(0);
            q.close();
        }
        if (path == null || path.isEmpty()) {
            path = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                    + "/" + stageDir + "/" + name;
        }
        return path;
    }

/** Copy into Download/gctune/font.ttf — the location uid 1000 can read. */
    static String copyFontToDownloads(Context ctx, ContentResolver cr, Uri src, String fontStageDir, String fontStageName) throws Exception {
        String rel = Environment.DIRECTORY_DOWNLOADS + "/" + fontStageDir;

        // a previous font.ttf would make MediaStore rename the row ("font (1).ttf")
        Cursor old = cr.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                new String[]{MediaStore.MediaColumns._ID},
                MediaStore.MediaColumns.DISPLAY_NAME + "=? AND "
                        + MediaStore.MediaColumns.RELATIVE_PATH + "=?",
                new String[]{fontStageName, rel + "/"}, null);
        if (old != null) {
            while (old.moveToNext()) {
                try {
                    cr.delete(ContentUris.withAppendedId(
                            MediaStore.Downloads.EXTERNAL_CONTENT_URI, old.getLong(0)), null, null);
                } catch (Throwable ignored) {}
            }
            old.close();
        }

        ContentValues cv = new ContentValues();
        cv.put(MediaStore.MediaColumns.DISPLAY_NAME, fontStageName);
        cv.put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream");
        cv.put(MediaStore.MediaColumns.RELATIVE_PATH, rel);
        Uri dst = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
        if (dst == null) throw new Exception("MediaStore insert failed");
        try (InputStream in = cr.openInputStream(src)) {
            if (in == null) throw new Exception("источник недоступен");
            try (OutputStream out = cr.openOutputStream(dst)) {
                if (out == null) throw new Exception("хранилище недоступно");
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
        }
        String path = null;
        Cursor q = cr.query(dst, new String[]{MediaStore.MediaColumns.DATA}, null, null, null);
        if (q != null) {
            if (q.moveToFirst()) path = q.getString(0);
            q.close();
        }
        if (path == null || path.isEmpty()) {
            File dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            path = new File(dl, fontStageDir + "/" + fontStageName).getAbsolutePath();
        }
        return path;
    }

/**
     * Install command: probes the staged source (and verifies its md5 against the one
     * computed at staging time, so a stale file is reported instead of silently used),
     * replaces every .itz inside the theme package's .../T directory only, verifies
     * each copy, then restarts iTheme and opens it. Package name is derived from the
     * .dwd path letters - no hard-coded device, theme or file names.
     */
    static String themeCommand(String pkg, String stageDir, String stageName, String stagedPath, String stagedMd5) {
        String src = (stagedPath == null ? "" : stagedPath).replace("'", "");
        String expect = stagedMd5 == null ? "" : stagedMd5;
        return "EXPECT=" + expect + "; S=; for p in '" + src + "'"
                + " /storage/emulated/0/Download/" + stageDir + "/" + stageName
                + " /sdcard/Download/" + stageDir + "/" + stageName
                + " /storage/emulated/0/Android/data/" + pkg + "/files/" + stageName
                + "; do [ -r \"$p\" ] && S=\"$p\" && break; done;"
                + "if [ -z \"$S\" ]; then echo SRC_UNREADABLE;"
                + " else A=$(md5sum \"$S\" | cut -d' ' -f1);"
                + " if [ -n \"$EXPECT\" ] && [ \"$A\" != \"$EXPECT\" ]; then echo SRC_STALE:$A;"
                + " else echo SRC_OK;"
                + " LIST=$(find /data/bbkcore -name '*.itz' -path '*/T/*' 2>/dev/null);"
                + " if [ -z \"$LIST\" ]; then echo NO_THEME_FOUND;"
                + " else T1=$(echo \"$LIST\" | head -n1); P=${T1%/*}; P=${P%/*}; P=${P##*/.dwd/};"
                + " LE=$(echo \"$P\" | tr -d /);"
                + " pkg=$(pm list packages 2>/dev/null | sed 's/^package://' | while read q;"
                + " do [ \"$(echo \"$q\" | tr -d .)\" = \"$LE\" ] && echo \"$q\"; done | head -n1);"
                + " case \"$pkg\" in *.*.*) am force-stop \"$pkg\";; esac;"
                + " echo \"$LIST\" | while read T; do ERR=$(cat \"$S\" > \"$T\" 2>&1);"
                + " B=$(md5sum \"$T\" 2>/dev/null | cut -d' ' -f1);"
                + " if [ \"$A\" = \"$B\" ]; then echo OK:$T; else echo \"FAIL:$T $ERR\"; fi; done;"
                + " echo FOUND=$(echo \"$LIST\" | wc -l);"
                + " case \"$pkg\" in *.*.*) "
                + " ACT=$(cmd package resolve-activity --brief -c android.intent.category.LAUNCHER \"$pkg\" 2>/dev/null | tail -n1);"
                + " echo ACT=$ACT;"
                + " O=$(am start -n \"$ACT\" 2>&1 | tail -n3); echo \"$O\";"
                + " echo \"$O\" | grep -q Starting && echo APP_OPENED || {"
                + " M=$(monkey -p \"$pkg\" -c android.intent.category.LAUNCHER 1 2>&1 | tail -n2); echo \"$M\";"
                + " echo \"$M\" | grep -q 'Events injected' && echo APP_OPENED || echo APP_FAILED; };;"
                + " *) echo NO_pkg;; esac;"
                + " fi; fi; fi";
    }

/**
     * Icon recolor command: the uid 1000 channel copies the rendered PNGs into
     * /data/bbkcore/theme/icons/ and restarts the launcher once. The
     * theme_icons_style_explore flip is done by the app itself (see
     * toggleIconsStyle) because "settings put" in the channel NPEs in
     * AppOpsService (no calling package). A lock file aborts duplicate runs
     * (a second copy raced the first one and deleted icons after they were
     * copied — that is why many apps stayed uncolored). chown is omitted on
     * purpose: uid 1000 has no CAP_CHOWN and the launcher reads the files
     * anyway; all diagnostic noise is suppressed so the output stays parseable.
     */
    static String iconsCommand(Context ctx, int iconsColor) {
        final StringBuilder sb = new StringBuilder();
        sb.append("COLOR=").append(String.format("#%06X", iconsColor & 0xFFFFFF)).append(";");
        sb.append("SRC=").append(ctx.getExternalFilesDir(null).getAbsolutePath()).append("/icons;");
        sb.append("TD=/data/bbkcore/theme;");
        sb.append("LOCK=$TD/.icons_gctune_lock;");
        // Stale locks must die: the lock is a directory and the old "find
        // -mmin -delete" probe is not supported by every toybox build, which
        // left "предыдущая установка ещё идёт" hanging forever. Age is checked
        // with stat/date (both always available), stale (>3 min) is removed.
        sb.append("if ! mkdir $LOCK 2>/dev/null; then ");
        sb.append("ts=$(stat -c %Y $LOCK 2>/dev/null); now=$(date +%s); ");
        sb.append("if [ -n \"$ts\" ] && [ $((now-ts)) -gt 180 ]; then ");
        sb.append("rm -rf $LOCK 2>/dev/null; mkdir $LOCK 2>/dev/null || { echo BUSY; exit 0; }; ");
        sb.append("else echo BUSY; exit 0; fi; fi;");
        sb.append("trap 'rmdir $LOCK 2>/dev/null' EXIT;");
        // icons are rendered by the app into $SRC before this command runs.
        sb.append("echo SRC_ICONS=$(ls \"$SRC\" 2>/dev/null | wc -l);");
        // 1) stage the new icons first so nothing is half-swapped if we bail out
        sb.append("NEW=$TD/.icons_gctune_new;");
        sb.append("rm -rf $NEW 2>/dev/null; mkdir -p $NEW;");
        sb.append("for f in \"$SRC\"/*.png; do [ -f \"$f\" ] && cp \"$f\" $NEW/ 2>&1 || true; done;");
        sb.append("[ -n \"$(ls -A $NEW)\" ] || { echo NO_ICONS; rm -rf $NEW; exit 0; };");
        // 2) The launcher keys its icon cache on theme_icons_style_explore —
        // without a flip it keeps serving the OLD bitmaps for already-cached
        // apps and only "new" icons get recolored (that is why recoloring was
        // partial). Origin Icons purges the cache the same way: empty the icon
        // dir, flip the style around restarts, THEN install the icons and
        // restart once more. The user's own style value is restored at the end
        // (one more observer reload, now with the new icons in place).
        sb.append("OLD=$(settings get system theme_icons_style_explore 2>/dev/null);");
        sb.append("rm -rf $TD/icons 2>/dev/null;");
        sb.append(MainDeployHelper.settingsPutCmd("system", "theme_icons_style_explore", "1")).append(" >/dev/null 2>&1 || echo SET_STYLE_FAIL;");
        sb.append(MainDeployHelper.settingsPutCmd("global", "theme_icons_style_explore", "1")).append(" >/dev/null 2>&1 || true;");
        sb.append("am force-stop com.bbk.launcher2;");
        sb.append("am start -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null 2>&1; sleep 1;");
        sb.append("echo FLIP=$(settings get system theme_icons_style_explore 2>/dev/null);");
        sb.append(MainDeployHelper.settingsPutCmd("system", "theme_icons_style_explore", "2")).append(" >/dev/null 2>&1 || true;");
        sb.append(MainDeployHelper.settingsPutCmd("global", "theme_icons_style_explore", "2")).append(" >/dev/null 2>&1 || true;");
        sb.append("am force-stop com.bbk.launcher2;");
        sb.append("am start -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null 2>&1; sleep 1;");
        sb.append(MainDeployHelper.settingsPutCmd("system", "theme_icons_style_explore", "1")).append(" >/dev/null 2>&1 || true;");
        sb.append(MainDeployHelper.settingsPutCmd("global", "theme_icons_style_explore", "1")).append(" >/dev/null 2>&1 || true;");
        sb.append("am force-stop com.bbk.launcher2;");
        sb.append("am start -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null 2>&1; sleep 1;");
        // 4) install the new icons while the launcher just reloaded with an
        // empty theme dir, then bring it up for real
        sb.append("mkdir -p $TD/icons 2>&1 || echo MKDIR_ICONS_FAIL;");
        sb.append("for f in $NEW/*.png; do [ -f \"$f\" ] && cp \"$f\" $TD/icons/ 2>&1 || echo \"CP_ICON_FAIL:$f\"; done;");
        sb.append("rm -rf $NEW;");
        sb.append("chmod -R 777 $TD/icons 2>&1 || echo CHMOD_ICONS_FAIL;");
        sb.append("restorecon -RF $TD/icons 2>&1 || echo RESTORECON_ICONS_FAIL;");
        sb.append("N=$(ls $TD/icons 2>/dev/null | wc -l);");
        sb.append("if [ -n \"$OLD\" ] && [ \"$OLD\" != null ]; then ");
        sb.append("if [ -f /data/bbkcore/theme/nav_assist.dex ]; then ");
        sb.append("app_process -Xms1m -Xmx16m -Xusejit:false -Djava.class.path=/data/bbkcore/theme/nav_assist.dex / SettingsHelper put system theme_icons_style_explore \"$OLD\" >/dev/null 2>&1; ");
        sb.append("app_process -Xms1m -Xmx16m -Xusejit:false -Djava.class.path=/data/bbkcore/theme/nav_assist.dex / SettingsHelper put global theme_icons_style_explore \"$OLD\" >/dev/null 2>&1; ");
        sb.append("else settings put system theme_icons_style_explore \"$OLD\" >/dev/null 2>&1; ");
        sb.append("settings put global theme_icons_style_explore \"$OLD\" >/dev/null 2>&1; fi; fi;");
        sb.append("am force-stop com.bbk.launcher2;");
        sb.append("am start -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null 2>&1;");
        sb.append("sleep 2;");
        sb.append("echo APPLIED_ICONS=$N;");
        sb.append("echo APPLIED;");
        return sb.toString();
    }

}
