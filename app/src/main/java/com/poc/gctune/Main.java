package com.poc.gctune;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.TextWatcher;
import android.text.style.AbsoluteSizeSpan;
import android.text.style.ForegroundColorSpan;
import android.util.Base64;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.ComponentActivity;

import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.slider.Slider;
import com.poc.gctune.ui.CompatProbeState;
import com.poc.gctune.ui.CompatSnapshot;
import com.poc.gctune.ui.ComposeHosts;
import com.poc.gctune.ui.ConsoleLogItem;
import com.poc.gctune.ui.DeviceCompat;
import com.poc.gctune.ui.FileInstallCallbacks;
import com.poc.gctune.ui.FileInstallUiState;
import com.poc.gctune.ui.IconShapeOption;
import com.poc.gctune.ui.IconsCallbacks;
import com.poc.gctune.ui.IconsUiState;
import com.poc.gctune.ui.MainShellCallbacks;
import com.poc.gctune.ui.MainUiState;
import com.poc.gctune.ui.MiscCallbacks;
import com.poc.gctune.ui.MiscUiState;
import com.poc.gctune.ui.ModuleRowItem;
import com.poc.gctune.ui.ModulesCallbacks;
import com.poc.gctune.ui.ModulesHost;
import com.poc.gctune.ui.ModulesUiState;
import com.poc.gctune.ui.SettingsStringRowItem;
import com.poc.gctune.ui.SettingsThemeCallbacks;
import com.poc.gctune.ui.SettingsThemeUiState;
import com.poc.gctune.ui.SubScreenHosts;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * GC Tune - minimal terminal on top of the Game Cube uid1000 command channel.
 *
 * The command is smuggled into the SurfaceFlinger layer name; FpsManager runs
 *   sh -c  dumpsys SurfaceFlinger --latency "<layer>"
 * so the $(...) block executes as uid 1000. Its stdout+stderr are base64
 * encoded and parked in Settings.System (gc_tune_ack = "N|base64"), which the
 * poller decodes back into the console.
 */
public class Main extends ComponentActivity {

    private static final String PKG = "com.poc.gctune";
    private static final String ACK_KEY = "gc_tune_ack";

    /**
     * Bootstrap of the uid1000 watcher, prepended to every payload while the
     * daemon toggle is on. No-op when a watcher is already alive (orphaned
     * watcher = ppid 1, "gctw" in cmdline). The watcher blocks on
     * `logcat -T 1 -s GCTune:I` - idle cost is exactly zero - and on a WAKE
     * line runs `dumpsys SurfaceFlinger --latency "<our layer>"`, which
     * re-parses the layer name and executes the payload as uid1000, byte
     * identical to the Game Cube panel path. Lives until reboot; the next
     * panel pull after a reboot respawns it.
     *
     * Detection: /proc/[pid]/cmdline is scanned directly instead of ps ARGS -
     * no column-width truncation, no dependency on the toybox ps version, the
     * whole argv is read. A live watcher is any process whose cmdline carries
     * the W marker but not the exec-chain marker X. X is spelled with an
     * interrupted double quote (`--""latency com.poc`) so the literal string
     * `--latency com.poc` never appears in our own cmdline: the daemon
     * recognises itself by W, correctly excludes the sh/dumpsys exec chain
     * (whose argv really does contain `--latency com.poc.gctune/x...`), and
     * the detection never self-collides.
     *
     * Spawn race: each candidate waits 0.3s (so a racing twin's exec is
     * already visible in /proc), then only the lowest gctw pid survives -
     * exit 0 if someone older exists. Pids are handed out in spawn order, so
     * the older candidate is always the smaller number and exactly one
     * watcher reaches the pipeline.
     *
     * Read loop: `logcat -T 1` starts at the tail of the buffer, so stale
     * WAKE lines are never replayed on (re)start. The dumpsys re-exec is put
     * into the background, so a hung dumpsys cannot stall the read loop or
     * block the pipe (SIGPIPE/backpressure). If logcat itself dies (chatty
     * trim, logd restart) the loop sleeps 5s before re-attaching - no busy
     * spin burning CPU.
     *
     * Note: this string sits inside the layer name, i.e. inside the $( ... )
     * block that FpsManager expands within double quotes. The shell parses
     * $( ... ) as an independent context, so quoting here is safe; the user
     * command itself still goes through executeCurrentCommand's " -> ' pass.
     */
    private static final String SELF_GRANTS =
            "cmd deviceidle whitelist +com.poc.gctune >/dev/null 2>&1;"
            + "pm grant com.poc.gctune android.permission.WRITE_SECURE_SETTINGS >/dev/null 2>&1;"
            + "cmd appops set com.poc.gctune RUN_IN_BACKGROUND allow >/dev/null 2>&1;"
            + "cmd appops set com.poc.gctune START_FOREGROUND allow >/dev/null 2>&1;"
            + "cmd appops set com.poc.gctune MANAGE_EXTERNAL_STORAGE allow >/dev/null 2>&1;";

    private static final String DAEMON_BOOT =
            "W=gctw;P=/data/bbkcore/theme/.gctw.pid;ex=0;"
            // Single-instance check via lock file ONLY - no /proc cmdline scan.
            // Scanning /proc was fatal: the launching shell's own cmdline
            // contains "W=gctw" (the payload text itself), so ex was always 1
            // and setsid never ran. Toybox sh has no $PPID either, so any
            // self-PID trickery fails. Lock file is the only reliable way:
            // if the recorded PID is still alive, the daemon exists.
            + "[ -f $P ]&&{ o=$(cat $P 2>/dev/null);"
            + "[ -n \"$o\" ]&&grep -q gctw /proc/$o/cmdline 2>/dev/null&&ex=1; };"
            + "if [ $ex = 1 ];then :;else setsid sh -c 'W=gctw;P=/data/bbkcore/theme/.gctw.pid;H=/data/bbkcore/theme/.gctw.sh;"
            + "trap : HUP PIPE;"
            // Escape GameCube's per-process cgroup so killProcessGroup/freezer won't kill us.
            + "for cg in /sys/fs/cgroup/system/uid_1000/cgroup.procs /sys/fs/cgroup/uid_1000/cgroup.procs /dev/cpuctl/cgroup.procs; do "
            + "[ -w \"$cg\" ]&&echo $$ >\"$cg\" 2>/dev/null&&break; done;"
            // Daemon owns the lock: write our own real PID before entering the loop.
            + "echo $$ >$P 2>/dev/null;"
            // Write deduplicating wake handler (reads gc_tune_cmd only; ignores socket input).
            + "echo bj0kKHNldHRpbmdzIGdldCBzZWN1cmUgZ2NfdHVuZV9jbWQgMj4vZGV2L251bGwpO1sgLW4gIiRuIiBdJiZbICIkbiIgIT0gbnVsbCBdJiZ7IGw9JChjYXQgL2RhdGEvYmJrY29yZS90aGVtZS8uZ2N0dy5sYXN0IDI+L2Rldi9udWxsKTtbICIkbiIgIT0gIiRsIiBdJiZ7IHByaW50ZiAlcyAiJG4iID4vZGF0YS9iYmtjb3JlL3RoZW1lLy5nY3R3Lmxhc3QgMj4vZGV2L251bGw7c2ggLWMgIiRuIiA8L2Rldi9udWxsID4vZGV2L251bGwgMj4mMSAmIH07IH0K|base64 -d >$H 2>/dev/null;"
            // Whitelist GC Tune in Doze and auto-grant permissions as uid 1000
            + SELF_GRANTS
            // Prevent silent self-update of Game Cube so the channel isn't patched unexpectedly
            + "pm disable com.vivo.gamecube/com.vivo.upgradelibrary.common.upgrademode.install.silenttiming.MyPackageInstallReceiver >/dev/null 2>&1;"
            + "cmd appops set com.vivo.gamecube REQUEST_INSTALL_PACKAGES deny >/dev/null 2>&1;"
            // Auto-start unified uid 1000 daemon (nav bar assist and/or APK interceptor) in a single ART VM
            // First kill any legacy standalone ApkInterceptDaemon left over from older versions.
            + "pkill -f com.poc.gctune.ApkInterceptDaemon >/dev/null 2>&1;"
            + "if [ -f /data/bbkcore/theme/nav_assist.dex ]&&([ -f /data/bbkcore/theme/.gct_nav.on ]||[ -f /data/bbkcore/theme/.gct_apk.on ]);then "
            + "np=$(cat /data/bbkcore/theme/.gct_nav.pid /data/bbkcore/theme/.gct_apk.pid 2>/dev/null|head -n 1);"
            + "if [ -z \"$np\" ]||! grep -q NavAssist /proc/$np/cmdline 2>/dev/null;then "
            + "setsid app_process -Xms1m -Xmx16m -Xusejit:false -Djava.class.path=/data/bbkcore/theme/nav_assist.dex / NavAssistDaemon </dev/null >/data/bbkcore/theme/.gct_nav.log 2>&1 & fi;fi;"
            + "while :;do toybox netcat -s 127.0.0.1 -p 19998 -L sh $H </dev/null >/dev/null 2>&1;sleep 2;done' >/dev/null 2>&1 </dev/null & fi;";
    private static final String BENIGN_TITLE = "GC Tune";
    private static final int REQ_IMPORT_FILE = 2001;
    private static final int REQ_PICK_ITZ = 2002;
    private static final int REQ_PICK_FONT = 2003;
    private static final int REQ_PICK_ABOUT_IMG = 2004;
    private static final int REQ_EXPORT_SETTINGS_PRESET = 2005;
    private static final int REQ_IMPORT_SETTINGS_PRESET = 2006;
    private static final int REQ_PICK_MODULE = 2007;
    private static final int REQ_EXPORT_LOGS = 2008;
    private static final int RC_UNKNOWN = -999;

    /** Staging location of the picked .itz (public Download/gctune/theme.itz first). */
    private static final String STAGE_NAME = "theme.itz";
    private static final String STAGE_DIR = "gctune";
    private static final String FONT_STAGE_NAME = "font.ttf";
    private static final String FONT_STAGE_DIR = "gctune";
    /** Real nav bar height: divider 1 + row (7 + item 51 + 9) = 68dp. */
    private static final float NAV_H_DP = 68f;

    /** Appended by the payload after the user command; travels inside the blob. */
    private static final String RC_MARK = "__RC__";
    private static final Pattern RC_PAT = Pattern.compile(RC_MARK + "(-?\\d+)\\s*$");
    private static final String NO_OUTPUT = "(команда выполнена без текстового вывода)";
    private static final int MAX_ENTRIES = 60;

    private Handler h;
    private ContentResolver cr;
    private SharedPreferences prefs;

    private ImageView statusDot;
    private TextView statusText;
    private ObjectAnimator dotPulse;
    private EditText cmdInput;
    private ImageView runBtn;
    private TextView logView;
    private ScrollView logScroll;
    private ImageView jumpLogBtn;

    private M3Icons.Icon iconPlay, iconStop, iconDotOn, iconDotOff;
    private ChannelService.Cb myCb;

    // The channel is singular: shared by Main and every section activity.
    private static final List<Entry> entries = new ArrayList<>();
    private static int ackCounter = 1000000;
    private int curAck = 0;
    private long deadline = 0;
    private static boolean busy = false;
    private int timeoutSec = 30;

    // ------------------------------------------------------- navigation pages
    static final int PAGE_SHELL = 0;
    static final int PAGE_THEME = 1;
    static final int PAGE_ICONS = 2;
    static final int PAGE_SETTINGS = 3;
    static final int PAGE_MISC = 4;
    static final int PAGE_CUSTOM = 5;
    static final int PAGE_FONT = 6;
    static final int PAGE_SETTINGS_THEME = 7;
    static final int PAGE_MODULES = 8;

    private View shellPage, themePage, iconsPage, settingsPage, miscPage;
    private View customPage, fontPage, settingsThemePage;
    private View pasteBtn;
    private MainUiState mainUiState;
    private FileInstallUiState themeUiState;
    private FileInstallUiState fontUiState;
    private IconsUiState iconsUiState;
    private SettingsThemeUiState stUiState;
    private MiscUiState miscUiState;
    private ModulesUiState modulesUiState;
    private ModuleSessionServer moduleServer;
    private boolean moduleRun = false;
    private String pendingModId = null;
    private boolean pendingModEnable = false;
    private boolean pendingModDeleteAfter = false;
    private boolean compatRun = false;
    private CompatProbeState compatProbeState = CompatProbeState.IDLE;
    private String compatProbeOutput = "";
    private ExecutorService compatExec;
    private final View[] navItems = new View[8];
    private final ImageView[] navIcons = new ImageView[7];
    private final TextView[] navLabels = new TextView[7];
    private View navIndicator;
    private boolean indicatorPlaced = false;
    private int page = 0;

    /**
     * Section activities (Тема/Иконки/Прочее/Шрифты) subclass Main and return
     * their page index here; the full app (nav bar, console, hub) returns -1.
     */
    protected int sectionPage() {
        return -1;
    }

    // ----------------------------------------------------------- misc page
    private TextView miscKeepStatus, miscBridgeStatus, miscHardenStatus, miscHardenTarget;
    private TextView miscAssistTarget, miscAssistStatus, miscA11yStatus;
    private MaterialSwitch keepSwitch, bridgeSwitch, targetSw, a11yFullSwitch;
    private boolean miscRun = false;
    /** What the pending misc command does: harden | unharden | freeze | unfreeze. */
    private String miscAction = "harden";

    // --------------------------------------------------------- system tweaks
    private boolean twNoUnplugWake = false;
    private boolean twNoSafeVol = false;
    private int twHeadsUpSec = 5;
    private TextView twHeadsUpLabel;
    private TextView sysTweaksStatus;
    private boolean sysTweaksRun = false;

    // ----------------------------------------------------------- adb bridge
    private volatile long bridgeAck = 0;
    private volatile CountDownLatch bridgeLatch;
    private volatile Bundle bridgeResult;
    private volatile String bridgeLastCmd = "";

    // ---------------------------------------------------------------- theme
    private TextView themeFileText, themeStatusText;
    private View themeHint, installBtn;
    private ObjectAnimator hintPulse;
    private String stagedPath;
    private String stagedMd5;
    private long stagedBytes;
    private boolean staging = false;
    private boolean themeRun = false;
    private EditText settingsTimeout;

    // ----------------------------------------------------------------- font
    private TextView fontThemeFileText, fontThemeStatusText;
    private View fontThemeHint, fontInstallBtn;
    private ObjectAnimator fontHintPulse;
    private String fontStagedPath;
    private String fontStagedMd5;
    private long fontStagedBytes;
    private boolean fontStaging = false;
    private boolean fontThemeRun = false;

    // ---------------------------------------------------------------- icons
    private TextView iconsStatusText;
    private LinearLayout iconsPreviewRow;
    private EditText iconsColorInput;
    private int iconsColor = 0xFF3D7D56;
    // fine tuning of the recolor (percent, see IconsTinter.compose)
    private int iconsDesat = 100;
    private int iconsLighten = 0;
    private int iconsStrength = 100;
    // icon pack source ("" = system icons)
    private IconPackLoader packLoader;
    private String iconsPackPkg = "";
    private String iconsPackLabel = "";
    private TextView iconsSourceValue;
    // IconPack Studio style: background layer + foreground icon
    private boolean iconsBgEnabled = false;
    private int iconsBgColor = 0xFFFFFFFF;
    private boolean iconsMonetEnabled = false;
    private int iconsScale = 100;
    private int iconsFgScale = 76;
    private int iconsRadius = 25;
    private int iconsShape = IconsTinter.SHAPE_ROUNDED;
    private EditText iconsBgInput;
    private Slider sbDesat, sbLighten, sbStrength, sbIconScale, sbFgScale, sbRadius;
    private LinearLayout manualColorBox;
    // icon-style flip state (see toggleIconsStyle)
    private String pendingOldStyle = null;
    private boolean styleToggleOk = true;
    private boolean iconsRun = false;
    private List<String> iconsPackages = new ArrayList<>();
    private List<Drawable> iconsOriginals = new ArrayList<>();
    private List<Drawable> iconsTinted = new ArrayList<>();

    // -------------------------------------------------------- settings themer
    private TextView stStatusText;
    private View stHint;
    private ObjectAnimator stHintPulse;
    private int stColor = 0xFF3D7D56;
    private boolean stMonet = true;
    private boolean stTintBg = true;
    private boolean stTintText = true;
    private boolean stRun = false;
    private EditText stColorInput;
    private LinearLayout stManualBox;
    private ImageView stPreviewSwatch;
    private TextView stPreviewAccentText;
    private MaterialSwitch stPreviewSwitch;
    private MaterialSwitch stMonetSwField;
    private MaterialSwitch stTintBgSwField;
    private MaterialSwitch stTintTextSwField;
    private Slider stHueSlider;
    private Slider stSatSlider;
    private Slider stValSlider;
    private boolean stSyncingColor = false;

    // --------------------------------------------------- about phone banner
    private ImageView aboutImgPreview;
    private TextView aboutImgStatus;
    private boolean aboutImgStagedReady = false;
    private boolean aboutImgStaging = false;
    private static volatile java.util.List<String[]> sAboutImgTargetsCache;
    private boolean aboutImgRun = false;
    private EditText aboutDevNameValueInput;
    private EditText aboutStrDevInput;
    private EditText aboutStrChipInput;
    private EditText aboutStrDispInput;
    private TextView aboutStrStatus;

    // ------------------------------------------- settings string search/replace
    private EditText customStrSearchInput;
    private TextView customStrStatus;
    private LinearLayout customStrListBox;
    private View bulkReplaceBtn;
    private List<SettingsStrEntry> lastStrMatches = new ArrayList<>();
    private String lastStrQuery = "";
    private TextView presetStatus;
    private boolean customStrRun = false;
    private Runnable customStrSearchTask;
    private static volatile List<SettingsStrEntry> sSettingsStrCache;
    private static final java.util.Map<String, List<SettingsStrEntry>> sPkgStrCaches =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Set<String> sPkgStrIndexing =
            java.util.Collections.synchronizedSet(new java.util.HashSet<String>());
    private String targetOverlayPkg = "com.android.settings";
    private boolean targetOverlayTint = false;
    private static volatile boolean sSettingsStrIndexing = false;

    private static final class SettingsStrEntry {
        final String name;
        final String text;
        final String nameLower;
        final String textLower;
        SettingsStrEntry(String name, String text) {
            this.name = name;
            this.text = text;
            this.nameLower = name.toLowerCase(java.util.Locale.ROOT);
            this.textLower = text.toLowerCase(java.util.Locale.ROOT);
        }
    }

    /**
     * Extracts dynamic Monet accent color from the wallpaper or system theme.
     * Falls back to a stylish Vivo emerald if wallpaper colors are unavailable.
     */
    private int getMonetPrimaryColor() {
        if (Build.VERSION.SDK_INT >= 27) {
            try {
                android.app.WallpaperManager wm = android.app.WallpaperManager.getInstance(this);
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
            if (getTheme().resolveAttribute(android.R.attr.colorAccent, tv, true)) {
                return tv.data;
            }
        } catch (Throwable ignored) {}
        return 0xFF3D7D56;
    }

    /** One console line: either a plain status note or a command with its result. */
    private static final class Entry {
        boolean status;
        String cmd;
        String out;
        int rc = RC_UNKNOWN;
        boolean pending;
        boolean failed;
        long ts = System.currentTimeMillis();
    }

    private static final java.text.SimpleDateFormat LOG_TS =
            new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US);

    private static String stamp(long ts) {
        synchronized (LOG_TS) { return LOG_TS.format(new java.util.Date(ts)); }
    }

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            refreshStatus();
            h.postDelayed(this, 1500L);
        }
    };

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleHelper.attach(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        DiagLogger.installCrashHandler(this);
        DiagLogger.log("Main", "onCreate sectionPage=" + sectionPage());
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);

        h = new Handler(Looper.getMainLooper());
        cr = getContentResolver();
        prefs = getSharedPreferences("gctune_m3", MODE_PRIVATE);
        compatExec = Executors.newSingleThreadExecutor();

        iconPlay = M3Icons.play(Ui.ACCENT, Ui.dp(this, 20));
        iconStop = M3Icons.stop(Ui.TEXT, Ui.dp(this, 18));
        iconDotOn = M3Icons.dot(Ui.ACCENT, Ui.dp(this, 9));
        iconDotOff = M3Icons.dotHollow(Ui.MUTED, Ui.dp(this, 9));

        // ACK delivery + retries live in ChannelService (survives backgrounding).
        // The holder is re-attached in onResume: whichever activity is on top
        // processes results (shared entries make finishRun safe in any instance).
        myCb = new ChannelService.Cb() {
            @Override
            public void onDone(final boolean ok, final String out) {
                h.post(new Runnable() {
                    @Override public void run() { finishRun(ok, out); }
                });
            }
        };
        ChannelService.cb = myCb;

        buildUi();
        BridgeProvider.bridgeImpl = bridgeImpl;
        // Self-enable minimal AccessibilityService for reboot auto-start (no manual Settings needed)
        if (prefs.getBoolean("a11y_autostart", true) && !AutoStartAccessibilityService.isEnabled(this)) {
            AutoStartAccessibilityService.setEnabled(this, true);
        }
        // resume the keep-alive chain after a relaunch
        if (prefs.getBoolean("keep_alive", false)) {
            KeepAliveReceiver.schedule(this,
                    System.currentTimeMillis() + KeepAliveReceiver.INTERVAL);
            KeepAliveService.start(this);
        }
        setWinTitle(BENIGN_TITLE);
        refreshStatus();
        if (sectionPage() == -1 && getIntent() != null
                && getIntent().getBooleanExtra("run_compat_test", false)) {
            h.postDelayed(new Runnable() {
                @Override public void run() { runCompatProbe(); }
            }, 350L);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // the top activity owns the channel callbacks and the bridge entry
        ChannelService.cb = myCb;
        BridgeProvider.bridgeImpl = bridgeImpl;
        renderLog();
        h.postDelayed(ticker, 400L);
    }

    @Override
    protected void onPause() {
        super.onPause();
        h.removeCallbacks(ticker);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (ChannelService.cb == myCb) ChannelService.cb = null;
        if (BridgeProvider.bridgeImpl == bridgeImpl) BridgeProvider.bridgeImpl = null;
        if (hintPulse != null) hintPulse.cancel();
        if (fontHintPulse != null) fontHintPulse.cancel();
        if (dotPulse != null) dotPulse.cancel();
        if (compatExec != null) compatExec.shutdownNow();
        closeModuleServer();
    }

    @Override
    public boolean onKeyDown(int keyCode, android.view.KeyEvent event) {
        if (modulesUiState != null && modulesUiState.getTerminalVisible()
                && modulesUiState.getWaitingVolKey() && moduleServer != null) {
            if (keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP) {
                moduleServer.sendVolumeKey(true);
                return true;
            }
            if (keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN) {
                moduleServer.sendVolumeKey(false);
                return true;
            }
        }
        return super.onKeyDown(keyCode, event);
    }

    // ------------------------------------------------------------------ UI
    private void buildUi() {
        int section = sectionPage();
        if (section != -1) {
            // Standalone section activity: M3 Expressive Compose screens
            switch (section) {
                case PAGE_THEME:
                    mountComposeTheme();
                    break;
                case PAGE_ICONS:
                    mountComposeIcons();
                    break;
                case PAGE_MISC:
                    mountComposeMisc();
                    break;
                case PAGE_FONT:
                    mountComposeFont();
                    break;
                case PAGE_SETTINGS_THEME:
                    mountComposeSettingsTheme();
                    break;
                case PAGE_MODULES:
                    mountComposeModules();
                    break;
                default:
                    setContentView(new View(this));
            }
            return;
        }

        mountComposeMainShell();
    }

    private void mountComposeTheme() {
        themeUiState = new FileInstallUiState(getString(R.string.theme_status_idle));
        SubScreenHosts.mountTheme(this, themeUiState, new FileInstallCallbacks() {
            @Override public void onBack() { finish(); }
            @Override public void onPickFile() { pickThemeFile(); }
            @Override public void onInstall() { runThemeInstall(); }
        });
    }

    private void mountComposeFont() {
        fontUiState = new FileInstallUiState(getString(R.string.font_status_idle));
        SubScreenHosts.mountFont(this, fontUiState, new FileInstallCallbacks() {
            @Override public void onBack() { finish(); }
            @Override public void onPickFile() { pickFontFile(); }
            @Override public void onInstall() { runFontInstall(); }
        });
    }

    private void mountComposeIcons() {
        iconsColor = prefs.getInt("icons_color", iconsColor);
        iconsDesat = prefs.getInt("icons_desat", iconsDesat);
        iconsLighten = prefs.getInt("icons_lighten", iconsLighten);
        iconsStrength = prefs.getInt("icons_strength", iconsStrength);
        iconsPackPkg = prefs.getString("icons_pack", iconsPackPkg);
        iconsPackLabel = prefs.getString("icons_pack_label", iconsPackLabel);
        iconsBgEnabled = prefs.getBoolean("icons_bg", iconsBgEnabled);
        iconsBgColor = prefs.getInt("icons_bg_color", iconsBgColor);
        iconsMonetEnabled = prefs.getBoolean("icons_monet", iconsMonetEnabled);
        if (iconsMonetEnabled) {
            iconsColor = getMonetPrimaryColor();
        }
        iconsScale = prefs.getInt("icons_scale", iconsScale);
        iconsFgScale = prefs.getInt("icons_fg_scale", iconsFgScale);
        iconsRadius = prefs.getInt("icons_radius", iconsRadius);
        iconsShape = prefs.getInt("icons_shape", iconsShape);

        final String[] shapeNames = {
                "Круг", "Квадрат", "Скошенный квадрат", "Арка",
                "Веер", "Стрелка", "Полукруг", "Овал",
                "Капсула", "Треугольник", "Ромб", "Ракушка",
                "Пятигранник", "Кристалл", "Солнце", "Яркое солнце",
                "Печенье 4", "Печенье 6", "Печенье 7", "Печенье 9",
                "Печенье 12", "Привидение", "Клевер 4", "Клевер 8",
                "Вспышка", "Мягкая вспышка", "Взрыв", "Мягкий взрыв",
                "Цветок", "Облачко", "Пышный ромб", "Пиксельный круг",
                "Пиксельный треугольник", "Булочка", "Сердце"
        };
        final int[] shapeIds = {
                IconsTinter.SHAPE_M3_CIRCLE, IconsTinter.SHAPE_M3_SQUARE, IconsTinter.SHAPE_M3_SLANTED_SQUARE, IconsTinter.SHAPE_M3_ARCH,
                IconsTinter.SHAPE_M3_FAN, IconsTinter.SHAPE_M3_ARROW, IconsTinter.SHAPE_M3_SEMI_CIRCLE, IconsTinter.SHAPE_M3_OVAL,
                IconsTinter.SHAPE_M3_PILL, IconsTinter.SHAPE_M3_TRIANGLE, IconsTinter.SHAPE_M3_DIAMOND, IconsTinter.SHAPE_M3_CLAM_SHELL,
                IconsTinter.SHAPE_M3_PENTAGON, IconsTinter.SHAPE_M3_GEM, IconsTinter.SHAPE_M3_SUNNY, IconsTinter.SHAPE_M3_VERY_SUNNY,
                IconsTinter.SHAPE_M3_COOKIE_4, IconsTinter.SHAPE_M3_COOKIE_6, IconsTinter.SHAPE_M3_COOKIE_7, IconsTinter.SHAPE_M3_COOKIE_9,
                IconsTinter.SHAPE_M3_COOKIE_12, IconsTinter.SHAPE_M3_GHOSTISH, IconsTinter.SHAPE_M3_CLOVER_4, IconsTinter.SHAPE_M3_CLOVER_8,
                IconsTinter.SHAPE_M3_BURST, IconsTinter.SHAPE_M3_SOFT_BURST, IconsTinter.SHAPE_M3_BOOM, IconsTinter.SHAPE_M3_SOFT_BOOM,
                IconsTinter.SHAPE_M3_FLOWER, IconsTinter.SHAPE_M3_PUFFY, IconsTinter.SHAPE_M3_PUFFY_DIAMOND, IconsTinter.SHAPE_M3_PIXEL_CIRCLE,
                IconsTinter.SHAPE_M3_PIXEL_TRIANGLE, IconsTinter.SHAPE_M3_BUN, IconsTinter.SHAPE_M3_HEART
        };

        iconsUiState = new IconsUiState();
        iconsUiState.setSourceLabel(iconsPackPkg.isEmpty() ? "" : iconsPackLabel);
        iconsUiState.setMonetEnabled(iconsMonetEnabled);
        iconsUiState.setColorArgb(iconsColor);
        iconsUiState.setHexText(String.format("#%06X", iconsColor & 0xFFFFFF));
        iconsUiState.setDesat(iconsDesat);
        iconsUiState.setLighten(iconsLighten);
        iconsUiState.setStrength(iconsStrength);
        iconsUiState.setBgEnabled(iconsBgEnabled);
        iconsUiState.setBgColorArgb(iconsBgColor);
        iconsUiState.setBgHexText(String.format("#%06X", iconsBgColor & 0xFFFFFF));
        iconsUiState.setScale(iconsScale);
        iconsUiState.setShapeId(iconsShape);
        iconsUiState.setStatusText(getString(R.string.icons_status_idle));

        int thumbPx = Ui.dp(this, 36);
        List<IconShapeOption> opts = new ArrayList<>(shapeIds.length);
        String curName = shapeNames[0];
        for (int i = 0; i < shapeIds.length; i++) {
            Bitmap tb = IconsTinter.generateShapeThumbnail(thumbPx, shapeIds[i], iconsRadius, Ui.ACCENT, 0xFFFFFFFF);
            opts.add(new IconShapeOption(shapeIds[i], shapeNames[i], tb));
            if (shapeIds[i] == iconsShape) curName = shapeNames[i];
        }
        iconsUiState.setShapeOptions(opts);
        iconsUiState.setShapeName(curName);
        iconsUiState.setShapeThumb(IconsTinter.generateShapeThumbnail(thumbPx, iconsShape, iconsRadius, Ui.ACCENT, 0xFFFFFFFF));

        SubScreenHosts.mountIcons(this, iconsUiState, new IconsCallbacks() {
            @Override public void onBack() { finish(); }
            @Override public void onChoosePack() { chooseIconPack(); }
            @Override public void onToggleMonet(boolean enabled) {
                iconsMonetEnabled = enabled;
                iconsUiState.setMonetEnabled(enabled);
                if (enabled) {
                    setIconsColor(getMonetPrimaryColor());
                }
                saveIconsPrefs();
                refreshIconsPreview();
            }
            @Override public void onSelectColor(int argb) {
                setIconsColor(argb);
                saveIconsPrefs();
            }
            @Override public void onHexChanged(String hex) {
                iconsUiState.setHexText(hex);
                try {
                    setIconsColor(parseColor(hex));
                    saveIconsPrefs();
                } catch (Throwable ignored) {}
            }
            @Override public void onDesatChanged(int v) {
                iconsDesat = v;
                iconsUiState.setDesat(v);
                saveIconsPrefs();
                refreshIconsPreview();
            }
            @Override public void onLightenChanged(int v) {
                iconsLighten = v;
                iconsUiState.setLighten(v);
                saveIconsPrefs();
                refreshIconsPreview();
            }
            @Override public void onStrengthChanged(int v) {
                iconsStrength = v;
                iconsUiState.setStrength(v);
                saveIconsPrefs();
                refreshIconsPreview();
            }
            @Override public void onResetTuning() { resetIconsTuning(); }
            @Override public void onToggleLayers(boolean enabled) {
                iconsBgEnabled = enabled;
                iconsUiState.setBgEnabled(enabled);
                saveIconsPrefs();
                refreshIconsPreview();
            }
            @Override public void onSelectBgColor(int argb) { setIconsBgColor(argb); }
            @Override public void onBgHexChanged(String hex) {
                iconsUiState.setBgHexText(hex);
                try {
                    iconsBgColor = parseColor(hex);
                    iconsUiState.setBgColorArgb(iconsBgColor);
                    saveIconsPrefs();
                    refreshIconsPreview();
                } catch (Throwable ignored) {}
            }
            @Override public void onScaleChanged(int v) {
                iconsScale = v;
                iconsUiState.setScale(v);
                saveIconsPrefs();
                refreshIconsPreview();
            }
            @Override public void onSelectShape(int shapeId, String shapeName) {
                iconsShape = shapeId;
                iconsUiState.setShapeId(shapeId);
                iconsUiState.setShapeName(shapeName);
                iconsUiState.setShapeThumb(IconsTinter.generateShapeThumbnail(Ui.dp(Main.this, 36), iconsShape, iconsRadius, Ui.ACCENT, 0xFFFFFFFF));
                saveIconsPrefs();
                refreshIconsPreview();
            }
            @Override public void onApply() { runIconsApply(); }
        });

        refreshIconsPreview();
        if (!iconsPackPkg.isEmpty()) {
            final String packPkg = iconsPackPkg;
            new Thread(new Runnable() {
                @Override public void run() {
                    final int n = packLoader().load(packPkg);
                    h.post(new Runnable() {
                        @Override public void run() {
                            if (n > 0) refreshIconsPreview();
                        }
                    });
                }
            }).start();
        }
    }

    private void mountComposeSettingsTheme() {
        stMonet = prefs.getBoolean("st_monet", true);
        stTintBg = prefs.getBoolean("st_tint_bg", true);
        stTintText = prefs.getBoolean("st_tint_text", true);
        stColor = prefs.getInt("st_color", 0xFF3D7D56);
        if (stMonet) stColor = getMonetPrimaryColor();

        stUiState = new SettingsThemeUiState();
        stUiState.setMonet(stMonet);
        stUiState.setTintBg(stTintBg);
        stUiState.setTintText(stTintText);
        stUiState.setAccentArgb(stColor);
        stUiState.setHexText(String.format("#%06X", stColor & 0xFFFFFF));
        float[] hsv = new float[3];
        Color.colorToHSV(stColor, hsv);
        stUiState.setHue(hsv[0]);
        stUiState.setSat(hsv[1] * 100f);
        stUiState.setValue(Math.max(15f, hsv[2] * 100f));
        stUiState.setColorStatus(getString(R.string.st_status_idle));
        stUiState.setAboutPhotoStatus(getString(R.string.st_photo_idle));
        aboutImgStagedReady = new File(getFilesDir(), "about_card_staged.png").exists()
                && new File(getFilesDir(), "about_card_staged.webp").exists();

        if (prefs.getBoolean("about_img_active", false)) {
            File savedPreview = new File(getFilesDir(), "about_card_active.png");
            if (savedPreview.exists()) {
                Bitmap b = BitmapFactory.decodeFile(savedPreview.getAbsolutePath());
                if (b != null) stUiState.setAboutPhoto(b);
            }
        }
        String curDevName = "";
        try {
            curDevName = Settings.Global.getString(cr, "vivo_user_define_device_name");
            if (curDevName == null || curDevName.isEmpty()) {
                curDevName = Settings.Global.getString(cr, "device_name");
            }
        } catch (Throwable ignored) {}
        stUiState.setDevName(curDevName != null ? curDevName : "");
        stUiState.setStrDevLabel(prefs.getString("about_str_device", ""));
        stUiState.setStrChipLabel(prefs.getString("about_str_chip", ""));
        stUiState.setStrDisplayLabel(prefs.getString("about_str_display", ""));

        SubScreenHosts.mountSettingsTheme(this, stUiState, new SettingsThemeCallbacks() {
            @Override public void onBack() { finish(); }
            @Override public void onToggleMonet(boolean enabled) {
                stMonet = enabled;
                stUiState.setMonet(enabled);
                if (enabled) setSettingsThemeColor(getMonetPrimaryColor());
                saveSettingsThemePrefs();
            }
            @Override public void onSelectColor(int argb) { setSettingsThemeColor(argb); }
            @Override public void onHsvChanged(float hVal, float sVal, float vVal) {
                stUiState.setHue(hVal);
                stUiState.setSat(sVal);
                stUiState.setValue(vVal);
                int c = Color.HSVToColor(new float[]{hVal, sVal / 100f, vVal / 100f});
                stSyncingColor = true;
                setSettingsThemeColor(c);
                stSyncingColor = false;
            }
            @Override public void onHexChanged(String hex) {
                stUiState.setHexText(hex);
                try { setSettingsThemeColor(parseColor(hex)); } catch (Throwable ignored) {}
            }
            @Override public void onToggleTintBg(boolean enabled) {
                stTintBg = enabled;
                stUiState.setTintBg(enabled);
                saveSettingsThemePrefs();
            }
            @Override public void onToggleTintText(boolean enabled) {
                stTintText = enabled;
                stUiState.setTintText(enabled);
                saveSettingsThemePrefs();
            }
            @Override public void onApplyColor() { runSettingsThemeApply(); }
            @Override public void onResetColor() { runSettingsThemeReset(); }
            @Override public void onPickPhoto() { pickAboutPhoto(); }
            @Override public void onApplyPhoto() { runAboutPhotoApply(); }
            @Override public void onResetPhoto() { runAboutPhotoReset(); }
            @Override public void onApplyAboutStrings(String devName, String devLabel, String chipLabel, String dispLabel) {
                prefs.edit()
                        .putString("about_str_device", devLabel.trim())
                        .putString("about_str_chip", chipLabel.trim())
                        .putString("about_str_display", dispLabel.trim())
                        .apply();
                if (!devName.trim().isEmpty()) {
                    try {
                        Settings.Global.putString(cr, "device_name", devName.trim());
                        Settings.Global.putString(cr, "vivo_user_define_device_name", devName.trim());
                    } catch (Throwable ignored) {}
                }
                runAboutStringsApply();
            }
            @Override public void onResetAboutStrings() {
                stUiState.setStrDevLabel("");
                stUiState.setStrChipLabel("");
                stUiState.setStrDisplayLabel("");
                runAboutStringsReset();
            }
            @Override public void onSearchQueryChanged(String query) {
                if (customStrSearchTask != null) h.removeCallbacks(customStrSearchTask);
                customStrSearchTask = new Runnable() {
                    @Override public void run() { renderCustomStringsList(); }
                };
                h.postDelayed(customStrSearchTask, 180L);
            }
            @Override public void onEditStringRow(String resName, String origValue) {
                Object ov = customStrPrefs().getAll().get(resName);
                if (stUiState != null) {
                    stUiState.setEditingString(new SettingsStringRowItem(
                            resName, origValue, ov instanceof String ? (String) ov : null));
                } else {
                    showEditSettingsStringDialog(resName, origValue, ov instanceof String ? (String) ov : null);
                }
            }
            @Override public void onSaveStringOverride(String resName, String newValue, boolean applyNow) {
                String val = newValue != null ? newValue.trim() : "";
                if (val.isEmpty()) {
                    customStrPrefs().edit().remove(resName).apply();
                } else {
                    customStrPrefs().edit().putString(resName, val).apply();
                }
                renderCustomStringsList();
                if (applyNow && !val.isEmpty()) {
                    runCustomStringsApply();
                }
            }
            @Override public void onBulkReplace() { showBulkReplaceDialog(); }
            @Override public void onApplyCustomStrings() { runCustomStringsApply(); }
            @Override public void onResetCustomStrings() { runCustomStringsReset(); }
            @Override public void onSelectTargetPkg(String pkg) {
                if (pkg == null || pkg.isEmpty()) return;
                targetOverlayPkg = pkg;
                if (stUiState != null) {
                    stUiState.setTargetPkg(pkg);
                    stUiState.setSearchQuery("");
                }
                ensureSettingsStringsIndexed();
                renderCustomStringsList();
            }
            @Override public void onPickCustomTargetPkg() {
                if (stUiState != null) {
                    stUiState.setShowPickPkgDialog(true);
                } else {
                    showPickTargetPkgDialog();
                }
            }
            @Override public void onToggleTargetTint(boolean enabled) {
                targetOverlayTint = enabled;
                if (stUiState != null) stUiState.setTargetTint(enabled);
            }
            @Override public void onExportJson() { exportSettingsPreset(); }
            @Override public void onImportJson() { importSettingsPreset(); }
        });

        ensureSettingsStringsIndexed();
        renderCustomStringsList();
    }

    private void mountComposeMisc() {
        twNoUnplugWake = prefs.getBoolean("tw_no_unplug_wake", false);
        twNoSafeVol = prefs.getBoolean("tw_no_safe_vol", false);
        twHeadsUpSec = prefs.getInt("tw_heads_up_sec", 5);
        boolean copilotDisabled = false;
        try {
            copilotDisabled = Settings.Global.getInt(cr, "system_navigation_wake_up_switch", 1) == 0;
        } catch (Throwable ignored) {}

        miscUiState = new MiscUiState();
        miscUiState.setHardenTargetLabel(prefs.getString("harden_label", "GC Tune"));
        String curPkg = hardenPkg();
        miscUiState.setHardenProtected(prefs.getBoolean("pkg_protected_" + curPkg, PKG.equals(curPkg)));
        miscUiState.setKeepAlive(prefs.getBoolean("keep_alive", false));
        miscUiState.setBridgeEnabled(prefs.getBoolean("adb_bridge", true));
        miscUiState.setAdbExamples(ADB_EXAMPLES);
        miscUiState.setA11yFull(prefs.getBoolean("a11y_full", false));
        miscUiState.setAssistantLabel(currentAssistantLabel());
        miscUiState.setNavAssistOn(prefs.getBoolean("nav_assist_on", false));
        miscUiState.setCopilotDisabled(copilotDisabled);
        miscUiState.setNoSafeVol(twNoSafeVol);
        miscUiState.setNoUnplugWake(twNoUnplugWake);
        miscUiState.setHeadsUpSec(twHeadsUpSec);

        SubScreenHosts.mountMisc(this, miscUiState, new MiscCallbacks() {
            @Override public void onBack() { finish(); }
            @Override public void onToggleHarden(boolean enabled) {
                String p = hardenPkg();
                prefs.edit().putBoolean("pkg_protected_" + p, enabled).apply();
                miscUiState.setHardenProtected(enabled);
                if (enabled) runHarden(); else runUnharden();
            }
            @Override public void onPickHardenApp() { pickHardenApp(); }
            @Override public void onFreezeApp() { freezeRun(); }
            @Override public void onToggleKeepAlive(boolean enabled) {
                miscUiState.setKeepAlive(enabled);
                setKeepAlive(enabled);
            }
            @Override public void onToggleBridge(boolean enabled) {
                prefs.edit().putBoolean("adb_bridge", enabled).apply();
                miscUiState.setBridgeEnabled(enabled);
                updateMiscStatus();
            }
            @Override public void onCopyAdbExamples() {
                try {
                    android.content.ClipboardManager cl =
                            (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    cl.setPrimaryClip(android.content.ClipData.newPlainText("GC Tune ADB", ADB_EXAMPLES));
                    toast("Команды скопированы");
                } catch (Throwable t) {
                    toast("Не удалось скопировать");
                }
            }
            @Override public void onToggleA11yFull(boolean enabled) {
                prefs.edit().putBoolean("a11y_full", enabled).apply();
                miscUiState.setA11yFull(enabled);
                if (enabled && !AutoStartAccessibilityService.isEnabled(Main.this)) {
                    AutoStartAccessibilityService.setEnabled(Main.this, true);
                }
                AutoStartAccessibilityService.refreshServiceInfo();
                updateMiscStatus();
            }
            @Override public void onPickAssistant() { pickSystemAssistant(); }
            @Override public void onRestoreStockAssistant() { restoreStockAssistant(); }
            @Override public void onSelectAssistantOption(String pkg, String target, String label) {
                if ("stock".equals(target)) {
                    restoreStockAssistant();
                } else if ("pick_app".equals(target)) {
                    showCustomAppPicker();
                } else if ("custom_intent".equals(target)) {
                    showCustomIntentDialog();
                } else {
                    applySystemAssistant(pkg, target, label);
                }
            }
            @Override public void onToggleNavAssist(boolean enabled) {
                prefs.edit().putBoolean("nav_assist_on", enabled).apply();
                miscUiState.setNavAssistOn(enabled);
                toggleNavAssistDaemon(enabled);
            }
            @Override public void onToggleCopilotOff(boolean enabled) {
                try {
                    Settings.Global.putInt(cr, "system_navigation_wake_up_switch", enabled ? 0 : 1);
                    miscUiState.setCopilotDisabled(enabled);
                    miscUiState.setAssistStatus(enabled ? "BlueLM Copilot отключён" : "BlueLM Copilot включён");
                } catch (Throwable t) {
                    toast("Нет WRITE_SECURE_SETTINGS");
                }
            }
            @Override public void onToggleSafeVol(boolean enabled) {
                twNoSafeVol = enabled;
                prefs.edit().putBoolean("tw_no_safe_vol", enabled).apply();
                miscUiState.setNoSafeVol(enabled);
            }
            @Override public void onToggleUnplugWake(boolean enabled) {
                twNoUnplugWake = enabled;
                prefs.edit().putBoolean("tw_no_unplug_wake", enabled).apply();
                miscUiState.setNoUnplugWake(enabled);
            }
            @Override public void onChangeHeadsUpSec(int sec) {
                twHeadsUpSec = sec;
                prefs.edit().putInt("tw_heads_up_sec", sec).apply();
                miscUiState.setHeadsUpSec(sec);
            }
            @Override public void onApplyTweaks() { runSystemTweaksApply(); }
            @Override public void onResetTweaks() {
                twNoUnplugWake = false;
                twNoSafeVol = false;
                twHeadsUpSec = 5;
                prefs.edit()
                        .putBoolean("tw_no_unplug_wake", false)
                        .putBoolean("tw_no_safe_vol", false)
                        .putInt("tw_heads_up_sec", 5)
                        .apply();
                miscUiState.setNoSafeVol(false);
                miscUiState.setNoUnplugWake(false);
                miscUiState.setHeadsUpSec(5);
                runSystemTweaksApply();
            }
            @Override public void onSetIntFlag(String scope, String key, int value) {
                writeSystemFlag(scope, key, String.valueOf(value), true);
            }
            @Override public void onSetStringFlag(String scope, String key, String value) {
                writeSystemFlag(scope, key, value, false);
            }
            @Override public void onRestartLauncher() {
                boolean ok = apply("am force-stop com.bbk.launcher2 2>&1 && echo LAUNCHER_RESTARTED || echo LAUNCHER_FAIL");
                if (miscUiState != null) {
                    miscUiState.setFlagsStatus(ok ? "Команда перезапуска лаунчера отправлена" : "Нет ответа от uid 1000");
                }
            }
            @Override public void onRestartSystemUi() {
                boolean ok = apply("am crash com.android.systemui 2>&1 && echo SYSUI_RESTARTED || echo SYSUI_FAIL");
                if (miscUiState != null) {
                    miscUiState.setFlagsStatus(ok ? "Команда перезапуска SystemUI отправлена" : "Нет ответа от uid 1000");
                }
            }
        });
        updateMiscStatus();
    }

    private void writeSystemFlag(String scope, String key, String value, boolean isInt) {
        boolean ok = false;
        String crErr = null;
        try {
            if ("global".equals(scope)) {
                if (isInt) Settings.Global.putInt(cr, key, Integer.parseInt(value));
                else Settings.Global.putString(cr, key, value);
            } else if ("secure".equals(scope)) {
                if (isInt) Settings.Secure.putInt(cr, key, Integer.parseInt(value));
                else Settings.Secure.putString(cr, key, value);
            } else {
                if (isInt) Settings.System.putInt(cr, key, Integer.parseInt(value));
                else Settings.System.putString(cr, key, value);
            }
            ok = true;
        } catch (Throwable t) {
            crErr = t.getClass().getSimpleName() + ": " + t.getMessage();
            DiagLogger.log("Flag", "CR put failed " + scope + "/" + key + " -> " + crErr);
        }
        if (!ok) {
            String q = value.replace("'", "'\\''");
            boolean queued = apply("settings put " + scope + " " + key + " '" + q + "' 2>&1 && echo FLAG_OK:" + key + " || echo FLAG_FAIL:" + key);
            if (miscUiState != null) {
                miscUiState.setFlagsStatus(queued
                        ? ("Отправлено через uid 1000: " + key + " = " + (value.isEmpty() ? "(пусто)" : value))
                        : ("Не удалось записать " + key + (crErr != null ? " (" + crErr + ")" : "")));
            }
            return;
        }
        if (miscUiState != null) {
            miscUiState.setFlagsStatus(key + " = " + (value.isEmpty() ? "(пусто)" : value));
        }
    }

    private void mountComposeModules() {
        ModuleManager.ensureBundledModules(this);
        modulesUiState = new ModulesUiState();
        ModulesHost.mount(this, modulesUiState, new ModulesCallbacks() {
            @Override public void onBack() { finish(); }

            @Override public void onInstallZip() {
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("*/*");
                try {
                    startActivityForResult(Intent.createChooser(intent, "Module .zip"), REQ_PICK_MODULE);
                } catch (Throwable t) {
                    toast("Не удалось открыть проводник");
                }
            }

            @Override public void onToggleModule(String id, boolean enable) {
                runModuleToggle(id, enable, false);
            }

            @Override public void onDeleteModule(String id) {
                if (ModuleManager.isEnabled(Main.this, id)) {
                    runModuleToggle(id, false, true);
                } else {
                    ModuleManager.deleteModule(Main.this, id);
                    refreshModulesList();
                }
            }

            @Override public void onCloseTerminal() {
                if (modulesUiState != null) modulesUiState.setTerminalVisible(false);
            }

            @Override public void onCancelTerminal() {
                cancelRun();
            }

            @Override public void onCopyTerminalLog() {
                if (modulesUiState == null) return;
                StringBuilder sb = new StringBuilder();
                for (String l : modulesUiState.getTerminalLines()) {
                    if (sb.length() > 0) sb.append('\n');
                    sb.append(l);
                }
                try {
                    android.content.ClipboardManager cl =
                            (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    cl.setPrimaryClip(android.content.ClipData.newPlainText("GC Tune Module Log", sb.toString()));
                    toast("Скопировано");
                } catch (Throwable ignored) {}
            }

            @Override public void onVolumeKey(boolean up) {
                if (moduleServer != null) moduleServer.sendVolumeKey(up);
            }
        });
        refreshModulesList();
    }

    private void appendTermLine(String line) {
        if (modulesUiState == null || line == null) return;
        List<String> cur = new ArrayList<>(modulesUiState.getTerminalLines());
        cur.add(line);
        modulesUiState.setTerminalLines(cur);
    }

    private void openModuleTerminal(String title, String subtitle, boolean running) {
        if (modulesUiState == null) return;
        modulesUiState.setTerminalTitle(title);
        modulesUiState.setTerminalSubtitle(subtitle);
        modulesUiState.setTerminalRunning(running);
        modulesUiState.setTerminalFailed(false);
        modulesUiState.setTerminalLines(new ArrayList<String>());
        modulesUiState.setTerminalVisible(true);
    }

    private void refreshModulesList() {
        if (modulesUiState == null) return;
        List<ModuleManager.ModuleInfo> raw = ModuleManager.listModules(this);
        List<ModuleRowItem> rows = new ArrayList<>(raw.size());
        for (ModuleManager.ModuleInfo m : raw) {
            StringBuilder ov = new StringBuilder();
            for (int i = 0; i < m.overlayPackages.size(); i++) {
                if (i > 0) ov.append(", ");
                ov.append(m.overlayPackages.get(i));
            }
            rows.add(new ModuleRowItem(
                    m.id, m.name, m.version, m.author, m.description,
                    m.enabled, m.applyCode, m.revertCode, ov.toString(), m.icon
            ));
        }
        modulesUiState.setModules(rows);
        modulesUiState.setBusy(busy);
    }

    private void closeModuleServer() {
        if (moduleServer != null) {
            moduleServer.close();
            moduleServer = null;
        }
        if (modulesUiState != null) {
            modulesUiState.setWaitingVolKey(false);
        }
    }

    private void runModuleToggle(String id, boolean enable, boolean deleteAfter) {
        if (busy) {
            toast("Дождитесь текущей команды");
            return;
        }
        ModuleManager.ModuleInfo mod = ModuleManager.loadModule(this, id);
        if (mod == null) return;

        openModuleTerminal(
                mod.name,
                "v" + mod.version + (mod.author.isEmpty() ? "" : " · " + mod.author),
                true
        );
        appendTermLine("- GC Tune Module Installer");
        appendTermLine("- Target: " + mod.id + " (" + (deleteAfter ? "remove" : (enable ? "enable" : "disable")) + ")");
        if (!mod.overlayPackages.isEmpty()) {
            appendTermLine("- Overlays: " + mod.overlayPackages);
        }

        closeModuleServer();
        int streamPort = 0;
        try {
            moduleServer = new ModuleSessionServer(new ModuleSessionServer.Listener() {
                @Override public void onLine(final String line) {
                    h.post(new Runnable() {
                        @Override public void run() { appendTermLine(line); }
                    });
                }
                @Override public void onWaitingKey(final boolean waiting) {
                    h.post(new Runnable() {
                        @Override public void run() {
                            if (modulesUiState != null) modulesUiState.setWaitingVolKey(waiting);
                        }
                    });
                }
            });
            streamPort = moduleServer.start();
        } catch (Throwable t) {
            closeModuleServer();
        }

        String cmd;
        try {
            boolean touchesSettings = mod.overlayPackages.contains("com.android.settings");
            String settingsPrefix = "";
            if (touchesSettings) {
                modOverlayOverrideId = mod.id;
                modOverlayOverrideOn = enable;
                String stagedZip;
                try {
                    stagedZip = stageUnifiedSettingsThemeZip();
                } finally {
                    modOverlayOverrideId = null;
                }
                settingsPrefix = (stagedZip == null)
                        ? "rm -f /data/bbkcore/theme/com.android.settings; "
                        : "rm -f /data/bbkcore/theme/com.android.settings "
                        + "&& cp '" + stagedZip + "' /data/bbkcore/theme/com.android.settings "
                        + "&& chmod 644 /data/bbkcore/theme/com.android.settings "
                        + "&& rm -f '" + stagedZip + "'; ";
                settingsPrefix += "am force-stop com.android.settings >/dev/null 2>&1; ";
                appendTermLine("- Merged com.android.settings overlay (colors + About photo + strings)");
            }
            cmd = settingsPrefix + ModuleManager.buildToggleCommand(this, mod, enable, streamPort, touchesSettings);
        } catch (Throwable t) {
            closeModuleServer();
            appendTermLine("! ERROR: " + t.getMessage());
            if (modulesUiState != null) {
                modulesUiState.setTerminalRunning(false);
                modulesUiState.setTerminalFailed(true);
            }
            return;
        }
        moduleRun = true;
        pendingModId = id;
        pendingModEnable = enable;
        pendingModDeleteAfter = deleteAfter;
        if (modulesUiState != null) {
            modulesUiState.setBusy(true);
            modulesUiState.setShowHint(true);
        }
        appendTermLine("- Dispatching to uid 1000 channel...");
        if (!ChannelService.wakeSocket()) {
            appendTermLine("- Waiting for Game Cube sidebar (open FPS panel)...");
        }
        if (!apply(cmd)) {
            closeModuleServer();
            moduleRun = false;
            pendingModId = null;
            appendTermLine("! ERROR: Channel unavailable. Add GC Tune to Game Cube.");
            if (modulesUiState != null) {
                modulesUiState.setBusy(false);
                modulesUiState.setShowHint(false);
                modulesUiState.setTerminalRunning(false);
                modulesUiState.setTerminalFailed(true);
            }
        }
    }

    private void moduleResult(boolean ok, Entry e) {
        DiagLogger.log("Module", "result id=" + pendingModId + " enable=" + pendingModEnable
                + " ok=" + ok + " rc=" + (e != null ? e.rc : -999));
        closeModuleServer();
        moduleRun = false;
        String id = pendingModId;
        boolean wantEnable = pendingModEnable;
        boolean delAfter = pendingModDeleteAfter;
        pendingModId = null;
        pendingModDeleteAfter = false;
        if (modulesUiState != null) {
            modulesUiState.setBusy(false);
            modulesUiState.setShowHint(false);
            modulesUiState.setTerminalRunning(false);
        }
        String out = (ok && e != null && e.out != null) ? e.out.trim() : "";
        if (!out.isEmpty() && !NO_OUTPUT.equals(out)) {
            for (String line : out.split("\r?\n")) {
                if (!line.startsWith("MOD_OK:")) appendTermLine(line);
            }
        }
        if (!ok || id == null) {
            appendTermLine("! ERROR: No response from uid 1000");
            if (modulesUiState != null) {
                modulesUiState.setTerminalFailed(true);
                modulesUiState.setStatusText("Нет ответа от uid 1000");
                modulesUiState.setStatusError(true);
            }
            refreshModulesList();
            return;
        }
        if (delAfter) {
            ModuleManager.deleteModule(this, id);
            appendTermLine("- Module removed.");
            if (modulesUiState != null) {
                modulesUiState.setTerminalFailed(false);
                modulesUiState.setStatusText(id + ": removed");
                modulesUiState.setStatusError(false);
            }
        } else {
            ModuleManager.setEnabledFlag(this, id, wantEnable);
            appendTermLine(wantEnable ? "- Module enabled." : "- Module disabled.");
            if (modulesUiState != null) {
                modulesUiState.setTerminalFailed(false);
                modulesUiState.setStatusText(id + (wantEnable ? ": ON" : ": OFF"));
                modulesUiState.setStatusError(false);
            }
        }
        refreshModulesList();
    }

    private void mountComposeMainShell() {
        mainUiState = new MainUiState();
        mainUiState.setRequireGame(prefs.getBoolean("require_game", true));
        mainUiState.setDaemonOn(prefs.getBoolean("daemon_on", true));
        mainUiState.setTimeoutSec(prefs.getInt("timeout_sec", 60));
        String ver = "";
        try {
            ver = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Throwable ignored) {}
        mainUiState.setVersionName(ver != null ? ver : "");
        mainUiState.setCurrentLang(LocaleHelper.getLang(this));

        ComposeHosts.mountMainShell(this, mainUiState, new MainShellCallbacks() {
            @Override
            public void onRunCommand(String command) {
                executeCommandText(command);
            }

            @Override
            public void onStopCommand() {
                cancelRun();
            }

            @Override
            public void onPaste() {
                pasteFromClipboard();
            }

            @Override
            public void onImportScript() {
                pickScriptFile();
            }

            @Override
            public void onClearLog() {
                entries.clear();
                renderLog();
            }

            @Override
            public void onRunCompatTest() {
                runCompatProbe();
            }

            @Override
            public void onOpenGameList() {
                try {
                    startActivity(SetupActivity.gameSettingsIntent());
                } catch (Throwable t) {
                    try {
                        startActivity(SetupActivity.gameMainIntent());
                    } catch (Throwable t2) {
                        toast("Не удалось открыть Game Cube");
                    }
                }
            }

            @Override
            public void onOpenTheme() {
                startActivity(new Intent(Main.this, ThemeActivity.class));
            }

            @Override
            public void onOpenSettingsTheme() {
                startActivity(new Intent(Main.this, SettingsThemeActivity.class));
            }

            @Override
            public void onOpenIcons() {
                startActivity(new Intent(Main.this, IconsActivity.class));
            }

            @Override
            public void onOpenFonts() {
                startActivity(new Intent(Main.this, FontActivity.class));
            }

            @Override
            public void onOpenMisc() {
                startActivity(new Intent(Main.this, MiscActivity.class));
            }

            @Override
            public void onOpenModules() {
                startActivity(new Intent(Main.this, ModulesActivity.class));
            }

            @Override
            public void onOpenApkInstaller() {
                startActivity(new Intent(Main.this, ApkInstallerActivity.class));
            }

            @Override
            public void onToggleRequireGame(boolean enabled) {
                prefs.edit().putBoolean("require_game", enabled).apply();
                mainUiState.setRequireGame(enabled);
                refreshStatus();
            }

            @Override
            public void onToggleDaemon(boolean enabled) {
                prefs.edit().putBoolean("daemon_on", enabled).apply();
                mainUiState.setDaemonOn(enabled);
            }

            @Override
            public void onChangeTimeout(int sec) {
                prefs.edit().putInt("timeout_sec", sec).apply();
                mainUiState.setTimeoutSec(sec);
            }

            @Override
            public void onRerunSetup() {
                prefs.edit().putBoolean("setup_done", false).apply();
                startActivity(new Intent(Main.this, SetupActivity.class));
                finish();
            }

            @Override
            public void onSelectLanguage(String langCode) {
                LocaleHelper.setLang(Main.this, langCode);
                recreate();
            }

            @Override
            public void onExportLogs() {
                exportDiagLogs();
            }

            @Override
            public void onToggleAutoUpdate(boolean enabled) {
                AppUpdater.setAutoCheckEnabled(Main.this, enabled);
                mainUiState.setAutoUpdateCheck(enabled);
                if (enabled) checkAppUpdates(false);
            }

            @Override
            public void onCheckUpdates() {
                checkAppUpdates(true);
            }

            @Override
            public void onInstallUpdate() {
                if (pendingUpdate == null) {
                    checkAppUpdates(true);
                    return;
                }
                mainUiState.setUpdateBusy(true);
                mainUiState.setUpdateStatus("Скачиваю обновление…");
                AppUpdater.downloadAndInstall(Main.this, pendingUpdate, new AppUpdater.DownloadCallback() {
                    @Override
                    public void onDone(File apkOrNull, String error) {
                        if (mainUiState != null) {
                            mainUiState.setUpdateBusy(false);
                            if (error != null) {
                                mainUiState.setUpdateStatus("Ошибка загрузки: " + error);
                                toast("Не удалось скачать обновление");
                            } else {
                                mainUiState.setUpdateStatus("Готово к установке");
                            }
                        }
                    }
                });
            }
        });
        mainUiState.setAutoUpdateCheck(AppUpdater.isAutoCheckEnabled(this));
        renderLog();
        refreshCompatAsync();
        if (AppUpdater.shouldAutoCheckNow(this)) {
            checkAppUpdates(false);
        }
    }

    private AppUpdater.ReleaseInfo pendingUpdate;

    private void checkAppUpdates(final boolean manual) {
        if (mainUiState != null) {
            mainUiState.setUpdateBusy(true);
            if (manual) mainUiState.setUpdateStatus("Проверяю…");
        }
        AppUpdater.checkAsync(this, new AppUpdater.CheckCallback() {
            @Override
            public void onResult(AppUpdater.ReleaseInfo info, String error) {
                if (mainUiState != null) mainUiState.setUpdateBusy(false);
                if (error != null) {
                    if (mainUiState != null && manual) mainUiState.setUpdateStatus("Ошибка проверки: " + error);
                    if (manual) toast("Не удалось проверить обновления");
                    return;
                }
                if (info != null) {
                    pendingUpdate = info;
                    if (mainUiState != null) {
                        mainUiState.setUpdateAvailable(info.version);
                        mainUiState.setUpdateStatus("Доступна версия " + info.version);
                    }
                    toast("Доступно обновление v" + info.version);
                } else {
                    pendingUpdate = null;
                    if (mainUiState != null) {
                        mainUiState.setUpdateAvailable("");
                        if (manual) mainUiState.setUpdateStatus("Установлена последняя версия");
                    }
                    if (manual) toast("Обновлений нет");
                }
            }
        });
    }

    private void runCompatProbe() {
        if (busy) return;
        compatRun = true;
        compatProbeState = CompatProbeState.RUNNING;
        compatProbeOutput = "";
        refreshCompatAsync();
        if (!apply("id")) {
            compatRun = false;
            compatProbeState = CompatProbeState.IDLE;
            refreshCompatAsync();
        }
    }

    private void refreshCompatAsync() {
        if (mainUiState == null || compatExec == null || compatExec.isShutdown()) return;
        final CompatProbeState st = compatProbeState;
        final String out = compatProbeOutput;
        compatExec.execute(new Runnable() {
            @Override
            public void run() {
                final CompatSnapshot snap = DeviceCompat.INSTANCE.inspect(Main.this, st, out);
                h.post(new Runnable() {
                    @Override
                    public void run() {
                        if (mainUiState != null) mainUiState.setCompat(snap);
                    }
                });
            }
        });
    }

    /** Console tab: top bar + status + input + log. */
    private View buildShellPage() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Ui.BG);

        LinearLayout root = Ui.col(this);
        root.setPadding(Ui.dp(this, 18), Ui.dp(this, 22), Ui.dp(this, 18), Ui.dp(this, 30));
        scroll.addView(root, new FrameLayout.LayoutParams(-1, -2));

        root.addView(topBar());
        root.addView(titleRow());
        root.addView(inputRow());
        root.addView(consoleCard());
        return scroll;
    }

    private View pasteButton() {
        TextView paste = Ui.label(this, "Вставить", 13.5f, Ui.ACCENT);
        paste.setGravity(Gravity.CENTER);
        paste.setPadding(Ui.dp(this, 18), Ui.dp(this, 12), Ui.dp(this, 18), Ui.dp(this, 12));
        paste.setBackground(Ui.pillRipple(this, Ui.PRIMARY, 0x40FFFFFF));
        paste.setCompoundDrawablesWithIntrinsicBounds(
                M3Icons.clipboard(Ui.ACCENT, Ui.dp(this, 18)), null, null, null);
        paste.setCompoundDrawablePadding(Ui.dp(this, 8));
        paste.setElevation(Ui.dp(this, 4));
        paste.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.tap(v);
                pasteFromClipboard();
            }
        });
        return paste;
    }

    // ------------------------------------------------------------- navigation
    private LinearLayout navBar() {
        LinearLayout wrap = Ui.col(this);
        // M3 Expressive Floating Capsule Container: 30dp radius, subtle accent glow stroke
        wrap.setBackground(Ui.shape(this, Ui.SURFACE, 30f, Ui.BORDER_SOFT, 1.2f));
        wrap.setElevation(Ui.dp(this, 6));

        FrameLayout holder = new FrameLayout(this);

        // M3 Expressive active-indicator pill, slides between items with capsule shape
        navIndicator = new View(this);
        navIndicator.setBackground(Ui.pillShape(this, Ui.PRIMARY, 0, 0));
        navIndicator.setAlpha(0f);
        holder.addView(navIndicator, new FrameLayout.LayoutParams(0, 0));

        LinearLayout row = Ui.row(this);
        row.setPadding(Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6));

        navItems[PAGE_SHELL] = navItem(PAGE_SHELL,
                M3Icons.terminal(Ui.MUTED, Ui.dp(this, 22)), "Shell");
        navItems[PAGE_CUSTOM] = navItem(PAGE_CUSTOM,
                M3Icons.grid(Ui.MUTED, Ui.dp(this, 22)), "Кастомизация");
        navItems[PAGE_SETTINGS] = navItem(PAGE_SETTINGS,
                M3Icons.tune(Ui.MUTED, Ui.dp(this, 22)), "Настройки");
        for (View v : navItems) {
            if (v == null) continue;
            row.addView(v, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        holder.addView(row, new FrameLayout.LayoutParams(-1, -2));

        holder.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b,
                                       int ol, int ot, int or, int ob) {
                if (!indicatorPlaced) {
                    placeIndicator(false);
                }
            }
        });

        wrap.addView(holder, new LinearLayout.LayoutParams(-1, -2));
        return wrap;
    }

    /** Sizes the pill to the selected item and (optionally) slides it there. */
    private void placeIndicator(boolean animate) {
        if (navIndicator == null) return;
        View item = navItems[page];
        if (item == null || item.getWidth() == 0) return;

        FrameLayout.LayoutParams lp =
                (FrameLayout.LayoutParams) navIndicator.getLayoutParams();
        boolean sizeChanged = lp.width != item.getWidth()
                || lp.height != item.getHeight()
                || lp.topMargin != item.getTop();
        lp.width = item.getWidth();
        lp.height = item.getHeight();
        lp.topMargin = item.getTop();
        if (sizeChanged) navIndicator.setLayoutParams(lp);

        float target = item.getLeft();
        if (animate) {
            ObjectAnimator slide = ObjectAnimator.ofFloat(navIndicator, "translationX",
                    navIndicator.getTranslationX(), target);
            slide.setDuration(260L);
            slide.setInterpolator(new android.view.animation.DecelerateInterpolator());
            slide.start();
        } else {
            navIndicator.setTranslationX(target);
        }
        navIndicator.setAlpha(1f);
        indicatorPlaced = true;
    }

    private View navItem(final int idx, M3Icons.Icon icon, String label) {
        LinearLayout item = Ui.col(this);
        item.setGravity(Gravity.CENTER);
        item.setPadding(Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8));
        // Expressive tap response via rounded capsule mask
        item.setBackground(Ui.pillShape(this, 0x00000000, 0, 0));

        ImageView ic = new ImageView(this);
        ic.setImageDrawable(icon);
        ic.setScaleType(ImageView.ScaleType.FIT_CENTER);
        item.addView(ic, new LinearLayout.LayoutParams(Ui.dp(this, 22), Ui.dp(this, 22)));

        TextView lb = Ui.label(this, label, 11f, Ui.MUTED);
        lb.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lbLp = new LinearLayout.LayoutParams(-2, -2);
        lbLp.topMargin = Ui.dp(this, 4);
        item.addView(lb, lbLp);

        navIcons[idx] = ic;
        navLabels[idx] = lb;
        item.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.tap(v);
                switchPage(idx);
            }
        });
        return item;
    }

    private void switchPage(int idx) {
        if (sectionPage() != -1) return;
        page = idx;
        View[] pages = new View[7];
        pages[PAGE_SHELL] = shellPage;
        pages[PAGE_SETTINGS] = settingsPage;
        pages[PAGE_CUSTOM] = customPage;
        for (int i = 0; i < pages.length; i++) {
            if (pages[i] == null) continue;
            if (i == idx) {
                fadeIn(pages[i]);
            } else {
                pages[i].animate().cancel();
                pages[i].setAlpha(1f);
                pages[i].setTranslationY(0f);
                pages[i].setVisibility(View.GONE);
            }
        }
        if (pasteBtn != null) {
            pasteBtn.setVisibility(idx == PAGE_SHELL ? View.VISIBLE : View.GONE);
        }
        for (int i = 0; i < navIcons.length; i++) {
            if (navIcons[i] == null || navLabels[i] == null) continue;
            boolean sel = i == idx;
            Drawable d = navIcons[i].getDrawable();
            if (d != null) d.setTint(sel ? Ui.ACCENT : Ui.MUTED);
            navLabels[i].setTextColor(sel ? Ui.ACCENT : Ui.MUTED);
        }
        placeIndicator(true);
    }

    /** Soft fade + rise used whenever a page becomes visible. */
    private void fadeIn(View v) {
        v.animate().cancel();
        v.setAlpha(0f);
        v.setTranslationY(Ui.dp(this, 10));
        v.setVisibility(View.VISIBLE);
        v.animate().alpha(1f).translationY(0f).setDuration(200L)
                .setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator())
                .start();
    }

    private View topBar() {
        LinearLayout row = Ui.row(this);

        ImageView importBtn = iconButton(
                M3Icons.folder(Ui.ACCENT, Ui.dp(this, 22)),
                new View.OnClickListener() {
                    @Override public void onClick(View v) { pickScriptFile(); }
                });
        row.addView(importBtn, new LinearLayout.LayoutParams(Ui.dp(this, 46), Ui.dp(this, 46)));

        ImageView clearBtn = iconButton(
                M3Icons.trash(Ui.ACCENT, Ui.dp(this, 22)),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        entries.clear();
                        renderLog();
                    }
                });
        LinearLayout.LayoutParams clearLp =
                new LinearLayout.LayoutParams(Ui.dp(this, 46), Ui.dp(this, 46));
        clearLp.leftMargin = Ui.dp(this, 12);
        row.addView(clearBtn, clearLp);

        row.addView(new View(this), Ui.grow());

        ImageView settingsBtn = iconButton(
                M3Icons.tune(Ui.ACCENT, Ui.dp(this, 22)),
                new View.OnClickListener() {
                    @Override public void onClick(View v) { switchPage(PAGE_SETTINGS); }
                });
        row.addView(settingsBtn, new LinearLayout.LayoutParams(Ui.dp(this, 46), Ui.dp(this, 46)));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Ui.dp(this, 20);
        row.setLayoutParams(lp);
        return row;
    }

    private ImageView iconButton(M3Icons.Icon icon, View.OnClickListener l) {
        ImageView b = new ImageView(this);
        b.setImageDrawable(icon);
        b.setScaleType(ImageView.ScaleType.FIT_CENTER);
        b.setBackground(Ui.pillRipple(this, Ui.SURFACE_HIGH, 0x40FFFFFF));
        int p = Ui.dp(this, 12);
        b.setPadding(p, p, p, p);
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.tap(v);
                l.onClick(v);
            }
        });
        return b;
    }

    private View titleRow() {
        LinearLayout row = Ui.row(this);

        TextView title = Ui.label(this, "GC Tune", 28f, Ui.TEXT);
        title.setLetterSpacing(-0.01f);
        row.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));

        // M3 Expressive status capsule: pill container with glowing outline
        LinearLayout pill = Ui.row(this);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setBackground(Ui.pillShape(this, Ui.SURFACE_HIGH, Ui.BORDER_SOFT, 1.2f));
        pill.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 14), Ui.dp(this, 6));

        statusDot = new ImageView(this);
        statusDot.setImageDrawable(iconDotOff);
        statusDot.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(-2, -2);
        dotLp.rightMargin = Ui.dp(this, 7);
        pill.addView(statusDot, dotLp);

        statusText = Ui.text(this, "", 11.5f, Ui.MUTED);
        pill.addView(statusText);

        LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(-2, -2);
        pillLp.bottomMargin = Ui.dp(this, 4);
        row.addView(pill, pillLp);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Ui.dp(this, 20);
        row.setLayoutParams(lp);
        return row;
    }

    /** Breathing scale on the status dot while a command is in flight. */
    private void setDotPulse(boolean on) {
        if (statusDot == null) return;
        if (on) {
            if (dotPulse == null) {
                android.animation.PropertyValuesHolder sx =
                        android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.4f);
                android.animation.PropertyValuesHolder sy =
                        android.animation.PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.4f);
                dotPulse = ObjectAnimator.ofPropertyValuesHolder(statusDot, sx, sy);
                dotPulse.setDuration(500L);
                dotPulse.setRepeatCount(ValueAnimator.INFINITE);
                dotPulse.setRepeatMode(ValueAnimator.REVERSE);
            }
            if (!dotPulse.isRunning()) dotPulse.start();
        } else if (dotPulse != null) {
            dotPulse.cancel();
            statusDot.setScaleX(1f);
            statusDot.setScaleY(1f);
        }
    }

    private View inputRow() {
        LinearLayout row = Ui.row(this);

        LinearLayout box = Ui.col(this);
        // Expressive input shape: generous 22dp corner radius with deep background
        final android.graphics.drawable.GradientDrawable boxBg =
                Ui.shape(this, Ui.INPUT_BG, 22f, Ui.BORDER, 1.2f);
        box.setBackground(boxBg);
        box.setPadding(Ui.dp(this, 16), Ui.dp(this, 10), Ui.dp(this, 16), Ui.dp(this, 10));

        cmdInput = new EditText(this);
        cmdInput.setBackground(null);
        cmdInput.setTextColor(Ui.TEXT);
        cmdInput.setHintTextColor(Ui.MUTED);
        cmdInput.setHint("Команда или скрипт");
        cmdInput.setTypeface(Typeface.MONOSPACE);
        cmdInput.setTextSize(14f);
        cmdInput.setGravity(Gravity.TOP | Gravity.START);
        cmdInput.setMinLines(2);
        cmdInput.setMaxLines(8);
        cmdInput.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 4));
        cmdInput.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                boxBg.setStroke(Ui.dp(Main.this, hasFocus ? 2f : 1.2f),
                        hasFocus ? Ui.ACCENT : Ui.BORDER);
            }
        });
        box.addView(cmdInput, new LinearLayout.LayoutParams(-1, -2));

        row.addView(box, new LinearLayout.LayoutParams(0, -2, 1f));

        runBtn = new ImageView(this);
        runBtn.setImageDrawable(iconPlay);
        runBtn.setScaleType(ImageView.ScaleType.FIT_CENTER);
        runBtn.setBackground(Ui.pillRipple(this, Ui.PRIMARY, 0x40FFFFFF));
        int p = Ui.dp(this, 14);
        runBtn.setPadding(p, p, p, p);
        runBtn.setElevation(Ui.dp(this, 3));
        runBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.tap(v);
                if (busy) cancelRun(); else executeCurrentCommand();
            }
        });
        LinearLayout.LayoutParams runLp = new LinearLayout.LayoutParams(Ui.dp(this, 52), Ui.dp(this, 52));
        runLp.leftMargin = Ui.dp(this, 12);
        row.addView(runBtn, runLp);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dp(this, 12);
        lp.bottomMargin = Ui.dp(this, 18);
        row.setLayoutParams(lp);
        return row;
    }

    private View consoleCard() {
        LinearLayout card = Ui.col(this);
        // Expressive card container: 24dp radius, subtle micro-contrast border
        card.setBackground(Ui.shape(this, Ui.SURFACE, 24f, Ui.BORDER_SOFT, 1.2f));

        // ---- header: caption + copy-to-clipboard
        LinearLayout head = Ui.row(this);
        head.setPadding(Ui.dp(this, 18), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 10));
        head.addView(Ui.section(this, "Консоль"),
                new LinearLayout.LayoutParams(0, -2, 1f));

        ImageView copyBtn = new ImageView(this);
        copyBtn.setImageDrawable(M3Icons.clipboard(Ui.MUTED, Ui.dp(this, 17)));
        copyBtn.setScaleType(ImageView.ScaleType.FIT_CENTER);
        copyBtn.setBackground(Ui.pillRipple(this, 0x00000000, 0x306CE5A8));
        int cp = Ui.dp(this, 8);
        copyBtn.setPadding(cp, cp, cp, cp);
        copyBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { Ui.tap(v); copyLog(); }
        });
        head.addView(copyBtn, new LinearLayout.LayoutParams(-2, -2));
        card.addView(head, new LinearLayout.LayoutParams(-1, -2));

        View divider = new View(this);
        divider.setBackgroundColor(Ui.BORDER_SOFT);
        card.addView(divider, new LinearLayout.LayoutParams(-1, Ui.dp(this, 1)));

        // ---- body: scrollable log + "jump to bottom" bubble
        FrameLayout body = new FrameLayout(this);

        logScroll = new ScrollView(this);
        logScroll.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 16), Ui.dp(this, 12));
        logScroll.setVerticalScrollBarEnabled(false);

        logView = new TextView(this);
        logView.setTextColor(Ui.TEXT);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setTextSize(12.5f);
        logView.setLetterSpacing(0.02f);
        logView.setTextIsSelectable(true);
        logScroll.addView(logView);
        body.addView(logScroll, new FrameLayout.LayoutParams(-1, -1));

        jumpLogBtn = new ImageView(this);
        jumpLogBtn.setImageDrawable(M3Icons.chevron(Ui.ACCENT, Ui.dp(this, 18)));
        jumpLogBtn.setScaleType(ImageView.ScaleType.FIT_CENTER);
        jumpLogBtn.setRotation(90f);
        jumpLogBtn.setBackground(Ui.pillRipple(this, Ui.PRIMARY, 0x40FFFFFF));
        int jp = Ui.dp(this, 10);
        jumpLogBtn.setPadding(jp, jp, jp, jp);
        jumpLogBtn.setElevation(Ui.dp(this, 3));
        jumpLogBtn.setVisibility(View.GONE);
        FrameLayout.LayoutParams jumpLp =
                new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        jumpLp.rightMargin = Ui.dp(this, 12);
        jumpLp.bottomMargin = Ui.dp(this, 12);
        body.addView(jumpLogBtn, jumpLp);
        jumpLogBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.tap(v);
                logScroll.fullScroll(View.FOCUS_DOWN);
            }
        });

        logScroll.setOnScrollChangeListener(new View.OnScrollChangeListener() {
            @Override
            public void onScrollChange(View v, int sx, int sy, int ox, int oy) {
                jumpLogBtn.setVisibility(v.canScrollVertically(1) ? View.VISIBLE : View.GONE);
            }
        });

        card.addView(body, new LinearLayout.LayoutParams(-1, Ui.dp(this, 260)));
        return card;
    }

    /** Plain-text dump of the console for the copy button. */
    private void copyLog() {
        if (entries.isEmpty()) {
            toast("Консоль пуста");
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (Entry e : entries) {
            if (e.status) {
                sb.append(e.out).append('\n');
            } else {
                sb.append("uid1000$ ").append(e.cmd).append('\n');
                if (e.pending) sb.append("…выполняется\n");
                else if (e.failed) sb.append("нет ответа от uid 1000\n");
                else {
                    sb.append(e.out).append('\n');
                    if (e.rc != RC_UNKNOWN) sb.append("rc ").append(e.rc).append('\n');
                }
            }
            sb.append('\n');
        }
        try {
            android.content.ClipboardManager clipboard =
                    (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("GC Tune", sb.toString()));
            toast("Вывод скопирован");
        } catch (Throwable t) {
            toast("Не удалось скопировать");
        }
    }

    // ----------------------------------------------------------------- theme
    private View buildThemePage() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Ui.BG);

        LinearLayout root = Ui.col(this);
        root.setPadding(Ui.dp(this, 18), Ui.dp(this, 22), Ui.dp(this, 18), Ui.dp(this, 30));
        scroll.addView(root, new FrameLayout.LayoutParams(-1, -2));

        TextView title = Ui.label(this, "Тема", 26f, Ui.TEXT);
        root.addView(pageTitle(title, "Установка и применение .itz"));

        themeHint = hintCard();
        themeHint.setVisibility(View.GONE);
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(-1, -2);
        hintLp.bottomMargin = Ui.dp(this, 14);
        root.addView(themeHint, hintLp);

        // ---- file card
        LinearLayout fileCard = Ui.col(this);
        fileCard.setBackground(Ui.shape(this, Ui.SURFACE, 12f, Ui.BORDER_SOFT, 1f));
        fileCard.setPadding(Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14));
        fileCard.addView(Ui.section(this, "Файл темы (.itz)"));

        themeFileText = Ui.text(this, "файл не выбран", 14f, Ui.TEXT);
        LinearLayout.LayoutParams fileLp = new LinearLayout.LayoutParams(-2, -2);
        fileLp.topMargin = Ui.dp(this, 8);
        fileCard.addView(themeFileText, fileLp);

        View choose = pillButton(M3Icons.folder(Ui.ACCENT, Ui.dp(this, 18)), "Выбрать .itz",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { pickThemeFile(); }
                });
        LinearLayout.LayoutParams chooseLp = new LinearLayout.LayoutParams(-1, -2);
        chooseLp.topMargin = Ui.dp(this, 12);
        fileCard.addView(choose, chooseLp);

        LinearLayout.LayoutParams fileCardLp = new LinearLayout.LayoutParams(-1, -2);
        fileCardLp.bottomMargin = Ui.dp(this, 14);
        root.addView(fileCard, fileCardLp);

        // ---- install button
        View install = pillButton(M3Icons.play(Ui.ACCENT, Ui.dp(this, 18)),
                "Установить и открыть iTheme",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { runThemeInstall(); }
                });
        installBtn = install;
        LinearLayout.LayoutParams installLp = new LinearLayout.LayoutParams(-1, -2);
        installLp.bottomMargin = Ui.dp(this, 14);
        root.addView(install, installLp);

        // ---- status card
        LinearLayout statusCard = Ui.col(this);
        statusCard.setBackground(Ui.shape(this, Ui.INPUT_BG, 12f, Ui.BORDER, 1.2f));
        statusCard.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        themeStatusText = Ui.text(this, "Выберите .itz и нажмите «Установить»", 13f, Ui.MUTED);
        statusCard.addView(themeStatusText);
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(-1, -2);
        statusLp.bottomMargin = Ui.dp(this, 14);
        root.addView(statusCard, statusLp);

        TextView note = Ui.text(this,
                "Копия файла — в Download/gctune. Применение — при открытом режиме игры.",
                11.5f, Ui.MUTED);
        LinearLayout.LayoutParams noteLp = new LinearLayout.LayoutParams(-1, -2);
        noteLp.bottomMargin = Ui.dp(this, 24);
        root.addView(note, noteLp);

        return scroll;
    }

    /** Big Expressive page title with generous typography and a muted subtitle underneath. */
    private View pageTitle(TextView title, String subtitle) {
        LinearLayout col = Ui.col(this);
        title.setTextSize(28f);
        title.setLetterSpacing(-0.01f);
        col.addView(title);
        TextView sub = Ui.text(this, subtitle, 12.5f, Ui.MUTED);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(-2, -2);
        subLp.topMargin = Ui.dp(this, 4);
        col.addView(sub, subLp);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.bottomMargin = Ui.dp(this, 20);
        col.setLayoutParams(lp);
        return col;
    }

    private View pillButton(M3Icons.Icon icon, String label, View.OnClickListener onClick) {
        LinearLayout row = Ui.row(this);
        row.setGravity(Gravity.CENTER);
        // Expressive full capsule pill button (radius = height / 2) with micro-elevation
        row.setBackground(Ui.pillRipple(this, Ui.PRIMARY, 0x40FFFFFF));
        row.setPadding(Ui.dp(this, 18), Ui.dp(this, 13), Ui.dp(this, 18), Ui.dp(this, 13));
        row.setElevation(Ui.dp(this, 2));

        ImageView ic = new ImageView(this);
        ic.setImageDrawable(icon);
        ic.setScaleType(ImageView.ScaleType.FIT_CENTER);
        row.addView(ic, new LinearLayout.LayoutParams(Ui.dp(this, 20), Ui.dp(this, 20)));

        TextView lb = Ui.label(this, label, 14f, Ui.TEXT);
        LinearLayout.LayoutParams lbLp = new LinearLayout.LayoutParams(-2, -2);
        lbLp.leftMargin = Ui.dp(this, 10);
        row.addView(lb, lbLp);

        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.tap(v);
                onClick.onClick(v);
            }
        });
        return row;
    }

    /** Pill button without an icon — for narrow half-width pairs. */
    private View textButton(String label, View.OnClickListener onClick) {
        LinearLayout row = Ui.row(this);
        row.setGravity(Gravity.CENTER);
        row.setBackground(Ui.pillRipple(this, Ui.PRIMARY, 0x40FFFFFF));
        row.setPadding(Ui.dp(this, 14), Ui.dp(this, 13), Ui.dp(this, 14), Ui.dp(this, 13));
        row.setElevation(Ui.dp(this, 2));
        TextView lb = Ui.label(this, label, 14f, Ui.TEXT);
        lb.setGravity(Gravity.CENTER);
        row.addView(lb);
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.tap(v);
                onClick.onClick(v);
            }
        });
        return row;
    }

    /** "Open the game mode" hint with an arrow, pulses while a command is pending. */
    private View hintCard() {
        LinearLayout card = Ui.row(this);
        // M3 Expressive Container: 22dp corner radius with glowing outline
        card.setBackground(Ui.shape(this, 0x1A6CE5A8, 22f, Ui.ACCENT, 1.2f));
        card.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 14));

        ImageView arrow = new ImageView(this);
        arrow.setImageDrawable(M3Icons.arrowUpRight(Ui.ACCENT, Ui.dp(this, 28)));
        arrow.setScaleType(ImageView.ScaleType.FIT_CENTER);
        card.addView(arrow, new LinearLayout.LayoutParams(Ui.dp(this, 32), Ui.dp(this, 32)));

        LinearLayout col = Ui.col(this);
        col.addView(Ui.label(this, "Откройте режим игры", 15.5f, Ui.ACCENT));
        TextView sub = Ui.text(this,
                "Команда выполнится сама, как только откроете шторку Game Cube — "
                        + "FpsManager запустит её автоматически.", 12f, Ui.TEXT);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(-1, -2);
        subLp.topMargin = Ui.dp(this, 4);
        col.addView(sub, subLp);

        LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(0, -2, 1f);
        colLp.leftMargin = Ui.dp(this, 14);
        card.addView(col, colLp);
        return card;
    }

    // -------------------------------------------------------- theme: picking
    private void pickThemeFile() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "application/octet-stream", "application/zip", "application/x-zip-compressed", "*/*"});
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(Intent.createChooser(intent, "Файл темы (.itz)"), REQ_PICK_ITZ);
        } catch (Throwable t) {
            toast("Проводник недоступен");
        }
    }

    /**
     * Prepares the picked .itz for the uid 1000 channel: prefers the ORIGINAL file
     * path (resolved from the SAF uri) so the command works on the user's own file,
     * falls back to copying into Download/gctune via MediaStore (no permission needed).
     * stagedPath is nulled while staging so an install can never use a stale file.
     */
    private void stageThemeFile(final Uri src) {
        if (staging) {
            toast("Файл ещё готовится");
            return;
        }
        staging = true;
        stagedPath = null;
        stagedMd5 = null;
        if (themeFileText != null) themeFileText.setText("подготовка…");
        if (themeUiState != null) themeUiState.setFileName("подготовка…");
        themeStatus("Читаю файл…", Ui.MUTED);
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    final String picked = queryDisplayName(src);
                    String path = null;
                    String md5 = null;

                    // 1) the picked file itself, if it already lives on /storage
                    String real = resolveRealPath(src);
                    if (real != null && real.startsWith("/")
                            && (real.startsWith("/storage/") || real.startsWith("/sdcard/"))
                            && !real.contains("/Android/") && new File(real).isFile()) {
                        try {
                            md5 = md5File(new File(real));
                            path = real;
                        } catch (Throwable t) {
                            Log.e("GCTune", "direct stage failed: " + t);
                            path = null;
                        }
                    }

                    // 2) copy into a location the channel can read
                    if (path == null) {
                        String staged = null;
                        Throwable firstErr = null;
                        if (Build.VERSION.SDK_INT >= 29) {
                            try {
                                staged = copyToDownloads(src, STAGE_NAME);
                            } catch (Throwable t) {
                                Log.e("GCTune", "MediaStore stage failed: " + t);
                                firstErr = t;
                            }
                        }
                        if (staged == null) {
                            try {
                                staged = copyToAppFiles(src, STAGE_NAME);
                            } catch (Throwable t) {
                                if (firstErr == null) firstErr = t;
                            }
                        }
                        if (staged == null) {
                            throw firstErr != null ? firstErr : new Exception("копирование не удалось");
                        }
                        // reading it back proves the reported path really holds the copy
                        md5 = md5File(new File(staged));
                        path = staged;
                    }

                    // 2.5) id-substitution: custom .itz files keep the ids of paid
                    // store themes as placeholders, so iTheme shows a price on them.
                    // Stage a copy with neutral ids instead of the picked file.
                    String idNote = null;
                    if (path != null && path.toLowerCase(java.util.Locale.ROOT).endsWith(".itz")) {
                        File dl = Environment.getExternalStoragePublicDirectory(
                                Environment.DIRECTORY_DOWNLOADS);
                        File dst = new File(dl, STAGE_DIR + "/" + STAGE_NAME);
                        File tmp = new File(dl, STAGE_DIR + "/" + STAGE_NAME + ".tmp");
                        try {
                            int n = ThemePatcher.patch(new File(path), tmp);
                            if (n > 0) {
                                // rename replaces the destination atomically (same dir)
                                if (!tmp.renameTo(dst)) {
                                    throw new Exception("не удалось записать " + dst.getName());
                                }
                                path = dst.getAbsolutePath();
                                md5 = md5File(dst);
                                idNote = "id подменены: " + n + " → "
                                        + ThemePatcher.FREE_ID + "/" + ThemePatcher.FREE_UID;
                            } else {
                                tmp.delete();
                                idNote = "description.xml без id — файл не тронут";
                            }
                        } catch (Throwable t) {
                            Log.e("GCTune", "id patch failed: " + t);
                            tmp.delete();
                            idNote = "id НЕ подменены: " + t.getMessage();
                        }
                    }

                    final String fp = path;
                    final String idNoteF = idNote;
                    final String fm = md5;
                    final long size = new File(path).length();
                    final String sizeTxt = humanSize(size);
                    h.post(new Runnable() {
                        @Override public void run() {
                            staging = false;
                            stagedPath = fp;
                            stagedMd5 = fm;
                            if (themeFileText != null) themeFileText.setText(picked + " · " + sizeTxt + "\n" + fp);
                            if (themeUiState != null) themeUiState.setFileName(picked + " · " + sizeTxt);
                            themeStatus("Файл готов, md5 " + fm + " — можно устанавливать"
                                    + (idNoteF != null ? "\n" + idNoteF : ""), Ui.TEXT);
                        }
                    });
                } catch (final Throwable t) {
                    h.post(new Runnable() {
                        @Override public void run() {
                            staging = false;
                            stagedPath = null;
                            stagedMd5 = null;
                            if (themeFileText != null) themeFileText.setText("файл не выбран");
                            if (themeUiState != null) themeUiState.setFileName("");
                            themeStatus("Ошибка подготовки: " + t.getMessage(), Ui.ERROR);
                        }
                    });
                }
            }
        }).start();
    }

    /** Best-effort filesystem path behind a SAF/content uri (null if none). */
    private String resolveRealPath(Uri uri) {
        if (uri == null) return null;
        if ("file".equals(uri.getScheme())) return uri.getPath();
        Cursor c = null;
        try {
            c = getContentResolver().query(uri,
                    new String[]{MediaStore.MediaColumns.DATA}, null, null, null);
            if (c != null && c.moveToFirst()) {
                String p = c.getString(0);
                if (p != null && !p.isEmpty()) return p;
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.close();
        }
        return null;
    }

    /** Streaming MD5 of a local file (also used to verify what the channel reads). */
    private static String md5File(File f) throws Exception {
        java.security.MessageDigest md = java.security.MessageDigest.getInstance("MD5");
        InputStream in = new java.io.FileInputStream(f);
        try {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        } finally {
            try { in.close(); } catch (Throwable ignored) {}
        }
        byte[] d = md.digest();
        StringBuilder sb = new StringBuilder(32);
        for (byte b : d) sb.append(String.format(java.util.Locale.US, "%02x", b));
        return sb.toString();
    }

    private String queryDisplayName(Uri uri) {
        Cursor c = null;
        try {
            c = getContentResolver().query(uri,
                    new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                if (n != null && !n.isEmpty()) return n;
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.close();
        }
        return STAGE_NAME;
    }

    /** API 29+: public Download/gctune/theme.itz via MediaStore (no storage permission). */
    private String copyToDownloads(Uri src, String name) throws Exception {
        ContentResolver r = getContentResolver();
        String rel = Environment.DIRECTORY_DOWNLOADS + "/" + STAGE_DIR;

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

        stagedBytes = 0;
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
                stagedBytes += n;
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
                    + "/" + STAGE_DIR + "/" + name;
        }
        return path;
    }

    /** Fallback: app-specific external dir (needs no permission on any API level). */
    private String copyToAppFiles(Uri src, String name) throws Exception {
        File dir = getExternalFilesDir(null);
        if (dir == null) throw new Exception("нет внешнего хранилища");
        File f = new File(dir, name);

        InputStream in = getContentResolver().openInputStream(src);
        if (in == null) throw new Exception("источник недоступен");
        OutputStream os = new FileOutputStream(f);
        stagedBytes = 0;
        try {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                os.write(buf, 0, n);
                stagedBytes += n;
            }
            os.flush();
        } finally {
            try { os.close(); } catch (Throwable ignored) {}
            try { in.close(); } catch (Throwable ignored) {}
        }
        return f.getAbsolutePath();
    }

    private static String humanSize(long bytes) {
        if (bytes >= 1048576L) {
            return String.format(java.util.Locale.US, "%.1f МБ", bytes / 1048576.0);
        }
        if (bytes >= 1024L) return (bytes / 1024L) + " КБ";
        return bytes + " Б";
    }

    // ---------------------------------------------------------- theme: install
    private void runThemeInstall() {
        if (busy) {
            toast("Дождитесь текущей команды");
            return;
        }
        if (staging) {
            toast("Файл ещё готовится — подождите");
            return;
        }
        if (stagedPath == null || stagedPath.isEmpty()) {
            toast("Сначала выберите .itz");
            return;
        }
        themeRun = true;
        themeStatus("Команда отправлена — откройте режим игры…", Ui.ACCENT);
        showHint();
        if (!apply(themeCommand())) {
            themeRun = false;
            hideHint();
            themeStatus("GC Tune не в списке игр — добавьте приложение и повторите", Ui.ERROR);
        }
    }

    /**
     * Install command: probes the staged source (and verifies its md5 against the one
     * computed at staging time, so a stale file is reported instead of silently used),
     * replaces every .itz inside the theme package's .../T directory only, verifies
     * each copy, then restarts iTheme and opens it. Package name is derived from the
     * .dwd path letters - no hard-coded device, theme or file names.
     */
    private String themeCommand() {
        String src = (stagedPath == null ? "" : stagedPath).replace("'", "");
        String expect = stagedMd5 == null ? "" : stagedMd5;
        return "EXPECT=" + expect + "; S=; for p in '" + src + "'"
                + " /storage/emulated/0/Download/" + STAGE_DIR + "/" + STAGE_NAME
                + " /sdcard/Download/" + STAGE_DIR + "/" + STAGE_NAME
                + " /storage/emulated/0/Android/data/" + PKG + "/files/" + STAGE_NAME
                + "; do [ -r \"$p\" ] && S=\"$p\" && break; done;"
                + "if [ -z \"$S\" ]; then echo SRC_UNREADABLE;"
                + " else A=$(md5sum \"$S\" | cut -d' ' -f1);"
                + " if [ -n \"$EXPECT\" ] && [ \"$A\" != \"$EXPECT\" ]; then echo SRC_STALE:$A;"
                + " else echo SRC_OK;"
                + " LIST=$(find /data/bbkcore -name '*.itz' -path '*/T/*' 2>/dev/null);"
                + " if [ -z \"$LIST\" ]; then echo NO_THEME_FOUND;"
                + " else T1=$(echo \"$LIST\" | head -n1); P=${T1%/*}; P=${P%/*}; P=${P##*/.dwd/};"
                + " LE=$(echo \"$P\" | tr -d /);"
                + " PKG=$(pm list packages 2>/dev/null | sed 's/^package://' | while read q;"
                + " do [ \"$(echo \"$q\" | tr -d .)\" = \"$LE\" ] && echo \"$q\"; done | head -n1);"
                + " case \"$PKG\" in *.*.*) am force-stop \"$PKG\";; esac;"
                + " echo \"$LIST\" | while read T; do ERR=$(cat \"$S\" > \"$T\" 2>&1);"
                + " B=$(md5sum \"$T\" 2>/dev/null | cut -d' ' -f1);"
                + " if [ \"$A\" = \"$B\" ]; then echo OK:$T; else echo \"FAIL:$T $ERR\"; fi; done;"
                + " echo FOUND=$(echo \"$LIST\" | wc -l);"
                + " case \"$PKG\" in *.*.*) "
                + " ACT=$(cmd package resolve-activity --brief -c android.intent.category.LAUNCHER \"$PKG\" 2>/dev/null | tail -n1);"
                + " echo ACT=$ACT;"
                + " O=$(am start -n \"$ACT\" 2>&1 | tail -n3); echo \"$O\";"
                + " echo \"$O\" | grep -q Starting && echo APP_OPENED || {"
                + " M=$(monkey -p \"$PKG\" -c android.intent.category.LAUNCHER 1 2>&1 | tail -n2); echo \"$M\";"
                + " echo \"$M\" | grep -q 'Events injected' && echo APP_OPENED || echo APP_FAILED; };;"
                + " *) echo NO_PKG;; esac;"
                + " fi; fi; fi";
    }

    private void themeStatus(String s, int color) {
        if (themeUiState != null) {
            themeUiState.setStatusText(s);
            themeUiState.setStatusError(color == Ui.ERROR);
        }
        if (themeStatusText == null) return;
        themeStatusText.setText(s);
        themeStatusText.setTextColor(color);
    }

    private void showHint() {
        if (themeUiState != null) themeUiState.setShowHint(true);
        if (iconsUiState != null) iconsUiState.setShowHint(true);
        if (themeHint == null) return;
        themeHint.setVisibility(View.VISIBLE);
        if (hintPulse == null) {
            hintPulse = ObjectAnimator.ofFloat(themeHint, View.ALPHA, 1f, 0.35f);
            hintPulse.setDuration(700);
            hintPulse.setRepeatCount(ValueAnimator.INFINITE);
            hintPulse.setRepeatMode(ValueAnimator.REVERSE);
        }
        hintPulse.start();
    }

    private void hideHint() {
        if (themeUiState != null) themeUiState.setShowHint(false);
        if (iconsUiState != null) iconsUiState.setShowHint(false);
        if (themeHint == null) return;
        if (hintPulse != null) hintPulse.cancel();
        themeHint.setAlpha(1f);
        themeHint.setVisibility(View.GONE);
    }

    /** Turns the uid 1000 output of the theme command into a human status line. */
    private void themeResult(boolean ok, Entry e) {
        themeRun = false;
        hideHint();
        String out = (ok && e != null && e.out != null) ? e.out : "";
        if (!ok) {
            themeStatus("Нет ответа от uid 1000 — откройте режим игры и повторите", Ui.ERROR);
        } else if (out.contains("SRC_UNREADABLE")) {
            themeStatus("uid 1000 не может прочитать файл-источник", Ui.ERROR);
        } else if (out.contains("SRC_STALE")) {
            themeStatus("Источник не совпадает с выбранным файлом — повторите выбор", Ui.ERROR);
        } else if (out.contains("NO_THEME_FOUND")) {
            themeStatus("В папке .../theme/.dwd/.../T нет ни одного .itz", Ui.ERROR);
        } else if (out.contains("NO_PKG")) {
            themeStatus("Пакет iTheme определить не удалось — подробности в консоли", Ui.ERROR);
        } else if (!out.contains("OK:")) {
            themeStatus("Запись не удалась — вывод в консоли (вкладка Shell)", Ui.ERROR);
        } else {
            int n = countOccurrences(out, "OK:");
            int fails = countOccurrences(out, "FAIL:");
            String base = "Заменено файлов: " + n + (fails > 0 ? ", ошибок: " + fails : "");
            if (out.contains("APP_FAILED")) {
                themeStatus(base + " — iTheme не открылся, вывод в консоли", Ui.ERROR);
            } else if (out.contains("APP_OPENED")) {
                themeStatus(base + ", iTheme открыт — применяйте тему", Ui.ACCENT);
            } else {
                themeStatus(base + " — подробности в консоли", Ui.TEXT);
            }
        }
    }

    private static int countOccurrences(String haystack, String needle) {
        int i = 0, n = 0;
        while ((i = haystack.indexOf(needle, i)) >= 0) {
            n++;
            i += needle.length();
        }
        return n;
    }

    // ---------------------------------------------------------------- icons
    private View buildIconsPage() {
        // saved tuning survives restarts
        iconsColor = prefs.getInt("icons_color", iconsColor);
        iconsDesat = prefs.getInt("icons_desat", iconsDesat);
        iconsLighten = prefs.getInt("icons_lighten", iconsLighten);
        iconsStrength = prefs.getInt("icons_strength", iconsStrength);
        iconsPackPkg = prefs.getString("icons_pack", iconsPackPkg);
        iconsPackLabel = prefs.getString("icons_pack_label", iconsPackLabel);
        iconsBgEnabled = prefs.getBoolean("icons_bg", iconsBgEnabled);
        iconsBgColor = prefs.getInt("icons_bg_color", iconsBgColor);
        iconsMonetEnabled = prefs.getBoolean("icons_monet", iconsMonetEnabled);
        if (iconsMonetEnabled) {
            iconsColor = getMonetPrimaryColor();
        }
        iconsScale = prefs.getInt("icons_scale", iconsScale);
        iconsFgScale = prefs.getInt("icons_fg_scale", iconsFgScale);
        iconsRadius = prefs.getInt("icons_radius", iconsRadius);
        iconsShape = prefs.getInt("icons_shape", iconsShape);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Ui.BG);

        LinearLayout root = Ui.col(this);
        root.setPadding(Ui.dp(this, 18), Ui.dp(this, 22), Ui.dp(this, 18), Ui.dp(this, 30));
        scroll.addView(root, new FrameLayout.LayoutParams(-1, -2));

        TextView iconsTitle = Ui.label(this, "Иконки", 26f, Ui.TEXT);
        root.addView(pageTitle(iconsTitle, "Перекраска и стилизация иконок"));

        // ---- preview card
        LinearLayout previewCard = Ui.col(this);
        previewCard.setBackground(Ui.shape(this, Ui.SURFACE, 12f, Ui.BORDER_SOFT, 1f));
        previewCard.setPadding(Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14));
        previewCard.addView(Ui.section(this, "Предпросмотр"));
        iconsPreviewRow = new LinearLayout(this);
        iconsPreviewRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams prevLp = new LinearLayout.LayoutParams(-1, -2);
        prevLp.topMargin = Ui.dp(this, 10);
        previewCard.addView(iconsPreviewRow, prevLp);
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(-1, -2);
        cardLp.bottomMargin = Ui.dp(this, 14);
        root.addView(previewCard, cardLp);

        // ---- icon source: system icons or an imported icon pack
        LinearLayout srcCard = Ui.col(this);
        srcCard.setBackground(Ui.shape(this, Ui.SURFACE, 12f, Ui.BORDER_SOFT, 1f));
        srcCard.setPadding(Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14));
        srcCard.addView(Ui.section(this, "Источник иконок"));

        LinearLayout srcRow = new LinearLayout(this);
        srcRow.setOrientation(LinearLayout.HORIZONTAL);
        srcRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams srcRowLp = new LinearLayout.LayoutParams(-1, -2);
        srcRowLp.topMargin = Ui.dp(this, 10);
        iconsSourceValue = Ui.text(this, iconsPackPkg.isEmpty() ? "Системные иконки" : iconsPackLabel,
                14f, Ui.TEXT);
        srcRow.addView(iconsSourceValue, new LinearLayout.LayoutParams(0, -2, 1f));
        View pickBtn = pillButton(M3Icons.folder(Ui.ACCENT, Ui.dp(this, 18)), "Пак",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { chooseIconPack(); }
                });
        LinearLayout.LayoutParams pickLp = new LinearLayout.LayoutParams(-2, -2);
        pickLp.leftMargin = Ui.dp(this, 10);
        srcRow.addView(pickBtn, pickLp);
        srcCard.addView(srcRow);

        LinearLayout.LayoutParams srcCardLp = new LinearLayout.LayoutParams(-1, -2);
        srcCardLp.topMargin = Ui.dp(this, 16);
        srcCardLp.bottomMargin = Ui.dp(this, 14);
        root.addView(srcCard, srcCardLp);

        // ---- color picker & Monet mode
        LinearLayout colorCard = Ui.col(this);
        colorCard.setBackground(Ui.shape(this, Ui.SURFACE, 12f, Ui.BORDER_SOFT, 1f));
        colorCard.setPadding(Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14));
        colorCard.addView(Ui.section(this, "Цвет перекраски"));

        // Switch: Monet (Auto-extract colors from wallpaper) vs Manual
        LinearLayout monetRow = new LinearLayout(this);
        monetRow.setOrientation(LinearLayout.HORIZONTAL);
        monetRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams monetRowLp = new LinearLayout.LayoutParams(-1, -2);
        monetRowLp.topMargin = Ui.dp(this, 8);
        LinearLayout monetTextCol = Ui.col(this);
        monetTextCol.addView(Ui.text(this, "Monet (цвета из обоев)", 14f, Ui.TEXT));
        monetTextCol.addView(Ui.text(this, "Автоматически брать цвета темы из обоев", 11.5f, Ui.MUTED));
        monetRow.addView(monetTextCol, new LinearLayout.LayoutParams(0, -2, 1f));

        final MaterialSwitch monetSw = new MaterialSwitch(this);
        monetSw.setChecked(iconsMonetEnabled);
        tintSwitch(monetSw);
        monetRow.addView(monetSw);
        colorCard.addView(monetRow, monetRowLp);

        // Container for manual color selection (presets + HEX)
        manualColorBox = Ui.col(this);
        manualColorBox.setVisibility(iconsMonetEnabled ? View.GONE : View.VISIBLE);

        // preset swatches
        String[] presets = {"#3D7D56", "#E53935", "#1E88E5", "#FDD835", "#8E24AA",
                "#FB8C00", "#00ACC1", "#F06292", "#5D4037", "#455A64"};
        LinearLayout swatchRow = new LinearLayout(this);
        swatchRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(-1, -2);
        swLp.topMargin = Ui.dp(this, 12);
        manualColorBox.addView(swatchRow, swLp);
        for (String hex : presets) {
            final int color = parseColor(hex);
            View sw = swatch(color);
            sw.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { Ui.tap(v); setIconsColor(color); }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, 34), Ui.dp(this, 34));
            lp.rightMargin = Ui.dp(this, 8);
            swatchRow.addView(sw, lp);
        }

        // hex input
        LinearLayout hexRow = new LinearLayout(this);
        hexRow.setOrientation(LinearLayout.HORIZONTAL);
        hexRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hexLp = new LinearLayout.LayoutParams(-1, -2);
        hexLp.topMargin = Ui.dp(this, 12);
        manualColorBox.addView(hexRow, hexLp);
        hexRow.addView(Ui.label(this, "HEX:", 13f, Ui.MUTED));
        iconsColorInput = new EditText(this);
        iconsColorInput.setText(String.format("#%06X", iconsColor & 0xFFFFFF));
        iconsColorInput.setInputType(InputType.TYPE_CLASS_TEXT);
        iconsColorInput.setTextSize(13f);
        iconsColorInput.setTextColor(Ui.TEXT);
        iconsColorInput.setGravity(Gravity.CENTER);
        iconsColorInput.setBackground(Ui.shape(this, Ui.INPUT_BG, 8f, Ui.BORDER, 1f));
        iconsColorInput.setPadding(Ui.dp(this, 8), Ui.dp(this, 5), Ui.dp(this, 8), Ui.dp(this, 5));
        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(0, -2, 1f);
        inputLp.leftMargin = Ui.dp(this, 10);
        hexRow.addView(iconsColorInput, inputLp);
        iconsColorInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                try {
                    setIconsColor(parseColor(s.toString().trim()));
                } catch (Throwable ignored) {}
            }
        });

        colorCard.addView(manualColorBox);

        monetSw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
                Ui.tap(b);
                iconsMonetEnabled = checked;
                manualColorBox.setVisibility(checked ? View.GONE : View.VISIBLE);
                if (checked) {
                    int monet = getMonetPrimaryColor();
                    setIconsColor(monet);
                    toast("Цвет взят из обоев (Monet)");
                }
                saveIconsPrefs();
                refreshIconsPreview();
            }
        });

        LinearLayout.LayoutParams colorCardLp = new LinearLayout.LayoutParams(-1, -2);
        colorCardLp.bottomMargin = Ui.dp(this, 14);
        root.addView(colorCard, colorCardLp);

        // ---- fine tuning sliders
        LinearLayout tuneCard = Ui.col(this);
        tuneCard.setBackground(Ui.shape(this, Ui.SURFACE, 12f, Ui.BORDER_SOFT, 1f));
        tuneCard.setPadding(Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14));
        tuneCard.addView(Ui.section(this, "Тонкая настройка"));
        sbDesat = addSlider(tuneCard, "Обесцвечивание", iconsDesat, new IntSetter() {
            @Override public void set(int v) { iconsDesat = v; }
        });
        sbLighten = addSlider(tuneCard, "Осветление", iconsLighten, new IntSetter() {
            @Override public void set(int v) { iconsLighten = v; }
        });
        sbStrength = addSlider(tuneCard, "Сила перекраски", iconsStrength, new IntSetter() {
            @Override public void set(int v) { iconsStrength = v; }
        });
        View resetBtn = pillButton(M3Icons.tune(Ui.TEXT, Ui.dp(this, 18)), "Сброс настроек",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { resetIconsTuning(); }
                });
        LinearLayout.LayoutParams resetLp = new LinearLayout.LayoutParams(-1, -2);
        resetLp.topMargin = Ui.dp(this, 12);
        tuneCard.addView(resetBtn, resetLp);
        LinearLayout.LayoutParams tuneCardLp = new LinearLayout.LayoutParams(-1, -2);
        tuneCardLp.bottomMargin = Ui.dp(this, 14);
        root.addView(tuneCard, tuneCardLp);

        // ---- IconPack Studio style: background layer + foreground icon
        LinearLayout styleCard = Ui.col(this);
        styleCard.setBackground(Ui.shape(this, Ui.SURFACE, 12f, Ui.BORDER_SOFT, 1f));
        styleCard.setPadding(Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14));
        styleCard.addView(Ui.section(this, "Стиль: фон + иконка"));

        LinearLayout switchRow = new LinearLayout(this);
        switchRow.setOrientation(LinearLayout.HORIZONTAL);
        switchRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams switchLp = new LinearLayout.LayoutParams(-1, -2);
        switchLp.topMargin = Ui.dp(this, 8);
        TextView switchLabel = Ui.text(this, "Разделять на слои (как IconPack Studio)", 14f, Ui.TEXT);
        switchRow.addView(switchLabel, new LinearLayout.LayoutParams(0, -2, 1f));
        final MaterialSwitch sw = new MaterialSwitch(this);
        sw.setChecked(iconsBgEnabled);
        tintSwitch(sw);
        sw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
                iconsBgEnabled = checked;
                saveIconsPrefs();
                refreshIconsPreview();
            }
        });
        switchRow.addView(sw);
        styleCard.addView(switchRow, switchLp);

        // background color: presets + hex
        LinearLayout bgRow = new LinearLayout(this);
        bgRow.setOrientation(LinearLayout.HORIZONTAL);
        bgRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams bgRowLp = new LinearLayout.LayoutParams(-1, -2);
        bgRowLp.topMargin = Ui.dp(this, 10);
        bgRow.addView(Ui.text(this, "Цвет фона:", 13f, Ui.MUTED));
        String[] bgPresets = {"#FFFFFF", "#F5F5F5", "#212121", "#000000", "#3D7D56", "#1E88E5"};
        for (String hex : bgPresets) {
            final int color = parseColor(hex);
            View s = swatch(color);
            s.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { Ui.tap(v); setIconsBgColor(color); }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, 26), Ui.dp(this, 26));
            lp.leftMargin = Ui.dp(this, 6);
            bgRow.addView(s, lp);
        }
        iconsBgInput = new EditText(this);
        iconsBgInput.setText(String.format("#%06X", iconsBgColor & 0xFFFFFF));
        iconsBgInput.setInputType(InputType.TYPE_CLASS_TEXT);
        iconsBgInput.setTextSize(12f);
        iconsBgInput.setTextColor(Ui.TEXT);
        iconsBgInput.setGravity(Gravity.CENTER);
        iconsBgInput.setBackground(Ui.shape(this, Ui.INPUT_BG, 8f, Ui.BORDER, 1f));
        iconsBgInput.setPadding(Ui.dp(this, 6), Ui.dp(this, 4), Ui.dp(this, 6), Ui.dp(this, 4));
        LinearLayout.LayoutParams bgInputLp = new LinearLayout.LayoutParams(0, -2, 1f);
        bgInputLp.leftMargin = Ui.dp(this, 8);
        bgRow.addView(iconsBgInput, bgInputLp);
        iconsBgInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                try {
                    iconsBgColor = parseColor(s.toString().trim());
                    saveIconsPrefs();
                    refreshIconsPreview();
                } catch (Throwable ignored) {}
            }
        });
        styleCard.addView(bgRow, bgRowLp);

        sbIconScale = addSlider(styleCard, "Размер иконки", 40, 160, iconsScale, new IntSetter() {
            @Override public void set(int v) { iconsScale = v; }
        });

        // ---- Shape selector chips (Full control over icon geometry)
        LinearLayout shapeHead = new LinearLayout(this);
        shapeHead.setOrientation(LinearLayout.HORIZONTAL);
        shapeHead.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams shLp = new LinearLayout.LayoutParams(-1, -2);
        shLp.topMargin = Ui.dp(this, 14);
        shapeHead.addView(Ui.section(this, "Форма иконки"), new LinearLayout.LayoutParams(0, -2, 1f));
        styleCard.addView(shapeHead, shLp);

        final String[] shapeNames = {
                "Круг (Circle)", "Квадрат (Square)", "Скошенный (Slanted Square)", "Арка (Arch)",
                "Веер (Fan)", "Стрелка (Arrow)", "Полукруг (Semi-Circle)", "Овал (Oval)",
                "Капсула (Pill)", "Треугольник (Triangle)", "Ромб (Diamond)", "Ракушка (Clam Shell)",
                "Пятигранник (Pentagon)", "Кристалл (Gem)", "Солнце (Sunny)", "Яркое солнце (Very Sunny)",
                "Печенье 4 (Cookie 4)", "Печенье 6 (Cookie 6)", "Печенье 7 (Cookie 7)", "Печенье 9 (Cookie 9)",
                "Печенье 12 (Cookie 12)", "Привидение (Ghostish)", "Клевер 4 (Clover 4)", "Клевер 8 (Clover 8)",
                "Вспышка (Burst)", "Мягкая вспышка (Soft Burst)", "Взрыв (Boom)", "Мягкий взрыв (Soft Boom)",
                "Цветок (Flower)", "Облачко (Puffy)", "Пышный ромб (Puffy Diamond)", "Пиксельный круг (Pixel Circle)",
                "Пиксельный треугольник (Pixel Triangle)", "Булочка (Bun)", "Сердце (Heart)"
        };
        final int[] shapeIds = {
                IconsTinter.SHAPE_M3_CIRCLE, IconsTinter.SHAPE_M3_SQUARE, IconsTinter.SHAPE_M3_SLANTED_SQUARE, IconsTinter.SHAPE_M3_ARCH,
                IconsTinter.SHAPE_M3_FAN, IconsTinter.SHAPE_M3_ARROW, IconsTinter.SHAPE_M3_SEMI_CIRCLE, IconsTinter.SHAPE_M3_OVAL,
                IconsTinter.SHAPE_M3_PILL, IconsTinter.SHAPE_M3_TRIANGLE, IconsTinter.SHAPE_M3_DIAMOND, IconsTinter.SHAPE_M3_CLAM_SHELL,
                IconsTinter.SHAPE_M3_PENTAGON, IconsTinter.SHAPE_M3_GEM, IconsTinter.SHAPE_M3_SUNNY, IconsTinter.SHAPE_M3_VERY_SUNNY,
                IconsTinter.SHAPE_M3_COOKIE_4, IconsTinter.SHAPE_M3_COOKIE_6, IconsTinter.SHAPE_M3_COOKIE_7, IconsTinter.SHAPE_M3_COOKIE_9,
                IconsTinter.SHAPE_M3_COOKIE_12, IconsTinter.SHAPE_M3_GHOSTISH, IconsTinter.SHAPE_M3_CLOVER_4, IconsTinter.SHAPE_M3_CLOVER_8,
                IconsTinter.SHAPE_M3_BURST, IconsTinter.SHAPE_M3_SOFT_BURST, IconsTinter.SHAPE_M3_BOOM, IconsTinter.SHAPE_M3_SOFT_BOOM,
                IconsTinter.SHAPE_M3_FLOWER, IconsTinter.SHAPE_M3_PUFFY, IconsTinter.SHAPE_M3_PUFFY_DIAMOND, IconsTinter.SHAPE_M3_PIXEL_CIRCLE,
                IconsTinter.SHAPE_M3_PIXEL_TRIANGLE, IconsTinter.SHAPE_M3_BUN, IconsTinter.SHAPE_M3_HEART
        };

        // Current shape preview row (card selector with thumbnail, title and arrow)
        final LinearLayout shapePickerBtn = new LinearLayout(this);
        shapePickerBtn.setOrientation(LinearLayout.HORIZONTAL);
        shapePickerBtn.setGravity(Gravity.CENTER_VERTICAL);
        shapePickerBtn.setBackground(Ui.shape(this, Ui.SURFACE_HIGH, 10f, Ui.BORDER_SOFT, 1f));
        shapePickerBtn.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));

        final ImageView currentShapeThumb = new ImageView(this);
        int thumbSize = Ui.dp(this, 36);
        currentShapeThumb.setImageBitmap(IconsTinter.generateShapeThumbnail(thumbSize, iconsShape, iconsRadius, Ui.ACCENT, 0xFFFFFFFF));
        shapePickerBtn.addView(currentShapeThumb, new LinearLayout.LayoutParams(thumbSize, thumbSize));

        final LinearLayout shapeInfo = Ui.col(this);
        shapeInfo.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 8), 0);
        String initialShapeName = "Закругленный";
        for (int i = 0; i < shapeIds.length; i++) {
            if (shapeIds[i] == iconsShape) {
                initialShapeName = shapeNames[i];
                break;
            }
        }
        final TextView currentShapeTitle = Ui.text(this, initialShapeName, 14f, Ui.TEXT);
        currentShapeTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        final TextView shapeSub = Ui.text(this, "35 официальных Material 3 форм · Нажмите для выбора", 11.5f, Ui.MUTED);
        shapeInfo.addView(currentShapeTitle);
        shapeInfo.addView(shapeSub);
        shapePickerBtn.addView(shapeInfo, new LinearLayout.LayoutParams(0, -2, 1f));

        ImageView chevron = new ImageView(this);
        chevron.setImageDrawable(M3Icons.chevron(Ui.MUTED, Ui.dp(this, 20)));
        shapePickerBtn.addView(chevron, new LinearLayout.LayoutParams(Ui.dp(this, 20), Ui.dp(this, 20)));

        shapePickerBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.tap(v);
                ScrollView dlgScroll = new ScrollView(Main.this);
                dlgScroll.setBackgroundColor(Ui.SURFACE);
                LinearLayout grid = Ui.col(Main.this);
                grid.setPadding(Ui.dp(Main.this, 16), Ui.dp(Main.this, 16), Ui.dp(Main.this, 16), Ui.dp(Main.this, 16));
                dlgScroll.addView(grid, new FrameLayout.LayoutParams(-1, -2));

                final AlertDialog dialog = new AlertDialog.Builder(Main.this)
                        .setTitle("Выберите форму (Material 3 Expressive)")
                        .setView(dlgScroll)
                        .setNegativeButton("Закрыть", null)
                        .create();

                int itemThumbSize = Ui.dp(Main.this, 38);
                for (int i = 0; i < shapeIds.length; i++) {
                    final int sId = shapeIds[i];
                    final String sName = shapeNames[i];
                    final boolean isSel = (iconsShape == sId);

                    LinearLayout itemRow = new LinearLayout(Main.this);
                    itemRow.setOrientation(LinearLayout.HORIZONTAL);
                    itemRow.setGravity(Gravity.CENTER_VERTICAL);
                    itemRow.setPadding(Ui.dp(Main.this, 12), Ui.dp(Main.this, 10), Ui.dp(Main.this, 12), Ui.dp(Main.this, 10));
                    itemRow.setBackground(Ui.shape(Main.this, isSel ? 0x223D7D56 : 0x00000000, 8f, isSel ? Ui.ACCENT : 0x00000000, isSel ? 1.5f : 0f));

                    ImageView iv = new ImageView(Main.this);
                    iv.setImageBitmap(IconsTinter.generateShapeThumbnail(itemThumbSize, sId, iconsRadius,
                            isSel ? Ui.ACCENT : Ui.SURFACE_HIGH, isSel ? 0xFFFFFFFF : Ui.MUTED));
                    itemRow.addView(iv, new LinearLayout.LayoutParams(itemThumbSize, itemThumbSize));

                    TextView tv = Ui.text(Main.this, sName, 14f, isSel ? Ui.ACCENT : Ui.TEXT);
                    tv.setTypeface(Typeface.create("sans-serif-medium", isSel ? Typeface.BOLD : Typeface.NORMAL));
                    tv.setPadding(Ui.dp(Main.this, 14), 0, 0, 0);
                    itemRow.addView(tv, new LinearLayout.LayoutParams(0, -2, 1f));

                    if (isSel) {
                        ImageView check = new ImageView(Main.this);
                        check.setImageDrawable(M3Icons.check(Ui.ACCENT, Ui.dp(Main.this, 20)));
                        itemRow.addView(check, new LinearLayout.LayoutParams(Ui.dp(Main.this, 20), Ui.dp(Main.this, 20)));
                    }

                    itemRow.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View itemV) {
                            Ui.tap(itemV);
                            iconsShape = sId;
                            currentShapeTitle.setText(sName);
                            int curSize = Ui.dp(Main.this, 36);
                            currentShapeThumb.setImageBitmap(IconsTinter.generateShapeThumbnail(curSize, iconsShape, iconsRadius, Ui.ACCENT, 0xFFFFFFFF));
                            saveIconsPrefs();
                            refreshIconsPreview();
                            dialog.dismiss();
                        }
                    });

                    LinearLayout.LayoutParams itemLp = new LinearLayout.LayoutParams(-1, -2);
                    itemLp.bottomMargin = Ui.dp(Main.this, 6);
                    grid.addView(itemRow, itemLp);
                }

                dialog.show();
            }
        });

        LinearLayout.LayoutParams pickerLp = new LinearLayout.LayoutParams(-1, -2);
        pickerLp.topMargin = Ui.dp(this, 10);
        styleCard.addView(shapePickerBtn, pickerLp);

        LinearLayout.LayoutParams styleCardLp = new LinearLayout.LayoutParams(-1, -2);
        styleCardLp.bottomMargin = Ui.dp(this, 14);
        root.addView(styleCard, styleCardLp);

        // ---- apply button
        View apply = pillButton(M3Icons.play(Ui.ACCENT, Ui.dp(this, 18)),
                "Перекрасить и применить",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { runIconsApply(); }
                });
        LinearLayout.LayoutParams applyLp = new LinearLayout.LayoutParams(-1, -2);
        applyLp.bottomMargin = Ui.dp(this, 14);
        root.addView(apply, applyLp);

        // ---- status card
        LinearLayout statusCard = Ui.col(this);
        statusCard.setBackground(Ui.shape(this, Ui.INPUT_BG, 12f, Ui.BORDER, 1.2f));
        statusCard.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        iconsStatusText = Ui.text(this, "Выберите цвет и нажмите «Перекрасить»", 13f, Ui.MUTED);
        statusCard.addView(iconsStatusText);
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(-1, -2);
        statusLp.bottomMargin = Ui.dp(this, 14);
        root.addView(statusCard, statusLp);

        TextView note = Ui.text(this,
                "Паки ADW/Nova импортируются. Применение — при открытом режиме игры.",
                11.5f, Ui.MUTED);
        root.addView(note);

        // restore a previously imported icon pack in the background
        if (!iconsPackPkg.isEmpty()) {
            final String packPkg = iconsPackPkg;
            new Thread(new Runnable() {
                @Override public void run() {
                    final int n = packLoader().load(packPkg);
                    h.post(new Runnable() {
                        @Override public void run() {
                            if (n > 0) refreshIconsPreview();
                        }
                    });
                }
            }).start();
        }

        return scroll;
    }

    private View swatch(int color) {
        View v = new View(this);
        v.setBackground(Ui.ripple(this, color, 17f, 0x66FFFFFF));
        return v;
    }

    private interface IntSetter { void set(int v); }

    /** Slider 0..100 with a percent value label; refreshes preview on release. */
    private Slider addSlider(LinearLayout parent, String name, int initial, IntSetter setter) {
        return addSlider(parent, name, 0, 100, initial, setter);
    }

    private Slider addSlider(LinearLayout parent, String name, final int min, final int max,
                             int initial, final IntSetter setter) {
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView label = Ui.text(this, name, 13f, Ui.TEXT);
        final TextView val = Ui.text(this, initial + "%", 13f, Ui.ACCENT);
        head.addView(label, new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(val, new LinearLayout.LayoutParams(-2, -2));

        LinearLayout row = Ui.col(this);
        LinearLayout.LayoutParams headLp = new LinearLayout.LayoutParams(-1, -2);
        headLp.topMargin = Ui.dp(this, 12);
        row.addView(head, headLp);

        Slider slider = new Slider(this);
        slider.setValueFrom(min);
        slider.setValueTo(max);
        slider.setStepSize(1f);
        slider.setValue(Math.max(min, Math.min(max, initial)));
        slider.setTrackActiveTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        slider.setTrackInactiveTintList(android.content.res.ColorStateList.valueOf(Ui.SURFACE_HIGH));
        slider.setThumbTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        slider.setHaloTintList(android.content.res.ColorStateList.valueOf(0x333D7D56));

        slider.addOnChangeListener(new Slider.OnChangeListener() {
            @Override
            public void onValueChange(Slider s, float value, boolean fromUser) {
                int v = Math.round(value);
                val.setText(v + "%");
                setter.set(v);
            }
        });
        slider.addOnSliderTouchListener(new Slider.OnSliderTouchListener() {
            @Override public void onStartTrackingTouch(Slider s) {}
            @Override public void onStopTrackingTouch(Slider s) {
                saveIconsPrefs();
                refreshIconsPreview();
            }
        });

        LinearLayout.LayoutParams sliderLp = new LinearLayout.LayoutParams(-1, -2);
        sliderLp.leftMargin = Ui.dp(this, -8);
        sliderLp.rightMargin = Ui.dp(this, -8);
        row.addView(slider, sliderLp);
        parent.addView(row);
        return slider;
    }

    // ------------------------------------------------------------------ icon pack

    private IconPackLoader packLoader() {
        if (packLoader == null) packLoader = new IconPackLoader(this);
        return packLoader;
    }

    private void saveIconsPrefs() {
        prefs.edit()
                .putInt("icons_color", iconsColor)
                .putInt("icons_desat", iconsDesat)
                .putInt("icons_lighten", iconsLighten)
                .putInt("icons_strength", iconsStrength)
                .putString("icons_pack", iconsPackPkg)
                .putString("icons_pack_label", iconsPackLabel)
                .putBoolean("icons_bg", iconsBgEnabled)
                .putInt("icons_bg_color", iconsBgColor)
                .putBoolean("icons_monet", iconsMonetEnabled)
                .putInt("icons_scale", iconsScale)
                .putInt("icons_fg_scale", iconsFgScale)
                .putInt("icons_radius", iconsRadius)
                .putInt("icons_shape", iconsShape)
                .apply();
    }

    /** Resets every slider to the default Origin Icons / studio look. */
    private void resetIconsTuning() {
        if (sbDesat != null) sbDesat.setValue(100f);
        if (sbLighten != null) sbLighten.setValue(0f);
        if (sbStrength != null) sbStrength.setValue(100f);
        if (sbIconScale != null) sbIconScale.setValue(100f);
        iconsScale = 100;
        iconsFgScale = 76;
        iconsRadius = 25;
        iconsShape = IconsTinter.SHAPE_ROUNDED;
        if (iconsUiState != null) {
            iconsDesat = 100;
            iconsLighten = 0;
            iconsStrength = 100;
            iconsUiState.setDesat(100);
            iconsUiState.setLighten(0);
            iconsUiState.setStrength(100);
            iconsUiState.setScale(100);
            iconsUiState.setShapeId(iconsShape);
        }
        toast("Настройки сброшены");
        saveIconsPrefs();
        refreshIconsPreview();
    }

    private void setIconsBgColor(int color) {
        iconsBgColor = color;
        String hex = String.format("#%06X", color & 0xFFFFFF);
        if (iconsUiState != null) {
            iconsUiState.setBgColorArgb(color);
            if (!iconsUiState.getBgHexText().equals(hex)) iconsUiState.setBgHexText(hex);
        }
        if (iconsBgInput != null) {
            if (!iconsBgInput.getText().toString().equals(hex)) {
                iconsBgInput.setText(hex);
                iconsBgInput.setSelection(hex.length());
            }
        }
        saveIconsPrefs();
        refreshIconsPreview();
    }

    /** Discovers installed icon packs (ADW/Nova intents) and shows a chooser. */
    private void chooseIconPack() {
        toast("Ищу иконокпаки…");
        new Thread(new Runnable() {
            @Override public void run() {
                final List<IconPackLoader.Pack> packs = packLoader().findPacks();
                h.post(new Runnable() {
                    @Override public void run() {
                        if (packs.isEmpty()) {
                            toast("Иконокпаки не найдены — установите любой пак с Play Market");
                            return;
                        }
                        CharSequence[] items = new CharSequence[packs.size() + 1];
                        items[0] = "Системные иконки (без пака)";
                        for (int i = 0; i < packs.size(); i++) items[i + 1] = packs.get(i).label;
                        new AlertDialog.Builder(Main.this)
                                .setTitle("Иконокпак")
                                .setItems(items, new DialogInterface.OnClickListener() {
                                    @Override public void onClick(DialogInterface d, int w) {
                                        if (w == 0) {
                                            setIconPack("", "");
                                        } else {
                                            IconPackLoader.Pack p = packs.get(w - 1);
                                            setIconPack(p.pkg, p.label);
                                        }
                                    }
                                })
                                .setNegativeButton("Отмена", null)
                                .show();
                    }
                });
            }
        }).start();
    }

    private void setIconPack(final String pkg, final String label) {
        iconsPackPkg = pkg;
        iconsPackLabel = label;
        saveIconsPrefs();
        if (iconsUiState != null) {
            iconsUiState.setSourceLabel(pkg.isEmpty() ? "" : label);
        }
        if (iconsSourceValue != null) {
            iconsSourceValue.setText(pkg.isEmpty() ? "Системные иконки" : label);
        }
        if (pkg.isEmpty()) {
            iconsStatus("Источник: системные иконки", Ui.ACCENT);
            refreshIconsPreview();
            return;
        }
        iconsStatus("Загружаю «" + label + "»…", Ui.ACCENT);
        new Thread(new Runnable() {
            @Override public void run() {
                final int n = packLoader().load(pkg);
                h.post(new Runnable() {
                    @Override public void run() {
                        if (n > 0) {
                            iconsStatus("Пак загружен: " + n + " иконок в маппинге", Ui.ACCENT);
                        } else {
                            iconsStatus("Пак не поддерживается (нет appfilter.xml)", Ui.ERROR);
                        }
                        refreshIconsPreview();
                    }
                });
            }
        }).start();
    }

    /** Pack icon for a package when a pack is loaded, else null (use app icon). */
    private Drawable packIconOrNull(String pkg) {
        if (iconsPackPkg.isEmpty()) return null;
        try {
            return packLoader().iconFor(pkg);
        } catch (Throwable t) {
            return null;
        }
    }

    private static int parseColor(String s) {
        if (s == null) throw new IllegalArgumentException("null");
        String t = s.trim();
        if (!t.startsWith("#")) t = "#" + t;
        return Color.parseColor(t);
    }

    private void setIconsColor(int color) {
        iconsColor = color;
        String hex = String.format("#%06X", color & 0xFFFFFF);
        if (iconsUiState != null) {
            iconsUiState.setColorArgb(color);
            if (!iconsUiState.getHexText().equals(hex)) iconsUiState.setHexText(hex);
        }
        if (iconsColorInput != null) {
            if (!iconsColorInput.getText().toString().equals(hex)) {
                iconsColorInput.setText(hex);
                iconsColorInput.setSelection(hex.length());
            }
        }
        refreshIconsPreview();
    }

    /** Loads launcher apps once and renders the preview row with the current color. */
    private void refreshIconsPreview() {
        if (iconsPreviewRow == null && iconsUiState == null) return;
        if (iconsPackages.isEmpty()) {
            loadLauncherApps();
        }
        if (iconsPreviewRow != null) iconsPreviewRow.removeAllViews();
        iconsTinted.clear();
        List<Bitmap> composeBmps = iconsUiState != null ? new ArrayList<Bitmap>() : null;
        int n = Math.min(iconsPackages.size(), iconsUiState != null ? 5 : 8);
        int previewH = Math.max(Ui.dp(this, 28), Math.min(Ui.dp(this, 72), Math.round(Ui.dp(this, 44) * (iconsScale / 100f))));
        for (int i = 0; i < n; i++) {
            Drawable orig = iconsOriginals.get(i);
            Drawable src = packIconOrNull(iconsPackages.get(i));
            if (src == null) src = orig;
            Bitmap pb = IconsTinter.compose(src, iconsColor, iconsDesat, iconsLighten, iconsStrength,
                    iconsBgEnabled, iconsBgColor, iconsScale, iconsFgScale, iconsRadius, iconsShape);
            if (composeBmps != null && pb != null) composeBmps.add(pb);
            Drawable tinted = (pb != null) ? new BitmapDrawable(getResources(), pb) : orig;
            iconsTinted.add(tinted);
            if (iconsPreviewRow != null) {
                ImageView iv = new ImageView(this);
                iv.setImageDrawable(tinted);
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, previewH, 1f);
                iconsPreviewRow.addView(iv, lp);
            }
        }
        if (composeBmps != null && iconsUiState != null) {
            iconsUiState.setPreviewBitmaps(composeBmps);
        }
    }

    private void loadLauncherApps() {
        iconsPackages.clear();
        iconsOriginals.clear();
        try {
            Intent intent = new Intent(Intent.ACTION_MAIN);
            intent.addCategory(Intent.CATEGORY_LAUNCHER);
            List<android.content.pm.ResolveInfo> list =
                    getPackageManager().queryIntentActivities(intent, 0);
            java.util.HashSet<String> seen = new java.util.HashSet<>();
            for (android.content.pm.ResolveInfo ri : list) {
                String pkg = ri.activityInfo.packageName;
                if (pkg.equals(PKG)) continue;
                if (!seen.add(pkg)) continue; // one icon per package
                iconsPackages.add(pkg);
                try {
                    iconsOriginals.add(ri.activityInfo.loadIcon(getPackageManager()));
                } catch (Throwable t) {
                    iconsOriginals.add(null);
                }
            }
        } catch (Throwable t) {
            Log.e("GCTune", "loadLauncherApps failed: " + t);
        }
    }

    private void runIconsApply() {
        if (busy) {
            toast("Дождитесь текущей команды");
            return;
        }
        if (iconsPackages.isEmpty()) {
            loadLauncherApps();
        }
        if (iconsPackages.isEmpty()) {
            iconsStatus("Не удалось получить список приложений", Ui.ERROR);
            return;
        }
        iconsRun = true;
        busy = true;
        // persist the whole recipe
        saveIconsPrefs();
        iconsStatus("Перекрашиваю иконки…", Ui.ACCENT);
        showHint();
        final int total = iconsPackages.size();
        new Thread(new Runnable() {
            @Override public void run() {
                final File dir = new File(getExternalFilesDir(null), "icons");
                dir.mkdirs();
                File[] old = dir.listFiles();
                if (old != null) for (File f : old) f.delete();
                int done = 0;
                int written = 0;
                int failed = 0;
                for (int i = 0; i < iconsPackages.size(); i++) {
                    final String pkg = iconsPackages.get(i);
                    Bitmap bmp = null;
                    try {
                        Drawable orig = iconsOriginals.get(i);
                        Drawable src = packIconOrNull(pkg);
                        if (src == null) src = orig;
                        if (src != null) {
                            bmp = IconsTinter.compose(src, iconsColor, iconsDesat, iconsLighten,
                                    iconsStrength, iconsBgEnabled, iconsBgColor,
                                    iconsScale, iconsFgScale, iconsRadius, iconsShape);
                        }
                    } catch (Throwable t) {
                        Log.e("GCTune", "render " + pkg + " failed: " + t);
                    }
                    if (bmp != null) {
                        try {
                            FileOutputStream os = new FileOutputStream(new File(dir, pkg + ".png"));
                            bmp.compress(Bitmap.CompressFormat.PNG, 100, os);
                            os.close();
                            written++;
                        } catch (Throwable t) {
                            Log.e("GCTune", "write " + pkg + " failed: " + t);
                            failed++;
                        }
                        bmp.recycle();
                    } else {
                        failed++;
                    }
                    done++;
                    if (done % 8 == 0 || done == total) {
                        final int d = done;
                        h.post(new Runnable() {
                            @Override public void run() {
                                iconsStatus("Перекрашено " + d + " / " + total, Ui.ACCENT);
                            }
                        });
                    }
                }
                // Origin Icons writes the dialer under its component name too
                // (com.android.dialer.TwelveKeyDialer) — the launcher looks that
                // file up separately; mirror the fallback from IconPackEngine.
                try {
                    File dialer = new File(dir, "com.android.dialer.TwelveKeyDialer.png");
                    File contacts = new File(dir, "com.android.contacts.png");
                    if (!dialer.exists() && contacts.exists()) {
                        java.io.FileInputStream in = new java.io.FileInputStream(contacts);
                        java.io.FileOutputStream os = new java.io.FileOutputStream(dialer);
                        byte[] buf = new byte[8192];
                        int n;
                        while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                        in.close();
                        os.close();
                    }
                } catch (Throwable ignored) {
                }
                // force the launcher to re-read theme icons; done here, in the
                // app process — "settings put" in the channel NPEs in AppOps
                pendingOldStyle = readIconsStyle();
                styleToggleOk = toggleIconsStyle();
                final int fin = written;
                final int ferr = failed;
                h.post(new Runnable() {
                    @Override public void run() {
                        iconsStatus("Отрисовано " + fin + " из " + total
                                + (ferr > 0 ? " (ошибок: " + ferr + ")" : "")
                                + " — ставлю через канал…", Ui.ACCENT);
                        busy = false;
                        if (!apply(iconsCommand())) {
                            iconsRun = false;
                            hideHint();
                            iconsStatus("GC Tune не в списке игр — добавьте приложение и повторите", Ui.ERROR);
                        }
                    }
                });
            }
        }).start();
    }

    /** Reads the launcher icon-style setting (saved across recolors). */
    private String readIconsStyle() {
        try {
            String v = Settings.Global.getString(getContentResolver(), "theme_icons_style_explore");
            return (v == null || v.isEmpty()) ? "1" : v;
        } catch (Throwable t) {
            return "1";
        }
    }

    /**
     * Flips the launcher icon style 1 -> 2 -> 1 from the app process to force
     * the launcher to re-read /data/bbkcore/theme/icons/. "settings put" run
     * inside the uid1000 channel NPEs in AppOpsService (no calling package),
     * so this needs the WRITE_SECURE_SETTINGS grant (adb pm grant). Returns
     * false when the permission is missing.
     */
    private boolean toggleIconsStyle() {
        try {
            Settings.Global.putInt(getContentResolver(), "theme_icons_style_explore", 1);
            Settings.Global.putInt(getContentResolver(), "theme_icons_style_explore", 2);
            Settings.Global.putInt(getContentResolver(), "theme_icons_style_explore", 1);
            // Map iconsScale (40-160%) to OriginOS desktop icon size: 0 (small), 1 (normal), 2 (large), 3 (huge)
            int originSize = (iconsScale <= 70) ? 0 : (iconsScale <= 95 ? 1 : (iconsScale <= 125 ? 2 : 3));
            try {
                Settings.System.putInt(getContentResolver(), "current_desktop_iconsize", originSize);
                Settings.System.putInt(getContentResolver(), "deform_icons_size_explore", originSize);
            } catch (Throwable ignored) {}
            return true;
        } catch (Throwable t) {
            Log.e("GCTune", "toggleIconsStyle failed: " + t);
            return false;
        }
    }

    /** Puts the user's own icon style back after the recolor. */
    private void restoreIconsStyle(String old) {
        try {
            Settings.Global.putInt(getContentResolver(), "theme_icons_style_explore",
                    Integer.parseInt(old.trim()));
            int originSize = (iconsScale <= 70) ? 0 : (iconsScale <= 95 ? 1 : (iconsScale <= 125 ? 2 : 3));
            try {
                Settings.System.putInt(getContentResolver(), "current_desktop_iconsize", originSize);
                Settings.System.putInt(getContentResolver(), "deform_icons_size_explore", originSize);
            } catch (Throwable ignored) {}
        } catch (Throwable ignored) {
        }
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
    private String iconsCommand() {
        final StringBuilder sb = new StringBuilder();
        sb.append("COLOR=").append(String.format("#%06X", iconsColor & 0xFFFFFF)).append(";");
        sb.append("SRC=").append(getExternalFilesDir(null).getAbsolutePath()).append("/icons;");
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
        sb.append("settings put system theme_icons_style_explore 1 >/dev/null 2>&1 || echo SET_STYLE_FAIL;");
        sb.append("settings put global theme_icons_style_explore 1 >/dev/null 2>&1 || true;");
        sb.append("am force-stop com.bbk.launcher2;");
        sb.append("am start -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null 2>&1; sleep 1;");
        sb.append("echo FLIP=$(settings get system theme_icons_style_explore 2>/dev/null);");
        sb.append("settings put system theme_icons_style_explore 2 >/dev/null 2>&1 || true;");
        sb.append("settings put global theme_icons_style_explore 2 >/dev/null 2>&1 || true;");
        sb.append("am force-stop com.bbk.launcher2;");
        sb.append("am start -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null 2>&1; sleep 1;");
        sb.append("settings put system theme_icons_style_explore 1 >/dev/null 2>&1 || true;");
        sb.append("settings put global theme_icons_style_explore 1 >/dev/null 2>&1 || true;");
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
        sb.append("settings put system theme_icons_style_explore \"$OLD\" >/dev/null 2>&1;");
        sb.append("settings put global theme_icons_style_explore \"$OLD\" >/dev/null 2>&1; fi;");
        sb.append("am force-stop com.bbk.launcher2;");
        sb.append("am start -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null 2>&1;");
        sb.append("sleep 2;");
        sb.append("echo APPLIED_ICONS=$N;");
        sb.append("echo APPLIED;");
        return sb.toString();
    }

    private void iconsStatus(String s, int color) {
        if (iconsUiState != null) {
            iconsUiState.setStatusText(s);
            iconsUiState.setStatusError(color == Ui.ERROR);
        }
        if (iconsStatusText == null) return;
        iconsStatusText.setText(s);
        iconsStatusText.setTextColor(color);
    }

    /** Turns the uid 1000 output of the icons command into a human status line. */
    private void iconsResult(boolean ok, Entry e) {
        // the launcher restarts finished — give the user's own style back
        if (pendingOldStyle != null) {
            restoreIconsStyle(pendingOldStyle);
            pendingOldStyle = null;
        }
        iconsRun = false;
        hideHint();
        String out = (ok && e != null && e.out != null) ? e.out : "";
        if (!ok) {
            iconsStatus("Нет ответа от uid 1000 — откройте режим игры и повторите", Ui.ERROR);
        } else if (out.contains("NO_ICONS")) {
            iconsStatus("Нет перекрашенных иконок — повторите", Ui.ERROR);
        } else if (out.contains("BUSY")) {
            iconsStatus("Предыдущая установка ещё идёт — подождите и повторите", Ui.ERROR);
        } else if (out.contains("APPLIED")) {
            String n = "";
            int i = out.indexOf("APPLIED_ICONS=");
            if (i >= 0) {
                StringBuilder sb = new StringBuilder();
                for (int j = i + "APPLIED_ICONS=".length(); j < out.length(); j++) {
                    char c = out.charAt(j);
                    if (c < '0' || c > '9') break;
                    sb.append(c);
                }
                if (sb.length() > 0) n = " (" + sb + " иконок)";
            }
            iconsStatus("Иконки применены" + n + " — проверьте лаунчер"
                    + (styleToggleOk ? "" : " (стиль не переключился: нет WRITE_SECURE_SETTINGS)"),
                    Ui.ACCENT);
        } else {
            iconsStatus("Подробности в консоли (вкладка Shell)", Ui.TEXT);
        }
    }

    // --------------------------------------------------------------- settings
    private View buildSettingsPage() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Ui.BG);

        LinearLayout root = Ui.col(this);
        root.setPadding(Ui.dp(this, 18), Ui.dp(this, 22), Ui.dp(this, 18), Ui.dp(this, 30));
        scroll.addView(root, new FrameLayout.LayoutParams(-1, -2));

        TextView title = Ui.label(this, "Настройки", 28f, Ui.TEXT);
        root.addView(pageTitle(title, "Канал и параметры приложения"));

        // Expressive Card Container for settings options
        LinearLayout card = Ui.col(this);
        card.setBackground(Ui.shape(this, Ui.SURFACE, 24f, Ui.BORDER_SOFT, 1.2f));
        card.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 8));

        card.addView(settingsSwitchRow());
        card.addView(settingsDivider());
        card.addView(settingsTimeoutRow());
        card.addView(settingsDivider());
        card.addView(settingsNavRow("Поддерживаемые игры", new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    startActivity(SetupActivity.gameSettingsIntent());
                } catch (Throwable t) {
                    try { startActivity(SetupActivity.gameMainIntent()); } catch (Throwable ignored) {}
                }
            }
        }));
        card.addView(settingsDivider());
        card.addView(settingsNavRow("Первичная настройка", new View.OnClickListener() {
            @Override public void onClick(View v) {
                prefs.edit().putBoolean("setup_done", false).apply();
                startActivity(new Intent(Main.this, SetupActivity.class));
            }
        }));

        root.addView(card, new LinearLayout.LayoutParams(-1, -2));

        TextView about = Ui.text(this, "GC Tune 1.0 · канал Game Cube", 12f, Ui.MUTED);
        about.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams aboutLp = new LinearLayout.LayoutParams(-2, -2);
        aboutLp.gravity = Gravity.CENTER_HORIZONTAL;
        aboutLp.topMargin = Ui.dp(this, 28);
        root.addView(about, aboutLp);
        return scroll;
    }

    private View settingsSwitchRow() {
        LinearLayout row = settingsRowBase();
        row.addView(Ui.text(this, "Требовать статус игры", 14f, Ui.TEXT),
                new LinearLayout.LayoutParams(0, -2, 1f));

        MaterialSwitch sw = new MaterialSwitch(this);
        sw.setChecked(prefs.getBoolean("require_game", true));
        tintSwitch(sw);
        sw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton btn, boolean checked) {
                prefs.edit().putBoolean("require_game", checked).apply();
            }
        });
        row.addView(sw);
        return row;
    }

    /** Material 3 Expressive styled Switch across the app. */
    private void tintSwitch(MaterialSwitch sw) {
        Ui.applyM3Switch(sw);
    }

    private View settingsTimeoutRow() {
        LinearLayout row = settingsRowBase();
        row.addView(Ui.text(this, "Таймаут, сек", 14f, Ui.TEXT),
                new LinearLayout.LayoutParams(0, -2, 1f));

        settingsTimeout = new EditText(this);
        settingsTimeout.setText(String.valueOf(prefs.getInt("timeout_sec", 60)));
        settingsTimeout.setInputType(InputType.TYPE_CLASS_NUMBER);
        settingsTimeout.setTextSize(13f);
        settingsTimeout.setTextColor(Ui.TEXT);
        settingsTimeout.setGravity(Gravity.CENTER);
        settingsTimeout.setBackground(Ui.shape(this, Ui.INPUT_BG, 8f, Ui.BORDER, 1f));
        settingsTimeout.setPadding(Ui.dp(this, 8), Ui.dp(this, 5), Ui.dp(this, 8), Ui.dp(this, 5));
        settingsTimeout.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { storeSettingsTimeout(); }
        });
        row.addView(settingsTimeout, new LinearLayout.LayoutParams(Ui.dp(this, 64), -2));
        return row;
    }

    private View settingsNavRow(String label, View.OnClickListener onClick) {
        LinearLayout row = settingsRowBase();
        row.setBackground(Ui.ripple(this, 0x00000000, 12f, 0x3382E5A6));
        row.setPadding(Ui.dp(this, 10), Ui.dp(this, 15), Ui.dp(this, 10), Ui.dp(this, 15));
        row.addView(Ui.text(this, label, 14f, Ui.TEXT),
                new LinearLayout.LayoutParams(0, -2, 1f));

        ImageView chevron = new ImageView(this);
        chevron.setImageDrawable(M3Icons.chevron(Ui.MUTED, Ui.dp(this, 18)));
        chevron.setScaleType(ImageView.ScaleType.FIT_CENTER);
        row.addView(chevron, new LinearLayout.LayoutParams(-2, -2));

        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.tap(v);
                onClick.onClick(v);
            }
        });
        row.setClickable(true);
        return row;
    }

    private LinearLayout settingsRowBase() {
        LinearLayout row = Ui.row(this);
        row.setPadding(0, Ui.dp(this, 15), 0, Ui.dp(this, 15));
        row.setMinimumHeight(Ui.dp(this, 30));
        return row;
    }

    /** Hairline separator between settings rows (inset like the row text). */
    private View settingsDivider() {
        View v = new View(this);
        v.setBackgroundColor(Ui.BORDER_SOFT);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Ui.dp(this, 1));
        lp.leftMargin = Ui.dp(this, 2);
        lp.rightMargin = Ui.dp(this, 2);
        v.setLayoutParams(lp);
        return v;
    }

    private void storeSettingsTimeout() {
        if (settingsTimeout == null) return;
        int v;
        try {
            v = Integer.parseInt(settingsTimeout.getText().toString().trim());
        } catch (Exception e) {
            return;
        }
        if (v < 3) v = 3;
        if (v > 90) v = 90;
        prefs.edit().putInt("timeout_sec", v).apply();
    }

    // ------------------------------------------------------ customization hub
    /** Hub page: big blocks that open each section as its own activity. */
    private View buildCustomPage() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Ui.BG);

        LinearLayout root = Ui.col(this);
        root.setPadding(Ui.dp(this, 18), Ui.dp(this, 22), Ui.dp(this, 18), Ui.dp(this, 30));
        scroll.addView(root, new FrameLayout.LayoutParams(-1, -2));

        root.addView(pageTitle(Ui.label(this, "Кастомизация", 26f, Ui.TEXT),
                "Тема, иконки и фон"));

        root.addView(customBlock(M3Icons.palette(Ui.ACCENT, Ui.dp(this, 24)),
                "Тема", "Установка .itz", ThemeActivity.class));
        root.addView(customBlock(M3Icons.tune(Ui.ACCENT, Ui.dp(this, 24)),
                "Системные Настройки", "Перекраска акцента и Monet", SettingsThemeActivity.class));
        root.addView(customBlock(M3Icons.grid(Ui.ACCENT, Ui.dp(this, 24)),
                "Иконки", "Перекраска и паки", IconsActivity.class));
        root.addView(customBlock(M3Icons.font(Ui.ACCENT, Ui.dp(this, 24)),
                "Шрифты", "Системные шрифты", FontActivity.class));
        root.addView(customBlock(M3Icons.shield(Ui.ACCENT, Ui.dp(this, 24)),
                "Прочее", "Защита фона и ADB-мост", MiscActivity.class));
        return scroll;
    }

    /** Big launcher-style card: expressive capsule icon tile + title + subtitle + chevron. */
    private View customBlock(M3Icons.Icon icon, String title, String sub,
                             final Class<? extends Activity> target) {
        LinearLayout card = Ui.row(this);
        card.setGravity(Gravity.CENTER_VERTICAL);
        // Expressive Card Container: 24dp radius, subtle micro-contrast border
        card.setBackground(Ui.ripple(this, Ui.SURFACE, 24f, 0x406CE5A8));
        card.setPadding(Ui.dp(this, 16), Ui.dp(this, 15), Ui.dp(this, 16), Ui.dp(this, 15));
        card.setElevation(Ui.dp(this, 2));

        FrameLayout tile = new FrameLayout(this);
        // Expressive pill / capsule shape for icon tile
        tile.setBackground(Ui.pillShape(this, Ui.PRIMARY, 0, 0));
        ImageView ic = new ImageView(this);
        ic.setImageDrawable(icon);
        ic.setScaleType(ImageView.ScaleType.FIT_CENTER);
        tile.addView(ic, new FrameLayout.LayoutParams(
                Ui.dp(this, 24), Ui.dp(this, 24), Gravity.CENTER));
        card.addView(tile, new LinearLayout.LayoutParams(
                Ui.dp(this, 50), Ui.dp(this, 50)));

        LinearLayout col = Ui.col(this);
        col.addView(Ui.label(this, title, 16.5f, Ui.TEXT));
        TextView subT = Ui.text(this, sub, 12f, Ui.MUTED);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(-2, -2);
        subLp.topMargin = Ui.dp(this, 3);
        col.addView(subT, subLp);
        LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(0, -2, 1f);
        colLp.leftMargin = Ui.dp(this, 15);
        colLp.rightMargin = Ui.dp(this, 8);
        card.addView(col, colLp);

        ImageView chev = new ImageView(this);
        chev.setImageDrawable(M3Icons.chevron(Ui.MUTED, Ui.dp(this, 20)));
        chev.setScaleType(ImageView.ScaleType.FIT_CENTER);
        card.addView(chev, new LinearLayout.LayoutParams(-2, -2));

        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(-1, -2);
        cardLp.topMargin = Ui.dp(this, 12);
        card.setLayoutParams(cardLp);

        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.tap(v);
                startActivity(new Intent(Main.this, target));
                overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
            }
        });
        return card;
    }

    /** Font installation page ported 1:1 from the fork. */
    private View buildFontPage() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Ui.BG);

        LinearLayout root = Ui.col(this);
        root.setPadding(Ui.dp(this, 18), Ui.dp(this, 22), Ui.dp(this, 18), Ui.dp(this, 30));
        scroll.addView(root, new FrameLayout.LayoutParams(-1, -2));

        TextView title = Ui.label(this, "Шрифты", 26f, Ui.TEXT);
        root.addView(pageTitle(title, "Замена TTF в /data/vfonts"));

        fontThemeHint = hintCard();
        fontThemeHint.setVisibility(View.GONE);
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(-1, -2);
        hintLp.bottomMargin = Ui.dp(this, 14);
        root.addView(fontThemeHint, hintLp);

        // ---- file card
        LinearLayout fileCard = Ui.col(this);
        fileCard.setBackground(Ui.shape(this, Ui.SURFACE, 12f, Ui.BORDER_SOFT, 1f));
        fileCard.setPadding(Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14));
        fileCard.addView(Ui.section(this, "Файл шрифта (.ttf)"));

        fontThemeFileText = Ui.text(this, "файл не выбран", 14f, Ui.TEXT);
        LinearLayout.LayoutParams fileLp = new LinearLayout.LayoutParams(-2, -2);
        fileLp.topMargin = Ui.dp(this, 8);
        fileCard.addView(fontThemeFileText, fileLp);

        View choose = pillButton(M3Icons.folder(Ui.ACCENT, Ui.dp(this, 18)), "Выбрать .ttf",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { pickFontFile(); }
                });
        LinearLayout.LayoutParams chooseLp = new LinearLayout.LayoutParams(-1, -2);
        chooseLp.topMargin = Ui.dp(this, 12);
        fileCard.addView(choose, chooseLp);

        LinearLayout.LayoutParams fileCardLp = new LinearLayout.LayoutParams(-1, -2);
        fileCardLp.bottomMargin = Ui.dp(this, 14);
        root.addView(fileCard, fileCardLp);

        // ---- install button
        View install = pillButton(M3Icons.play(Ui.ACCENT, Ui.dp(this, 18)),
                "Установить и открыть iTheme",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { runFontInstall(); }
                });
        fontInstallBtn = install;
        LinearLayout.LayoutParams installLp = new LinearLayout.LayoutParams(-1, -2);
        installLp.bottomMargin = Ui.dp(this, 14);
        root.addView(install, installLp);

        // ---- status card
        LinearLayout statusCard = Ui.col(this);
        statusCard.setBackground(Ui.shape(this, Ui.INPUT_BG, 12f, Ui.BORDER, 1.2f));
        statusCard.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        fontThemeStatusText = Ui.text(this, "Выберите .ttf и нажмите «Установить»", 13f, Ui.MUTED);
        statusCard.addView(fontThemeStatusText);
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(-1, -2);
        statusLp.bottomMargin = Ui.dp(this, 14);
        root.addView(statusCard, statusLp);

        TextView note = Ui.text(this,
                "Копия — в Download/gctune. Перед заменой создаются бэкапы .bak.", 11.5f, Ui.MUTED);
        LinearLayout.LayoutParams noteLp = new LinearLayout.LayoutParams(-1, -2);
        noteLp.bottomMargin = Ui.dp(this, 24);
        root.addView(note, noteLp);

        return scroll;
    }

    // ---------------------------------------------------- settings theme page
    private View buildSettingsThemePage() {
        stMonet = prefs.getBoolean("st_monet", true);
        stTintBg = prefs.getBoolean("st_tint_bg", true);
        stTintText = prefs.getBoolean("st_tint_text", true);
        stColor = prefs.getInt("st_color", 0xFF3D7D56);
        if (stMonet) {
            stColor = getMonetPrimaryColor();
        }

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Ui.BG);

        LinearLayout root = Ui.col(this);
        root.setPadding(Ui.dp(this, 18), Ui.dp(this, 22), Ui.dp(this, 18), Ui.dp(this, 30));
        scroll.addView(root, new FrameLayout.LayoutParams(-1, -2));

        TextView title = Ui.label(this, "Системные Настройки", 26f, Ui.TEXT);
        root.addView(pageTitle(title, "Перекраска акцентов и переключателей"));

        stHint = hintCard();
        stHint.setVisibility(View.GONE);
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(-1, -2);
        hintLp.bottomMargin = Ui.dp(this, 14);
        root.addView(stHint, hintLp);

        // ---- preview card
        LinearLayout prevCard = Ui.col(this);
        prevCard.setBackground(Ui.shape(this, Ui.SURFACE, 12f, Ui.BORDER_SOFT, 1f));
        prevCard.setPadding(Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14));
        prevCard.addView(Ui.section(this, "Предпросмотр акцента Настроек"));

        LinearLayout prevRow = new LinearLayout(this);
        prevRow.setOrientation(LinearLayout.HORIZONTAL);
        prevRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(-1, -2);
        prLp.topMargin = Ui.dp(this, 12);

        stPreviewSwatch = new ImageView(this);
        stPreviewSwatch.setImageDrawable(Ui.pillShape(this, stColor, 0, 0));
        prevRow.addView(stPreviewSwatch, new LinearLayout.LayoutParams(Ui.dp(this, 38), Ui.dp(this, 38)));

        LinearLayout prevTextCol = Ui.col(this);
        prevTextCol.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 8), 0);
        stPreviewAccentText = Ui.text(this, String.format("#%06X", stColor & 0xFFFFFF), 15f, stColor);
        stPreviewAccentText.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        TextView prevSub = Ui.text(this, "Акцент тумблеров, кнопок и ползунков в Настройках", 11.5f, Ui.MUTED);
        prevTextCol.addView(stPreviewAccentText);
        prevTextCol.addView(prevSub);
        prevRow.addView(prevTextCol, new LinearLayout.LayoutParams(0, -2, 1f));

        stPreviewSwitch = new MaterialSwitch(this);
        stPreviewSwitch.setChecked(true);
        updateStPreviewSwitchTint();
        prevRow.addView(stPreviewSwitch);
        prevCard.addView(prevRow, prLp);

        LinearLayout.LayoutParams prevCardLp = new LinearLayout.LayoutParams(-1, -2);
        prevCardLp.bottomMargin = Ui.dp(this, 14);
        root.addView(prevCard, prevCardLp);

        // ---- mode card: Monet (Wallpaper) vs Manual
        LinearLayout modeCard = Ui.col(this);
        modeCard.setBackground(Ui.shape(this, Ui.SURFACE, 12f, Ui.BORDER_SOFT, 1f));
        modeCard.setPadding(Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14));
        modeCard.addView(Ui.section(this, "Режим цвета"));

        LinearLayout monetRow = new LinearLayout(this);
        monetRow.setOrientation(LinearLayout.HORIZONTAL);
        monetRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams monetRowLp = new LinearLayout.LayoutParams(-1, -2);
        monetRowLp.topMargin = Ui.dp(this, 8);

        LinearLayout monetTextCol = Ui.col(this);
        monetTextCol.addView(Ui.text(this, "Monet", 14f, Ui.TEXT));
        monetTextCol.addView(Ui.text(this, "Автовыбор цвета из обоев; выключите для ручного выбора", 11.5f, Ui.MUTED));
        monetRow.addView(monetTextCol, new LinearLayout.LayoutParams(0, -2, 1f));

        final MaterialSwitch stMonetSw = new MaterialSwitch(this);
        stMonetSw.setChecked(stMonet);
        tintSwitch(stMonetSw);
        stMonetSwField = stMonetSw;
        monetRow.addView(stMonetSw);
        modeCard.addView(monetRow, monetRowLp);

        prevRow.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (stMonetSw.isChecked()) stMonetSw.setChecked(false);
            }
        });

        // Manual color selector container
        stManualBox = Ui.col(this);
        stManualBox.setVisibility(stMonet ? View.GONE : View.VISIBLE);

        String[] presets = {"#3D7D56", "#E53935", "#1E88E5", "#FDD835", "#8E24AA",
                "#FB8C00", "#00ACC1", "#F06292", "#5D4037", "#455A64"};
        for (int rowIdx = 0; rowIdx < 2; rowIdx++) {
            LinearLayout swatchRow = new LinearLayout(this);
            swatchRow.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(-1, -2);
            swLp.topMargin = Ui.dp(this, rowIdx == 0 ? 12 : 8);
            stManualBox.addView(swatchRow, swLp);
            for (int colIdx = 0; colIdx < 5; colIdx++) {
                final int color = parseColor(presets[rowIdx * 5 + colIdx]);
                View sw = swatch(color);
                sw.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        Ui.tap(v);
                        setSettingsThemeColor(color);
                    }
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 34), 1f);
                if (colIdx < 4) lp.rightMargin = Ui.dp(this, 8);
                swatchRow.addView(sw, lp);
            }
        }

        float[] hsv = new float[3];
        Color.colorToHSV(stColor, hsv);
        Slider.OnChangeListener hsvListener = new Slider.OnChangeListener() {
            @Override public void onValueChange(Slider slider, float value, boolean fromUser) {
                if (!fromUser || stSyncingColor || stHueSlider == null || stSatSlider == null || stValSlider == null) return;
                int c = Color.HSVToColor(new float[]{
                        stHueSlider.getValue(),
                        stSatSlider.getValue() / 100f,
                        stValSlider.getValue() / 100f
                });
                stSyncingColor = true;
                setSettingsThemeColor(c);
                stSyncingColor = false;
            }
        };
        stHueSlider = addThemeColorSlider(stManualBox, "Оттенок", 0f, 360f, hsv[0], hsvListener);
        stSatSlider = addThemeColorSlider(stManualBox, "Насыщенность", 0f, 100f, hsv[1] * 100f, hsvListener);
        stValSlider = addThemeColorSlider(stManualBox, "Яркость", 15f, 100f, Math.max(15f, hsv[2] * 100f), hsvListener);

        // HEX input row
        LinearLayout hexRow = new LinearLayout(this);
        hexRow.setOrientation(LinearLayout.HORIZONTAL);
        hexRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hexLp = new LinearLayout.LayoutParams(-1, -2);
        hexLp.topMargin = Ui.dp(this, 10);
        stManualBox.addView(hexRow, hexLp);
        hexRow.addView(Ui.label(this, "HEX:", 13f, Ui.MUTED));
        stColorInput = new EditText(this);
        stColorInput.setText(String.format("#%06X", stColor & 0xFFFFFF));
        stColorInput.setInputType(InputType.TYPE_CLASS_TEXT);
        stColorInput.setTextSize(13f);
        stColorInput.setTextColor(Ui.TEXT);
        stColorInput.setGravity(Gravity.CENTER);
        stColorInput.setBackground(Ui.shape(this, Ui.INPUT_BG, 8f, Ui.BORDER, 1f));
        stColorInput.setPadding(Ui.dp(this, 8), Ui.dp(this, 5), Ui.dp(this, 8), Ui.dp(this, 5));
        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(0, -2, 1f);
        inputLp.leftMargin = Ui.dp(this, 10);
        hexRow.addView(stColorInput, inputLp);
        stColorInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                if (stSyncingColor) return;
                try {
                    setSettingsThemeColor(parseColor(s.toString().trim()));
                } catch (Throwable ignored) {}
            }
        });

        modeCard.addView(stManualBox);

        stTintBgSwField = addThemeSwitchRow(modeCard, "Тонировать фон и карточки",
                "Окрашивает фон экранов и карточки пунктов", stTintBg,
                new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
                        Ui.tap(b);
                        stTintBg = checked;
                        saveSettingsThemePrefs();
                    }
                });
        stTintTextSwField = addThemeSwitchRow(modeCard, "Красить заголовки и иконки",
                "Подкрашивает текст разделов, стрелки и иконки", stTintText,
                new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
                        Ui.tap(b);
                        stTintText = checked;
                        saveSettingsThemePrefs();
                    }
                });

        stMonetSw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
                Ui.tap(b);
                stMonet = checked;
                stManualBox.setVisibility(checked ? View.GONE : View.VISIBLE);
                if (checked) {
                    setSettingsThemeColor(getMonetPrimaryColor());
                    toast("Акцент взят из обоев (Monet)");
                }
                saveSettingsThemePrefs();
            }
        });

        LinearLayout.LayoutParams modeCardLp = new LinearLayout.LayoutParams(-1, -2);
        modeCardLp.bottomMargin = Ui.dp(this, 14);
        root.addView(modeCard, modeCardLp);

        // ---- apply / reset color buttons
        LinearLayout stActRow = Ui.row(this);
        View apply = pillButton(M3Icons.play(Ui.ACCENT, Ui.dp(this, 18)),
                "Перекрасить",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { runSettingsThemeApply(); }
                });
        stActRow.addView(apply, new LinearLayout.LayoutParams(0, -2, 1f));
        View resetThemeBtn = pillButton(M3Icons.stop(Ui.MUTED, Ui.dp(this, 18)),
                "Сбросить",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { runSettingsThemeReset(); }
                });
        LinearLayout.LayoutParams rtLp = new LinearLayout.LayoutParams(0, -2, 1f);
        rtLp.leftMargin = Ui.dp(this, 10);
        stActRow.addView(resetThemeBtn, rtLp);
        LinearLayout.LayoutParams applyLp = new LinearLayout.LayoutParams(-1, -2);
        applyLp.bottomMargin = Ui.dp(this, 14);
        root.addView(stActRow, applyLp);

        // ---- status card
        LinearLayout statusCard = Ui.col(this);
        statusCard.setBackground(Ui.shape(this, Ui.INPUT_BG, 12f, Ui.BORDER, 1.2f));
        statusCard.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        stStatusText = Ui.text(this, "Выберите режим цвета и нажмите «Перекрасить Настройки»", 13f, Ui.MUTED);
        statusCard.addView(stStatusText);
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(-1, -2);
        statusLp.bottomMargin = Ui.dp(this, 14);
        root.addView(statusCard, statusLp);

        // ---- About Phone card image replacement (only the rounded card photo)
        LinearLayout aboutCard = Ui.col(this);
        aboutCard.setBackground(Ui.shape(this, Ui.SURFACE, 12f, Ui.BORDER_SOFT, 1f));
        aboutCard.setPadding(Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14));
        aboutCard.addView(Ui.section(this, "Карточка в «О телефоне»"));

        TextView aboutDesc = Ui.text(this,
                "Заменяет только картинку вместо логотипа OriginOS, оставляя фон карточки.",
                11.5f, Ui.MUTED);
        LinearLayout.LayoutParams aboutDescLp = new LinearLayout.LayoutParams(-1, -2);
        aboutDescLp.topMargin = Ui.dp(this, 4);
        aboutCard.addView(aboutDesc, aboutDescLp);

        aboutImgPreview = new ImageView(this);
        aboutImgPreview.setScaleType(ImageView.ScaleType.CENTER_CROP);
        aboutImgPreview.setBackground(Ui.shape(this, Ui.INPUT_BG, 14f, Ui.BORDER, 1f));
        aboutImgPreview.setClipToOutline(true);
        if (prefs.getBoolean("about_img_active", false)) {
            File savedPreview = new File(getFilesDir(), "about_card_active.png");
            if (savedPreview.exists()) {
                Bitmap b = BitmapFactory.decodeFile(savedPreview.getAbsolutePath());
                if (b != null) aboutImgPreview.setImageBitmap(b);
            }
        }
        LinearLayout.LayoutParams pvLp = new LinearLayout.LayoutParams(-1, Ui.dp(this, 160));
        pvLp.topMargin = Ui.dp(this, 10);
        aboutCard.addView(aboutImgPreview, pvLp);

        View pickPhotoBtn = pillButton(M3Icons.folder(Ui.ACCENT, Ui.dp(this, 18)),
                "Выбрать фото",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { pickAboutPhoto(); }
                });
        LinearLayout.LayoutParams ppLp = new LinearLayout.LayoutParams(-1, -2);
        ppLp.topMargin = Ui.dp(this, 10);
        aboutCard.addView(pickPhotoBtn, ppLp);

        LinearLayout aboutActRow = Ui.row(this);
        View applyPhotoBtn = pillButton(M3Icons.play(Ui.ACCENT, Ui.dp(this, 18)),
                "Установить",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { runAboutPhotoApply(); }
                });
        aboutActRow.addView(applyPhotoBtn, new LinearLayout.LayoutParams(0, -2, 1f));
        View resetPhotoBtn = pillButton(M3Icons.stop(Ui.MUTED, Ui.dp(this, 18)),
                "Сбросить",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { runAboutPhotoReset(); }
                });
        LinearLayout.LayoutParams rpLp = new LinearLayout.LayoutParams(0, -2, 1f);
        rpLp.leftMargin = Ui.dp(this, 10);
        aboutActRow.addView(resetPhotoBtn, rpLp);
        LinearLayout.LayoutParams arLp = new LinearLayout.LayoutParams(-1, -2);
        arLp.topMargin = Ui.dp(this, 10);
        aboutCard.addView(aboutActRow, arLp);

        aboutImgStatus = Ui.text(this, "Выберите фото (подгонится под 1248×824)", 11.5f, Ui.MUTED);
        LinearLayout.LayoutParams aisLp = new LinearLayout.LayoutParams(-1, -2);
        aisLp.topMargin = Ui.dp(this, 8);
        aboutCard.addView(aboutImgStatus, aisLp);

        LinearLayout.LayoutParams aboutCardLp = new LinearLayout.LayoutParams(-1, -2);
        aboutCardLp.bottomMargin = Ui.dp(this, 14);
        root.addView(aboutCard, aboutCardLp);

        // ---- About Phone custom strings
        LinearLayout strCard = Ui.col(this);
        strCard.setBackground(Ui.shape(this, Ui.SURFACE, 12f, Ui.BORDER_SOFT, 1f));
        strCard.setPadding(Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14));
        strCard.addView(Ui.section(this, "Строки в «О телефоне»"));
        TextView strDesc = Ui.text(this,
                "Переопределяет подписи карточек в «О телефоне». Пустое поле — сток.",
                11.5f, Ui.MUTED);
        LinearLayout.LayoutParams strDescLp = new LinearLayout.LayoutParams(-1, -2);
        strDescLp.topMargin = Ui.dp(this, 4);
        strCard.addView(strDesc, strDescLp);

        String curDevName = "";
        try {
            curDevName = Settings.Global.getString(cr, "vivo_user_define_device_name");
            if (curDevName == null || curDevName.isEmpty()) {
                curDevName = Settings.Global.getString(cr, "device_name");
            }
        } catch (Throwable ignored) {}
        aboutDevNameValueInput = addAboutStrField(strCard, "Название устройства",
                curDevName != null ? curDevName : "");
        aboutStrDevInput = addAboutStrField(strCard, "Заголовок имени устройства",
                prefs.getString("about_str_device", ""));
        aboutStrChipInput = addAboutStrField(strCard, "Заголовок строки «Процессор»",
                prefs.getString("about_str_chip", ""));
        aboutStrDispInput = addAboutStrField(strCard, "Подпись дисплей-чипа",
                prefs.getString("about_str_display", ""));

        LinearLayout strActRow = Ui.row(this);
        View applyStrBtn = pillButton(M3Icons.play(Ui.ACCENT, Ui.dp(this, 18)),
                "Применить строки",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { runAboutStringsApply(); }
                });
        strActRow.addView(applyStrBtn, new LinearLayout.LayoutParams(0, -2, 1f));
        View resetStrBtn = pillButton(M3Icons.stop(Ui.MUTED, Ui.dp(this, 18)),
                "Сбросить",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { runAboutStringsReset(); }
                });
        LinearLayout.LayoutParams rsrLp = new LinearLayout.LayoutParams(0, -2, 1f);
        rsrLp.leftMargin = Ui.dp(this, 10);
        strActRow.addView(resetStrBtn, rsrLp);
        LinearLayout.LayoutParams sarLp = new LinearLayout.LayoutParams(-1, -2);
        sarLp.topMargin = Ui.dp(this, 10);
        strCard.addView(strActRow, sarLp);

        aboutStrStatus = Ui.text(this, "Независимо от цветов и картинки карточки", 11.5f, Ui.MUTED);
        LinearLayout.LayoutParams assLp = new LinearLayout.LayoutParams(-1, -2);
        assLp.topMargin = Ui.dp(this, 8);
        strCard.addView(aboutStrStatus, assLp);

        LinearLayout.LayoutParams strCardLp = new LinearLayout.LayoutParams(-1, -2);
        strCardLp.bottomMargin = Ui.dp(this, 14);
        root.addView(strCard, strCardLp);

        // ---- Settings keyword search & text replacement
        LinearLayout searchStrCard = Ui.col(this);
        searchStrCard.setBackground(Ui.shape(this, Ui.SURFACE, 12f, Ui.BORDER_SOFT, 1f));
        searchStrCard.setPadding(Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14));
        searchStrCard.addView(Ui.section(this, "Поиск и замена текстов Настроек"));

        TextView searchStrDesc = Ui.text(this,
                "Ищет по текущему русскому тексту или имени ресурса в Settings.apk. После применения Настройки перезапустятся.",
                11.5f, Ui.MUTED);
        LinearLayout.LayoutParams ssdLp = new LinearLayout.LayoutParams(-1, -2);
        ssdLp.topMargin = Ui.dp(this, 4);
        searchStrCard.addView(searchStrDesc, ssdLp);

        customStrSearchInput = new EditText(this);
        customStrSearchInput.setHint("Например: Wi-Fi, Режим полета, Bluetooth");
        customStrSearchInput.setHintTextColor(Ui.MUTED);
        customStrSearchInput.setTextSize(13f);
        customStrSearchInput.setTextColor(Ui.TEXT);
        customStrSearchInput.setSingleLine(true);
        customStrSearchInput.setBackground(Ui.shape(this, Ui.INPUT_BG, 8f, Ui.BORDER, 1f));
        customStrSearchInput.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8));
        LinearLayout.LayoutParams csiLp = new LinearLayout.LayoutParams(-1, -2);
        csiLp.topMargin = Ui.dp(this, 10);
        searchStrCard.addView(customStrSearchInput, csiLp);

        customStrStatus = Ui.text(this, "Индексирую строки Настроек…", 11.5f, Ui.MUTED);
        LinearLayout.LayoutParams cssLp = new LinearLayout.LayoutParams(-1, -2);
        cssLp.topMargin = Ui.dp(this, 8);
        searchStrCard.addView(customStrStatus, cssLp);

        customStrListBox = Ui.col(this);
        LinearLayout.LayoutParams cslLp = new LinearLayout.LayoutParams(-1, -2);
        cslLp.topMargin = Ui.dp(this, 8);
        searchStrCard.addView(customStrListBox, cslLp);

        bulkReplaceBtn = pillButton(M3Icons.font(Ui.ACCENT, Ui.dp(this, 18)),
                "Найти все и заменить",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { showBulkReplaceDialog(); }
                });
        bulkReplaceBtn.setVisibility(View.GONE);
        LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(-1, -2);
        brLp.topMargin = Ui.dp(this, 10);
        searchStrCard.addView(bulkReplaceBtn, brLp);

        LinearLayout customActRow = Ui.row(this);
        View applyCustomStrBtn = pillButton(M3Icons.play(Ui.ACCENT, Ui.dp(this, 18)),
                "Применить замены",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { runCustomStringsApply(); }
                });
        customActRow.addView(applyCustomStrBtn, new LinearLayout.LayoutParams(0, -2, 1f));
        View resetCustomStrBtn = pillButton(M3Icons.stop(Ui.MUTED, Ui.dp(this, 18)),
                "Сбросить все",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { runCustomStringsReset(); }
                });
        LinearLayout.LayoutParams rcsLp = new LinearLayout.LayoutParams(0, -2, 1f);
        rcsLp.leftMargin = Ui.dp(this, 10);
        customActRow.addView(resetCustomStrBtn, rcsLp);
        LinearLayout.LayoutParams carLp = new LinearLayout.LayoutParams(-1, -2);
        carLp.topMargin = Ui.dp(this, 10);
        searchStrCard.addView(customActRow, carLp);

        LinearLayout.LayoutParams searchCardLp = new LinearLayout.LayoutParams(-1, -2);
        searchCardLp.bottomMargin = Ui.dp(this, 14);
        root.addView(searchStrCard, searchCardLp);

        // ---- Export / import settings theme + strings preset
        LinearLayout presetCard = Ui.col(this);
        presetCard.setBackground(Ui.shape(this, Ui.SURFACE, 12f, Ui.BORDER_SOFT, 1f));
        presetCard.setPadding(Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14));
        presetCard.addView(Ui.section(this, "Экспорт и импорт пресета"));
        TextView presetDesc = Ui.text(this,
                "Сохраняет или загружает в JSON все цвета, режим Monet, строки «О телефоне» и все текстовые замены.",
                11.5f, Ui.MUTED);
        LinearLayout.LayoutParams pdLp = new LinearLayout.LayoutParams(-1, -2);
        pdLp.topMargin = Ui.dp(this, 4);
        presetCard.addView(presetDesc, pdLp);

        LinearLayout presetRow = Ui.row(this);
        View expBtn = pillButton(M3Icons.folder(Ui.ACCENT, Ui.dp(this, 18)),
                "Экспорт JSON",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { exportSettingsPreset(); }
                });
        presetRow.addView(expBtn, new LinearLayout.LayoutParams(0, -2, 1f));
        View impBtn = pillButton(M3Icons.play(Ui.SECONDARY, Ui.dp(this, 18)),
                "Импорт JSON",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { importSettingsPreset(); }
                });
        LinearLayout.LayoutParams ibLp = new LinearLayout.LayoutParams(0, -2, 1f);
        ibLp.leftMargin = Ui.dp(this, 10);
        presetRow.addView(impBtn, ibLp);
        LinearLayout.LayoutParams prRowLp = new LinearLayout.LayoutParams(-1, -2);
        prRowLp.topMargin = Ui.dp(this, 10);
        presetCard.addView(presetRow, prRowLp);

        presetStatus = Ui.text(this, "Формат: JSON (без привязки к картинке карточки)", 11.5f, Ui.MUTED);
        LinearLayout.LayoutParams psLp = new LinearLayout.LayoutParams(-1, -2);
        psLp.topMargin = Ui.dp(this, 8);
        presetCard.addView(presetStatus, psLp);

        LinearLayout.LayoutParams presetCardLp = new LinearLayout.LayoutParams(-1, -2);
        presetCardLp.bottomMargin = Ui.dp(this, 14);
        root.addView(presetCard, presetCardLp);

        customStrSearchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                if (customStrSearchTask != null) h.removeCallbacks(customStrSearchTask);
                customStrSearchTask = new Runnable() {
                    @Override public void run() { renderCustomStringsList(); }
                };
                h.postDelayed(customStrSearchTask, 180L);
            }
        });
        ensureSettingsStringsIndexed();
        renderCustomStringsList();

        TextView note = Ui.text(this,
                "Патчит ресурсы Настроек OriginOS (переключатели, акценты, ползунки, фон и «О телефоне») без затрагивания системного сервера.",
                11.5f, Ui.MUTED);
        LinearLayout.LayoutParams noteLp = new LinearLayout.LayoutParams(-1, -2);
        noteLp.bottomMargin = Ui.dp(this, 24);
        root.addView(note, noteLp);

        return scroll;
    }

    private void updateStPreviewSwitchTint() {
        if (stPreviewSwitch != null) {
            try {
                stPreviewSwitch.setThumbTintList(android.content.res.ColorStateList.valueOf(stColor));
                int trackColor = Color.argb(90, Color.red(stColor), Color.green(stColor), Color.blue(stColor));
                stPreviewSwitch.setTrackTintList(android.content.res.ColorStateList.valueOf(trackColor));
            } catch (Throwable ignored) {}
        }
    }

    private Slider addThemeColorSlider(LinearLayout parent, String label, float min, float max,
                                         float initial, Slider.OnChangeListener listener) {
        TextView lbl = Ui.text(this, label, 11.5f, Ui.MUTED);
        LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(-1, -2);
        lLp.topMargin = Ui.dp(this, 10);
        parent.addView(lbl, lLp);
        Slider slider = new Slider(this);
        slider.setValueFrom(min);
        slider.setValueTo(max);
        slider.setValue(Math.max(min, Math.min(max, initial)));
        slider.setTrackActiveTintList(android.content.res.ColorStateList.valueOf(stColor));
        slider.setTrackInactiveTintList(android.content.res.ColorStateList.valueOf(Ui.SURFACE_HIGH));
        slider.setThumbTintList(android.content.res.ColorStateList.valueOf(stColor));
        slider.setHaloTintList(android.content.res.ColorStateList.valueOf(0x33000000 | (stColor & 0xFFFFFF)));
        slider.addOnChangeListener(listener);
        parent.addView(slider, new LinearLayout.LayoutParams(-1, -2));
        return slider;
    }

    private void syncHsvSliders(int color) {
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        boolean was = stSyncingColor;
        stSyncingColor = true;
        if (stHueSlider != null) stHueSlider.setValue(hsv[0]);
        if (stSatSlider != null) stSatSlider.setValue(hsv[1] * 100f);
        if (stValSlider != null) stValSlider.setValue(Math.max(15f, hsv[2] * 100f));
        android.content.res.ColorStateList csl = android.content.res.ColorStateList.valueOf(color);
        for (Slider s : new Slider[]{stHueSlider, stSatSlider, stValSlider}) {
            if (s != null) {
                s.setTrackActiveTintList(csl);
                s.setThumbTintList(csl);
            }
        }
        stSyncingColor = was;
    }

    private void setSettingsThemeColor(int color) {
        stColor = color;
        String hex = String.format("#%06X", color & 0xFFFFFF);
        if (stUiState != null) {
            stUiState.setAccentArgb(color);
            if (!stUiState.getHexText().equals(hex)) stUiState.setHexText(hex);
            if (!stSyncingColor) {
                float[] hsv = new float[3];
                Color.colorToHSV(color, hsv);
                stUiState.setHue(hsv[0]);
                stUiState.setSat(hsv[1] * 100f);
                stUiState.setValue(Math.max(15f, hsv[2] * 100f));
            }
        }
        if (stColorInput != null) {
            if (!stColorInput.getText().toString().equals(hex)) {
                stColorInput.setText(hex);
                stColorInput.setSelection(hex.length());
            }
        }
        if (!stSyncingColor) {
            syncHsvSliders(color);
        } else {
            android.content.res.ColorStateList csl = android.content.res.ColorStateList.valueOf(color);
            for (Slider s : new Slider[]{stHueSlider, stSatSlider, stValSlider}) {
                if (s != null) {
                    s.setTrackActiveTintList(csl);
                    s.setThumbTintList(csl);
                }
            }
        }
        if (stPreviewSwatch != null) {
            stPreviewSwatch.setImageDrawable(Ui.pillShape(this, color, 0, 0));
        }
        if (stPreviewAccentText != null) {
            stPreviewAccentText.setText(String.format("#%06X", color & 0xFFFFFF));
            stPreviewAccentText.setTextColor(color);
        }
        updateStPreviewSwitchTint();
        saveSettingsThemePrefs();
    }

    private MaterialSwitch addThemeSwitchRow(LinearLayout parent, String title, String sub, boolean checked,
                                             android.widget.CompoundButton.OnCheckedChangeListener listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(-1, -2);
        rLp.topMargin = Ui.dp(this, 12);
        LinearLayout textCol = Ui.col(this);
        textCol.addView(Ui.text(this, title, 14f, Ui.TEXT));
        textCol.addView(Ui.text(this, sub, 11.5f, Ui.MUTED));
        row.addView(textCol, new LinearLayout.LayoutParams(0, -2, 1f));
        MaterialSwitch sw = new MaterialSwitch(this);
        sw.setChecked(checked);
        tintSwitch(sw);
        sw.setOnCheckedChangeListener(listener);
        row.addView(sw);
        parent.addView(row, rLp);
        return sw;
    }

    private EditText addAboutStrField(LinearLayout parent, String label, String initial) {
        TextView lbl = Ui.text(this, label, 11.5f, Ui.MUTED);
        LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(-1, -2);
        lLp.topMargin = Ui.dp(this, 10);
        parent.addView(lbl, lLp);
        EditText et = new EditText(this);
        et.setText(initial);
        et.setHint("По умолчанию");
        et.setHintTextColor(Ui.MUTED);
        et.setTextSize(13f);
        et.setTextColor(Ui.TEXT);
        et.setSingleLine(true);
        et.setBackground(Ui.shape(this, Ui.INPUT_BG, 8f, Ui.BORDER, 1f));
        et.setPadding(Ui.dp(this, 10), Ui.dp(this, 7), Ui.dp(this, 10), Ui.dp(this, 7));
        LinearLayout.LayoutParams eLp = new LinearLayout.LayoutParams(-1, -2);
        eLp.topMargin = Ui.dp(this, 4);
        parent.addView(et, eLp);
        return et;
    }

    private void saveSettingsThemePrefs() {
        prefs.edit()
                .putBoolean("st_monet", stMonet)
                .putBoolean("st_tint_bg", stTintBg)
                .putBoolean("st_tint_text", stTintText)
                .putInt("st_color", stColor)
                .apply();
    }

    private void saveAboutStringsPrefs() {
        String sDev = aboutStrDevInput != null ? aboutStrDevInput.getText().toString().trim() : prefs.getString("about_str_device", "");
        String sChip = aboutStrChipInput != null ? aboutStrChipInput.getText().toString().trim() : prefs.getString("about_str_chip", "");
        String sDisp = aboutStrDispInput != null ? aboutStrDispInput.getText().toString().trim() : prefs.getString("about_str_display", "");
        prefs.edit()
                .putString("about_str_device", sDev)
                .putString("about_str_chip", sChip)
                .putString("about_str_display", sDisp)
                .apply();
    }

    private static int blendArgb(int base, int overlay, float ratio) {
        float inv = 1f - ratio;
        int r = Math.round(Color.red(base) * inv + Color.red(overlay) * ratio);
        int g = Math.round(Color.green(base) * inv + Color.green(overlay) * ratio);
        int b = Math.round(Color.blue(base) * inv + Color.blue(overlay) * ratio);
        return Color.argb(0xFF, r, g, b);
    }

    private static void appendXmlColor(StringBuilder sb, String name, int argb) {
        sb.append("  <color name=\"").append(name).append("\">#")
                .append(String.format(java.util.Locale.US, "%08x", argb))
                .append("</color>\n");
    }

    private static String escapeXmlText(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static byte[] readFileBytes(File f) throws IOException {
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

    private static void writeFileBytes(File f, byte[] data) throws IOException {
        try (FileOutputStream fos = new FileOutputStream(f)) {
            fos.write(data);
        }
    }

    private SharedPreferences customStrPrefs() {
        return customStrPrefs(targetOverlayPkg);
    }

    private SharedPreferences customStrPrefs(String pkg) {
        if (pkg == null || pkg.isEmpty() || "com.android.settings".equals(pkg)) {
            return getSharedPreferences("gctune_settings_strings", MODE_PRIVATE);
        }
        return getSharedPreferences("gctune_str_" + pkg, MODE_PRIVATE);
    }

    private List<SettingsStrEntry> currentStrCache() {
        if ("com.android.settings".equals(targetOverlayPkg)) return sSettingsStrCache;
        return sPkgStrCaches.get(targetOverlayPkg);
    }

    private String modOverlayOverrideId = null;
    private boolean modOverlayOverrideOn = false;

    private java.util.LinkedHashMap<String, String> collectSettingsStrings() {
        java.util.LinkedHashMap<String, String> map =
                ModuleManager.collectOverlayStrings(this, "com.android.settings",
                        modOverlayOverrideId, modOverlayOverrideOn);
        for (java.util.Map.Entry<String, ?> en : customStrPrefs().getAll().entrySet()) {
            Object v = en.getValue();
            if (v instanceof String) {
                String trimmed = ((String) v).trim();
                if (!trimmed.isEmpty()) map.put(en.getKey(), trimmed);
            }
        }
        String sDev = prefs.getString("about_str_device", "").trim();
        String sChip = prefs.getString("about_str_chip", "").trim();
        String sDisp = prefs.getString("about_str_display", "").trim();
        if (!sDev.isEmpty()) map.put("vivo_origin_device_name_title", sDev);
        if (!sChip.isEmpty()) map.put("cpu_info", sChip);
        if (!sDisp.isEmpty()) map.put("vivo_origin_intelligent_display_chip", sDisp);
        return map;
    }

    private String buildSettingsThemeXml() {
        boolean colorActive = prefs.getBoolean("st_theme_active", false);
        java.util.LinkedHashMap<String, String> strMap = collectSettingsStrings();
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

            boolean night = (getResources().getConfiguration().uiMode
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
        for (java.util.Map.Entry<String, String> en : collectSettingsStrings().entrySet()) {
            sb.append("  <string name=\"").append(escapeXmlText(en.getKey())).append("\">")
                    .append(escapeXmlText(en.getValue())).append("</string>\n");
        }
        sb.append("</vivo_theme_values>\n");
        return sb.toString();
    }

    /** Builds unified /data/bbkcore/theme/com.android.settings zip (values + photo if active), or returns null to remove it. */
    private String stageUnifiedSettingsThemeZip() throws IOException {
        String xml = buildSettingsThemeXml();
        boolean imgActive = prefs.getBoolean("about_img_active", false);
        File actPng = new File(getFilesDir(), "about_card_active.png");
        File actWebp = new File(getFilesDir(), "about_card_active.webp");
        if (!actPng.exists() || !actWebp.exists()) imgActive = false;
        if (xml == null && !imgActive) return null;

        File dir = getExternalFilesDir(null);
        if (dir == null) {
            dir = new File(Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS), STAGE_DIR);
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
                File actJpg = new File(getFilesDir(), "about_card_active.jpg");
                byte[] jpgBytes = actJpg.exists() ? readFileBytes(actJpg) : null;
                java.util.List<String[]> targets = resolveAboutImgTargets();
                java.util.LinkedHashSet<String> written = new java.util.LinkedHashSet<>();
                String[] prefixes = {"", "res/", "drawable/", "res/drawable/",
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
            }
        }
        //noinspection ResultOfMethodCallIgnored
        zipFile.setReadable(true, false);
        return zipFile.getAbsolutePath();
    }

    private String buildSettingsDeployCommand(String stagedZip, String settingsAction, String marker) {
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

    private void writeMonetOverlaySetting(int color, boolean reset) {
        try {
            if (reset) {
                Settings.Secure.putString(cr, "theme_customization_overlay_packages", "{}");
                return;
            }
            String hex = String.format("ff%06x", color & 0xFFFFFF);
            String style = stMonet ? "VIBRANT" : "TONAL_SPOT";
            long ts = System.currentTimeMillis();
            String json = "{\"android.theme.customization.color_source\":\"preset\","
                    + "\"android.theme.customization.color_index\":\"2\","
                    + "\"android.theme.customization.theme_style\":\"" + style + "\","
                    + "\"material_you_overlay_enable\":\"1\","
                    + "\"android.theme.customization.system_palette\":\"" + hex + "\","
                    + "\"android.theme.customization.accent_color\":\"" + hex + "\","
                    + "\"_applied_timestamp\":\"" + ts + "\"}";
            Settings.Secure.putString(cr, "theme_customization_overlay_packages", json);
        } catch (Throwable ignored) {}
    }

    private void runSettingsThemeApply() {
        if (busy) {
            toast("Дождитесь текущей команды");
            return;
        }
        saveSettingsThemePrefs();
        prefs.edit().putBoolean("st_theme_active", true).apply();
        writeMonetOverlaySetting(stColor, false);
        String stagedZip;
        try {
            stagedZip = stageUnifiedSettingsThemeZip();
        } catch (Throwable t) {
            stStatus("Ошибка подготовки темы: " + t.getMessage(), Ui.ERROR);
            return;
        }
        stRun = true;
        stStatus("Применяю цвета OriginOS к Настройкам…", Ui.ACCENT);
        showStHint();
        String cmd = buildSettingsDeployCommand(stagedZip, "android.settings.SETTINGS", "SETTINGS_APPLIED");
        if (!apply(cmd)) {
            stRun = false;
            hideStHint();
            stStatus("Откройте режим игры (или запустите демон) и повторите", Ui.ERROR);
        }
    }

    private void runSettingsThemeReset() {
        if (busy) {
            toast("Дождитесь текущей команды");
            return;
        }
        prefs.edit().putBoolean("st_theme_active", false).apply();
        writeMonetOverlaySetting(0, true);
        String stagedZip;
        try {
            stagedZip = stageUnifiedSettingsThemeZip();
        } catch (Throwable t) {
            stStatus("Ошибка сброса: " + t.getMessage(), Ui.ERROR);
            return;
        }
        stRun = true;
        stStatus("Сбрасываю цвета Настроек на сток…", Ui.PROMPT);
        showStHint();
        String cmd = buildSettingsDeployCommand(stagedZip, "android.settings.SETTINGS", "SETTINGS_RESET");
        if (!apply(cmd)) {
            stRun = false;
            hideStHint();
            stStatus("Откройте режим игры (или запустите демон) и повторите", Ui.ERROR);
        }
    }

    private void runAboutStringsApply() {
        if (busy) {
            toast("Дождитесь текущей команды");
            return;
        }
        saveAboutStringsPrefs();
        if (aboutDevNameValueInput != null) {
            String devName = aboutDevNameValueInput.getText().toString().trim();
            if (!devName.isEmpty()) {
                try {
                    Settings.Global.putString(cr, "device_name", devName);
                    Settings.Global.putString(cr, "vivo_user_define_device_name", devName);
                } catch (Throwable ignored) {}
            }
        }
        String stagedZip;
        try {
            stagedZip = stageUnifiedSettingsThemeZip();
        } catch (Throwable t) {
            if (aboutStrStatus != null) {
                aboutStrStatus.setText("Ошибка: " + t.getMessage());
                aboutStrStatus.setTextColor(Ui.ERROR);
            }
            return;
        }
        aboutImgRun = true;
        if (aboutStrStatus != null) {
            aboutStrStatus.setText("Применяю строки в «О телефоне»…");
            aboutStrStatus.setTextColor(Ui.PROMPT);
        }
        showStHint();
        String cmd = buildSettingsDeployCommand(stagedZip, "android.settings.DEVICE_INFO_SETTINGS", "ABOUT_STR_APPLIED");
        if (!apply(cmd)) {
            aboutImgRun = false;
            hideStHint();
            if (aboutStrStatus != null) {
                aboutStrStatus.setText("Откройте режим игры (или запустите демон) и повторите");
                aboutStrStatus.setTextColor(Ui.ERROR);
            }
        }
    }

    private void runAboutStringsReset() {
        if (busy) {
            toast("Дождитесь текущей команды");
            return;
        }
        if (aboutStrDevInput != null) aboutStrDevInput.setText("");
        if (aboutStrChipInput != null) aboutStrChipInput.setText("");
        if (aboutStrDispInput != null) aboutStrDispInput.setText("");
        prefs.edit()
                .remove("about_str_device")
                .remove("about_str_chip")
                .remove("about_str_display")
                .apply();
        String stagedZip;
        try {
            stagedZip = stageUnifiedSettingsThemeZip();
        } catch (Throwable t) {
            if (aboutStrStatus != null) {
                aboutStrStatus.setText("Ошибка: " + t.getMessage());
                aboutStrStatus.setTextColor(Ui.ERROR);
            }
            return;
        }
        aboutImgRun = true;
        if (aboutStrStatus != null) {
            aboutStrStatus.setText("Сбрасываю строки «О телефоне»…");
            aboutStrStatus.setTextColor(Ui.PROMPT);
        }
        showStHint();
        String cmd = buildSettingsDeployCommand(stagedZip, "android.settings.DEVICE_INFO_SETTINGS", "ABOUT_STR_RESET");
        if (!apply(cmd)) {
            aboutImgRun = false;
            hideStHint();
            if (aboutStrStatus != null) {
                aboutStrStatus.setText("Откройте режим игры (или запустите демон) и повторите");
                aboutStrStatus.setTextColor(Ui.ERROR);
            }
        }
    }

    private void stStatus(String msg, int color) {
        if (stUiState != null) {
            stUiState.setColorStatus(msg);
            stUiState.setColorStatusError(color == Ui.ERROR);
        }
        if (stStatusText != null) {
            stStatusText.setText(msg);
            stStatusText.setTextColor(color);
        }
    }

    private void showStHint() {
        if (stUiState != null) stUiState.setShowHint(true);
        if (stHint != null) {
            stHint.setVisibility(View.VISIBLE);
            if (stHintPulse == null) {
                stHintPulse = ObjectAnimator.ofFloat(stHint, View.ALPHA, 1f, 0.35f);
                stHintPulse.setDuration(700L);
                stHintPulse.setRepeatCount(ValueAnimator.INFINITE);
                stHintPulse.setRepeatMode(ValueAnimator.REVERSE);
            }
            stHintPulse.start();
        }
    }

    private void hideStHint() {
        if (stUiState != null) stUiState.setShowHint(false);
        if (stHintPulse != null) stHintPulse.cancel();
        if (stHint != null) {
            stHint.setAlpha(1f);
            stHint.setVisibility(View.GONE);
        }
    }

    private void pickAboutPhoto() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        try {
            startActivityForResult(Intent.createChooser(intent, "Фото для «О телефоне»"), REQ_PICK_ABOUT_IMG);
        } catch (Throwable t) {
            toast("Проводник недоступен");
        }
    }

    private void setAboutImgStatus(String msg, int color) {
        if (stUiState != null) {
            stUiState.setAboutPhotoStatus(msg);
            stUiState.setAboutPhotoError(color == Ui.ERROR);
        }
        if (aboutImgStatus != null) {
            aboutImgStatus.setText(msg);
            aboutImgStatus.setTextColor(color);
        }
    }

    /**
     * Resolves the real About-card drawable(s) inside the installed Settings APK.
     * Resource names differ between OriginOS versions (e.g. about_phone_origin_os_img
     * on older ROMs, about_phone_origin_os_rom16 on OriginOS 6), and aapt2 shortens
     * file names (CJo.webp, bqd.webp, ...). Each target is {entryName, fullPath, shortName}.
     */
    private java.util.List<String[]> resolveAboutImgTargets() {
        java.util.List<String[]> cached = sAboutImgTargetsCache;
        if (cached != null && !cached.isEmpty()) return cached;
        java.util.List<String[]> out = new java.util.ArrayList<>();
        try {
            android.content.res.Resources sRes = getPackageManager()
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

    private static void putZipBytes(ZipOutputStream zos, java.util.Set<String> written,
                                   String entry, byte[] data) throws IOException {
        if (entry == null || entry.isEmpty() || !written.add(entry)) return;
        zos.putNextEntry(new ZipEntry(entry));
        zos.write(data);
        zos.closeEntry();
    }

    private static byte[] bytesForImageExt(String name, byte[] png, byte[] webp, byte[] jpg) {
        String l = name.toLowerCase(java.util.Locale.US);
        if (l.endsWith(".png")) return png;
        if (l.endsWith(".jpg") || l.endsWith(".jpeg")) return jpg != null ? jpg : png;
        return webp;
    }

    /** Reads the actual pixel dimensions of the stock About-card drawable from Settings.apk. */
    private int[] resolveAboutCardDimensions() {
        try {
            android.content.res.Resources sRes = getPackageManager()
                    .getResourcesForApplication("com.android.settings");
            java.util.List<String[]> targets = resolveAboutImgTargets();
            for (String[] t : targets) {
                int id = sRes.getIdentifier(t[0], "drawable", "com.android.settings");
                if (id == 0) continue;
                BitmapFactory.Options bo = new BitmapFactory.Options();
                bo.inJustDecodeBounds = true;
                BitmapFactory.decodeResource(sRes, id, bo);
                if (bo.outWidth > 100 && bo.outHeight > 100) {
                    return new int[]{bo.outWidth, bo.outHeight};
                }
            }
        } catch (Throwable ignored) {}
        return new int[]{1248, 824};
    }

    private static Bitmap centerCropScale(Bitmap src, int dstW, int dstH) {
        int sw = src.getWidth();
        int sh = src.getHeight();
        float scale = Math.max((float) dstW / sw, (float) dstH / sh);
        int cropW = Math.max(1, Math.round(dstW / scale));
        int cropH = Math.max(1, Math.round(dstH / scale));
        int x = Math.max(0, (sw - cropW) / 2);
        int y = Math.max(0, (sh - cropH) / 2);
        Bitmap out = Bitmap.createBitmap(dstW, dstH, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.drawBitmap(src, new Rect(x, y, Math.min(sw, x + cropW), Math.min(sh, y + cropH)),
                new Rect(0, 0, dstW, dstH), null);
        return out;
    }

    private void stageAboutPhoto(final Uri uri) {
        aboutImgStaging = true;
        aboutImgStagedReady = false;
        setAboutImgStatus("Готовлю изображение (1248×824)…", Ui.PROMPT);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Bitmap decoded;
                    if (Build.VERSION.SDK_INT >= 28) {
                        ImageDecoder.Source src = ImageDecoder.createSource(cr, uri);
                        decoded = ImageDecoder.decodeBitmap(src, new ImageDecoder.OnHeaderDecodedListener() {
                            @Override
                            public void onHeaderDecoded(ImageDecoder decoder, ImageDecoder.ImageInfo info,
                                                        ImageDecoder.Source source) {
                                int w = info.getSize().getWidth();
                                int h = info.getSize().getHeight();
                                int maxDim = Math.max(w, h);
                                if (maxDim > 2048) {
                                    float r = 2048f / maxDim;
                                    decoder.setTargetSize(Math.max(1, Math.round(w * r)),
                                            Math.max(1, Math.round(h * r)));
                                }
                                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                            }
                        });
                    } else {
                        BitmapFactory.Options opts = new BitmapFactory.Options();
                        opts.inJustDecodeBounds = true;
                        try (InputStream is1 = cr.openInputStream(uri)) {
                            BitmapFactory.decodeStream(is1, null, opts);
                        }
                        int sample = 1;
                        while (Math.max(opts.outWidth, opts.outHeight) / sample > 2048) sample *= 2;
                        BitmapFactory.Options opts2 = new BitmapFactory.Options();
                        opts2.inSampleSize = sample;
                        try (InputStream is2 = cr.openInputStream(uri)) {
                            decoded = BitmapFactory.decodeStream(is2, null, opts2);
                        }
                    }
                    if (decoded == null) throw new IllegalStateException("не удалось декодировать фото");
                    int[] targetDim = resolveAboutCardDimensions();
                    final Bitmap cardBmp = centerCropScale(decoded, targetDim[0], targetDim[1]);
                    if (decoded != cardBmp) decoded.recycle();

                    ByteArrayOutputStream pngOut = new ByteArrayOutputStream();
                    cardBmp.compress(Bitmap.CompressFormat.PNG, 100, pngOut);
                    writeFileBytes(new File(getFilesDir(), "about_card_staged.png"), pngOut.toByteArray());

                    ByteArrayOutputStream webpOut = new ByteArrayOutputStream();
                    Bitmap.CompressFormat webpFmt = Build.VERSION.SDK_INT >= 30
                            ? Bitmap.CompressFormat.WEBP_LOSSY : Bitmap.CompressFormat.WEBP;
                    cardBmp.compress(webpFmt, 90, webpOut);
                    writeFileBytes(new File(getFilesDir(), "about_card_staged.webp"), webpOut.toByteArray());

                    ByteArrayOutputStream jpgOut = new ByteArrayOutputStream();
                    cardBmp.compress(Bitmap.CompressFormat.JPEG, 92, jpgOut);
                    writeFileBytes(new File(getFilesDir(), "about_card_staged.jpg"), jpgOut.toByteArray());

                    java.util.List<String[]> targets = resolveAboutImgTargets();
                    StringBuilder names = new StringBuilder();
                    for (String[] t : targets) {
                        if (names.length() > 0) names.append(", ");
                        names.append(t[2]);
                    }
                    final String sn = names.length() > 0 ? names.toString() : "CJo.webp";
                    prefs.edit().putString("about_img_short", sn).apply();
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            aboutImgStaging = false;
                            aboutImgStagedReady = true;
                            if (aboutImgPreview != null) aboutImgPreview.setImageBitmap(cardBmp);
                        if (stUiState != null) stUiState.setAboutPhoto(cardBmp);
                            setAboutImgStatus("Готово к установке (ресурс " + sn + "). Нажмите «Установить».", Ui.ACCENT);
                        }
                    });
                } catch (final Throwable t) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            aboutImgStaging = false;
                            aboutImgStagedReady = false;
                            setAboutImgStatus("Ошибка: " + t.getMessage(), Ui.ERROR);
                        }
                    });
                }
            }
        }, "gct-about-img").start();
    }

    private void runAboutPhotoApply() {
        if (busy) {
            toast("Дождитесь текущей команды");
            return;
        }
        if (aboutImgStaging) {
            toast("Фото ещё готовится");
            return;
        }
        File stPng = new File(getFilesDir(), "about_card_staged.png");
        File stWebp = new File(getFilesDir(), "about_card_staged.webp");
        File actPng = new File(getFilesDir(), "about_card_active.png");
        File actWebp = new File(getFilesDir(), "about_card_active.webp");
        File stJpg = new File(getFilesDir(), "about_card_staged.jpg");
        File actJpg = new File(getFilesDir(), "about_card_active.jpg");
        if (aboutImgStagedReady && stPng.exists() && stWebp.exists()) {
            try {
                writeFileBytes(actPng, readFileBytes(stPng));
                writeFileBytes(actWebp, readFileBytes(stWebp));
                if (stJpg.exists()) writeFileBytes(actJpg, readFileBytes(stJpg));
                prefs.edit().putBoolean("about_img_active", true).apply();
            } catch (Throwable t) {
                setAboutImgStatus("Ошибка сохранения: " + t.getMessage(), Ui.ERROR);
                return;
            }
        } else if (!actPng.exists() || !actWebp.exists()) {
            toast("Сначала выберите фото");
            return;
        } else {
            prefs.edit().putBoolean("about_img_active", true).apply();
        }
        String stagedZip;
        try {
            stagedZip = stageUnifiedSettingsThemeZip();
            if (stagedZip == null) {
                setAboutImgStatus("Не удалось собрать архив с фото", Ui.ERROR);
                return;
            }
        } catch (Throwable t) {
            setAboutImgStatus("Ошибка упаковки: " + t.getMessage(), Ui.ERROR);
            return;
        }
        aboutImgRun = true;
        setAboutImgStatus("Устанавливаю фото в Настройки…", Ui.PROMPT);
        showStHint();
        String cmd = buildSettingsDeployCommand(stagedZip, "android.settings.DEVICE_INFO_SETTINGS", "ABOUT_IMG_APPLIED");
        if (!apply(cmd)) {
            aboutImgRun = false;
            hideStHint();
            setAboutImgStatus("Откройте режим игры (или запустите демон) и повторите", Ui.ERROR);
        }
    }

    private void runAboutPhotoReset() {
        if (busy) {
            toast("Дождитесь текущей команды");
            return;
        }
        prefs.edit().putBoolean("about_img_active", false).apply();
        new File(getFilesDir(), "about_card_active.png").delete();
        new File(getFilesDir(), "about_card_active.webp").delete();
        new File(getFilesDir(), "about_card_active.jpg").delete();
        if (!aboutImgStagedReady) {
            if (aboutImgPreview != null) aboutImgPreview.setImageDrawable(null);
            if (stUiState != null) stUiState.setAboutPhoto(null);
        }
        String stagedZip;
        try {
            stagedZip = stageUnifiedSettingsThemeZip();
        } catch (Throwable t) {
            setAboutImgStatus("Ошибка сброса: " + t.getMessage(), Ui.ERROR);
            return;
        }
        aboutImgRun = true;
        setAboutImgStatus("Сбрасываю на сток…", Ui.PROMPT);
        showStHint();
        String cmd = buildSettingsDeployCommand(stagedZip, "android.settings.DEVICE_INFO_SETTINGS", "ABOUT_IMG_RESET");
        if (!apply(cmd)) {
            aboutImgRun = false;
            hideStHint();
            setAboutImgStatus("Откройте режим игры (или запустите демон) и повторите", Ui.ERROR);
        }
    }

    private void aboutPhotoResult(boolean ok, Entry e) {
        aboutImgRun = false;
        hideStHint();
        String out = (ok && e != null && e.out != null) ? e.out : "";
        if (!ok) {
            setAboutImgStatus("Нет ответа от uid 1000", Ui.ERROR);
        } else if (out.contains("DEPLOY_FAIL")) {
            setAboutImgStatus("Ошибка копирования архива темы в /data/bbkcore/theme/", Ui.ERROR);
            toast("Ошибка применения");
        } else if (out.contains("ABOUT_IMG_APPLIED")) {
            setAboutImgStatus("Карточка «О телефоне» обновлена!", Ui.ACCENT);
            toast("Фото установлено!");
        } else if (out.contains("ABOUT_IMG_RESET")) {
            setAboutImgStatus("Сброшено на стоковую картинку OriginOS", Ui.MUTED);
            toast("Сброшено на сток");
        } else if (out.contains("ABOUT_STR_APPLIED")) {
            if (aboutStrStatus != null) {
                aboutStrStatus.setText("Строки в «О телефоне» обновлены!");
                aboutStrStatus.setTextColor(Ui.ACCENT);
            }
            toast("Строки применены!");
        } else if (out.contains("ABOUT_STR_RESET")) {
            if (aboutStrStatus != null) {
                aboutStrStatus.setText("Строки сброшены на сток OriginOS");
                aboutStrStatus.setTextColor(Ui.MUTED);
            }
            toast("Строки сброшены");
        } else {
            setAboutImgStatus("Выполнено: " + out.replace("\n", " "), Ui.TEXT);
        }
    }

    private void settingsThemeResult(boolean ok, Entry e) {
        stRun = false;
        hideStHint();
        String out = (ok && e != null && e.out != null) ? e.out : "";
        if (!ok) {
            stStatus("Нет ответа от uid 1000 — откройте режим игры и повторите", Ui.ERROR);
        } else if (out.contains("DEPLOY_FAIL")) {
            stStatus("Ошибка копирования архива темы в /data/bbkcore/theme/", Ui.ERROR);
            toast("Ошибка применения");
        } else if (out.contains("SETTINGS_APPLIED")) {
            stStatus("Цвета OriginOS применены! Настройки перезапущены.", Ui.ACCENT);
            toast("Настройки перекрашены!");
        } else if (out.contains("SETTINGS_RESET")) {
            stStatus("Цвета Настроек сброшены на сток.", Ui.MUTED);
            toast("Цвета сброшены");
        } else {
            stStatus("Команда выполнена — проверьте системные Настройки", Ui.TEXT);
        }
    }

    private String stagePackageThemeZip(String pkg, boolean includeTint) throws IOException {
        java.util.LinkedHashMap<String, String> strs =
                ModuleManager.collectOverlayStrings(this, pkg, modOverlayOverrideId, modOverlayOverrideOn);
        for (java.util.Map.Entry<String, ?> en : customStrPrefs(pkg).getAll().entrySet()) {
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

        File dir = getExternalFilesDir(null);
        if (dir == null) {
            dir = new File(Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS), STAGE_DIR);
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

    private String buildPackageDeployCommand(String pkg, String stagedZip, String marker) {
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

    private void showPickTargetPkgDialog() {
        final EditText et = new EditText(this);
        et.setHint("com.android.dialer");
        et.setText(targetOverlayPkg);
        et.setSelectAllOnFocus(true);
        et.setTextColor(Ui.TEXT);
        et.setHintTextColor(Ui.MUTED);
        LinearLayout box = Ui.col(this);
        box.setPadding(Ui.dp(this, 20), Ui.dp(this, 12), Ui.dp(this, 20), Ui.dp(this, 4));
        box.addView(et, new LinearLayout.LayoutParams(-1, -2));
        new AlertDialog.Builder(this)
                .setTitle("Пакет для темы и текста")
                .setView(box)
                .setPositiveButton("Выбрать", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        String pkg = et.getText().toString().trim();
                        if (pkg.isEmpty() || !pkg.contains(".")) {
                            toast("Укажите корректное имя пакета");
                            return;
                        }
                        targetOverlayPkg = pkg;
                        if (stUiState != null) {
                            stUiState.setTargetPkg(pkg);
                            stUiState.setSearchQuery("");
                        }
                        ensureSettingsStringsIndexed();
                        renderCustomStringsList();
                    }
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void ensureSettingsStringsIndexed() {
        final String pkg = targetOverlayPkg;
        if ("com.android.settings".equals(pkg)) {
            if (sSettingsStrCache != null || sSettingsStrIndexing) return;
            sSettingsStrIndexing = true;
        } else {
            if (sPkgStrCaches.containsKey(pkg) || !sPkgStrIndexing.add(pkg)) return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<SettingsStrEntry> list = new ArrayList<>();
                String err = null;
                try {
                    android.content.res.Resources sRes =
                            getPackageManager().getResourcesForApplication(pkg);
                    int probe = 0;
                    String[] probes = "com.android.settings".equals(pkg)
                            ? new String[]{"vivo_origin_device_name_title", "settings_label", "bluetooth"}
                            : new String[]{"app_name", "ok", "cancel", "yes", "no", "settings_label", "status_bar_settings_auto_rotation"};
                    for (String pn : probes) {
                        probe = sRes.getIdentifier(pn, "string", pkg);
                        if (probe != 0) break;
                    }
                    int[] baseIds = (probe != 0)
                            ? new int[]{probe & 0xFFFF0000}
                            : new int[]{0x7f110000, 0x7f120000, 0x7f130000, 0x7f140000, 0x7f100000};
                    for (int baseId : baseIds) {
                        int miss = 0;
                        for (int idx = 0; idx < 0x10000; idx++) {
                            int id = baseId | idx;
                            try {
                                String rn = sRes.getResourceTypeName(id);
                                if (!"string".equals(rn)) {
                                    miss++;
                                    if (miss > 400 && list.isEmpty()) break;
                                    continue;
                                }
                                String name = sRes.getResourceEntryName(id);
                                String val = sRes.getString(id);
                                if (name != null && val != null && !val.isEmpty()) {
                                    list.add(new SettingsStrEntry(name, val));
                                }
                                miss = 0;
                            } catch (android.content.res.Resources.NotFoundException nf) {
                                miss++;
                                if (!list.isEmpty() && miss > 1200) break;
                                if (list.isEmpty() && miss > 2500) break;
                            } catch (Throwable ignored) {
                                miss = 0;
                            }
                        }
                        if (!list.isEmpty()) break;
                    }
                    if (list.isEmpty()) {
                        throw new IllegalStateException("строки в " + pkg + " не найдены");
                    }
                } catch (Throwable t) {
                    err = t.getMessage();
                }
                final String finalErr = err;
                if ("com.android.settings".equals(pkg)) {
                    sSettingsStrIndexing = false;
                    if (finalErr == null && !list.isEmpty()) {
                        sSettingsStrCache = list;
                        sPkgStrCaches.put(pkg, list);
                    }
                } else {
                    sPkgStrIndexing.remove(pkg);
                    if (finalErr == null && !list.isEmpty()) {
                        sPkgStrCaches.put(pkg, list);
                    }
                }
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (!pkg.equals(targetOverlayPkg)) return;
                        if (finalErr != null) {
                            if (stUiState != null) stUiState.setSearchStatus("Ошибка индексации " + pkg + ": " + finalErr);
                            if (customStrStatus != null) {
                                customStrStatus.setText("Ошибка индексации " + pkg + ": " + finalErr);
                                customStrStatus.setTextColor(Ui.ERROR);
                            }
                        } else {
                            renderCustomStringsList();
                        }
                    }
                });
            }
        }, "gct-str-index").start();
    }

    private void renderCustomStringsList() {
        if (stUiState != null) {
            renderCustomStringsCompose();
            return;
        }
        if (customStrListBox == null || customStrStatus == null) return;
        customStrListBox.removeAllViews();
        String qRaw = customStrSearchInput != null ? customStrSearchInput.getText().toString().trim() : "";
        String q = qRaw.toLowerCase(java.util.Locale.ROOT);
        lastStrQuery = qRaw;
        java.util.Map<String, ?> activeAll = customStrPrefs().getAll();
        List<SettingsStrEntry> cache = currentStrCache();

        if (q.isEmpty()) {
            lastStrMatches = new ArrayList<>();
            if (bulkReplaceBtn != null) bulkReplaceBtn.setVisibility(View.GONE);
            customStrStatus.setTextColor(Ui.MUTED);
            if (activeAll.isEmpty()) {
                customStrStatus.setText(cache == null
                        ? "Индексирую строки Настроек…"
                        : "Индекс готов (" + cache.size() + " строк). Введите слово или ключ.");
                customStrListBox.setVisibility(View.GONE);
                return;
            }
            customStrStatus.setText("Активных замен: " + activeAll.size()
                    + (cache != null ? " (поиск по " + cache.size() + " строкам)" : ""));
            customStrListBox.setVisibility(View.VISIBLE);
            for (java.util.Map.Entry<String, ?> en : activeAll.entrySet()) {
                if (!(en.getValue() instanceof String)) continue;
                String key = en.getKey();
                String newVal = (String) en.getValue();
                String stock = findStockByName(cache, key);
                addCustomStringRow(key, stock != null ? stock : "", newVal, true);
            }
            return;
        }

        if (cache == null) {
            lastStrMatches = new ArrayList<>();
            if (bulkReplaceBtn != null) bulkReplaceBtn.setVisibility(View.GONE);
            customStrStatus.setText("Индексирую строки Settings.apk…");
            customStrStatus.setTextColor(Ui.MUTED);
            customStrListBox.setVisibility(View.GONE);
            ensureSettingsStringsIndexed();
            return;
        }

        String[] tokens = q.split("\\s+");
        List<SettingsStrEntry> exact = new ArrayList<>();
        List<SettingsStrEntry> starts = new ArrayList<>();
        List<SettingsStrEntry> phrase = new ArrayList<>();
        List<SettingsStrEntry> rest = new ArrayList<>();
        for (SettingsStrEntry e : cache) {
            Object ovObj = activeAll.get(e.name);
            String ovLower = (ovObj instanceof String)
                    ? ((String) ovObj).toLowerCase(java.util.Locale.ROOT) : "";
            boolean allOk = true;
            for (String tok : tokens) {
                if (tok.isEmpty()) continue;
                if (!e.textLower.contains(tok) && !e.nameLower.contains(tok) && !ovLower.contains(tok)) {
                    allOk = false;
                    break;
                }
            }
            if (!allOk) continue;
            if (e.textLower.equals(q) || e.nameLower.equals(q)) {
                exact.add(e);
            } else if (e.textLower.startsWith(q) || e.nameLower.startsWith(q)) {
                starts.add(e);
            } else if (e.textLower.contains(q) || e.nameLower.contains(q) || ovLower.contains(q)) {
                phrase.add(e);
            } else {
                rest.add(e);
            }
        }
        java.util.Comparator<SettingsStrEntry> byLen = new java.util.Comparator<SettingsStrEntry>() {
            @Override public int compare(SettingsStrEntry a, SettingsStrEntry b) {
                return Integer.compare(a.text.length(), b.text.length());
            }
        };
        java.util.Collections.sort(starts, byLen);
        java.util.Collections.sort(phrase, byLen);
        java.util.Collections.sort(rest, byLen);
        List<SettingsStrEntry> merged = new ArrayList<>(exact.size() + starts.size() + phrase.size() + rest.size());
        merged.addAll(exact);
        merged.addAll(starts);
        merged.addAll(phrase);
        merged.addAll(rest);
        lastStrMatches = merged;

        int total = merged.size();
        if (total == 0) {
            if (bulkReplaceBtn != null) bulkReplaceBtn.setVisibility(View.GONE);
            customStrStatus.setText("Ничего не найдено по «" + q + "»");
            customStrStatus.setTextColor(Ui.MUTED);
            customStrListBox.setVisibility(View.GONE);
            return;
        }
        if (bulkReplaceBtn != null) bulkReplaceBtn.setVisibility(View.VISIBLE);
        int shown = Math.min(total, 35);
        customStrStatus.setText("Найдено: " + total + (total > shown ? " (показаны первые " + shown + ")" : ""));
        customStrStatus.setTextColor(Ui.ACCENT);
        customStrListBox.setVisibility(View.VISIBLE);
        for (int i = 0; i < shown; i++) {
            SettingsStrEntry e = merged.get(i);
            Object ov = activeAll.get(e.name);
            addCustomStringRow(e.name, e.text, (ov instanceof String) ? (String) ov : null, false);
        }
    }

    private static String findStockByName(List<SettingsStrEntry> cache, String key) {
        if (cache == null || key == null) return null;
        for (SettingsStrEntry e : cache) {
            if (key.equals(e.name)) return e.text;
        }
        return null;
    }

    private void renderCustomStringsCompose() {
        if (stUiState == null) return;
        String qRaw = stUiState.getSearchQuery().trim();
        String q = qRaw.toLowerCase(java.util.Locale.ROOT);
        lastStrQuery = qRaw;
        java.util.Map<String, ?> activeAll = customStrPrefs().getAll();
        List<SettingsStrEntry> cache = currentStrCache();
        List<SettingsStringRowItem> outRows = new ArrayList<>();

        if (q.isEmpty()) {
            lastStrMatches = new ArrayList<>();
            stUiState.setShowBulkReplace(false);
            if (activeAll.isEmpty()) {
                stUiState.setSearchStatus(cache == null
                        ? "Индексирую строки " + targetOverlayPkg + "…"
                        : "Индекс готов (" + cache.size() + " строк). Введите слово или ключ.");
                stUiState.setSearchResults(outRows);
                return;
            }
            stUiState.setSearchStatus("Активных замен: " + activeAll.size());
            for (java.util.Map.Entry<String, ?> en : activeAll.entrySet()) {
                if (!(en.getValue() instanceof String)) continue;
                String key = en.getKey();
                String newVal = (String) en.getValue();
                String stock = findStockByName(cache, key);
                outRows.add(new SettingsStringRowItem(key, stock != null ? stock : "", newVal));
            }
            stUiState.setSearchResults(outRows);
            return;
        }

        if (cache == null) {
            lastStrMatches = new ArrayList<>();
            stUiState.setShowBulkReplace(false);
            stUiState.setSearchStatus("Индексирую строки Settings.apk…");
            stUiState.setSearchResults(outRows);
            ensureSettingsStringsIndexed();
            return;
        }

        String[] tokens = q.split("\\s+");
        List<SettingsStrEntry> exact = new ArrayList<>();
        List<SettingsStrEntry> starts = new ArrayList<>();
        List<SettingsStrEntry> phrase = new ArrayList<>();
        List<SettingsStrEntry> rest = new ArrayList<>();
        for (SettingsStrEntry e : cache) {
            Object ovObj = activeAll.get(e.name);
            String ovLower = (ovObj instanceof String)
                    ? ((String) ovObj).toLowerCase(java.util.Locale.ROOT) : "";
            boolean allOk = true;
            for (String tok : tokens) {
                if (tok.isEmpty()) continue;
                if (!e.textLower.contains(tok) && !e.nameLower.contains(tok) && !ovLower.contains(tok)) {
                    allOk = false;
                    break;
                }
            }
            if (!allOk) continue;
            if (e.textLower.equals(q) || e.nameLower.equals(q)) exact.add(e);
            else if (e.textLower.startsWith(q) || e.nameLower.startsWith(q)) starts.add(e);
            else if (e.textLower.contains(q) || e.nameLower.contains(q) || ovLower.contains(q)) phrase.add(e);
            else rest.add(e);
        }
        java.util.Comparator<SettingsStrEntry> byLen = new java.util.Comparator<SettingsStrEntry>() {
            @Override public int compare(SettingsStrEntry a, SettingsStrEntry b) {
                return Integer.compare(a.text.length(), b.text.length());
            }
        };
        java.util.Collections.sort(starts, byLen);
        java.util.Collections.sort(phrase, byLen);
        java.util.Collections.sort(rest, byLen);
        List<SettingsStrEntry> merged = new ArrayList<>(exact.size() + starts.size() + phrase.size() + rest.size());
        merged.addAll(exact);
        merged.addAll(starts);
        merged.addAll(phrase);
        merged.addAll(rest);
        lastStrMatches = merged;

        int total = merged.size();
        if (total == 0) {
            stUiState.setShowBulkReplace(false);
            stUiState.setSearchStatus("Ничего не найдено по «" + q + "»");
            stUiState.setSearchResults(outRows);
            return;
        }
        stUiState.setShowBulkReplace(true);
        int shown = Math.min(total, 30);
        stUiState.setSearchStatus("Найдено: " + total + (total > shown ? " (показаны первые " + shown + ")" : ""));
        for (int i = 0; i < shown; i++) {
            SettingsStrEntry e = merged.get(i);
            Object ov = activeAll.get(e.name);
            outRows.add(new SettingsStringRowItem(e.name, e.text, ov instanceof String ? (String) ov : null));
        }
        stUiState.setSearchResults(outRows);
    }

    private void addCustomStringRow(final String key, final String stockText, final String overrideText, boolean showRemove) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Ui.ripple(this, Ui.INPUT_BG, 8f, 0x22FFFFFF));
        row.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(-1, -2);
        rLp.topMargin = Ui.dp(this, 6);

        LinearLayout textCol = Ui.col(this);
        if (overrideText != null) {
            TextView tvNew = Ui.text(this, overrideText, 13f, Ui.ACCENT);
            tvNew.setMaxLines(2);
            tvNew.setEllipsize(android.text.TextUtils.TruncateAt.END);
            textCol.addView(tvNew);
            if (!stockText.isEmpty()) {
                TextView tvOld = Ui.text(this, "Было: " + stockText, 11f, Ui.MUTED);
                tvOld.setMaxLines(1);
                tvOld.setEllipsize(android.text.TextUtils.TruncateAt.END);
                textCol.addView(tvOld);
            }
        } else {
            TextView tvVal = Ui.text(this, stockText, 13f, Ui.TEXT);
            tvVal.setMaxLines(2);
            tvVal.setEllipsize(android.text.TextUtils.TruncateAt.END);
            textCol.addView(tvVal);
        }
        TextView tvKey = Ui.text(this, key, 10.5f, Ui.MUTED);
        tvKey.setMaxLines(1);
        tvKey.setEllipsize(android.text.TextUtils.TruncateAt.END);
        textCol.addView(tvKey);
        row.addView(textCol, new LinearLayout.LayoutParams(0, -2, 1f));

        if (showRemove || overrideText != null) {
            ImageView delBtn = new ImageView(this);
            delBtn.setImageDrawable(M3Icons.stop(Ui.MUTED, Ui.dp(this, 16)));
            delBtn.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
            delBtn.setBackground(Ui.pillRipple(this, 0, 0x22FFFFFF));
            delBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Ui.tap(v);
                    customStrPrefs().edit().remove(key).apply();
                    renderCustomStringsList();
                    toast("Удалено из списка (нажмите «Применить замены» для сброса в Настройках)");
                }
            });
            row.addView(delBtn);
        }

        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.tap(v);
                showEditSettingsStringDialog(key, stockText, overrideText);
            }
        });
        customStrListBox.addView(row, rLp);
    }

    private void showEditSettingsStringDialog(final String key, final String stockText, final String overrideText) {
        LinearLayout box = Ui.col(this);
        box.setPadding(Ui.dp(this, 20), Ui.dp(this, 12), Ui.dp(this, 20), Ui.dp(this, 4));
        box.addView(Ui.text(this, "Ключ: " + key, 11.5f, Ui.MUTED));
        if (!stockText.isEmpty()) {
            TextView cur = Ui.text(this, "В Settings.apk: " + stockText, 12f, Ui.TEXT);
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(-1, -2);
            cLp.topMargin = Ui.dp(this, 4);
            box.addView(cur, cLp);
        }
        final EditText et = new EditText(this);
        et.setText(overrideText != null ? overrideText : stockText);
        et.setSelectAllOnFocus(true);
        et.setTextSize(14f);
        et.setTextColor(Ui.TEXT);
        et.setHint("Новый текст");
        et.setHintTextColor(Ui.MUTED);
        et.setBackground(Ui.shape(this, Ui.INPUT_BG, 8f, Ui.BORDER, 1f));
        et.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8));
        LinearLayout.LayoutParams eLp = new LinearLayout.LayoutParams(-1, -2);
        eLp.topMargin = Ui.dp(this, 10);
        box.addView(et, eLp);

        new AlertDialog.Builder(this)
                .setTitle("Замена текста Настроек")
                .setView(box)
                .setPositiveButton("Применить", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        String val = et.getText().toString().trim();
                        if (val.isEmpty()) {
                            toast("Пустая строка не поддерживается темой");
                            return;
                        }
                        customStrPrefs().edit().putString(key, val).apply();
                        renderCustomStringsList();
                        runCustomStringsApply();
                    }
                })
                .setNeutralButton("Сохранить", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        String val = et.getText().toString().trim();
                        if (val.isEmpty()) {
                            customStrPrefs().edit().remove(key).apply();
                        } else {
                            customStrPrefs().edit().putString(key, val).apply();
                        }
                        renderCustomStringsList();
                    }
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void runCustomStringsApply() {
        if (busy) {
            toast("Дождитесь текущей команды");
            return;
        }
        String pkg = targetOverlayPkg;
        boolean isSettings = "com.android.settings".equals(pkg);
        String stagedZip;
        try {
            stagedZip = isSettings
                    ? stageUnifiedSettingsThemeZip()
                    : stagePackageThemeZip(pkg, targetOverlayTint);
        } catch (Throwable t) {
            if (customStrStatus != null) {
                customStrStatus.setText("Ошибка упаковки: " + t.getMessage());
                customStrStatus.setTextColor(Ui.ERROR);
            }
            return;
        }
        customStrRun = true;
        if (customStrStatus != null) {
            customStrStatus.setText("Применяю к " + pkg + "…");
            customStrStatus.setTextColor(Ui.PROMPT);
        }
        showStHint();
        String cmd = isSettings
                ? buildSettingsDeployCommand(stagedZip, "android.settings.SETTINGS", "CUSTOM_STR_APPLIED")
                : buildPackageDeployCommand(pkg, stagedZip, "CUSTOM_STR_APPLIED");
        if (!apply(cmd)) {
            customStrRun = false;
            hideStHint();
            if (customStrStatus != null) {
                customStrStatus.setText("Откройте режим игры (или запустите демон) и повторите");
                customStrStatus.setTextColor(Ui.ERROR);
            }
        }
    }

    private void runCustomStringsReset() {
        if (busy) {
            toast("Дождитесь текущей команды");
            return;
        }
        String pkg = targetOverlayPkg;
        boolean isSettings = "com.android.settings".equals(pkg);
        customStrPrefs().edit().clear().apply();
        renderCustomStringsList();
        String stagedZip;
        try {
            stagedZip = isSettings
                    ? stageUnifiedSettingsThemeZip()
                    : stagePackageThemeZip(pkg, false);
        } catch (Throwable t) {
            if (customStrStatus != null) {
                customStrStatus.setText("Ошибка сброса: " + t.getMessage());
                customStrStatus.setTextColor(Ui.ERROR);
            }
            return;
        }
        customStrRun = true;
        if (customStrStatus != null) {
            customStrStatus.setText("Сбрасываю кастомные тексты " + pkg + "…");
            customStrStatus.setTextColor(Ui.PROMPT);
        }
        showStHint();
        String cmd = isSettings
                ? buildSettingsDeployCommand(stagedZip, "android.settings.SETTINGS", "CUSTOM_STR_RESET")
                : buildPackageDeployCommand(pkg, stagedZip, "CUSTOM_STR_RESET");
        if (!apply(cmd)) {
            customStrRun = false;
            hideStHint();
            if (customStrStatus != null) {
                customStrStatus.setText("Откройте режим игры (или запустите демон) и повторите");
                customStrStatus.setTextColor(Ui.ERROR);
            }
        }
    }

    private void customStringsResult(boolean ok, Entry e) {
        customStrRun = false;
        hideStHint();
        String out = (ok && e != null && e.out != null) ? e.out : "";
        if (!ok) {
            if (customStrStatus != null) {
                customStrStatus.setText("Нет ответа от uid 1000");
                customStrStatus.setTextColor(Ui.ERROR);
            }
        } else if (out.contains("DEPLOY_FAIL")) {
            if (customStrStatus != null) {
                customStrStatus.setText("Ошибка копирования темы в /data/bbkcore/theme/");
                customStrStatus.setTextColor(Ui.ERROR);
            }
            toast("Ошибка применения");
        } else if (out.contains("CUSTOM_STR_APPLIED")) {
            if (customStrStatus != null) {
                customStrStatus.setText("Тексты применены! " + targetOverlayPkg + " перезапущен.");
                customStrStatus.setTextColor(Ui.ACCENT);
            }
            toast("Тексты применены!");
        } else if (out.contains("CUSTOM_STR_RESET")) {
            if (customStrStatus != null) {
                customStrStatus.setText("Кастомные тексты сброшены на сток.");
                customStrStatus.setTextColor(Ui.MUTED);
            }
            toast("Тексты сброшены");
        }
    }

    private void showBulkReplaceDialog() {
        final List<SettingsStrEntry> cache = currentStrCache();
        if (cache == null || cache.isEmpty()) {
            toast("Сначала дождитесь индексации строк");
            return;
        }
        LinearLayout box = Ui.col(this);
        box.setPadding(Ui.dp(this, 20), Ui.dp(this, 10), Ui.dp(this, 20), Ui.dp(this, 4));

        box.addView(Ui.text(this, "Найти текст (X):", 11.5f, Ui.MUTED));
        final EditText findEt = new EditText(this);
        findEt.setText(lastStrQuery);
        findEt.setHint("Например: Режим полета");
        findEt.setHintTextColor(Ui.MUTED);
        findEt.setTextSize(13.5f);
        findEt.setTextColor(Ui.TEXT);
        findEt.setSingleLine(true);
        findEt.setBackground(Ui.shape(this, Ui.INPUT_BG, 8f, Ui.BORDER, 1f));
        findEt.setPadding(Ui.dp(this, 10), Ui.dp(this, 7), Ui.dp(this, 10), Ui.dp(this, 7));
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(-1, -2);
        fLp.topMargin = Ui.dp(this, 4);
        box.addView(findEt, fLp);

        TextView repLbl = Ui.text(this, "Заменить на (Y):", 11.5f, Ui.MUTED);
        LinearLayout.LayoutParams rlLp = new LinearLayout.LayoutParams(-1, -2);
        rlLp.topMargin = Ui.dp(this, 10);
        box.addView(repLbl, rlLp);
        final EditText repEt = new EditText(this);
        repEt.setHint("Новый текст");
        repEt.setHintTextColor(Ui.MUTED);
        repEt.setTextSize(13.5f);
        repEt.setTextColor(Ui.TEXT);
        repEt.setBackground(Ui.shape(this, Ui.INPUT_BG, 8f, Ui.BORDER, 1f));
        repEt.setPadding(Ui.dp(this, 10), Ui.dp(this, 7), Ui.dp(this, 10), Ui.dp(this, 7));
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(-1, -2);
        rLp.topMargin = Ui.dp(this, 4);
        box.addView(repEt, rLp);

        final MaterialSwitch exactSw = addThemeSwitchRow(box, "Только точные совпадения",
                "Меняет только строки, которые целиком равны X", false, null);
        final MaterialSwitch inlineSw = addThemeSwitchRow(box, "Заменять фразу внутри строки",
                "Выкл. — перепишет всю найденную строку целиком на Y", true, null);

        final TextView previewTv = Ui.text(this, "", 11.5f, Ui.ACCENT);
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(-1, -2);
        pLp.topMargin = Ui.dp(this, 10);
        box.addView(previewTv, pLp);

        final Runnable updatePreview = new Runnable() {
            @Override public void run() {
                String x = findEt.getText().toString().trim();
                String y = repEt.getText().toString().trim();
                if (x.isEmpty()) {
                    previewTv.setText("Введите X для поиска");
                    previewTv.setTextColor(Ui.MUTED);
                    return;
                }
                List<java.util.AbstractMap.SimpleEntry<String, String>> plan =
                        computeBulkReplace(cache, x, y, exactSw.isChecked(), inlineSw.isChecked());
                if (plan.isEmpty()) {
                    previewTv.setText("Совпадений не найдено");
                    previewTv.setTextColor(Ui.MUTED);
                } else {
                    String sampleKey = plan.get(0).getKey();
                    String sampleNew = plan.get(0).getValue();
                    String sampleOld = findStockByName(cache, sampleKey);
                    String msg = "Будет затронуто ключей: " + plan.size();
                    if (!y.isEmpty() && sampleOld != null) {
                        msg += "\nПример (" + sampleKey + "):\n" + sampleOld + " -> " + sampleNew;
                    }
                    previewTv.setText(msg);
                    previewTv.setTextColor(Ui.ACCENT);
                }
            }
        };
        TextWatcher tw = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { updatePreview.run(); }
        };
        findEt.addTextChangedListener(tw);
        repEt.addTextChangedListener(tw);
        android.widget.CompoundButton.OnCheckedChangeListener cl = new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
                Ui.tap(b);
                updatePreview.run();
            }
        };
        exactSw.setOnCheckedChangeListener(cl);
        inlineSw.setOnCheckedChangeListener(cl);
        updatePreview.run();

        new AlertDialog.Builder(this)
                .setTitle("Найти все X и заменить")
                .setView(box)
                .setPositiveButton("Применить", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        applyBulkReplacePlan(cache, findEt.getText().toString().trim(),
                                repEt.getText().toString().trim(), exactSw.isChecked(),
                                inlineSw.isChecked(), true);
                    }
                })
                .setNeutralButton("В список", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        applyBulkReplacePlan(cache, findEt.getText().toString().trim(),
                                repEt.getText().toString().trim(), exactSw.isChecked(),
                                inlineSw.isChecked(), false);
                    }
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private List<java.util.AbstractMap.SimpleEntry<String, String>> computeBulkReplace(
            List<SettingsStrEntry> cache, String x, String y, boolean exactOnly, boolean inlineReplace) {
        List<java.util.AbstractMap.SimpleEntry<String, String>> out = new ArrayList<>();
        if (x.isEmpty()) return out;
        String xLower = x.toLowerCase(java.util.Locale.ROOT);
        Pattern pat = Pattern.compile(Pattern.quote(x), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        String repQuoted = Matcher.quoteReplacement(y);
        java.util.Map<String, ?> active = customStrPrefs().getAll();
        for (SettingsStrEntry e : cache) {
            Object ov = active.get(e.name);
            String cur = (ov instanceof String) ? (String) ov : e.text;
            String curLower = cur.toLowerCase(java.util.Locale.ROOT);
            boolean hit = exactOnly ? curLower.equals(xLower) : curLower.contains(xLower);
            if (!hit) continue;
            String nextVal = inlineReplace ? pat.matcher(cur).replaceAll(repQuoted).trim() : y;
            if (!nextVal.isEmpty()) {
                out.add(new java.util.AbstractMap.SimpleEntry<>(e.name, nextVal));
            }
        }
        return out;
    }

    private void applyBulkReplacePlan(List<SettingsStrEntry> cache, String x, String y,
                                      boolean exactOnly, boolean inlineReplace, boolean deployNow) {
        if (x.isEmpty() || y.isEmpty()) {
            toast("Заполните оба поля: X и Y");
            return;
        }
        List<java.util.AbstractMap.SimpleEntry<String, String>> plan =
                computeBulkReplace(cache, x, y, exactOnly, inlineReplace);
        if (plan.isEmpty()) {
            toast("Ничего не найдено для замены");
            return;
        }
        SharedPreferences.Editor ed = customStrPrefs().edit();
        for (java.util.AbstractMap.SimpleEntry<String, String> item : plan) {
            ed.putString(item.getKey(), item.getValue());
        }
        ed.apply();
        renderCustomStringsList();
        toast("Подготовлено замен: " + plan.size());
        if (deployNow) runCustomStringsApply();
    }

    private void exportSettingsPreset() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/json");
        intent.putExtra(Intent.EXTRA_TITLE, "gctune_settings_preset.json");
        try {
            startActivityForResult(intent, REQ_EXPORT_SETTINGS_PRESET);
        } catch (Throwable t) {
            toast("Проводник недоступен");
        }
    }

    private void importSettingsPreset() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/json", "text/*", "*/*"});
        try {
            startActivityForResult(Intent.createChooser(intent, "Файл пресета (.json)"), REQ_IMPORT_SETTINGS_PRESET);
        } catch (Throwable t) {
            toast("Проводник недоступен");
        }
    }

    private void writeSettingsPresetToUri(Uri uri) {
        try {
            saveAboutStringsPrefs();
            org.json.JSONObject root = new org.json.JSONObject();
            root.put("format", "gctune_settings_preset_v1");
            root.put("st_theme_active", prefs.getBoolean("st_theme_active", false));
            root.put("st_color", String.format(java.util.Locale.US, "#%06X", stColor & 0xFFFFFF));
            root.put("st_monet", stMonet);
            root.put("st_tint_bg", stTintBg);
            root.put("st_tint_text", stTintText);
            root.put("about_str_device", prefs.getString("about_str_device", ""));
            root.put("about_str_chip", prefs.getString("about_str_chip", ""));
            root.put("about_str_display", prefs.getString("about_str_display", ""));
            org.json.JSONObject customJson = new org.json.JSONObject();
            for (java.util.Map.Entry<String, ?> en : customStrPrefs().getAll().entrySet()) {
                if (en.getValue() instanceof String) {
                    customJson.put(en.getKey(), en.getValue());
                }
            }
            root.put("custom_strings", customJson);
            byte[] data = root.toString(2).getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = cr.openOutputStream(uri)) {
                if (os == null) throw new IOException("не удалось открыть файл для записи");
                os.write(data);
            }
            String msg = "Экспортировано: цвет " + String.format("#%06X", stColor & 0xFFFFFF)
                    + ", замен: " + customJson.length();
            if (presetStatus != null) {
                presetStatus.setText(msg);
                presetStatus.setTextColor(Ui.ACCENT);
            }
            if (stUiState != null) stUiState.setPresetStatus(msg);
            toast("Пресет сохранён!");
        } catch (Throwable t) {
            if (presetStatus != null) {
                presetStatus.setText("Ошибка экспорта: " + t.getMessage());
                presetStatus.setTextColor(Ui.ERROR);
            }
            toast("Ошибка экспорта: " + t.getMessage());
        }
    }

    private void readSettingsPresetFromUri(Uri uri) {
        try {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            try (InputStream is = cr.openInputStream(uri)) {
                if (is == null) throw new IOException("не удалось прочитать файл");
                byte[] buf = new byte[4096];
                int n;
                while ((n = is.read(buf)) > 0) baos.write(buf, 0, n);
            }
            org.json.JSONObject root = new org.json.JSONObject(new String(baos.toByteArray(), StandardCharsets.UTF_8));
            boolean themeActive = root.optBoolean("st_theme_active", true);
            boolean monet = root.optBoolean("st_monet", stMonet);
            boolean tintBg = root.optBoolean("st_tint_bg", stTintBg);
            boolean tintText = root.optBoolean("st_tint_text", stTintText);
            int color = stColor;
            Object rawCol = root.opt("st_color");
            if (rawCol instanceof Number) {
                color = ((Number) rawCol).intValue() | 0xFF000000;
            } else if (rawCol instanceof String) {
                color = parseColor(((String) rawCol).trim());
            }
            String sDev = root.optString("about_str_device", "");
            String sChip = root.optString("about_str_chip", "");
            String sDisp = root.optString("about_str_display", "");

            stMonet = monet;
            stTintBg = tintBg;
            stTintText = tintText;
            prefs.edit()
                    .putBoolean("st_theme_active", themeActive)
                    .putBoolean("st_monet", monet)
                    .putBoolean("st_tint_bg", tintBg)
                    .putBoolean("st_tint_text", tintText)
                    .putInt("st_color", color)
                    .putString("about_str_device", sDev)
                    .putString("about_str_chip", sChip)
                    .putString("about_str_display", sDisp)
                    .apply();

            int loadedStrings = 0;
            org.json.JSONObject customJson = root.optJSONObject("custom_strings");
            if (customJson != null) {
                SharedPreferences.Editor ed = customStrPrefs().edit().clear();
                java.util.Iterator<String> it = customJson.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    String v = customJson.optString(k, "").trim();
                    if (!k.isEmpty() && !v.isEmpty()) {
                        ed.putString(k, v);
                        loadedStrings++;
                    }
                }
                ed.apply();
            }

            if (stMonetSwField != null) stMonetSwField.setChecked(monet);
            if (stManualBox != null) stManualBox.setVisibility(monet ? View.GONE : View.VISIBLE);
            if (stTintBgSwField != null) stTintBgSwField.setChecked(tintBg);
            if (stTintTextSwField != null) stTintTextSwField.setChecked(tintText);
            setSettingsThemeColor(color);
            if (aboutStrDevInput != null) aboutStrDevInput.setText(sDev);
            if (aboutStrChipInput != null) aboutStrChipInput.setText(sChip);
            if (aboutStrDispInput != null) aboutStrDispInput.setText(sDisp);
            renderCustomStringsList();

            String msg = "Загружен пресет: цвет " + String.format("#%06X", color & 0xFFFFFF)
                    + ", замен текста: " + loadedStrings;
            if (presetStatus != null) {
                presetStatus.setText(msg);
                presetStatus.setTextColor(Ui.ACCENT);
            }
            if (stUiState != null) stUiState.setPresetStatus(msg);
            new AlertDialog.Builder(this)
                    .setTitle("Пресет загружен")
                    .setMessage(msg + "\n\nПрименить сейчас к Настройкам?")
                    .setPositiveButton("Применить", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int which) {
                            if (prefs.getBoolean("st_theme_active", false)) {
                                runSettingsThemeApply();
                            } else {
                                runCustomStringsApply();
                            }
                        }
                    })
                    .setNegativeButton("Позже", null)
                    .show();
        } catch (Throwable t) {
            if (presetStatus != null) {
                presetStatus.setText("Ошибка импорта: " + t.getMessage());
                presetStatus.setTextColor(Ui.ERROR);
            }
            toast("Ошибка импорта: " + t.getMessage());
        }
    }

    private void pickFontFile() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "application/octet-stream", "font/ttf", "application/x-font-ttf", "*/*"});
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(Intent.createChooser(intent, "Файл шрифта (.ttf)"), REQ_PICK_FONT);
        } catch (Throwable t) {
            toast("Проводник недоступен");
        }
    }

    private void fontStatus(String msg, int color) {
        if (fontUiState != null) {
            fontUiState.setStatusText(msg);
            fontUiState.setStatusError(color == Ui.ERROR);
        }
        if (fontThemeStatusText != null) {
            fontThemeStatusText.setText(msg);
            fontThemeStatusText.setTextColor(color);
        }
    }

    private void showFontHint() {
        if (fontUiState != null) fontUiState.setShowHint(true);
        if (fontThemeHint != null) {
            fontThemeHint.setVisibility(View.VISIBLE);
            if (fontHintPulse == null) {
                fontHintPulse = ObjectAnimator.ofFloat(fontThemeHint, View.ALPHA, 1f, 0.35f);
                fontHintPulse.setDuration(700L);
                fontHintPulse.setRepeatCount(ValueAnimator.INFINITE);
                fontHintPulse.setRepeatMode(ValueAnimator.REVERSE);
            }
            fontHintPulse.start();
        }
    }

    private void hideFontHint() {
        if (fontUiState != null) fontUiState.setShowHint(false);
        if (fontHintPulse != null) fontHintPulse.cancel();
        if (fontThemeHint != null) {
            fontThemeHint.setAlpha(1f);
            fontThemeHint.setVisibility(View.GONE);
        }
    }

    private void runFontInstall() {
        if (busy) {
            toast("Дождитесь текущей команды");
            return;
        }
        if (fontStaging) {
            toast("Файл ещё готовится — подождите");
            return;
        }
        if (fontStagedPath == null || fontStagedPath.isEmpty()) {
            toast("Сначала выберите .ttf");
            return;
        }
        fontThemeRun = true;
        fontStatus("Команда отправлена — откройте режим игры…", Ui.ACCENT);
        showFontHint();
        String cmd = fontCommand();
        if (!apply(cmd)) {
            fontThemeRun = false;
            hideFontHint();
            fontStatus("GC Tune не в списке игр — добавьте приложение и повторите", Ui.ERROR);
        }
    }

    private String fontCommand() {
        return FontInstaller.command(fontStagedPath, fontStagedMd5);
    }

    /** Turns the uid 1000 output of the font command into a human status line. */
    private void fontResult(boolean ok, Entry e) {
        fontThemeRun = false;
        hideFontHint();
        String out = (ok && e != null && e.out != null) ? e.out : "";
        if (!ok) {
            fontStatus("Нет ответа от uid 1000 — откройте режим игры и повторите", Ui.ERROR);
        } else if (out.contains("SRC_UNREADABLE")) {
            fontStatus("uid 1000 не может прочитать файл-источник", Ui.ERROR);
        } else if (out.contains("SRC_STALE")) {
            fontStatus("Источник не совпадает с выбранным файлом — повторите выбор", Ui.ERROR);
        } else if (out.contains("NO_FONT_FOUND")) {
            fontStatus("В /data/vfonts/ нет доступных TTF-файлов. Скачайте шрифт в iTheme и повторите.", Ui.ERROR);
        } else if (out.contains("FAIL:MISSING_TTF:") && !out.contains("OK:")) {
            fontStatus("TTF-файл исчез во время установки. Повторите поиск. Подробности во вкладке Shell.", Ui.ERROR);
        } else if (out.contains("NO_PKG")) {
            fontStatus("Пакет iTheme определить не удалось — подробности в консоли", Ui.ERROR);
        } else if (!out.contains("OK:")) {
            fontStatus("Запись не удалась — вывод в консоли (вкладка Shell)", Ui.ERROR);
        } else {
            int okCount = countOccurrences(out, "OK:");
            int failCount = countOccurrences(out, "FAIL:");
            String msg = "Заменено файлов: " + okCount
                    + (failCount > 0 ? ", ошибок: " + failCount : "");
            if (out.contains("APP_FAILED")) {
                fontStatus(msg + " — iTheme не открылся, вывод в консоли", Ui.ERROR);
            } else if (out.contains("APP_OPENED")) {
                fontStatus(msg + ", iTheme открыт — примените шрифт и перезагрузитесь — применяйте тему", Ui.ACCENT);
            } else {
                fontStatus(msg + " — подробности в консоли", Ui.TEXT);
            }
        }
    }

    /** Mirrors stageThemeFile: direct path if readable, else copy to a known location. */
    private void stageFontFile(final Uri src) {
        if (src == null) return;
        if (fontStaging) {
            toast("Файл ещё готовится");
            return;
        }
        fontStaging = true;
        fontStagedPath = null;
        fontStagedMd5 = null;
        fontStatus("Читаю файл…", Ui.MUTED);
        final String picked = queryDisplayName(src);
        if (fontThemeFileText != null) fontThemeFileText.setText("подготовка…");
        if (fontUiState != null) fontUiState.setFileName("подготовка…");

        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    String path = null;
                    String md5 = null;

                    String real = resolveRealPath(src);
                    if (real != null && real.startsWith("/")
                            && (real.startsWith("/storage/") || real.startsWith("/sdcard/"))
                            && !real.contains("/Android/") && new File(real).isFile()) {
                        try {
                            md5 = md5File(new File(real));
                            path = real;
                        } catch (Throwable t) {
                            path = null;
                        }
                    }

                    if (path == null) {
                        String staged = null;
                        Throwable firstErr = null;
                        if (Build.VERSION.SDK_INT >= 29) {
                            try {
                                staged = copyFontToDownloads(src);
                            } catch (Throwable t) {
                                firstErr = t;
                            }
                        }
                        if (staged == null) {
                            try {
                                staged = copyFontToAppFiles(src);
                            } catch (Throwable t) {
                                if (firstErr == null) firstErr = t;
                            }
                        }
                        if (staged == null) {
                            throw firstErr != null ? firstErr : new Exception("копирование не удалось");
                        }
                        md5 = md5File(new File(staged));
                        path = staged;
                    }

                    // Validate TrueType font 1:1 from the fork
                    File f = new File(path);
                    FontInstaller.validate(f);

                    final String fp = path;
                    final String fm = md5;
                    final long size = f.length();
                    final String sizeTxt = humanSize(size);

                    h.post(new Runnable() {
                        @Override public void run() {
                            fontStaging = false;
                            fontStagedPath = fp;
                            fontStagedMd5 = fm;
                            fontStagedBytes = size;
                            if (fontThemeFileText != null) fontThemeFileText.setText(picked + " · " + sizeTxt + "\n" + fp);
                            if (fontUiState != null) fontUiState.setFileName(picked + " · " + sizeTxt);
                            fontStatus("Файл готов, md5 " + fm + " — можно устанавливать", Ui.TEXT);
                        }
                    });
                } catch (final Throwable t) {
                    h.post(new Runnable() {
                        @Override public void run() {
                            fontStaging = false;
                            fontStagedPath = null;
                            fontStagedMd5 = null;
                            if (fontThemeFileText != null) fontThemeFileText.setText("файл не выбран");
                            if (fontUiState != null) fontUiState.setFileName("");
                            fontStatus("Ошибка подготовки: " + t.getMessage(), Ui.ERROR);
                        }
                    });
                }
            }
        }).start();
    }

    /** Copy into Download/gctune/font.ttf — the location uid 1000 can read. */
    private String copyFontToDownloads(Uri src) throws Exception {
        String rel = Environment.DIRECTORY_DOWNLOADS + "/" + FONT_STAGE_DIR;

        // a previous font.ttf would make MediaStore rename the row ("font (1).ttf")
        Cursor old = cr.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                new String[]{MediaStore.MediaColumns._ID},
                MediaStore.MediaColumns.DISPLAY_NAME + "=? AND "
                        + MediaStore.MediaColumns.RELATIVE_PATH + "=?",
                new String[]{FONT_STAGE_NAME, rel + "/"}, null);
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
        cv.put(MediaStore.MediaColumns.DISPLAY_NAME, FONT_STAGE_NAME);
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
            path = new File(dl, FONT_STAGE_DIR + "/" + FONT_STAGE_NAME).getAbsolutePath();
        }
        return path;
    }

    private String copyFontToAppFiles(Uri src) throws Exception {
        File dir = getExternalFilesDir(null);
        if (dir == null) dir = getFilesDir();
        File dst = new File(dir, FONT_STAGE_NAME);
        try (InputStream in = cr.openInputStream(src);
             OutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
        return dst.getAbsolutePath();
    }

    // ----------------------------------------------------------------- misc
    private static final String ADB_EXAMPLES =
            "# команда через канал uid1000\n"
            + "adb shell content call --uri content://com.poc.gctune.bridge --method exec --arg \"id\" --extra wait:i:8\n\n"
            + "# результат: ack|STATUS|rc|base64\n"
            + "adb shell settings get secure gc_tune_adb_out\n\n"
            + "# или скрипт из репозитория\n"
            + ".\\gctune-adb.ps1 \"id\"";

    /** Whitelist + appops + standby for ANY package, applied via uid1000. */
    private String hardenCommand(String pkg) {
        return "cmd deviceidle whitelist +" + pkg + " >/dev/null 2>&1;"
                + "dumpsys deviceidle whitelist +" + pkg + " >/dev/null 2>&1;"
                + "cmd appops set " + pkg + " RUN_IN_BACKGROUND allow >/dev/null 2>&1;"
                + "cmd appops set " + pkg + " RUN_ANY_IN_BACKGROUND allow >/dev/null 2>&1;"
                + "cmd appops set " + pkg + " START_FOREGROUND allow >/dev/null 2>&1;"
                + "cmd appops set " + pkg + " WAKE_LOCK allow >/dev/null 2>&1;"
                + "cmd appops set " + pkg + " BOOT_COMPLETED allow >/dev/null 2>&1;"
                + "am set-inactive " + pkg + " false >/dev/null 2>&1;"
                + "[ -f /data/bbkcore/forbidBgStartAppsName.txt ] && sed -i '/" + pkg + "/d' /data/bbkcore/forbidBgStartAppsName.txt 2>/dev/null;"
                + "settings put system vivo_game_keep_alive 1 >/dev/null 2>&1;"
                + "echo DOZE=$(cmd deviceidle whitelist =" + pkg + " 2>/dev/null);"
                + "echo BGOP=$(appops get " + pkg + " RUN_ANY_IN_BACKGROUND 2>/dev/null)";
    }

    /** Remove package from whitelist and reset background restrictions. */
    private String unhardenCommand(String pkg) {
        return "cmd deviceidle whitelist -" + pkg + " >/dev/null 2>&1;"
                + "dumpsys deviceidle whitelist -" + pkg + " >/dev/null 2>&1;"
                + "cmd appops set " + pkg + " RUN_IN_BACKGROUND default >/dev/null 2>&1;"
                + "cmd appops set " + pkg + " RUN_ANY_IN_BACKGROUND default >/dev/null 2>&1;"
                + "echo DOZE=$(cmd deviceidle whitelist =" + pkg + " 2>/dev/null)";
    }

    /**
     * Soft-but-deep freeze of any package via uid1000: kill its background,
     * cut background launch, then suspend it (disable-user as a fallback).
     * Read-back: SUSP=1 suspended, DIS=1 disabled.
     */
    private String freezeCommand(String pkg) {
        return "cmd deviceidle whitelist -" + pkg + " >/dev/null 2>&1;"
                + "am kill " + pkg + ";"
                + "am set-inactive " + pkg + " true;"
                + "cmd appops set " + pkg + " RUN_ANY_IN_BACKGROUND ignore >/dev/null 2>&1;"
                + "cmd appops set " + pkg + " RUN_IN_BACKGROUND ignore >/dev/null 2>&1;"
                + "pm suspend " + pkg + " >/dev/null 2>&1 || "
                + "pm disable-user --user 0 " + pkg + " >/dev/null 2>&1;"
                + "echo SUSP=$(dumpsys package " + pkg + " | grep -c suspended=true);"
                + "echo DIS=$(pm list packages -d | grep -cx package:" + pkg + ")";
    }

    /** Reverses freezeCommand: unsuspend/enable + allow background again. */
    private String unfreezeCommand(String pkg) {
        return "pm unsuspend " + pkg + " >/dev/null 2>&1;"
                + "pm enable " + pkg + " >/dev/null 2>&1;"
                + "cmd deviceidle whitelist +" + pkg + " >/dev/null 2>&1;"
                + "cmd appops set " + pkg + " RUN_ANY_IN_BACKGROUND allow >/dev/null 2>&1;"
                + "cmd appops set " + pkg + " RUN_IN_BACKGROUND allow >/dev/null 2>&1;"
                + "am set-inactive " + pkg + " false >/dev/null 2>&1;"
                + "echo SUSP=$(dumpsys package " + pkg + " | grep -c suspended=true);"
                + "echo DIS=$(pm list packages -d | grep -cx package:" + pkg + ")";
    }

    private View buildMiscPage() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Ui.BG);

        LinearLayout root = Ui.col(this);
        root.setPadding(Ui.dp(this, 18), Ui.dp(this, 22), Ui.dp(this, 18), Ui.dp(this, 30));
        scroll.addView(root, new FrameLayout.LayoutParams(-1, -2));

        root.addView(pageTitle(Ui.label(this, "Прочее", 26f, Ui.TEXT),
                "Живучесть фона и ADB-мост"));

        // ---- unkillable background: pick any installed app, toggle protection & freeze
        LinearLayout keepCard = Ui.col(this);
        keepCard.setBackground(Ui.shape(this, Ui.SURFACE, 24f, Ui.BORDER_SOFT, 1.2f));
        keepCard.setPadding(Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16));
        keepCard.addView(Ui.section(this, "Защита приложений от выгрузки"));

        TextView desc = Ui.text(this,
                "Добавление в белый список батареи Doze (cmd deviceidle whitelist) + разрешение фоновой работы без ограничений.",
                11.5f, Ui.MUTED);
        LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(-1, -2);
        descLp.topMargin = Ui.dp(this, 4);
        keepCard.addView(desc, descLp);

        // Current target row with toggle
        LinearLayout targetBox = Ui.row(this);
        targetBox.setGravity(Gravity.CENTER_VERTICAL);
        targetBox.setBackground(Ui.shape(this, Ui.INPUT_BG, 18f, Ui.BORDER, 1f));
        targetBox.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));

        LinearLayout targetCol = Ui.col(this);
        miscHardenTarget = Ui.text(this, "Цель: GC Tune", 14f, Ui.TEXT);
        targetCol.addView(miscHardenTarget);
        TextView targetSub = Ui.text(this, "Нажмите «Выбрать из списка» для смены", 11f, Ui.MUTED);
        LinearLayout.LayoutParams tsLp = new LinearLayout.LayoutParams(-1, -2);
        tsLp.topMargin = Ui.dp(this, 2);
        targetCol.addView(targetSub, tsLp);
        targetBox.addView(targetCol, new LinearLayout.LayoutParams(0, -2, 1f));

        targetSw = new MaterialSwitch(this);
        boolean isProtected = prefs.getBoolean("pkg_protected_" + hardenPkg(), PKG.equals(hardenPkg()));
        targetSw.setChecked(isProtected);
        tintSwitch(targetSw);
        targetSw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                Ui.tap(b);
                String p = hardenPkg();
                prefs.edit().putBoolean("pkg_protected_" + p, on).apply();
                if (on) runHarden(); else runUnharden();
            }
        });
        targetBox.addView(targetSw);

        LinearLayout.LayoutParams tbLp = new LinearLayout.LayoutParams(-1, -2);
        tbLp.topMargin = Ui.dp(this, 12);
        keepCard.addView(targetBox, tbLp);

        LinearLayout btnRow = Ui.row(this);
        View pickBtn = pillButton(M3Icons.folder(Ui.ACCENT, Ui.dp(this, 18)),
                "Список приложений",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { pickHardenApp(); }
                });
        btnRow.addView(pickBtn, new LinearLayout.LayoutParams(0, -2, 1f));
        View frzBtn = pillButton(M3Icons.stop(Ui.ACCENT, Ui.dp(this, 18)),
                "Заморозить",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { freezeRun(); }
                });
        LinearLayout.LayoutParams frzLp = new LinearLayout.LayoutParams(0, -2, 1f);
        frzLp.leftMargin = Ui.dp(this, 10);
        btnRow.addView(frzBtn, frzLp);
        LinearLayout.LayoutParams btnRowLp = new LinearLayout.LayoutParams(-1, -2);
        btnRowLp.topMargin = Ui.dp(this, 12);
        keepCard.addView(btnRow, btnRowLp);

        miscHardenStatus = Ui.text(this, "", 11.5f, Ui.MUTED);
        LinearLayout.LayoutParams hardenStLp = new LinearLayout.LayoutParams(-1, -2);
        hardenStLp.topMargin = Ui.dp(this, 8);
        keepCard.addView(miscHardenStatus, hardenStLp);

        LinearLayout keepRow = Ui.row(this);
        keepRow.addView(Ui.label(this, "Своя служба в фоне", 14f, Ui.TEXT),
                new LinearLayout.LayoutParams(0, -2, 1f));

        keepSwitch = new MaterialSwitch(this);
        keepSwitch.setChecked(prefs.getBoolean("keep_alive", false));
        tintSwitch(keepSwitch);
        keepSwitch.setOnCheckedChangeListener(
                new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                        Ui.tap(b);
                        setKeepAlive(on);
                    }
                });
        keepRow.addView(keepSwitch);
        LinearLayout.LayoutParams keepRowLp = new LinearLayout.LayoutParams(-1, -2);
        keepRowLp.topMargin = Ui.dp(this, 14);
        keepCard.addView(keepRow, keepRowLp);

        miscKeepStatus = Ui.text(this, "", 11.5f, Ui.MUTED);
        LinearLayout.LayoutParams keepStLp = new LinearLayout.LayoutParams(-1, -2);
        keepStLp.topMargin = Ui.dp(this, 6);
        keepCard.addView(miscKeepStatus, keepStLp);

        LinearLayout.LayoutParams keepCardLp = new LinearLayout.LayoutParams(-1, -2);
        keepCardLp.bottomMargin = Ui.dp(this, 14);
        root.addView(keepCard, keepCardLp);

        // ---- adb bridge card
        LinearLayout bridgeCard = Ui.col(this);
        bridgeCard.setBackground(Ui.shape(this, Ui.SURFACE, 24f, Ui.BORDER_SOFT, 1.2f));
        bridgeCard.setPadding(Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16));
        bridgeCard.addView(Ui.section(this, "ADB-мост"));

        LinearLayout bridgeRow = Ui.row(this);
        LinearLayout bridgeLbl = Ui.col(this);
        bridgeLbl.addView(Ui.label(this, "Команды по ADB", 14f, Ui.TEXT));
        TextView bridgeSub = Ui.text(this, "Только adb shell и root", 11.5f, Ui.MUTED);
        LinearLayout.LayoutParams bridgeSubLp = new LinearLayout.LayoutParams(-1, -2);
        bridgeSubLp.topMargin = Ui.dp(this, 3);
        bridgeLbl.addView(bridgeSub, bridgeSubLp);
        bridgeRow.addView(bridgeLbl, new LinearLayout.LayoutParams(0, -2, 1f));

        bridgeSwitch = new MaterialSwitch(this);
        bridgeSwitch.setChecked(prefs.getBoolean("adb_bridge", true));
        tintSwitch(bridgeSwitch);
        bridgeSwitch.setOnCheckedChangeListener(
                new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                        Ui.tap(b);
                        prefs.edit().putBoolean("adb_bridge", on).apply();
                        updateMiscStatus();
                    }
                });
        bridgeRow.addView(bridgeSwitch);
        LinearLayout.LayoutParams bridgeRowLp = new LinearLayout.LayoutParams(-1, -2);
        bridgeRowLp.topMargin = Ui.dp(this, 10);
        bridgeCard.addView(bridgeRow, bridgeRowLp);

        miscBridgeStatus = Ui.text(this, "", 11.5f, Ui.MUTED);
        LinearLayout.LayoutParams bridgeStLp = new LinearLayout.LayoutParams(-1, -2);
        bridgeStLp.topMargin = Ui.dp(this, 8);
        bridgeCard.addView(miscBridgeStatus, bridgeStLp);

        // command examples (monospace, selectable)
        LinearLayout exCard = Ui.col(this);
        exCard.setBackground(Ui.shape(this, Ui.INPUT_BG, 10f, Ui.BORDER, 1f));
        exCard.setPadding(Ui.dp(this, 10), Ui.dp(this, 9), Ui.dp(this, 10), Ui.dp(this, 9));
        TextView ex = Ui.text(this, ADB_EXAMPLES, 10.5f, Ui.PROMPT);
        ex.setTypeface(Typeface.MONOSPACE);
        ex.setTextIsSelectable(true);
        exCard.addView(ex);
        LinearLayout.LayoutParams exLp = new LinearLayout.LayoutParams(-1, -2);
        exLp.topMargin = Ui.dp(this, 10);
        bridgeCard.addView(exCard, exLp);

        View copyEx = pillButton(M3Icons.clipboard(Ui.ACCENT, Ui.dp(this, 18)),
                "Копировать команды",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        try {
                            android.content.ClipboardManager cl =
                                    (android.content.ClipboardManager)
                                            getSystemService(CLIPBOARD_SERVICE);
                            cl.setPrimaryClip(android.content.ClipData.newPlainText(
                                    "GC Tune ADB", ADB_EXAMPLES));
                            toast("Команды скопированы");
                        } catch (Throwable t) {
                            toast("Не удалось скопировать");
                        }
                    }
                });
        LinearLayout.LayoutParams copyExLp = new LinearLayout.LayoutParams(-1, -2);
        copyExLp.topMargin = Ui.dp(this, 10);
        bridgeCard.addView(copyEx, copyExLp);

        TextView bridgeWarn = Ui.text(this, "Включайте только на время работы.", 11f, Ui.MUTED);
        LinearLayout.LayoutParams warnLp = new LinearLayout.LayoutParams(-1, -2);
        warnLp.topMargin = Ui.dp(this, 10);
        bridgeCard.addView(bridgeWarn, warnLp);

        root.addView(bridgeCard, new LinearLayout.LayoutParams(-1, -2));

        // ---- optional extended Accessibility bridge
        LinearLayout accessCard = Ui.col(this);
        accessCard.setBackground(Ui.shape(this, Ui.SURFACE, 24f, Ui.BORDER_SOFT, 1.2f));
        accessCard.setPadding(Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16));
        accessCard.addView(Ui.section(this, "Расширенный доступ"));

        LinearLayout a11yRow = Ui.row(this);
        a11yRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout a11yLbl = Ui.col(this);
        a11yLbl.addView(Ui.label(this, "Чтение экрана и жесты (a11y мост)", 13.5f, Ui.TEXT));
        a11yLbl.addView(Ui.text(this, "Когда выкл. — служба работает только на автозапуск без событий", 11.5f, Ui.MUTED));
        a11yRow.addView(a11yLbl, new LinearLayout.LayoutParams(0, -2, 1f));
        a11yFullSwitch = new MaterialSwitch(this);
        a11yFullSwitch.setChecked(prefs.getBoolean("a11y_full", false));
        tintSwitch(a11yFullSwitch);
        a11yFullSwitch.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                Ui.tap(b);
                prefs.edit().putBoolean("a11y_full", on).apply();
                if (on && !AutoStartAccessibilityService.isEnabled(Main.this)) {
                    AutoStartAccessibilityService.setEnabled(Main.this, true);
                }
                AutoStartAccessibilityService.refreshServiceInfo();
                updateMiscStatus();
            }
        });
        a11yRow.addView(a11yFullSwitch);
        LinearLayout.LayoutParams a11yRowLp = new LinearLayout.LayoutParams(-1, -2);
        a11yRowLp.topMargin = Ui.dp(this, 10);
        accessCard.addView(a11yRow, a11yRowLp);

        miscA11yStatus = Ui.text(this, "", 11.5f, Ui.MUTED);
        LinearLayout.LayoutParams a11yStLp = new LinearLayout.LayoutParams(-1, -2);
        a11yStLp.topMargin = Ui.dp(this, 8);
        accessCard.addView(miscA11yStatus, a11yStLp);

        LinearLayout.LayoutParams accessCardLp = new LinearLayout.LayoutParams(-1, -2);
        accessCardLp.topMargin = Ui.dp(this, 14);
        root.addView(accessCard, accessCardLp);

        // ---- system assistant switcher (any installed VoiceInteractionService)
        LinearLayout assistCard = Ui.col(this);
        assistCard.setBackground(Ui.shape(this, Ui.SURFACE, 24f, Ui.BORDER_SOFT, 1.2f));
        assistCard.setPadding(Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16));
        assistCard.addView(Ui.section(this, "Системный ассистент"));

        miscAssistTarget = Ui.text(this, currentAssistantLabel(), 13f, Ui.TEXT);
        LinearLayout.LayoutParams atLp = new LinearLayout.LayoutParams(-1, -2);
        atLp.topMargin = Ui.dp(this, 8);
        assistCard.addView(miscAssistTarget, atLp);

        View pickAssistBtn = pillButton(M3Icons.folder(Ui.ACCENT, Ui.dp(this, 18)),
                "Выбрать ассистента",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { pickSystemAssistant(); }
                });
        LinearLayout.LayoutParams paLp = new LinearLayout.LayoutParams(-1, -2);
        paLp.topMargin = Ui.dp(this, 10);
        assistCard.addView(pickAssistBtn, paLp);

        LinearLayout navAssistRow = Ui.row(this);
        navAssistRow.setGravity(Gravity.CENTER_VERTICAL);
        navAssistRow.addView(Ui.label(this, "Зажатие полоски → ассистент (uid 1000)", 13.5f, Ui.TEXT),
                new LinearLayout.LayoutParams(0, -2, 1f));
        MaterialSwitch navAssistSw = new MaterialSwitch(this);
        navAssistSw.setChecked(prefs.getBoolean("nav_assist_on", false));
        tintSwitch(navAssistSw);
        navAssistSw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                Ui.tap(b);
                prefs.edit().putBoolean("nav_assist_on", on).apply();
                toggleNavAssistDaemon(on);
            }
        });
        navAssistRow.addView(navAssistSw);
        LinearLayout.LayoutParams naLp = new LinearLayout.LayoutParams(-1, -2);
        naLp.topMargin = Ui.dp(this, 12);
        assistCard.addView(navAssistRow, naLp);

        LinearLayout copilotRow = Ui.row(this);
        copilotRow.setGravity(Gravity.CENTER_VERTICAL);
        copilotRow.addView(Ui.label(this, "Отключить BlueLM Copilot на полоске", 13.5f, Ui.TEXT),
                new LinearLayout.LayoutParams(0, -2, 1f));
        MaterialSwitch copilotOffSw = new MaterialSwitch(this);
        boolean copilotDisabled = false;
        try {
            copilotDisabled = Settings.Global.getInt(cr, "system_navigation_wake_up_switch", 1) == 0;
        } catch (Throwable ignored) {}
        copilotOffSw.setChecked(copilotDisabled);
        tintSwitch(copilotOffSw);
        copilotOffSw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                Ui.tap(b);
                try {
                    Settings.Global.putInt(cr, "system_navigation_wake_up_switch", on ? 0 : 1);
                    if (miscAssistStatus != null) {
                        miscAssistStatus.setText(on
                                ? "BlueLM Copilot на полоске отключён"
                                : "BlueLM Copilot на полоске включён");
                        miscAssistStatus.setTextColor(Ui.ACCENT);
                    }
                } catch (Throwable t) {
                    toast("Нет WRITE_SECURE_SETTINGS");
                }
            }
        });
        copilotRow.addView(copilotOffSw);
        LinearLayout.LayoutParams crLp = new LinearLayout.LayoutParams(-1, -2);
        crLp.topMargin = Ui.dp(this, 12);
        assistCard.addView(copilotRow, crLp);

        miscAssistStatus = Ui.text(this, "", 11.5f, Ui.MUTED);
        LinearLayout.LayoutParams asLp = new LinearLayout.LayoutParams(-1, -2);
        asLp.topMargin = Ui.dp(this, 8);
        assistCard.addView(miscAssistStatus, asLp);

        LinearLayout.LayoutParams assistCardLp = new LinearLayout.LayoutParams(-1, -2);
        assistCardLp.topMargin = Ui.dp(this, 14);
        root.addView(assistCard, assistCardLp);

        // ---- System behavior tweaks (SystemUI / framework-res)
        twNoUnplugWake = prefs.getBoolean("tw_no_unplug_wake", false);
        twNoSafeVol = prefs.getBoolean("tw_no_safe_vol", false);
        twHeadsUpSec = prefs.getInt("tw_heads_up_sec", 5);

        LinearLayout tweaksCard = Ui.col(this);
        tweaksCard.setBackground(Ui.shape(this, Ui.SURFACE, 24f, Ui.BORDER_SOFT, 1.2f));
        tweaksCard.setPadding(Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16));
        tweaksCard.addView(Ui.section(this, "Системные твики (uid 1000)"));

        final MaterialSwitch twSafeVolSw = addThemeSwitchRow(tweaksCard,
                "Убрать предупреждение громкости в наушниках",
                "audio_safe_volume_state = 2 и config_safe_media_volume_enabled = false",
                twNoSafeVol,
                new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
                        Ui.tap(b);
                        twNoSafeVol = checked;
                        prefs.edit().putBoolean("tw_no_safe_vol", checked).apply();
                    }
                });
        final MaterialSwitch twUnplugSw = addThemeSwitchRow(tweaksCard,
                "Не включать экран при снятии зарядки",
                "config_unplugTurnsOnScreen = false (подействует после перезагрузки)",
                twNoUnplugWake,
                new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
                        Ui.tap(b);
                        twNoUnplugWake = checked;
                        prefs.edit().putBoolean("tw_no_unplug_wake", checked).apply();
                    }
                });

        twHeadsUpLabel = Ui.text(this,
                "Время жизни всплывающих пушей: " + twHeadsUpSec + " сек" + (twHeadsUpSec == 5 ? " (сток)" : ""),
                12.5f, Ui.TEXT);
        LinearLayout.LayoutParams hulLp = new LinearLayout.LayoutParams(-1, -2);
        hulLp.topMargin = Ui.dp(this, 14);
        tweaksCard.addView(twHeadsUpLabel, hulLp);

        final Slider twHeadsUpSlider = new Slider(this);
        twHeadsUpSlider.setValueFrom(2f);
        twHeadsUpSlider.setValueTo(30f);
        twHeadsUpSlider.setStepSize(1f);
        twHeadsUpSlider.setValue(Math.max(2, Math.min(30, twHeadsUpSec)));
        android.content.res.ColorStateList accentCsl = android.content.res.ColorStateList.valueOf(Ui.ACCENT);
        twHeadsUpSlider.setTrackActiveTintList(accentCsl);
        twHeadsUpSlider.setTrackInactiveTintList(android.content.res.ColorStateList.valueOf(Ui.SURFACE_HIGH));
        twHeadsUpSlider.setThumbTintList(accentCsl);
        twHeadsUpSlider.addOnChangeListener(new Slider.OnChangeListener() {
            @Override public void onValueChange(Slider slider, float value, boolean fromUser) {
                if (!fromUser) return;
                twHeadsUpSec = Math.round(value);
                prefs.edit().putInt("tw_heads_up_sec", twHeadsUpSec).apply();
                if (twHeadsUpLabel != null) {
                    twHeadsUpLabel.setText("Время жизни всплывающих пушей: " + twHeadsUpSec + " сек"
                            + (twHeadsUpSec == 5 ? " (сток)" : ""));
                }
            }
        });
        tweaksCard.addView(twHeadsUpSlider, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout twBtnRow = Ui.row(this);
        View applyTwBtn = pillButton(M3Icons.play(Ui.ACCENT, Ui.dp(this, 18)),
                "Применить твики",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { runSystemTweaksApply(); }
                });
        twBtnRow.addView(applyTwBtn, new LinearLayout.LayoutParams(0, -2, 1f));
        View resetTwBtn = pillButton(M3Icons.stop(Ui.MUTED, Ui.dp(this, 18)),
                "Сбросить",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        twNoUnplugWake = false;
                        twNoSafeVol = false;
                        twHeadsUpSec = 5;
                        prefs.edit()
                                .putBoolean("tw_no_unplug_wake", false)
                                .putBoolean("tw_no_safe_vol", false)
                                .putInt("tw_heads_up_sec", 5)
                                .apply();
                        twUnplugSw.setChecked(false);
                        twSafeVolSw.setChecked(false);
                        twHeadsUpSlider.setValue(5f);
                        twHeadsUpLabel.setText("Время жизни всплывающих пушей: 5 сек (сток)");
                        runSystemTweaksApply();
                    }
                });
        LinearLayout.LayoutParams rtwLp = new LinearLayout.LayoutParams(0, -2, 1f);
        rtwLp.leftMargin = Ui.dp(this, 10);
        twBtnRow.addView(resetTwBtn, rtwLp);
        LinearLayout.LayoutParams twRowLp = new LinearLayout.LayoutParams(-1, -2);
        twRowLp.topMargin = Ui.dp(this, 10);
        tweaksCard.addView(twBtnRow, twRowLp);

        sysTweaksStatus = Ui.text(this,
                "Применяется через /data/bbkcore/theme/ (SystemUI, android) и am crash com.android.systemui.",
                11.5f, Ui.MUTED);
        LinearLayout.LayoutParams stsLp = new LinearLayout.LayoutParams(-1, -2);
        stsLp.topMargin = Ui.dp(this, 8);
        tweaksCard.addView(sysTweaksStatus, stsLp);

        LinearLayout.LayoutParams tweaksCardLp = new LinearLayout.LayoutParams(-1, -2);
        tweaksCardLp.topMargin = Ui.dp(this, 14);
        root.addView(tweaksCard, tweaksCardLp);

        updateMiscStatus();
        return scroll;
    }

    private String currentAssistantLabel() {
        String savedLabel = prefs.getString("nav_assist_label", null);
        if (savedLabel != null && !savedLabel.isEmpty()) {
            return "Выбран: " + savedLabel;
        }
        String comp = null;
        try { comp = Settings.Secure.getString(cr, "assistant"); } catch (Throwable ignored) {}
        if (comp == null || comp.isEmpty()) return "Выбран: встроенный";
        String pkg = comp.contains("/") ? comp.substring(0, comp.indexOf('/')) : comp;
        try {
            android.content.pm.PackageManager pm = getPackageManager();
            CharSequence l = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0));
            return "Выбран: " + l + " (" + pkg + ")";
        } catch (Throwable ignored) {
            return "Выбран: " + pkg;
        }
    }

    private static final String MICTS_PKG = "com.parallelc.micts";

    private String resolveMictsComponent() {
        try {
            android.content.pm.PackageManager pm = getPackageManager();
            pm.getPackageInfo(MICTS_PKG, 0);
            Intent li = pm.getLaunchIntentForPackage(MICTS_PKG);
            if (li != null && li.getComponent() != null) {
                return li.getComponent().flattenToShortString();
            }
            return MICTS_PKG + "/.ui.activity.MainActivity";
        } catch (Throwable ignored) {
            return null;
        }
    }

    private java.util.List<com.poc.gctune.ui.AssistantOptionItem> buildAssistantOptions() {
        java.util.List<com.poc.gctune.ui.AssistantOptionItem> out = new java.util.ArrayList<>();
        out.add(new com.poc.gctune.ui.AssistantOptionItem("Встроенный", "Сбросить на сток OriginOS", "", "stock"));
        out.add(new com.poc.gctune.ui.AssistantOptionItem("Circle to Search", "com.google.android.googlequicksearchbox",
                "com.google.android.googlequicksearchbox", "cts"));
        out.add(new com.poc.gctune.ui.AssistantOptionItem("Gemini", "com.google.android.googlequicksearchbox",
                "com.google.android.googlequicksearchbox", "gemini"));
        String mictsComp = resolveMictsComponent();
        if (mictsComp != null) {
            out.add(new com.poc.gctune.ui.AssistantOptionItem("MiCTS", mictsComp, MICTS_PKG, "app:" + mictsComp));
        }
        try {
            android.content.pm.PackageManager pm = getPackageManager();
            Intent q = new Intent(Intent.ACTION_ASSIST);
            java.util.List<android.content.pm.ResolveInfo> list = pm.queryIntentActivities(q, 0);
            if (list != null) {
                for (android.content.pm.ResolveInfo ri : list) {
                    if (ri.activityInfo == null) continue;
                    String pkg = ri.activityInfo.packageName;
                    String cls = ri.activityInfo.name;
                    if ("com.google.android.googlequicksearchbox".equals(pkg)) continue;
                    if (MICTS_PKG.equals(pkg)) continue;
                    CharSequence appName = pkg;
                    try { appName = pm.getApplicationLabel(ri.activityInfo.applicationInfo); } catch (Throwable ignored) {}
                    out.add(new com.poc.gctune.ui.AssistantOptionItem(appName.toString(), pkg, pkg, pkg + "/" + cls));
                }
            }
        } catch (Throwable ignored) {}
        out.add(new com.poc.gctune.ui.AssistantOptionItem("Любое приложение…", "Выбрать установленное приложение", "", "pick_app"));
        out.add(new com.poc.gctune.ui.AssistantOptionItem("Свой интент…", "Component, action, flags, extras", "", "custom_intent"));
        return out;
    }

    private void showCustomAppPicker() {
        try {
            final android.content.pm.PackageManager pm = getPackageManager();
            Intent q = new Intent(Intent.ACTION_MAIN);
            q.addCategory(Intent.CATEGORY_LAUNCHER);
            java.util.List<android.content.pm.ResolveInfo> raw = pm.queryIntentActivities(q, 0);
            final java.util.List<String[]> all = new java.util.ArrayList<>();
            java.util.HashSet<String> seen = new java.util.HashSet<>();
            if (raw != null) {
                for (android.content.pm.ResolveInfo ri : raw) {
                    if (ri.activityInfo == null) continue;
                    String pkg = ri.activityInfo.packageName;
                    String cls = ri.activityInfo.name;
                    String comp = pkg + "/" + cls;
                    if (!seen.add(comp)) continue;
                    String name = pkg;
                    try { name = pm.getApplicationLabel(ri.activityInfo.applicationInfo).toString(); } catch (Throwable ignored) {}
                    all.add(new String[]{name, pkg, comp});
                }
            }
            java.util.Collections.sort(all, new java.util.Comparator<String[]>() {
                @Override public int compare(String[] a, String[] b) {
                    return a[0].compareToIgnoreCase(b[0]);
                }
            });
            final java.util.List<String[]> filtered = new java.util.ArrayList<>(all);
            int pad = (int) (16 * getResources().getDisplayMetrics().density);
            LinearLayout root = new LinearLayout(this);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setPadding(pad, pad / 2, pad, 0);
            final EditText search = new EditText(this);
            search.setHint("Поиск приложения или пакета");
            search.setSingleLine(true);
            root.addView(search);
            final android.widget.ListView lv = new android.widget.ListView(this);
            final android.widget.ArrayAdapter<String> adapter = new android.widget.ArrayAdapter<>(
                    this, android.R.layout.simple_list_item_1);
            lv.setAdapter(adapter);
            int listH = (int) (340 * getResources().getDisplayMetrics().density);
            root.addView(lv, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, listH));
            final Runnable refill = new Runnable() {
                @Override public void run() {
                    String qStr = search.getText().toString().trim().toLowerCase(java.util.Locale.ROOT);
                    filtered.clear();
                    adapter.clear();
                    for (String[] item : all) {
                        if (qStr.isEmpty()
                                || item[0].toLowerCase(java.util.Locale.ROOT).contains(qStr)
                                || item[1].toLowerCase(java.util.Locale.ROOT).contains(qStr)) {
                            filtered.add(item);
                            adapter.add(item[0] + "\n" + item[1]);
                        }
                    }
                    adapter.notifyDataSetChanged();
                }
            };
            refill.run();
            search.addTextChangedListener(new android.text.TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) { refill.run(); }
                @Override public void afterTextChanged(android.text.Editable s) {}
            });
            final android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(this)
                    .setTitle("Приложение на полоску")
                    .setView(root)
                    .setNegativeButton("Отмена", null)
                    .create();
            lv.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
                @Override public void onItemClick(android.widget.AdapterView<?> parent, View view, int pos, long id) {
                    if (pos < 0 || pos >= filtered.size()) return;
                    String[] picked = filtered.get(pos);
                    dlg.dismiss();
                    applySystemAssistant(picked[1], "app:" + picked[2], picked[0]);
                }
            });
            dlg.show();
        } catch (Throwable t) {
            toast("Ошибка: " + t.getMessage());
        }
    }

    private void showCustomIntentDialog() {
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad / 2, pad, 0);
        final EditText nameEt = new EditText(this);
        nameEt.setHint("Название (например, MiCTS)");
        nameEt.setSingleLine(true);
        nameEt.setText(prefs.getString("custom_intent_label", ""));
        root.addView(nameEt);
        final EditText argsEt = new EditText(this);
        argsEt.setHint("Аргументы am start (-n pkg/.Act -a ... -f 0x10000000 --ez key true)");
        argsEt.setText(prefs.getString("custom_intent_args", ""));
        argsEt.setMinLines(2);
        root.addView(argsEt);
        new android.app.AlertDialog.Builder(this)
                .setTitle("Свой интент на полоску")
                .setView(root)
                .setPositiveButton("Сохранить", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int which) {
                        String rawArgs = argsEt.getText().toString().trim();
                        if (rawArgs.isEmpty()) {
                            toast("Введите аргументы интента");
                            return;
                        }
                        if (rawArgs.startsWith("am start ")) {
                            rawArgs = rawArgs.substring(9).trim();
                        }
                        String label = nameEt.getText().toString().trim();
                        if (label.isEmpty()) label = "Свой интент";
                        prefs.edit()
                                .putString("custom_intent_label", label)
                                .putString("custom_intent_args", rawArgs)
                                .apply();
                        String pkgHint = rawArgs.contains("/") ? rawArgs : "intent";
                        applySystemAssistant(pkgHint, "intent:" + rawArgs, label);
                    }
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void pickSystemAssistant() {
        try {
            android.content.pm.PackageManager pm = getPackageManager();
            Intent q = new Intent(Intent.ACTION_ASSIST);
            java.util.List<android.content.pm.ResolveInfo> list = pm.queryIntentActivities(q, 0);
            if (list == null || list.isEmpty()) {
                toast("Ассистенты не найдены");
                return;
            }
            final java.util.List<String> labels = new java.util.ArrayList<>();
            final java.util.List<String> pkgs = new java.util.ArrayList<>();
            final java.util.List<String> targets = new java.util.ArrayList<>();
            labels.add("Встроенный (сбросить на сток)");
            pkgs.add("");
            targets.add("stock");
            labels.add("Circle to Search");
            pkgs.add("com.google.android.googlequicksearchbox");
            targets.add("cts");
            labels.add("Gemini");
            pkgs.add("com.google.android.googlequicksearchbox");
            targets.add("gemini");
            for (android.content.pm.ResolveInfo ri : list) {
                if (ri.activityInfo == null) continue;
                String pkg = ri.activityInfo.packageName;
                String cls = ri.activityInfo.name;
                if ("com.google.android.googlequicksearchbox".equals(pkg)) continue;
                CharSequence appName = pkg;
                try { appName = pm.getApplicationLabel(ri.activityInfo.applicationInfo); } catch (Throwable ignored) {}
                labels.add(appName + " — " + pkg);
                pkgs.add(pkg);
                targets.add(pkg + "/" + cls);
            }
            new android.app.AlertDialog.Builder(this)
                    .setTitle("Ассистент на полоске")
                    .setItems(labels.toArray(new String[0]), new android.content.DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(android.content.DialogInterface d, int which) {
                            String tgt = targets.get(which);
                            if ("stock".equals(tgt)) {
                                restoreStockAssistant();
                            } else {
                                applySystemAssistant(pkgs.get(which), tgt, labels.get(which));
                            }
                        }
                    })
                    .setNegativeButton("Отмена", null)
                    .show();
        } catch (Throwable t) {
            toast("Ошибка: " + t.getMessage());
        }
    }

    private void restoreStockAssistant() {
        prefs.edit()
                .remove("nav_assist_label")
                .putBoolean("nav_assist_on", false)
                .apply();
        try {
            Settings.Global.putInt(cr, "system_navigation_wake_up_switch", 1);
        } catch (Throwable ignored) {}
        if (miscUiState != null) {
            miscUiState.setNavAssistOn(false);
            miscUiState.setCopilotDisabled(false);
            miscUiState.setAssistantLabel("Выбран: встроенный");
            miscUiState.setAssistStatus("Возвращаю встроенного ассистента…");
        }
        if (miscAssistTarget != null) miscAssistTarget.setText("Выбран: встроенный");
        if (miscAssistStatus != null) {
            miscAssistStatus.setText("Возвращаю встроенного ассистента…");
            miscAssistStatus.setTextColor(Ui.PROMPT);
        }
        String cmd = "rm -f /data/bbkcore/theme/.gct_nav.on /data/bbkcore/theme/.gct_nav.pid /data/bbkcore/theme/.gct_nav.target; "
                + "if [ ! -f /data/bbkcore/theme/.gct_apk.on ]; then "
                + "p=$(cat /data/bbkcore/theme/.gct_apk.pid 2>/dev/null); "
                + "case $p in ''|*[!0-9]*) ;; *) kill $p 2>/dev/null ;; esac; fi; "
                + "cmd role clear-role-holders --user 0 android.app.role.ASSISTANT 2>&1; "
                + "settings put global system_navigation_wake_up_switch 1 2>&1; "
                + "for p in com.vivo.ai.copilot com.vivo.ai.copilot.shortcut.component com.vivo.ai.gptagent com.vivo.agent com.vivo.assistant com.vivo.launchercopilot com.vivo.voicewakeup com.vivo.voicerecognition; do "
                + "pm enable \"$p\" >/dev/null 2>&1; done; "
                + "echo STOCK_ASSIST_RESTORED";
        if (apply(cmd)) {
            String msg = "Встроенный ассистент возвращён (при необходимости перезагрузите телефон)";
            if (miscUiState != null) miscUiState.setAssistStatus(msg);
            if (miscAssistStatus != null) {
                miscAssistStatus.setText(msg);
                miscAssistStatus.setTextColor(Ui.ACCENT);
            }
            toast("Встроенный ассистент возвращён");
        } else {
            String msg = "Не удалось сбросить ассистента (откройте Game Cube)";
            if (miscUiState != null) miscUiState.setAssistStatus(msg);
            if (miscAssistStatus != null) {
                miscAssistStatus.setText(msg);
                miscAssistStatus.setTextColor(Ui.ERROR);
            }
        }
    }

    private void toggleNavAssistDaemon(boolean on) {
        if (on) {
            try {
                Settings.Global.putInt(cr, "system_navigation_wake_up_switch", 0);
            } catch (Throwable ignored) {}
            java.io.File navDir = getExternalFilesDir(null);
            if (navDir == null) {
                navDir = android.os.Environment.getExternalStoragePublicDirectory(
                        android.os.Environment.DIRECTORY_DOWNLOADS);
            }
            java.io.File stage = new java.io.File(navDir, ".gct_nav.dex");
            try (java.io.InputStream in = getAssets().open("nav_assist.dex");
                 java.io.FileOutputStream fos = new java.io.FileOutputStream(stage)) {
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
            } catch (Throwable t) {
                String msg = "Ошибка распаковки nav_assist.dex: " + t.getMessage();
                if (miscUiState != null) miscUiState.setAssistStatus(msg);
                if (miscAssistStatus != null) {
                    miscAssistStatus.setText(msg);
                    miscAssistStatus.setTextColor(Ui.ERROR);
                }
                return;
            }
            String cmd = "p=$(cat /data/bbkcore/theme/.gct_nav.pid 2>/dev/null); "
                    + "case $p in ''|*[!0-9]*) ;; *) kill $p 2>/dev/null ;; esac; "
                    + "rm -f /data/bbkcore/theme/nav_assist.dex "
                    + "&& cp " + stage.getAbsolutePath() + " /data/bbkcore/theme/nav_assist.dex "
                    + "&& chmod 444 /data/bbkcore/theme/nav_assist.dex "
                    + "&& touch /data/bbkcore/theme/.gct_nav.on "
                    + "&& rm -f " + stage.getAbsolutePath() + "; "
                    + "setsid app_process -Xms1m -Xmx16m -Xusejit:false -Djava.class.path=/data/bbkcore/theme/nav_assist.dex / NavAssistDaemon "
                    + "</dev/null >/data/bbkcore/theme/.gct_nav.log 2>&1 & "
                    + "sleep 0.8; cat /data/bbkcore/theme/.gct_nav.log 2>&1";
            if (apply(cmd)) {
                if (miscUiState != null) miscUiState.setAssistStatus("Запускаю нативный перехват полоски…");
                if (miscAssistStatus != null) {
                    miscAssistStatus.setText("Запускаю нативный перехват полоски…");
                    miscAssistStatus.setTextColor(Ui.ACCENT);
                }
            }
        } else {
            String cmd = "rm -f /data/bbkcore/theme/.gct_nav.on /data/bbkcore/theme/.gct_nav.pid; "
                    + "if [ ! -f /data/bbkcore/theme/.gct_apk.on ]; then "
                    + "p=$(cat /data/bbkcore/theme/.gct_apk.pid 2>/dev/null); "
                    + "case $p in ''|*[!0-9]*) ;; *) kill $p 2>/dev/null ;; esac; fi; "
                    + "echo NAV_OFF";
            if (apply(cmd)) {
                if (miscUiState != null) miscUiState.setAssistStatus("Перехват полоски отключён");
                if (miscAssistStatus != null) {
                    miscAssistStatus.setText("Перехват полоски отключён");
                    miscAssistStatus.setTextColor(Ui.MUTED);
                }
            }
        }
    }

    private void applySystemAssistant(String pkg, String target, String label) {
        prefs.edit().putString("nav_assist_label", label).apply();
        if (miscAssistTarget != null) miscAssistTarget.setText("Выбран: " + label);
        if (miscUiState != null) miscUiState.setAssistantLabel("Выбран: " + label);
        if (miscAssistStatus != null) {
            miscAssistStatus.setText("Назначаю " + pkg + "…");
            miscAssistStatus.setTextColor(Ui.PROMPT);
        }
        if (miscUiState != null) miscUiState.setAssistStatus("Назначаю " + pkg + "…");
        String escTarget = target.replace("'", "'\\''");
        StringBuilder sb = new StringBuilder();
        sb.append("printf %s '").append(escTarget).append("' >/data/bbkcore/theme/.gct_nav.target 2>/dev/null; ");
        if ("system".equals(target) || "cts".equals(target) || "gemini".equals(target)) {
            sb.append("cmd role clear-role-holders --user 0 android.app.role.ASSISTANT 2>&1; ");
            sb.append("cmd role add-role-holder --user 0 android.app.role.ASSISTANT ").append(pkg).append(" 2>&1; ");
        }
        sb.append("echo TARGET=$(cat /data/bbkcore/theme/.gct_nav.target 2>/dev/null)");
        if (!apply(sb.toString())) {
            if (miscUiState != null) miscUiState.setAssistStatus("Не удалось записать цель (откройте Game Cube)");
            if (miscAssistStatus != null) {
                miscAssistStatus.setText("Не удалось записать цель (откройте Game Cube)");
                miscAssistStatus.setTextColor(Ui.ERROR);
            }
        } else {
            if (miscUiState != null) miscUiState.setAssistStatus("На полоске теперь: " + label);
            if (miscAssistStatus != null) {
                miscAssistStatus.setText("На полоске теперь: " + label);
                miscAssistStatus.setTextColor(Ui.ACCENT);
            }
        }
    }

    /** Toggle: sticky foreground service + watchdog alarm for GC Tune itself. */
    private void setKeepAlive(boolean on) {
        prefs.edit().putBoolean("keep_alive", on).apply();
        AutoStartAccessibilityService.setEnabled(this, on);
        if (on) {
            KeepAliveReceiver.schedule(this,
                    System.currentTimeMillis() + KeepAliveReceiver.INTERVAL);
            KeepAliveService.start(this);
        } else {
            KeepAliveReceiver.cancel(this);
            KeepAliveService.stop(this);
        }
        updateMiscStatus();
    }

    /** One entry of the themed app picker: label, package, launcher icon. */
    private static final class AppRow {
        final String label, pkg;
        final Drawable icon;
        AppRow(String label, String pkg, Drawable icon) {
            this.label = label;
            this.pkg = pkg;
            this.icon = icon;
        }
    }

    /**
     * Themed app picker: rounded dialog, live search, icon rows, current target
     * highlighted. Picking a row stores it and hardens it at once.
     */
    private void pickHardenApp() {
        try {
            final Dialog dlg = new Dialog(this);
            dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);

            final LinearLayout body = Ui.col(this);
            body.setBackground(Ui.shape(this, Ui.SURFACE, 18f, Ui.BORDER_SOFT, 1f));
            int pad = Ui.dp(this, 14);
            body.setPadding(pad, pad, pad, pad);

            body.addView(Ui.section(this, "Приложение"));

            final EditText q = new EditText(this);
            q.setHint("Поиск");
            q.setHintTextColor(Ui.MUTED);
            q.setTextColor(Ui.TEXT);
            q.setTextSize(14f);
            q.setSingleLine(true);
            q.setBackground(Ui.shape(this, Ui.INPUT_BG, 10f, Ui.BORDER, 1f));
            q.setPadding(Ui.dp(this, 10), Ui.dp(this, 5), Ui.dp(this, 10), Ui.dp(this, 5));
            LinearLayout.LayoutParams qLp = new LinearLayout.LayoutParams(-1, -2);
            qLp.topMargin = Ui.dp(this, 10);
            body.addView(q, qLp);

            final ScrollView sc = new ScrollView(this);
            sc.setVerticalScrollBarEnabled(false);
            sc.setPadding(0, Ui.dp(this, 8), 0, 0);
            final LinearLayout list = Ui.col(this);
            sc.addView(list);
            body.addView(sc, new LinearLayout.LayoutParams(-1, Ui.dp(this, 380)));

            FrameLayout wrap = new FrameLayout(this);
            wrap.setPadding(Ui.dp(this, 22), 0, Ui.dp(this, 22), 0);
            wrap.addView(body, new FrameLayout.LayoutParams(-1, -2));
            dlg.setContentView(wrap);
            Window w = dlg.getWindow();
            if (w != null) {
                w.setBackgroundDrawable(
                        new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
                w.setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.WRAP_CONTENT);
                w.setDimAmount(0.55f);
            }

            final List<AppRow> rows = new ArrayList<>();
            final Runnable render = new Runnable() {
                @Override public void run() {
                    try {
                        String f = q.getText().toString().trim()
                                .toLowerCase(java.util.Locale.ROOT);
                        String cur = hardenPkg();
                        list.removeAllViews();
                        for (AppRow r : rows) {
                            if (!f.isEmpty() && !r.label.toLowerCase(java.util.Locale.ROOT)
                                    .contains(f) && !r.pkg.contains(f)) {
                                continue;
                            }
                            list.addView(appRow(dlg, r, r.pkg.equals(cur)));
                        }
                        if (list.getChildCount() == 0) {
                            TextView none = Ui.text(Main.this,
                                    "Ничего не найдено", 13f, Ui.MUTED);
                            none.setGravity(Gravity.CENTER);
                            LinearLayout.LayoutParams nLp =
                                    new LinearLayout.LayoutParams(-1, -2);
                            nLp.topMargin = Ui.dp(Main.this, 18);
                            list.addView(none, nLp);
                        }
                    } catch (Throwable ignored) {}
                }
            };
            q.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
                @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
                @Override public void afterTextChanged(Editable s) { render.run(); }
            });

            dlg.show();

            // labels + icons off the UI thread, then render once
            new Thread(new Runnable() {
                @Override public void run() {
                    try {
                        final android.content.pm.PackageManager pm = getPackageManager();
                        List<android.content.pm.ApplicationInfo> apps =
                                new ArrayList<>(pm.getInstalledApplications(0));
                        java.util.Collections.sort(apps,
                                new java.util.Comparator<android.content.pm.ApplicationInfo>() {
                                    @Override
                                    public int compare(android.content.pm.ApplicationInfo a,
                                                       android.content.pm.ApplicationInfo b) {
                                        return appLabel(a).compareToIgnoreCase(appLabel(b));
                                    }
                                });
                        final List<AppRow> built = new ArrayList<>();
                        for (android.content.pm.ApplicationInfo ai : apps) {
                            Drawable icon;
                            try {
                                icon = pm.getApplicationIcon(ai);
                            } catch (Throwable t) {
                                icon = null;
                            }
                            built.add(new AppRow(appLabel(ai), ai.packageName, icon));
                        }
                        h.post(new Runnable() {
                            @Override public void run() {
                                try {
                                    rows.addAll(built);
                                    render.run();
                                } catch (Throwable ignored) {}
                            }
                        });
                    } catch (Throwable ignored) {}
                }
            }).start();
        } catch (Throwable t) {
            toast("Список приложений недоступен");
        }
    }

    /** Icon + label + package row with toggle inside the app picker dialog. */
    private View appRow(final Dialog dlg, final AppRow r, boolean selected) {
        LinearLayout row = Ui.row(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Ui.ripple(this, selected ? Ui.PRIMARY : 0x00000000,
                12f, 0x4082E5A6));
        int p = Ui.dp(this, 8);
        row.setPadding(p, p, p, p);

        ImageView ic = new ImageView(this);
        if (r.icon != null) ic.setImageDrawable(r.icon);
        ic.setScaleType(ImageView.ScaleType.FIT_CENTER);
        row.addView(ic, new LinearLayout.LayoutParams(Ui.dp(this, 36), Ui.dp(this, 36)));

        LinearLayout col = Ui.col(this);
        TextView lb = Ui.text(this, r.label, 14f, selected ? Ui.ACCENT : Ui.TEXT);
        col.addView(lb);
        TextView pk = Ui.text(this, r.pkg, 10.5f, Ui.MUTED);
        LinearLayout.LayoutParams pkLp = new LinearLayout.LayoutParams(-2, -2);
        pkLp.topMargin = Ui.dp(this, 1);
        col.addView(pk, pkLp);
        LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(0, -2, 1f);
        colLp.leftMargin = Ui.dp(this, 10);
        colLp.rightMargin = Ui.dp(this, 8);
        row.addView(col, colLp);

        final MaterialSwitch sw = new MaterialSwitch(this);
        boolean isProt = prefs.getBoolean("pkg_protected_" + r.pkg, PKG.equals(r.pkg));
        sw.setChecked(isProt);
        tintSwitch(sw);
        sw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                Ui.tap(b);
                prefs.edit().putBoolean("pkg_protected_" + r.pkg, on).apply();
                prefs.edit().putString("harden_pkg", r.pkg)
                        .putString("harden_label", r.label).apply();
                updateMiscStatus();
                if (on) runHarden(); else runUnharden();
            }
        });
        row.addView(sw);

        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2);
        rowLp.bottomMargin = Ui.dp(this, 2);
        row.setLayoutParams(rowLp);
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.tap(v);
                prefs.edit().putString("harden_pkg", r.pkg)
                        .putString("harden_label", r.label).apply();
                updateMiscStatus();
                sw.toggle();
            }
        });
        return row;
    }

    private String appLabel(android.content.pm.ApplicationInfo ai) {
        try {
            return getPackageManager().getApplicationLabel(ai).toString();
        } catch (Throwable t) {
            return ai.packageName;
        }
    }

    private String hardenPkg() {
        String p = prefs.getString("harden_pkg", PKG);
        return p == null || p.isEmpty() ? PKG : p;
    }

    private void setMiscHardenStatus(String msg, int color) {
        if (miscUiState != null) miscUiState.setHardenStatus(msg);
        if (miscHardenStatus != null) {
            miscHardenStatus.setText(msg);
            miscHardenStatus.setTextColor(color);
        }
    }

    /** Sends any misc probe for the stored target through the channel. */
    private void runMisc(String action, String cmd, String progress) {
        miscAction = action;
        setMiscHardenStatus(progress, Ui.PROMPT);
        miscRun = true;
        if (!apply(cmd)) {
            miscRun = false;
            setMiscHardenStatus("не отправлено — нет статуса игры или канал занят", Ui.ERROR);
        }
    }

    /** Sends the hardening probe for the stored target through the channel. */
    private void runHarden() {
        runMisc("harden", hardenCommand(hardenPkg()), "добавляю в белый список Doze…");
    }

    private void runUnharden() {
        runMisc("unharden", unhardenCommand(hardenPkg()), "удаляю из белого списка Doze…");
    }

    private void freezeRun() {
        runMisc("freeze", freezeCommand(hardenPkg()),
                "замораживаю " + prefs.getString("harden_label", "GC Tune") + "…");
    }

    private void unfreezeRun() {
        runMisc("unfreeze", unfreezeCommand(hardenPkg()), "снимаю заморозку…");
    }

    /** Short read-back of the DOZE/SUSP/DIS lines produced by the commands. */
    private void miscResult(boolean ok, Entry e) {
        miscRun = false;
        String out = (ok && e != null && e.out != null) ? e.out : "";
        if (!ok) {
            setMiscHardenStatus("Нет ответа — откройте режим игры", Ui.ERROR);
            return;
        }
        boolean susp = out.contains("SUSP=") && !out.contains("SUSP=0");
        boolean dis = out.contains("DIS=") && !out.contains("DIS=0");
        boolean hasMarkers = out.contains("SUSP=") || out.contains("DIS=");
        if ("freeze".equals(miscAction)) {
            if (susp || dis) {
                setMiscHardenStatus("Заморожено" + (dis ? " (отключено)" : " (suspended)"), Ui.ACCENT);
            } else if (hasMarkers) {
                setMiscHardenStatus("Фон ограничен, suspend недоступен", Ui.MUTED);
            } else {
                setMiscHardenStatus(out.replace("\n", " · "), Ui.TEXT);
            }
        } else if ("unfreeze".equals(miscAction)) {
            if (hasMarkers && !susp && !dis) {
                setMiscHardenStatus("Разморожено", Ui.ACCENT);
            } else if (hasMarkers) {
                setMiscHardenStatus("Частично — вывод в консоли", Ui.ERROR);
            } else {
                setMiscHardenStatus(out.replace("\n", " · "), Ui.TEXT);
            }
        } else if ("unharden".equals(miscAction)) {
            setMiscHardenStatus("Защита снята (удалено из белого списка)", Ui.MUTED);
        } else if (out.contains("DOZE=false")) {
            setMiscHardenStatus("Не в белом списке — проверьте консоль", Ui.ERROR);
        } else if (out.contains("DOZE=true") || out.contains("DOZE=")) {
            setMiscHardenStatus("Защищено: белый список Doze + фон разрешён", Ui.ACCENT);
        } else {
            setMiscHardenStatus(out.replace("\n", " · "), Ui.TEXT);
        }
    }

    private String stageSimpleXmlZip(String zipFileName, String xmlContent) throws IOException {
        File dir = new File(Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_DOWNLOADS), STAGE_DIR);
        dir.mkdirs();
        File zipFile = new File(dir, zipFileName);
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zipFile))) {
            zos.putNextEntry(new ZipEntry("theme_values.xml"));
            zos.write(xmlContent.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        return zipFile.getAbsolutePath();
    }

    private void runSystemTweaksApply() {
        if (busy) {
            toast("Дождитесь текущей команды");
            return;
        }
        if (twNoSafeVol) {
            try {
                Settings.Global.putInt(cr, "audio_safe_volume_state", 2);
            } catch (Throwable ignored) {}
            try {
                Object am = getSystemService(AUDIO_SERVICE);
                if (am != null) am.getClass().getMethod("disableSafeMediaVolume").invoke(am);
            } catch (Throwable ignored) {}
        }

        StringBuilder cmd = new StringBuilder();
        try {
            // Remove legacy launcher tweak if present from earlier build
            cmd.append("rm -f /data/bbkcore/theme/com.bbk.launcher2; ");

            // 1) SystemUI (heads-up notification lifetime) — restart via am crash (killall lacks perm on u0_a*)
            if (twHeadsUpSec != 5) {
                int ms = twHeadsUpSec * 1000;
                String sXml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<vivo_theme_values>\n"
                        + "  <integer name=\"heads_up_notification_decay\">" + ms + "</integer>\n"
                        + "  <integer name=\"auto_heads_up_notification_decay\">" + ms + "</integer>\n"
                        + "  <integer name=\"sticky_heads_up_notification_time\">" + Math.max(ms, 60000) + "</integer>\n"
                        + "</vivo_theme_values>\n";
                String p = stageSimpleXmlZip("tweak_systemui.zip", sXml);
                cmd.append("rm -f /data/bbkcore/theme/com.android.systemui && cp '").append(p)
                        .append("' /data/bbkcore/theme/com.android.systemui && chmod 644 /data/bbkcore/theme/com.android.systemui && rm -f '")
                        .append(p).append("'; am crash com.android.systemui >/dev/null 2>&1; ");
            } else {
                cmd.append("if [ -f /data/bbkcore/theme/com.android.systemui ]; then rm -f /data/bbkcore/theme/com.android.systemui; am crash com.android.systemui >/dev/null 2>&1; fi; ");
            }

            // 2) framework-res (android)
            if (twNoUnplugWake || twNoSafeVol) {
                StringBuilder aXml = new StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<vivo_theme_values>\n");
                if (twNoUnplugWake) {
                    aXml.append("  <bool name=\"config_unplugTurnsOnScreen\">false</bool>\n");
                }
                if (twNoSafeVol) {
                    aXml.append("  <bool name=\"config_safe_media_volume_enabled\">false</bool>\n");
                    aXml.append("  <bool name=\"config_safe_sound_dosage_enabled\">false</bool>\n");
                }
                aXml.append("</vivo_theme_values>\n");
                String p = stageSimpleXmlZip("tweak_android.zip", aXml.toString());
                cmd.append("rm -f /data/bbkcore/theme/android && cp '").append(p)
                        .append("' /data/bbkcore/theme/android && chmod 644 /data/bbkcore/theme/android && rm -f '")
                        .append(p).append("'; ");
            } else {
                cmd.append("rm -f /data/bbkcore/theme/android; ");
            }
            cmd.append("echo SYS_TWEAKS_OK;");
        } catch (Throwable t) {
            String err = "Ошибка подготовки твиков: " + t.getMessage();
            if (miscUiState != null) miscUiState.setTweaksStatus(err);
            if (sysTweaksStatus != null) {
                sysTweaksStatus.setText(err);
                sysTweaksStatus.setTextColor(Ui.ERROR);
            }
            return;
        }

        sysTweaksRun = true;
        if (miscUiState != null) miscUiState.setTweaksStatus("Применяю системные твики…");
        if (sysTweaksStatus != null) {
            sysTweaksStatus.setText("Применяю системные твики…");
            sysTweaksStatus.setTextColor(Ui.PROMPT);
        }
        if (!apply(cmd.toString())) {
            sysTweaksRun = false;
            String err = "Откройте режим игры (или запустите демон) и повторите";
            if (miscUiState != null) miscUiState.setTweaksStatus(err);
            if (sysTweaksStatus != null) {
                sysTweaksStatus.setText(err);
                sysTweaksStatus.setTextColor(Ui.ERROR);
            }
        }
    }

    private void sysTweaksResult(boolean ok, Entry e) {
        sysTweaksRun = false;
        String out = (ok && e != null && e.out != null) ? e.out : "";
        String note;
        int color;
        if (!ok) {
            note = "Нет ответа от uid 1000";
            color = Ui.ERROR;
        } else if (out.contains("SYS_TWEAKS_OK")) {
            note = (twNoUnplugWake || twNoSafeVol)
                    ? "Твики применены! Для флагов зарядки перезагрузите телефон."
                    : "Твики применены!";
            color = Ui.ACCENT;
            toast("Системные твики применены!");
        } else {
            note = "Выполнено: " + out.replace("\n", " ");
            color = Ui.TEXT;
        }
        if (miscUiState != null) miscUiState.setTweaksStatus(note);
        if (sysTweaksStatus != null) {
            sysTweaksStatus.setText(note);
            sysTweaksStatus.setTextColor(color);
        }
    }

    private void updateMiscStatus() {
        boolean keep = prefs.getBoolean("keep_alive", false);
        boolean br = prefs.getBoolean("adb_bridge", true);
        String curPkg = hardenPkg();
        String hardenLbl = prefs.getString("harden_label", "GC Tune");
        boolean isProtected = prefs.getBoolean("pkg_protected_" + curPkg, PKG.equals(curPkg));
        StringBuilder brSb = new StringBuilder(br ? "включён" : "выключен");
        if (br && bridgeLastCmd != null && !bridgeLastCmd.isEmpty()) {
            brSb.append(" · ").append(bridgeLastCmd);
        }
        boolean full = prefs.getBoolean("a11y_full", false);
        String a11y = AutoStartAccessibilityService.status();
        String a11yTxt = !full
                ? ("Автозапуск: " + a11y + " · полный режим выкл.")
                : (AutoStartAccessibilityService.isConnected()
                    ? ("Полный режим: " + a11y)
                    : "Полный режим включён, служба не подключена");

        if (miscUiState != null) {
            miscUiState.setHardenTargetLabel(hardenLbl);
            miscUiState.setHardenProtected(isProtected);
            miscUiState.setKeepAlive(keep);
            miscUiState.setKeepStatus(keep ? "служба активна" : "выкл.");
            miscUiState.setBridgeEnabled(br);
            miscUiState.setBridgeStatus(brSb.toString());
            miscUiState.setA11yFull(full);
            miscUiState.setA11yStatus(a11yTxt);
            miscUiState.setAssistantLabel(currentAssistantLabel());
            miscUiState.setAssistantOptions(buildAssistantOptions());
            try { miscUiState.setFreeformRadius(Settings.Global.getInt(cr, "freeform_corner_radius", 84)); } catch (Throwable ignored) {}
            try {
                String bl = Settings.Secure.getString(cr, "icon_blacklist");
                miscUiState.setIconBlacklist(bl != null ? bl : "");
            } catch (Throwable ignored) {}
            try { miscUiState.setFullScreenAod(Settings.Secure.getInt(cr, "full_screen_aod_enabled", 0) == 1); } catch (Throwable ignored) {}
            try { miscUiState.setFullScreenAodBattery(Settings.Secure.getInt(cr, "full_screen_aod_battery", 0) == 1); } catch (Throwable ignored) {}
            try { miscUiState.setAodClickSupport(Settings.System.getInt(cr, "aod_click_support_switch", 0) == 1); } catch (Throwable ignored) {}
            try { miscUiState.setForceMultiWindow(Settings.Global.getInt(cr, "enable_non_resizable_multi_window", 0) == 1); } catch (Throwable ignored) {}
            try { miscUiState.setWidgetBlur(Settings.Secure.getInt(cr, "launcher_widget_support_blur", 0) == 1); } catch (Throwable ignored) {}
            try { miscUiState.setFolderBlurStyle(Settings.Secure.getInt(cr, "launcher_folder_blur_style", 3)); } catch (Throwable ignored) {}
        }
        if (miscHardenTarget != null) {
            miscHardenTarget.setText("Цель: " + hardenLbl);
        }
        if (targetSw != null) {
            targetSw.setChecked(isProtected);
        }
        if (miscKeepStatus != null) {
            miscKeepStatus.setText(keep ? "служба активна" : "выкл.");
            miscKeepStatus.setTextColor(keep ? Ui.ACCENT : Ui.MUTED);
        }
        if (miscBridgeStatus != null) {
            miscBridgeStatus.setText(brSb.toString());
            miscBridgeStatus.setTextColor(br ? Ui.ACCENT : Ui.MUTED);
        }
        if (miscA11yStatus != null) {
            miscA11yStatus.setText(a11yTxt);
            miscA11yStatus.setTextColor(!full ? Ui.MUTED : (AutoStartAccessibilityService.isConnected() ? Ui.ACCENT : Ui.PROMPT));
        }
    }

    // ----------------------------------------------------------- adb bridge
    private static String normalizeCmd(String s) {
        String n = s.replace("\r\n", ";").replace('\n', ';').replace('\r', ';');
        return n.replaceAll(";\\s*;", ";");
    }

    private static Bundle bridgeErr(String status, String msg, long ack) {
        Bundle b = new Bundle();
        b.putString("status", status);
        b.putString("msg", msg);
        b.putLong("ack", ack);
        return b;
    }

    /** Single stable line for adb scripts: ack|STATUS|rc|base64(utf8). */
    private void writeAdbMirror(long ack, String status, String rc, String out) {
        try {
            String b64 = out == null || out.isEmpty() ? ""
                    : Base64.encodeToString(out.getBytes(StandardCharsets.UTF_8),
                            Base64.NO_WRAP);
            Settings.Secure.putString(cr, BridgeProvider.OUT_KEY,
                    ack + "|" + status + "|" + rc + "|" + b64);
        } catch (Throwable t) {
            Log.e("GCTune", "adb mirror write failed: " + t);
        }
    }

    /**
     * Runs one adb command through the GUI channel. Called by BridgeProvider
     * on its binder thread; the actual send happens on the UI thread (busy /
     * game-status / console state all live there) and finishRun() releases
     * the waiting binder call.
     */
    private Bundle bridgeSend(String cmd) {
        if (busy) return bridgeErr("busy", "канал занят — дождитесь текущей команды", 0);
        boolean game = isGame();
        boolean req = prefs.getBoolean("require_game", true);
        if (req && !game && !ChannelService.wakeSocket()) {
            String msg = "нет статуса игры — добавьте GC Tune в список игр "
                    + "(Ультраигровой режим → Поддерживаемые игры)";
            writeAdbMirror(0, "ERROR", "-", msg);
            return bridgeErr("no_game", msg, 0);
        }
        String c = normalizeCmd(cmd);
        bridgeLastCmd = c;
        updateMiscStatus();
        if (!apply(c)) {
            String msg = "не отправлено — канал занят или нет статуса игры";
            writeAdbMirror(0, "ERROR", "-", msg);
            return bridgeErr("send_failed", msg, 0);
        }
        bridgeAck = curAck;
        writeAdbMirror(curAck, "PENDING", "-", "");
        return null; // результат придёт в finishRun → resolveBridge
    }

    /** Releases the waiting provider call and mirrors the final result. */
    private void resolveBridge(boolean ok, Entry e, String failReason) {
        long ack = bridgeAck;
        if (ack == 0) return;
        bridgeAck = 0;
        int rc = (e != null) ? e.rc : RC_UNKNOWN;
        String out;
        if (ok) {
            out = e != null && e.out != null ? e.out : "";
        } else {
            out = failReason != null ? failReason : "нет ответа от uid 1000";
            rc = RC_UNKNOWN;
        }
        writeAdbMirror(ack, ok ? "OK" : "FAIL", String.valueOf(rc), out);

        Bundle b = new Bundle();
        b.putString("status", ok ? "ok" : "fail");
        b.putLong("ack", ack);
        b.putInt("rc", rc);
        b.putString("out", out);
        bridgeResult = b;
        CountDownLatch l = bridgeLatch;
        bridgeLatch = null;
        if (l != null) l.countDown();
    }

    /** Registered as BridgeProvider.bridge while the UI is alive. */
    private final BridgeProvider.Bridge bridgeImpl = new BridgeProvider.Bridge() {
        @Override
        public Bundle exec(final String cmd, final int waitSec) {
            if (cmd == null || cmd.trim().isEmpty()) {
                return bridgeErr("empty", "пустая команда", 0);
            }
            if (!prefs.getBoolean("adb_bridge", true)) {
                return bridgeErr("disabled",
                        "мост выключен — включите «Команды по ADB» на странице «Прочее»", 0);
            }
            bridgeResult = null;
            final CountDownLatch latch = new CountDownLatch(1);
            bridgeLatch = latch;
            h.post(new Runnable() {
                @Override
                public void run() {
                    Bundle r;
                    try {
                        r = bridgeSend(cmd);
                    } catch (Throwable t) {
                        r = bridgeErr("error", String.valueOf(t), 0);
                    }
                    if (r != null) {
                        bridgeResult = r;
                        bridgeLatch = null;
                        latch.countDown();
                    }
                }
            });
            try {
                if (latch.await(Math.max(1, waitSec), TimeUnit.SECONDS)) {
                    Bundle r = bridgeResult;
                    if (r != null) return r;
                }
            } catch (InterruptedException ignored) {}
            Bundle b = new Bundle();
            b.putString("status", "pending");
            b.putLong("ack", bridgeAck);
            b.putString("cmd", cmd);
            return b;
        }

        @Override
        public Bundle status() {
            Bundle b = new Bundle();
            b.putString("status", "ok");
            b.putBoolean("main", true);
            b.putBoolean("busy", busy);
            b.putBoolean("bridge", prefs.getBoolean("adb_bridge", true));
            b.putBoolean("keep_alive", prefs.getBoolean("keep_alive", false));
            b.putBoolean("a11y_connected", AutoStartAccessibilityService.isConnected());
            b.putBoolean("a11y_full", prefs.getBoolean("a11y_full", false));
            b.putBoolean("game", isGame());
            b.putString("last_cmd", bridgeLastCmd);
            b.putLong("ack", bridgeAck);
            return b;
        }
    };

    // --------------------------------------------------------------- console
    private void appendStyled(SpannableStringBuilder sb, String text, int color, float sizeSp) {
        int start = sb.length();
        sb.append(text);
        sb.setSpan(new ForegroundColorSpan(color), start, sb.length(),
                SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new AbsoluteSizeSpan(Ui.sp(this, sizeSp)), start, sb.length(),
                SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private void renderLog() {
        if (mainUiState != null) {
            List<ConsoleLogItem> items = new ArrayList<>(entries.size());
            for (Entry e : entries) {
                items.add(new ConsoleLogItem(
                        e.ts,
                        stamp(e.ts),
                        e.status,
                        e.cmd != null ? e.cmd : "",
                        e.out != null ? e.out : "",
                        e.rc,
                        e.rc != RC_UNKNOWN,
                        e.pending,
                        e.failed
                ));
            }
            mainUiState.setLogs(items);
        }
        if (logView == null) return;
        SpannableStringBuilder sb = new SpannableStringBuilder();
        for (Entry e : entries) {
            if (e.status) {
                appendStyled(sb, stamp(e.ts) + " ", Ui.MUTED, 10f);
                appendStyled(sb, e.out + "\n", Ui.MUTED, 11.5f);
            } else {
                String cmd = e.cmd != null && e.cmd.length() > 96
                        ? e.cmd.substring(0, 96) + "…" : String.valueOf(e.cmd);
                appendStyled(sb, stamp(e.ts) + " ", Ui.MUTED, 10f);
                appendStyled(sb, "uid1000", Ui.PROMPT, 11f);
                appendStyled(sb, "$ ", Ui.ACCENT, 12f);
                appendStyled(sb, cmd + "\n", Ui.TEXT, 12f);
                if (e.pending) {
                    appendStyled(sb, "…выполняется\n", Ui.PROMPT, 11f);
                } else if (e.failed) {
                    appendStyled(sb, "нет ответа от uid 1000\n", Ui.ERROR, 11f);
                } else {
                    boolean err = e.rc != RC_UNKNOWN && e.rc != 0;
                    String out = e.out != null ? e.out : "";
                    boolean empty = NO_OUTPUT.equals(out);
                    appendStyled(sb, out + "\n", empty ? Ui.MUTED : (err ? Ui.ERROR : Ui.TEXT),
                            empty ? 11f : 12f);
                    if (e.rc != RC_UNKNOWN) {
                        appendStyled(sb, "rc " + e.rc + "\n", err ? Ui.ERROR : Ui.PROMPT, 10f);
                    }
                }
            }
            sb.append('\n');
        }
        logView.setText(sb, TextView.BufferType.SPANNABLE);
        logScroll.post(new Runnable() {
            @Override public void run() { logScroll.fullScroll(View.FOCUS_DOWN); }
        });
    }

    private void logStatus(String s) {
        Entry e = new Entry();
        e.status = true;
        e.out = s;
        addEntry(e);
    }

    private Entry addEntry(Entry e) {
        entries.add(e);
        while (entries.size() > MAX_ENTRIES) entries.remove(0);
        renderLog();
        return e;
    }

    private Entry lastCommandEntry() {
        for (int i = entries.size() - 1; i >= 0; i--) {
            if (!entries.get(i).status) return entries.get(i);
        }
        return null;
    }

    // -------------------------------------------------------------- decoding
    private String decodeOutput(String base64Output) {
        if (base64Output == null || base64Output.trim().isEmpty()) {
            return "";
        }
        try {
            byte[] data = Base64.decode(base64Output, Base64.DEFAULT);
            return new String(data, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "Ошибка декодирования: " + e.getMessage();
        }
    }

    /** Splits "stdout/stderr + __RC__<n>" into its parts. */
    private static void splitResult(String raw, Entry out) {
        if (raw == null) raw = "";
        Matcher m = RC_PAT.matcher(raw);
        if (m.find()) {
            try {
                out.rc = Integer.parseInt(m.group(1));
            } catch (Exception ignored) {
                out.rc = RC_UNKNOWN;
            }
            raw = raw.substring(0, m.start());
        }
        raw = stripTrailing(raw);
        out.out = raw.isEmpty() ? NO_OUTPUT : raw;
    }

    private static String stripTrailing(String s) {
        int end = s.length();
        while (end > 0 && Character.isWhitespace(s.charAt(end - 1))) end--;
        return s.substring(0, end);
    }

    // ------------------------------------------------------------- file import
    private void pickScriptFile() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("*/*");
        String[] mimeTypes = {"text/plain", "application/x-sh", "text/x-shellscript", "text/*"};
        intent.putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(Intent.createChooser(intent, "Файл со скриптом (.sh / .txt)"),
                    REQ_IMPORT_FILE);
        } catch (Throwable t) {
            toast("Не удалось открыть проводник");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_IMPORT_FILE && resultCode == RESULT_OK
                && data != null && data.getData() != null) {
            importFromFile(data.getData());
        }
        if (requestCode == REQ_PICK_ITZ && resultCode == RESULT_OK
                && data != null && data.getData() != null) {
            stageThemeFile(data.getData());
        }
        if (requestCode == REQ_PICK_FONT && resultCode == RESULT_OK
                && data != null && data.getData() != null) {
            stageFontFile(data.getData());
        }
        if (requestCode == REQ_PICK_ABOUT_IMG && resultCode == RESULT_OK
                && data != null && data.getData() != null) {
            stageAboutPhoto(data.getData());
        }
        if (requestCode == REQ_EXPORT_SETTINGS_PRESET && resultCode == RESULT_OK
                && data != null && data.getData() != null) {
            writeSettingsPresetToUri(data.getData());
        }
        if (requestCode == REQ_IMPORT_SETTINGS_PRESET && resultCode == RESULT_OK
                && data != null && data.getData() != null) {
            readSettingsPresetFromUri(data.getData());
        }
        if (requestCode == REQ_PICK_MODULE && resultCode == RESULT_OK
                && data != null && data.getData() != null) {
            installModuleFromUri(data.getData());
        }
        if (requestCode == REQ_EXPORT_LOGS && resultCode == RESULT_OK
                && data != null && data.getData() != null) {
            writeDiagLogsToUri(data.getData());
        }
    }

    private void exportDiagLogs() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TITLE, DiagLogger.suggestedFileName());
        try {
            startActivityForResult(intent, REQ_EXPORT_LOGS);
        } catch (Throwable t) {
            toast("Error: " + t.getMessage());
        }
    }

    private void writeDiagLogsToUri(final Uri uri) {
        final List<ConsoleLogItem> snapshot = mainUiState != null
                ? new ArrayList<>(mainUiState.getLogs()) : new ArrayList<>();
        new Thread(() -> {
            try {
                String report = DiagLogger.buildReport(Main.this, snapshot);
                try (OutputStream os = cr.openOutputStream(uri)) {
                    if (os == null) throw new IOException("Cannot open output stream");
                    os.write(report.getBytes(StandardCharsets.UTF_8));
                    os.flush();
                }
                h.post(() -> toast(getString(R.string.settings_export_logs_ok)));
            } catch (Throwable t) {
                DiagLogger.log("Diag", "Export failed: " + t);
                h.post(() -> toast("Error: " + t.getMessage()));
            }
        }).start();
    }

    private void installModuleFromUri(Uri uri) {
        openModuleTerminal(getString(R.string.modules_title), "archive", true);
        appendTermLine("- Installing module from zip...");
        try (InputStream is = cr.openInputStream(uri)) {
            if (is == null) throw new IOException("Cannot open file");
            ModuleManager.ModuleInfo m = ModuleManager.installFromZip(this, is);
            if (modulesUiState != null) {
                modulesUiState.setTerminalTitle(m.name);
                modulesUiState.setTerminalSubtitle("v" + m.version + (m.author.isEmpty() ? "" : " · " + m.author));
                modulesUiState.setTerminalRunning(false);
                modulesUiState.setTerminalFailed(false);
            }
            appendTermLine("* " + m.name + " v" + m.version);
            if (!m.author.isEmpty()) appendTermLine("- Author: " + m.author);
            if (!m.description.isEmpty()) appendTermLine("- " + m.description);
            if (!m.overlayPackages.isEmpty()) appendTermLine("- Overlays: " + m.overlayPackages);
            appendTermLine("- Scripts: apply=" + (!m.applyCode.isEmpty()) + ", revert=" + (!m.revertCode.isEmpty()));
            appendTermLine("- Done! Toggle the module switch to activate.");
            refreshModulesList();
        } catch (Throwable t) {
            appendTermLine("! ERROR: " + t.getMessage());
            if (modulesUiState != null) {
                modulesUiState.setTerminalRunning(false);
                modulesUiState.setTerminalFailed(true);
            }
        }
    }

    private void importFromFile(Uri uri) {
        try (InputStream is = getContentResolver().openInputStream(uri);
             BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            int lines = 0;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                // double quotes would break the shell channel: normalise them
                if (line.indexOf('"') >= 0) line = line.replace('"', '\'');
                if (sb.length() > 0 && !sb.toString().endsWith(";")) sb.append(";\n");
                sb.append(line);
                lines++;
            }
            if (sb.length() > 0 && !sb.toString().endsWith(";")) sb.append(";");
            if (cmdInput != null) {
                cmdInput.setText(sb.toString());
                cmdInput.setSelection(cmdInput.getText().length());
            } else if (mainUiState != null) {
                mainUiState.setCommandText(sb.toString());
            }
            toast("Импортировано строк: " + lines);
        } catch (Exception e) {
            logStatus("Ошибка импорта: " + e.getMessage());
        }
    }

    private void pasteFromClipboard() {
        android.content.ClipboardManager clipboard =
                (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (clipboard != null && clipboard.hasPrimaryClip()
                && clipboard.getPrimaryClip().getItemCount() > 0) {
            CharSequence pasteData = clipboard.getPrimaryClip().getItemAt(0).getText();
            if (pasteData != null) {
                if (cmdInput != null) {
                    cmdInput.setText(pasteData);
                    cmdInput.setSelection(cmdInput.getText().length());
                } else if (mainUiState != null) {
                    mainUiState.setCommandText(pasteData.toString());
                }
                toast("Вставлено из буфера");
            }
        }
    }

    // -------------------------------------------------------------- execution
    private void executeCurrentCommand() {
        String raw = cmdInput != null ? cmdInput.getText().toString()
                : (mainUiState != null ? mainUiState.getCommandText() : "");
        executeCommandText(raw);
    }

    private void executeCommandText(String input) {
        String raw = input != null ? input.trim() : "";
        if (raw.isEmpty()) {
            toast("Введите команду");
            return;
        }

        // normalise a multi-line script into a single shell pipeline
        String normalized = raw.replace("\r\n", ";").replace('\n', ';').replace('\r', ';');
        normalized = normalized.replaceAll(";\\s*;", ";");

        if (normalized.indexOf('"') >= 0) {
            normalized = normalized.replace('"', '\'');
            if (cmdInput != null) cmdInput.setText(normalized);
            else if (mainUiState != null) mainUiState.setCommandText(normalized);
        }
        apply(normalized);
    }

    /** Sends the command through the layer-name channel. Returns false if it was not sent. */
    private boolean apply(String cmd) {
        if (busy) return false;

        boolean game = isGame();
        boolean req = prefs.getBoolean("require_game", true);
        if (req && !game && !ChannelService.wakeSocket()) {
            logStatus("GC Tune не в списке игр Game Cube");
            toast("Добавьте GC Tune: Ультраигровой режим → Поддерживаемые игры → Другое");
            refreshStatus();
            return false;
        }

        timeoutSec = prefs.getInt("timeout_sec", 60);
        if (timeoutSec < 3) timeoutSec = 3;
        if (timeoutSec > 90) timeoutSec = 90;

        curAck = ++ackCounter;

        String c = cmd.trim();
        if (!c.endsWith(";") && !c.endsWith("&")) c = c + ";";

        // Re-run self-grants even when the daemon is already alive (e.g. after APK update).
        boolean needGrants = false;
        try {
            if (checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) needGrants = true;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                    && !android.os.Environment.isExternalStorageManager()) needGrants = true;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
                if (pm != null && !pm.isIgnoringBatteryOptimizations(PKG)) needGrants = true;
            }
        } catch (Throwable ignored) {}
        String grantPrefix = needGrants ? SELF_GRANTS : "";

        // Body: output travels through the broadcast extras; the settings
        // value is kept as a fallback channel. The user command itself never
        // contains double quotes (executeCurrentCommand strips them), and the
        // generated parts may quote freely - $( ... ) is parsed as its own
        // context inside the double-quoted layer argument.
        String body = "b=$({ " + grantPrefix + c
                + " echo " + RC_MARK + "$?; } 2>&1 | base64 -w 0 | head -c 8000);"
                + "b=${b:-Cg==};"
                + "se=$( { settings put system " + ACK_KEY + " " + curAck + "\\|$b 2>&1; echo RC$?; } | base64 -w 0);"
                + "se=${se:-Cg==};"
                + "am broadcast -p " + PKG + " -a com.poc.gctune.ACK --ei n " + curAck
                + " --es o $b --es e $se >/dev/null 2>&1";
        boolean daemon = prefs.getBoolean("daemon_on", true);
        String payload = "x$(" + (daemon ? DAEMON_BOOT : "") + body + ")";

        setWinTitle(payload);

        // Publish the runnable body for the uid1000 daemon. Written via the
        // Java API so the shell metacharacters ($(), quotes, spaces) are stored
        // verbatim - no round-trip through a shell-parsed title/layer string,
        // which is what used to truncate the payload and kill the daemon loop.
        // NOTE: this needs WRITE_SECURE_SETTINGS. After an uninstall/reinstall
        // the adb grant is gone, putString throws, we swallow it - and the
        // daemon keeps executing the STALE body (old ack number!) from the
        // previous install. So verify the write and surface the failure.
        boolean published = false;
        try {
            Settings.Secure.putString(cr, "gc_tune_cmd", body);
            published = body.equals(Settings.Secure.getString(cr, "gc_tune_cmd"));
        } catch (Throwable ignored) {}
        if (!published && daemon && ChannelService.wakeSocket()) {
            logStatus("нет WRITE_SECURE_SETTINGS — откройте шторку Game Cube для авто-выдачи");
        }

        Entry e = new Entry();
        e.cmd = c;
        e.pending = true;
        addEntry(e);

        busy = true;
        deadline = System.currentTimeMillis() + timeoutSec * 1000L;
        // service owns the layer, the ACK receiver and the wake retries
        ChannelService.start(this, curAck, PKG + "/" + payload, deadline, daemon);
        refreshStatus();
        return true;
    }

    private void cancelRun() {
        ChannelService.stop(this);
        Entry e = lastCommandEntry();
        if (e != null && e.pending) {
            e.pending = false;
            e.failed = true;
            e.out = null;
        }
        busy = false;
        resolveBridge(false, e, "отменено");
        if (themeRun) {
            themeRun = false;
            hideHint();
            themeStatus("Отменено", Ui.MUTED);
        }
        if (fontThemeRun) {
            fontThemeRun = false;
            hideFontHint();
            fontStatus("Отменено", Ui.MUTED);
        }
        if (stRun) {
            stRun = false;
            hideStHint();
            stStatus("Отменено", Ui.MUTED);
        }
        if (aboutImgRun) {
            aboutImgRun = false;
            hideStHint();
            setAboutImgStatus("Отменено", Ui.MUTED);
        }
        if (compatRun) {
            compatRun = false;
            compatProbeState = CompatProbeState.IDLE;
            refreshCompatAsync();
        }
        if (moduleRun) {
            closeModuleServer();
            moduleRun = false;
            pendingModId = null;
            pendingModDeleteAfter = false;
            appendTermLine("! Cancelled by user.");
            if (modulesUiState != null) {
                modulesUiState.setBusy(false);
                modulesUiState.setShowHint(false);
                modulesUiState.setTerminalRunning(false);
                modulesUiState.setTerminalFailed(true);
            }
        }
        setWinTitle(BENIGN_TITLE);
        renderLog();
        refreshStatus();
    }

    private void finishRun(boolean ok, String blob) {
        DiagLogger.log("Channel", "finishRun ok=" + ok + " bytes=" + (blob == null ? 0 : blob.length()));
        busy = false;
        setWinTitle(BENIGN_TITLE);

        Entry e = lastCommandEntry();
        if (e != null) {
            e.pending = false;
            if (ok) {
                e.failed = false;
                splitResult(decodeOutput(blob), e);
            } else {
                e.failed = true;
                e.out = null;
                e.rc = RC_UNKNOWN;
            }
        }
        renderLog();
        if (themeRun) themeResult(ok, e);
        if (iconsRun) iconsResult(ok, e);
        if (fontThemeRun) fontResult(ok, e);
        if (stRun) settingsThemeResult(ok, e);
        if (aboutImgRun) aboutPhotoResult(ok, e);
        if (customStrRun) customStringsResult(ok, e);
        if (miscRun) miscResult(ok, e);
        if (sysTweaksRun) sysTweaksResult(ok, e);
        if (moduleRun) moduleResult(ok, e);
        if (ok && !compatRun) {
            DeviceCompat.INSTANCE.markVerified(this);
        }
        if (compatRun) {
            compatRun = false;
            String out = e != null && e.out != null ? e.out.trim() : "";
            if (ok && out.contains("uid=1000")) {
                DeviceCompat.INSTANCE.markVerified(this);
                compatProbeState = CompatProbeState.OK_UID1000;
                compatProbeOutput = out;
            } else if (ok) {
                compatProbeState = CompatProbeState.FAILED_WRONG_UID;
                compatProbeOutput = out;
            } else {
                compatProbeState = CompatProbeState.FAILED_NO_RESPONSE;
                compatProbeOutput = "";
            }
            refreshCompatAsync();
        }
        resolveBridge(ok, e, "нет ответа от uid 1000");
        if (!ok) toast("Нет ответа — откройте шторку Game Cube");
        refreshStatus();
    }

    private void setWinTitle(String t) {
        try {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.setTitle(t);
            getWindow().setAttributes(lp);
        } catch (Throwable e) {
            Log.e("GCTune", "title fail: " + e);
        }
    }

    // ------------------------------------------------------------- state
    private boolean isGame() {
        try {
            return PKG.equals(Settings.System.getString(cr, "current_game_package"));
        } catch (Throwable t) {
            return false;
        }
    }

    private void refreshStatus() {
        if (mainUiState != null) {
            mainUiState.setBusy(busy);
            refreshCompatAsync();
        }
        boolean game = isGame();
        if (statusDot == null || statusText == null || runBtn == null) return;

        if (busy) {
            statusDot.setImageDrawable(iconDotOn);
            statusText.setText("выполняется…");
            statusText.setTextColor(Ui.ACCENT);
            runBtn.setImageDrawable(iconStop);
            runBtn.setAlpha(1f);
            setDotPulse(true);
            return;
        }
        setDotPulse(false);

        runBtn.setImageDrawable(iconPlay);
        boolean req = prefs.getBoolean("require_game", true);
        boolean enabled = !req || game;
        runBtn.setEnabled(enabled);
        runBtn.setAlpha(enabled ? 1f : 0.35f);

        if (game) {
            statusDot.setImageDrawable(iconDotOn);
            statusText.setText("в списке игр");
            statusText.setTextColor(Ui.ACCENT);
        } else {
            statusDot.setImageDrawable(iconDotOff);
            statusText.setText("не в списке игр");
            statusText.setTextColor(Ui.MUTED);
        }
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
