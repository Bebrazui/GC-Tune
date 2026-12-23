package com.poc.gctune;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Base64;
import android.view.WindowManager;

import androidx.activity.ComponentActivity;

import com.poc.gctune.ui.ApkInstallerCallbacks;
import com.poc.gctune.ui.ApkInstallerHost;
import com.poc.gctune.ui.ApkInstallerUiState;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Standalone Material 3 Expressive installer for .apk, .apks/.apkm and .xapk.
 * Executes privileged pm install-create / install-write / install-commit calls
 * through GC Tune's uid 1000 ChannelService daemon.
 */
public class ApkInstallerActivity extends ComponentActivity {

    private static final String PKG = "com.poc.gctune";
    private static final String ACK_KEY = "gc_tune_ack";
    private static final String RC_MARK = "__RC__";
    private static final Pattern RC_PAT = Pattern.compile(RC_MARK + "(-?\\d+)\\s*$");
    private static final int REQ_PICK_PKG = 3001;

    private final ApkInstallerUiState uiState = new ApkInstallerUiState();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private ExecutorService exec;

    private ApkInstallerBackend.ParsedPackage currentPkg;
    private String pendingAction = ""; // "install" | "default_on" | "default_off"
    private boolean busy = false;
    private int ackSeq = 2000000;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleHelper.attach(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        exec = Executors.newSingleThreadExecutor();
        ackSeq = getSharedPreferences("gctune_m3", MODE_PRIVATE).getInt("apk_ack_seq", 2000000);
        android.content.SharedPreferences sp = getSharedPreferences("gctune_m3", MODE_PRIVATE);
        uiState.setAllowDowngrade(sp.getBoolean("apk_opt_downgrade", false));
        uiState.setBypassLowTargetSdk(sp.getBoolean("apk_opt_bypass_sdk", true));
        uiState.setGrantAllPermissions(sp.getBoolean("apk_opt_grant_all", false));
        uiState.setAllowTest(sp.getBoolean("apk_opt_test", false));
        uiState.setDefaultInstallerEnabled(ApkInstallerBackend.isDefaultInstallerEnabled(this));

        ApkInstallerHost.mount(this, uiState, new ApkInstallerCallbacks() {
            @Override
            public void onBack() {
                finish();
            }

            @Override
            public void onPickFile() {
                pickPackageFile();
            }

            @Override
            public void onInstall() {
                startInstall();
            }

            @Override
            public void onOpenInstalledApp() {
                openInstalledApp();
            }

            @Override
            public void onToggleDowngrade(boolean v) {
                uiState.setAllowDowngrade(v);
                getSharedPreferences("gctune_m3", MODE_PRIVATE).edit().putBoolean("apk_opt_downgrade", v).apply();
            }

            @Override
            public void onToggleBypassTargetSdk(boolean v) {
                uiState.setBypassLowTargetSdk(v);
                getSharedPreferences("gctune_m3", MODE_PRIVATE).edit().putBoolean("apk_opt_bypass_sdk", v).apply();
            }

            @Override
            public void onToggleGrantAll(boolean v) {
                uiState.setGrantAllPermissions(v);
                getSharedPreferences("gctune_m3", MODE_PRIVATE).edit().putBoolean("apk_opt_grant_all", v).apply();
            }

            @Override
            public void onToggleAllowTest(boolean v) {
                uiState.setAllowTest(v);
                getSharedPreferences("gctune_m3", MODE_PRIVATE).edit().putBoolean("apk_opt_test", v).apply();
            }

            @Override
            public void onToggleDefaultInstaller(boolean enable) {
                toggleDefaultInstaller(enable);
            }
        });

        handleIncomingIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingIntent(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        uiState.setDefaultInstallerEnabled(ApkInstallerBackend.isDefaultInstallerEnabled(this));
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (busy) {
            ChannelService.stop(this);
            ChannelService.cb = null;
        }
        if (exec != null) exec.shutdownNow();
        // Clean up temp files when activity closes normally
        if (isFinishing() && !busy) {
            ApkInstallerBackend.clearStage(this);
        }
    }

    private void handleIncomingIntent(Intent intent) {
        if (intent == null) return;
        Uri data = intent.getData();
        boolean isOverlay = data != null || intent.getBooleanExtra("overlay_mode", false);
        uiState.setOverlayMode(isOverlay);
        if (data != null && !busy) {
            String origName = intent.getStringExtra("orig_name");
            parseUri(data, origName);
        }
    }

    private void pickPackageFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "application/vnd.android.package-archive",
                "application/zip",
                "application/octet-stream",
                "*/*"
        });
        try {
            startActivityForResult(i, REQ_PICK_PKG);
        } catch (Throwable t) {
            uiState.setStatusError(true);
            uiState.setStatusText("Error: " + t.getMessage());
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_PKG && resultCode == RESULT_OK
                && data != null && data.getData() != null) {
            parseUri(data.getData());
        }
    }

    private void parseUri(final Uri uri) {
        parseUri(uri, null);
    }

    private void parseUri(final Uri uri, final String overrideName) {
        uiState.setParsing(true);
        uiState.setHasPackage(false);
        uiState.setInstallSuccess(false);
        uiState.setStatusText("");
        uiState.setStatusError(false);

        exec.execute(() -> {
            try {
                final ApkInstallerBackend.ParsedPackage pkg = ApkInstallerBackend.parse(this, uri, overrideName);
                handler.post(() -> {
                    currentPkg = pkg;
                    uiState.setParsing(false);
                    uiState.setHasPackage(true);
                    uiState.setFormatLabel(pkg.format.name());
                    uiState.setFileName(pkg.fileName);
                    uiState.setAppLabel(pkg.appLabel);
                    uiState.setPackageName(pkg.packageName);
                    uiState.setVersionName(pkg.versionName);
                    uiState.setVersionCode(pkg.versionCode);
                    uiState.setInstalledVersionName(pkg.installedVersionName);
                    uiState.setInstalledVersionCode(pkg.installedVersionCode);
                    uiState.setInstallKind(pkg.installKind);
                    uiState.setTotalSizeText(ApkInstallerBackend.formatSize(pkg.totalBytes));
                    uiState.setSplitCount(pkg.splitCount);
                    uiState.setObbCount(pkg.obbCount);
                    uiState.setIcon(pkg.icon);
                    uiState.setPermissions(pkg.permissions);
                    if (pkg.installKind == ApkInstallerBackend.InstallKind.DOWNGRADE) {
                        uiState.setAllowDowngrade(true);
                    }
                });
            } catch (Throwable t) {
                handler.post(() -> {
                    uiState.setParsing(false);
                    uiState.setHasPackage(false);
                    uiState.setStatusError(true);
                    uiState.setStatusText(getString(R.string.apk_parse_err, t.getMessage()));
                });
            }
        });
    }

    private void startInstall() {
        if (busy || currentPkg == null) return;
        ApkInstallerBackend.InstallOptions opts = new ApkInstallerBackend.InstallOptions();
        opts.allowDowngrade = uiState.getAllowDowngrade();
        opts.bypassLowTargetSdk = uiState.getBypassLowTargetSdk();
        opts.grantAllPermissions = uiState.getGrantAllPermissions();
        opts.allowTest = uiState.getAllowTest();

        String cmd = ApkInstallerBackend.buildInstallCommand(currentPkg, opts);
        pendingAction = "install";
        uiState.setInstalling(true);
        uiState.setInstallSuccess(false);
        uiState.setStatusError(false);
        uiState.setStatusText(getString(R.string.apk_installing));
        runUid1000(cmd);
    }

    private String stageNavDex() {
        java.io.File dir = getExternalFilesDir(null);
        if (dir == null) {
            dir = android.os.Environment.getExternalStoragePublicDirectory(
                    android.os.Environment.DIRECTORY_DOWNLOADS);
        }
        dir.mkdirs();
        java.io.File dst = new java.io.File(dir, ".gct_nav.dex");
        try (java.io.InputStream in = getAssets().open("nav_assist.dex");
             java.io.FileOutputStream fos = new java.io.FileOutputStream(dst)) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
            fos.flush();
        } catch (Throwable t) {
            return null;
        }
        //noinspection ResultOfMethodCallIgnored
        dst.setReadable(true, false);
        return dst.getAbsolutePath();
    }

    private void toggleDefaultInstaller(boolean enable) {
        if (busy) return;
        pendingAction = enable ? "default_on" : "default_off";
        uiState.setDefaultInstallerBusy(true);
        uiState.setStatusError(false);
        uiState.setStatusText("");
        String stagedDex = enable ? stageNavDex() : null;
        runUid1000(ApkInstallerBackend.buildDefaultInstallerCommand(enable, stagedDex));
    }

    private void runUid1000(String rawCmd) {
        String c = rawCmd.trim();
        if (!c.endsWith(";") && !c.endsWith("&")) c = c + ";";

        final int curAck = ++ackSeq;
        getSharedPreferences("gctune_m3", MODE_PRIVATE).edit().putInt("apk_ack_seq", curAck).apply();

        String body = "b=$({ " + c
                + " echo " + RC_MARK + "$?; } 2>&1 | base64 -w 0 | head -c 8000);"
                + "b=${b:-Cg==};"
                + "se=$( { settings put system " + ACK_KEY + " " + curAck + "\\|$b 2>&1; echo RC$?; } | base64 -w 0);"
                + "se=${se:-Cg==};"
                + "am broadcast -p " + PKG + " -a com.poc.gctune.ACK --ei n " + curAck
                + " --es o $b --es e $se >/dev/null 2>&1";

        boolean daemon = getSharedPreferences("gctune_m3", MODE_PRIVATE).getBoolean("daemon_on", true);
        String payload = "x$(" + body + ")";
        setWinTitle(payload);

        try {
            Settings.Secure.putString(getContentResolver(), "gc_tune_cmd", body);
        } catch (Throwable ignored) {}

        busy = true;
        boolean daemonAlive = ChannelService.wakeSocket();
        uiState.setShowHint(!daemonAlive);

        ChannelService.cb = (ok, blob) -> handler.post(() -> onCommandDone(ok, blob));
        long deadline = System.currentTimeMillis() + 90_000L;
        ChannelService.start(this, curAck, PKG + "/" + payload, deadline, daemon);
    }

    private void onCommandDone(boolean ok, String blob) {
        busy = false;
        uiState.setShowHint(false);
        setWinTitle("GC Tune");
        ChannelService.cb = null;

        int rc = -1;
        String out = "";
        if (ok && blob != null) {
            try {
                out = new String(Base64.decode(blob, Base64.DEFAULT), StandardCharsets.UTF_8);
            } catch (Throwable t) {
                out = blob;
            }
            Matcher m = RC_PAT.matcher(out);
            if (m.find()) {
                try { rc = Integer.parseInt(m.group(1)); } catch (Throwable ignored) {}
                out = out.substring(0, m.start()).trim();
            } else {
                out = out.trim();
            }
        }

        DiagLogger.log("ApkInstaller", "action=" + pendingAction + " ok=" + ok + " rc=" + rc);

        if ("install".equals(pendingAction)) {
            uiState.setInstalling(false);
            if (ok && rc == 0 && (out.isEmpty() || out.contains("Success"))) {
                uiState.setInstallSuccess(true);
                uiState.setStatusError(false);
                uiState.setStatusText(getString(R.string.apk_install_ok));
                ApkInstallerBackend.clearStage(this);
                clearInbox();
            } else if (!ok) {
                uiState.setStatusError(true);
                uiState.setStatusText(getString(R.string.console_failed));
            } else {
                uiState.setStatusError(true);
                uiState.setStatusText(out.isEmpty() ? ("Exit code " + rc) : out);
            }
        } else if ("default_on".equals(pendingAction) || "default_off".equals(pendingAction)) {
            boolean wantOn = "default_on".equals(pendingAction);
            uiState.setDefaultInstallerBusy(false);
            if (ok && rc == 0) {
                ApkInstallerBackend.setDefaultInstallerPref(this, wantOn);
                uiState.setDefaultInstallerEnabled(wantOn);
            } else if (!ok) {
                uiState.setStatusError(true);
                uiState.setStatusText(getString(R.string.console_failed));
            } else {
                uiState.setStatusError(true);
                uiState.setStatusText(out.isEmpty() ? ("Exit code " + rc) : out);
            }
        }
        pendingAction = "";
    }

    private void openInstalledApp() {
        if (currentPkg == null || currentPkg.packageName.isEmpty()) return;
        try {
            Intent launch = getPackageManager().getLaunchIntentForPackage(currentPkg.packageName);
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(launch);
            }
        } catch (Throwable ignored) {}
    }

    private void clearInbox() {
        try {
            java.io.File dir = getExternalFilesDir("apk_inbox");
            if (dir == null || !dir.isDirectory()) return;
            java.io.File[] files = dir.listFiles();
            if (files == null) return;
            for (java.io.File f : files) {
                if (f.getName().startsWith("incoming")) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            }
        } catch (Throwable ignored) {}
    }

    private void setWinTitle(String t) {
        try {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.setTitle(t);
            getWindow().setAttributes(lp);
        } catch (Throwable ignored) {}
    }
}
