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
import com.poc.gctune.ui.UnfreezeAppItem;
import com.poc.gctune.ui.UnfreezeCallbacks;
import com.poc.gctune.ui.UnfreezeHost;
import com.poc.gctune.ui.UnfreezeUiState;
import com.poc.gctune.ui.SetEditCallbacks;
import com.poc.gctune.ui.SetEditEntry;
import com.poc.gctune.ui.SetEditHost;
import com.poc.gctune.ui.SetEditUiState;
import com.poc.gctune.ui.DoublePowerAppItem;
import com.poc.gctune.ui.DoublePowerCallbacks;
import com.poc.gctune.ui.DoublePowerHost;
import com.poc.gctune.ui.DoublePowerUiState;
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
            + MainDeployHelper.KILL_APK_DAEMON
            + "if [ -f /data/bbkcore/theme/nav_assist.dex ]&&([ -f /data/bbkcore/theme/.gct_nav.on ]||[ -f /data/bbkcore/theme/.gct_apk.on ]||[ -s /data/bbkcore/theme/.gct_unfreeze.uids ]);then "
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
    static final int PAGE_UNFREEZE = 9;
    static final int PAGE_SETEDIT = 10;
    static final int PAGE_DOUBLE_POWER = 11;

    private View shellPage, themePage, iconsPage, settingsPage, miscPage;
    private View customPage, fontPage, settingsThemePage;
        private MainUiState mainUiState;
    private FileInstallUiState themeUiState;
    private FileInstallUiState fontUiState;
    private IconsUiState iconsUiState;
    private SettingsThemeUiState stUiState;
    private MiscUiState miscUiState;
    private ModulesUiState modulesUiState;
    private UnfreezeUiState unfreezeUiState;
    private boolean unfreezeRun = false;
    private SetEditUiState setEditUiState;
    private boolean setEditRun = false;
    private DoublePowerUiState doublePowerUiState;
    private String setEditPendingOp = "";
    private String setEditPendingTable = "system";
    private String setEditPendingKey = "";
    private String unfreezeAction = "";
    private String unfreezeTargetPkg = "";
    private ModuleSessionServer moduleServer;
    private boolean moduleRun = false;
    private String pendingModId = null;
    private boolean pendingModEnable = false;
    private boolean pendingModDeleteAfter = false;
    private boolean compatRun = false;
    private CompatProbeState compatProbeState = CompatProbeState.IDLE;
    private String compatProbeOutput = "";
    private ExecutorService compatExec;
                        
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

        private int getMonetPrimaryColor() { return MainDeployHelper.getMonetPrimaryColor(this); }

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
                case PAGE_UNFREEZE:
                    mountComposeUnfreeze();
                    break;
                case PAGE_SETEDIT:
                    mountComposeSetEdit();
                    break;
                case PAGE_DOUBLE_POWER:
                    mountComposeDoublePower();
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
            boolean queued = apply(MainDeployHelper.settingsPutCmd(scope, key, value)
                    + " 2>&1 && echo FLAG_OK:" + key + " || echo FLAG_FAIL:" + key);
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

    private void mountComposeUnfreeze() {
        unfreezeUiState = new UnfreezeUiState();
        UnfreezeHost.mount(this, unfreezeUiState, new UnfreezeCallbacks() {
            @Override public void onBack() { finish(); }
            @Override public void onRefresh() { refreshUnfreezeStatus(); }
            @Override public void onUnfreezeAll() { runUnfreezeAll(); }
            @Override public void onUnfreezeApp(String pkg, int uid) { runUnfreezeOne(pkg, uid); }
            @Override public void onToggleProtect(String pkg, int uid, boolean protect) {
                toggleUnfreezeProtect(pkg, uid, protect);
            }
        });
        loadUnfreezeApps();
    }

    private void mountComposeSetEdit() {
        setEditUiState = new SetEditUiState();
        SetEditHost.mount(this, setEditUiState, new SetEditCallbacks() {
            @Override public void onBack() { finish(); }
            @Override public void onSelectTable(String table) {
                if (setEditUiState == null) return;
                setEditUiState.setTable(table);
                setEditUiState.setStatusText("");
                setEditUiState.setStatusError(false);
                loadSetEditTable(table);
            }
            @Override public void onRefresh() {
                if (setEditUiState == null) return;
                loadSetEditTable(setEditUiState.getTable());
            }
            @Override public void onPut(String table, String key, String value) {
                runSetEditOp("put", table, key, value);
            }
            @Override public void onDelete(String table, String key) {
                runSetEditOp("delete", table, key, "");
            }
        });
        loadSetEditTable(setEditUiState.getTable());
    }

    private void mountComposeDoublePower() {
        doublePowerUiState = new DoublePowerUiState();
        doublePowerUiState.setEnabled(prefs.getBoolean(DoublePowerActivity.KEY_ENABLED, false));
        doublePowerUiState.setMode(prefs.getString(DoublePowerActivity.KEY_MODE, DoublePowerActivity.MODE_APP));
        doublePowerUiState.setSelectedPkg(prefs.getString(DoublePowerActivity.KEY_PKG, ""));
        DoublePowerHost.mount(this, doublePowerUiState, new DoublePowerCallbacks() {
            @Override public void onBack() { finish(); }
            @Override public void onToggleEnabled(boolean enabled) {
                prefs.edit().putBoolean(DoublePowerActivity.KEY_ENABLED, enabled).apply();
                doublePowerUiState.setEnabled(enabled);
                try {
                    android.content.ComponentName cn = new android.content.ComponentName(
                            Main.this, DoublePowerActivity.class);
                    getPackageManager().setComponentEnabledSetting(
                            cn,
                            enabled
                                    ? android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                                    : android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                            android.content.pm.PackageManager.DONT_KILL_APP
                    );
                    DiagLogger.log("DoublePower", "enabled=" + enabled);
                } catch (Throwable t) {
                    DiagLogger.log("DoublePower", "toggle failed: " + t.getClass().getSimpleName() + ": " + t.getMessage());
                }
            }
            @Override public void onSelectMode(String mode) {
                prefs.edit().putString(DoublePowerActivity.KEY_MODE, mode).apply();
                doublePowerUiState.setMode(mode);
            }
            @Override public void onSelectApp(String pkg) {
                prefs.edit().putString(DoublePowerActivity.KEY_PKG, pkg).apply();
                doublePowerUiState.setSelectedPkg(pkg);
            }
            @Override public void onOpenCredit() {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW,
                            android.net.Uri.parse("https://github.com/dima2220/VivoWalletToMirPay")));
                } catch (Throwable t) {
                    toast("https://github.com/dima2220/VivoWalletToMirPay");
                }
            }
        });
        loadDoublePowerApps();
    }

    private void loadDoublePowerApps() {
        if (doublePowerUiState == null) return;
        doublePowerUiState.setLoadingApps(true);
        new Thread(new Runnable() {
            @Override
            public void run() {
                final java.util.List<DoublePowerAppItem> out = new java.util.ArrayList<>();
                try {
                    android.content.pm.PackageManager pm = getPackageManager();
                    Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
                    java.util.List<android.content.pm.ResolveInfo> ris = pm.queryIntentActivities(q, 0);
                    java.util.HashSet<String> seen = new java.util.HashSet<>();
                    String self = getPackageName();
                    for (android.content.pm.ResolveInfo ri : ris) {
                        if (ri.activityInfo == null) continue;
                        String pkg = ri.activityInfo.packageName;
                        if (pkg == null || pkg.equals(self) || !seen.add(pkg)) continue;
                        String label = ri.loadLabel(pm).toString();
                        android.graphics.Bitmap bmp = null;
                        try {
                            android.graphics.drawable.Drawable d = ri.loadIcon(pm);
                            if (d instanceof android.graphics.drawable.BitmapDrawable) {
                                bmp = ((android.graphics.drawable.BitmapDrawable) d).getBitmap();
                            } else if (d != null) {
                                int sz = 96;
                                bmp = android.graphics.Bitmap.createBitmap(sz, sz, android.graphics.Bitmap.Config.ARGB_8888);
                                android.graphics.Canvas cv = new android.graphics.Canvas(bmp);
                                d.setBounds(0, 0, sz, sz);
                                d.draw(cv);
                            }
                        } catch (Throwable ignored) {}
                        out.add(new DoublePowerAppItem(pkg, label, bmp));
                    }
                    java.util.Collections.sort(out, new java.util.Comparator<DoublePowerAppItem>() {
                        @Override
                        public int compare(DoublePowerAppItem a, DoublePowerAppItem b) {
                            return a.getLabel().compareToIgnoreCase(b.getLabel());
                        }
                    });
                } catch (Throwable t) {
                    DiagLogger.log("DoublePower", "loadApps failed: " + t.getClass().getSimpleName() + ": " + t.getMessage());
                }
                h.post(new Runnable() {
                    @Override
                    public void run() {
                        if (doublePowerUiState == null) return;
                        doublePowerUiState.setApps(out);
                        doublePowerUiState.setLoadingApps(false);
                    }
                });
            }
        }, "gct-dp-apps").start();
    }

    private void loadSetEditTable(final String table) {
        if (setEditUiState == null) return;
        setEditUiState.setLoading(true);
        new Thread(new Runnable() {
            @Override
            public void run() {
                final android.net.Uri uri;
                if ("global".equals(table)) {
                    uri = android.provider.Settings.Global.CONTENT_URI;
                } else if ("secure".equals(table)) {
                    uri = android.provider.Settings.Secure.CONTENT_URI;
                } else {
                    uri = android.provider.Settings.System.CONTENT_URI;
                }
                final java.util.List<SetEditEntry> out = new java.util.ArrayList<>();
                String err = null;
                android.database.Cursor c = null;
                try {
                    c = getContentResolver().query(uri, new String[]{"name", "value"}, null, null, null);
                    if (c != null) {
                        int ni = c.getColumnIndex("name");
                        int vi = c.getColumnIndex("value");
                        while (c.moveToNext()) {
                            String k = ni >= 0 ? c.getString(ni) : null;
                            if (k == null) continue;
                            String v = vi >= 0 ? c.getString(vi) : "";
                            out.add(new SetEditEntry(k, v == null ? "" : v));
                        }
                    }
                    java.util.Collections.sort(out, new java.util.Comparator<SetEditEntry>() {
                        @Override
                        public int compare(SetEditEntry a, SetEditEntry b) {
                            return a.getKey().compareToIgnoreCase(b.getKey());
                        }
                    });
                } catch (Throwable t) {
                    err = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
                } finally {
                    if (c != null) {
                        try { c.close(); } catch (Throwable ignored) {}
                    }
                }
                final String finalErr = err;
                h.post(new Runnable() {
                    @Override
                    public void run() {
                        if (setEditUiState == null || !table.equals(setEditUiState.getTable())) return;
                        setEditUiState.setEntries(out);
                        setEditUiState.setLoading(false);
                        if (finalErr != null) {
                            DiagLogger.log("SetEdit", "load " + table + " failed: " + finalErr);
                            setEditUiState.setStatusError(true);
                            setEditUiState.setStatusText(finalErr);
                        }
                    }
                });
            }
        }, "gct-setedit-load").start();
    }

    private void runSetEditOp(final String op, final String table, final String key, final String value) {
        if (setEditUiState == null) return;
        if (busy) {
            setEditUiState.setStatusError(true);
            setEditUiState.setStatusText(getString(R.string.setedit_working));
            DiagLogger.log("SetEdit", "op skipped (busy) " + op + " " + table + "/" + key);
            return;
        }
        if (!"global".equals(table) && !"secure".equals(table) && !"system".equals(table)) return;
        if (key == null || key.trim().isEmpty()) return;
        final String cleanKey = key.trim();
        final String curHash = assetNavDexSha256();
        final String savedHash = prefs.getString("nav_dex_sha256", "");
        String stagePrefix = "";
        if (curHash != null && !curHash.equals(savedHash)) {
            try {
                java.io.File stage = stageNavDexFile();
                String qStage = MainDeployHelper.singleQuote(stage.getAbsolutePath());
                stagePrefix = "rm -f /data/bbkcore/theme/nav_assist.dex "
                        + "&& cp " + qStage + " /data/bbkcore/theme/nav_assist.dex "
                        + "&& chmod 444 /data/bbkcore/theme/nav_assist.dex "
                        + "&& rm -f " + qStage + "; ";
            } catch (Throwable t) {
                String msg = t.getMessage() != null ? t.getMessage() : "dex stage error";
                DiagLogger.log("SetEdit", "stageNavDex failed: " + msg);
                setEditUiState.setStatusError(true);
                setEditUiState.setStatusText(msg);
                return;
            }
        }
        StringBuilder cmd = new StringBuilder();
        cmd.append(stagePrefix);
        cmd.append("if [ ! -f /data/bbkcore/theme/nav_assist.dex ]; then echo ERR: nav_assist.dex missing; exit 1; fi; ");
        cmd.append("app_process -Xms1m -Xmx16m -Xusejit:false -Djava.class.path=/data/bbkcore/theme/nav_assist.dex / SettingsHelper ");
        cmd.append(MainDeployHelper.singleQuote(op)).append(' ');
        cmd.append(MainDeployHelper.singleQuote(table)).append(' ');
        cmd.append(MainDeployHelper.singleQuote(cleanKey));
        if ("put".equals(op)) {
            cmd.append(' ').append(MainDeployHelper.singleQuote(value == null ? "" : value));
        }
        cmd.append(" 2>&1");

        setEditRun = true;
        setEditPendingOp = op;
        setEditPendingTable = table;
        setEditPendingKey = cleanKey;
        setEditUiState.setBusy(true);
        setEditUiState.setStatusError(false);
        setEditUiState.setStatusText(getString(R.string.setedit_working));
        DiagLogger.log("SetEdit", "exec op=" + op + " " + table + "/" + cleanKey);
        if (!apply(cmd.toString())) {
            setEditRun = false;
            setEditUiState.setBusy(false);
            setEditUiState.setStatusError(true);
            setEditUiState.setStatusText(getString(R.string.setedit_need_channel));
            DiagLogger.log("SetEdit", "channel unavailable for " + op + " " + table + "/" + cleanKey);
        }
    }

    private void setEditResult(boolean ok, Entry e) {
        setEditRun = false;
        if (setEditUiState == null) return;
        setEditUiState.setBusy(false);
        String out = (e != null && e.out != null) ? e.out.trim() : "";
        boolean exactOk = ok && ("OK".equals(out) || out.endsWith("\nOK"));
        if (exactOk) {
            DiagLogger.log("SetEdit", "ok op=" + setEditPendingOp + " " + setEditPendingTable + "/" + setEditPendingKey);
            setEditUiState.setStatusError(false);
            setEditUiState.setStatusText(
                    getString("delete".equals(setEditPendingOp) ? R.string.setedit_deleted : R.string.setedit_saved,
                            setEditPendingTable + "/" + setEditPendingKey)
            );
            loadSetEditTable(setEditPendingTable);
        } else {
            DiagLogger.log("SetEdit", "fail op=" + setEditPendingOp + " " + setEditPendingTable + "/" + setEditPendingKey
                    + " ok=" + ok + " out=" + (out.length() > 160 ? out.substring(0, 160) : out));
            setEditUiState.setStatusError(true);
            setEditUiState.setStatusText(out.isEmpty() ? getString(R.string.setedit_error) : out);
        }
    }

    private java.util.Set<String> loadProtectedUnfreezeSet() {
        java.util.Set<String> stored = prefs.getStringSet("unfreeze_pkgs", null);
        return stored != null ? new java.util.HashSet<>(stored) : new java.util.HashSet<>();
    }

    private void saveProtectedUnfreezeSet(java.util.Set<String> set) {
        prefs.edit().putStringSet("unfreeze_pkgs", new java.util.HashSet<>(set)).apply();
    }

    private void loadUnfreezeApps() {
        if (unfreezeUiState == null) return;
        unfreezeUiState.setLoadingApps(true);
        final java.util.Set<String> prot = loadProtectedUnfreezeSet();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final java.util.List<UnfreezeAppItem> out = new java.util.ArrayList<>();
                try {
                    android.content.pm.PackageManager pm = getPackageManager();
                    java.util.List<android.content.pm.ApplicationInfo> installed = pm.getInstalledApplications(0);
                    for (android.content.pm.ApplicationInfo ai : installed) {
                        if (ai == null || ai.packageName == null) continue;
                        if (PKG.equals(ai.packageName)) continue;
                        boolean isUser = (ai.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) == 0
                                || (ai.flags & android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0;
                        boolean isProt = prot.contains(ai.packageName);
                        if (!isUser && !isProt) continue;
                        String label = ai.packageName;
                        try {
                            CharSequence cs = pm.getApplicationLabel(ai);
                            if (cs != null && cs.length() > 0) label = cs.toString();
                        } catch (Throwable ignored) {}
                        Bitmap iconBmp = null;
                        try {
                            Drawable d = pm.getApplicationIcon(ai);
                            int sz = 96;
                            Bitmap b = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888);
                            Canvas cv = new Canvas(b);
                            d.setBounds(0, 0, sz, sz);
                            d.draw(cv);
                            iconBmp = b;
                        } catch (Throwable ignored) {}
                        out.add(new UnfreezeAppItem(ai.packageName, label, ai.uid, false, isProt, iconBmp));
                    }
                    java.util.Collections.sort(out, new java.util.Comparator<UnfreezeAppItem>() {
                        @Override public int compare(UnfreezeAppItem a, UnfreezeAppItem b) {
                            if (a.getProtected() != b.getProtected()) return a.getProtected() ? -1 : 1;
                            return a.getLabel().compareToIgnoreCase(b.getLabel());
                        }
                    });
                } catch (Throwable ignored) {}
                h.post(new Runnable() {
                    @Override public void run() {
                        if (unfreezeUiState == null) return;
                        unfreezeUiState.setApps(out);
                        unfreezeUiState.setLoadingApps(false);
                        refreshUnfreezeStatus();
                    }
                });
            }
        }, "gct-unfreeze-load").start();
    }

    private void refreshUnfreezeStatus() {
        if (busy || unfreezeUiState == null) return;
        unfreezeRun = true;
        unfreezeAction = "scan";
        unfreezeTargetPkg = "";
        unfreezeUiState.setBusy(true);
        unfreezeUiState.setStatusError(false);
        unfreezeUiState.setStatusText(getString(R.string.unfreeze_scanning));
        String cmd = "echo FROZEN_UIDS=$(grep -l '^1' /sys/fs/cgroup/apps/uid_*/pid_*/cgroup.freeze 2>/dev/null "
                + "| sed -n 's/.*uid_\\([0-9]*\\)\\/.*/\\1/p' | sort -u | tr '\\n' ',')";
        if (!apply(cmd)) {
            unfreezeRun = false;
            unfreezeUiState.setBusy(false);
            unfreezeUiState.setStatusError(true);
            unfreezeUiState.setStatusText(getString(R.string.unfreeze_need_channel));
        }
    }

    private static String unfreezeBoostSnippet(String qp, int uid) {
        return "for f in /sys/fs/cgroup/apps/uid_" + uid + "/pid_*/cgroup.freeze "
                + "/sys/fs/cgroup/apps/uid_" + uid + "/cgroup.freeze; do "
                + "[ -w \"$f\" ] && echo 0 > \"$f\" 2>/dev/null; done; "
                + "cmd deviceidle whitelist +" + qp + " >/dev/null 2>&1; "
                + "cmd appops set " + qp + " RUN_IN_BACKGROUND allow >/dev/null 2>&1; "
                + "cmd appops set " + qp + " RUN_ANY_IN_BACKGROUND allow >/dev/null 2>&1; "
                + "cmd appops set " + qp + " START_FOREGROUND allow >/dev/null 2>&1; "
                + "cmd appops set " + qp + " WAKE_LOCK allow >/dev/null 2>&1; "
                + "am set-standby-bucket " + qp + " active >/dev/null 2>&1; "
                + "am set-inactive " + qp + " false >/dev/null 2>&1; "
                + "pm unsuspend " + qp + " >/dev/null 2>&1; ";
    }

    private void runUnfreezeOne(String pkg, int uid) {
        if (busy || unfreezeUiState == null) return;
        unfreezeRun = true;
        unfreezeAction = "one";
        unfreezeTargetPkg = pkg;
        unfreezeUiState.setBusy(true);
        unfreezeUiState.setStatusError(false);
        unfreezeUiState.setStatusText(getString(R.string.unfreeze_working));
        String qp = MainDeployHelper.singleQuote(pkg);
        String cmd = unfreezeBoostSnippet(qp, uid) + "echo UNFROZE_ONE=" + uid;
        if (!apply(cmd)) {
            unfreezeRun = false;
            unfreezeUiState.setBusy(false);
            unfreezeUiState.setStatusError(true);
            unfreezeUiState.setStatusText(getString(R.string.unfreeze_need_channel));
        }
    }

    private void runUnfreezeAll() {
        if (busy || unfreezeUiState == null) return;
        java.util.List<UnfreezeAppItem> list = unfreezeUiState.getApps();
        StringBuilder sb = new StringBuilder();
        int count = 0;
        for (UnfreezeAppItem it : list) {
            if (!it.getFrozen() && !it.getProtected()) continue;
            count++;
            sb.append(unfreezeBoostSnippet(MainDeployHelper.singleQuote(it.getPkg()), it.getUid()));
        }
        if (count == 0) return;
        sb.append("echo UNFROZE_ALL=").append(count);
        unfreezeRun = true;
        unfreezeAction = "all";
        unfreezeTargetPkg = "";
        unfreezeUiState.setBusy(true);
        unfreezeUiState.setStatusError(false);
        unfreezeUiState.setStatusText(getString(R.string.unfreeze_working));
        if (!apply(sb.toString())) {
            unfreezeRun = false;
            unfreezeUiState.setBusy(false);
            unfreezeUiState.setStatusError(true);
            unfreezeUiState.setStatusText(getString(R.string.unfreeze_need_channel));
        }
    }

    private void toggleUnfreezeProtect(String pkg, int uid, boolean protect) {
        if (busy || unfreezeUiState == null) return;
        java.util.Set<String> prot = loadProtectedUnfreezeSet();
        if (protect) prot.add(pkg);
        else prot.remove(pkg);
        saveProtectedUnfreezeSet(prot);

        java.util.List<UnfreezeAppItem> cur = unfreezeUiState.getApps();
        java.util.List<UnfreezeAppItem> next = new java.util.ArrayList<>(cur.size());
        for (UnfreezeAppItem it : cur) {
            if (it.getPkg().equals(pkg)) {
                next.add(it.copy(it.getPkg(), it.getLabel(), it.getUid(), protect ? false : it.getFrozen(), protect, it.getIcon()));
            } else {
                next.add(it);
            }
        }
        java.util.Collections.sort(next, new java.util.Comparator<UnfreezeAppItem>() {
            @Override public int compare(UnfreezeAppItem a, UnfreezeAppItem b) {
                if (a.getProtected() != b.getProtected()) return a.getProtected() ? -1 : 1;
                if (a.getFrozen() != b.getFrozen()) return a.getFrozen() ? -1 : 1;
                return a.getLabel().compareToIgnoreCase(b.getLabel());
            }
        });
        unfreezeUiState.setApps(next);

        unfreezeRun = true;
        unfreezeAction = "protect";
        unfreezeTargetPkg = pkg;
        unfreezeUiState.setBusy(true);
        unfreezeUiState.setStatusError(false);
        unfreezeUiState.setStatusText(getString(R.string.unfreeze_working));
        String qp = MainDeployHelper.singleQuote(pkg);
        String cmd;
        String uidSync = buildUnfreezeUidsSyncSnippet(next);
        if (protect) {
            cmd = uidSync + unfreezeBoostSnippet(qp, uid) + "echo PROTECT_OK=" + qp;
        } else {
            cmd = uidSync + "cmd deviceidle whitelist -" + qp + " >/dev/null 2>&1; "
                    + "cmd appops set " + qp + " RUN_IN_BACKGROUND default >/dev/null 2>&1; "
                    + "cmd appops set " + qp + " RUN_ANY_IN_BACKGROUND default >/dev/null 2>&1; "
                    + "cmd appops set " + qp + " START_FOREGROUND default >/dev/null 2>&1; "
                    + "cmd appops set " + qp + " WAKE_LOCK default >/dev/null 2>&1; "
                    + "echo UNPROTECT_OK=" + qp;
        }
        if (!apply(cmd)) {
            unfreezeRun = false;
            unfreezeUiState.setBusy(false);
            unfreezeUiState.setStatusError(true);
            unfreezeUiState.setStatusText(getString(R.string.unfreeze_need_channel));
        }
    }

    private String buildUnfreezeUidsSyncSnippet(java.util.List<UnfreezeAppItem> apps) {
        StringBuilder uids = new StringBuilder();
        for (UnfreezeAppItem it : apps) {
            if (it.getProtected() && it.getUid() > 0) {
                uids.append(it.getUid()).append("\\n");
            }
        }
        if (uids.length() == 0) {
            return "rm -f /data/bbkcore/theme/.gct_unfreeze.uids; ";
        }
        String ensureDaemon = "if [ -f /data/bbkcore/theme/nav_assist.dex ]; then "
                + "np=$(pidof app_process app_process64 2>/dev/null); "
                + "alive=0; for _p in $np; do grep -qa NavAssistDaemon /proc/$_p/cmdline 2>/dev/null && alive=1; done; "
                + "if [ $alive = 0 ]; then "
                + "setsid app_process -Xms1m -Xmx16m -Xusejit:false -Djava.class.path=/data/bbkcore/theme/nav_assist.dex / NavAssistDaemon </dev/null >/data/bbkcore/theme/.gct_nav.log 2>&1 & fi; fi; ";
        return "printf '" + uids + "' > /data/bbkcore/theme/.gct_unfreeze.uids; " + ensureDaemon;
    }

    private void unfreezeResult(boolean ok, Entry e) {
        unfreezeRun = false;
        if (unfreezeUiState == null) return;
        unfreezeUiState.setBusy(false);
        if (!ok) {
            DiagLogger.log("Unfreeze", "failed action=" + unfreezeAction + " pkg=" + unfreezeTargetPkg);
            unfreezeUiState.setStatusError(true);
            unfreezeUiState.setStatusText(getString(R.string.unfreeze_need_channel));
            return;
        }
        String out = (e != null && e.out != null) ? e.out : "";
        if ("scan".equals(unfreezeAction)) {
            java.util.HashSet<Integer> frozenUids = new java.util.HashSet<>();
            int idx = out.indexOf("FROZEN_UIDS=");
            if (idx >= 0) {
                String tail = out.substring(idx + "FROZEN_UIDS=".length()).trim();
                int nl = tail.indexOf('\n');
                if (nl >= 0) tail = tail.substring(0, nl);
                for (String tok : tail.split(",")) {
                    String t = tok.trim();
                    if (t.isEmpty()) continue;
                    try { frozenUids.add(Integer.parseInt(t)); } catch (Throwable ignored) {}
                }
            }
            java.util.List<UnfreezeAppItem> cur = unfreezeUiState.getApps();
            java.util.List<UnfreezeAppItem> next = new java.util.ArrayList<>(cur.size());
            int frozenCount = 0;
            for (UnfreezeAppItem it : cur) {
                boolean isF = frozenUids.contains(it.getUid());
                if (isF) frozenCount++;
                next.add(it.copy(it.getPkg(), it.getLabel(), it.getUid(), isF, it.getProtected(), it.getIcon()));
            }
            java.util.Collections.sort(next, new java.util.Comparator<UnfreezeAppItem>() {
                @Override public int compare(UnfreezeAppItem a, UnfreezeAppItem b) {
                    if (a.getProtected() != b.getProtected()) return a.getProtected() ? -1 : 1;
                    if (a.getFrozen() != b.getFrozen()) return a.getFrozen() ? -1 : 1;
                    return a.getLabel().compareToIgnoreCase(b.getLabel());
                }
            });
            unfreezeUiState.setApps(next);
            unfreezeUiState.setStatusError(false);
            unfreezeUiState.setStatusText(getString(R.string.unfreeze_scan_done_fmt, frozenCount));
            DiagLogger.log("Unfreeze", "scan frozen=" + frozenCount);
        } else if ("one".equals(unfreezeAction)) {
            java.util.List<UnfreezeAppItem> cur = unfreezeUiState.getApps();
            java.util.List<UnfreezeAppItem> next = new java.util.ArrayList<>(cur.size());
            for (UnfreezeAppItem it : cur) {
                next.add(it.getPkg().equals(unfreezeTargetPkg)
                        ? it.copy(it.getPkg(), it.getLabel(), it.getUid(), false, it.getProtected(), it.getIcon())
                        : it);
            }
            unfreezeUiState.setApps(next);
            unfreezeUiState.setStatusError(false);
            unfreezeUiState.setStatusText(getString(R.string.unfreeze_done_one_fmt, unfreezeTargetPkg));
        } else if ("all".equals(unfreezeAction)) {
            java.util.List<UnfreezeAppItem> cur = unfreezeUiState.getApps();
            java.util.List<UnfreezeAppItem> next = new java.util.ArrayList<>(cur.size());
            for (UnfreezeAppItem it : cur) {
                next.add(it.getFrozen()
                        ? it.copy(it.getPkg(), it.getLabel(), it.getUid(), false, it.getProtected(), it.getIcon())
                        : it);
            }
            unfreezeUiState.setApps(next);
            unfreezeUiState.setStatusError(false);
            unfreezeUiState.setStatusText(getString(R.string.unfreeze_done_all));
        } else {
            unfreezeUiState.setStatusError(false);
            unfreezeUiState.setStatusText(getString(R.string.unfreeze_done_saved));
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
                        + "&& cp " + MainDeployHelper.singleQuote(stagedZip) + " /data/bbkcore/theme/com.android.settings "
                        + "&& chmod 644 /data/bbkcore/theme/com.android.settings "
                        + "&& rm -f " + MainDeployHelper.singleQuote(stagedZip) + "; ";
                settingsPrefix += "am force-stop com.android.settings >/dev/null 2>&1; ";
                appendTermLine("- Merged com.android.settings overlay (colors + About photo + strings)");
            }
            String streamTok = moduleServer != null ? moduleServer.getToken() : null;
            cmd = settingsPrefix + ModuleManager.buildToggleCommand(this, mod, enable, streamPort, touchesSettings, streamTok);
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
        String navHash = assetNavDexSha256();
        String navVer = (navHash != null && navHash.length() >= 8) ? ("dex-" + navHash.substring(0, 8)) : "dex";
        mainUiState.setNavDaemonVersion(navVer);
        String gcVer = "";
        try {
            gcVer = getPackageManager().getPackageInfo("com.vivo.gamecube", 0).versionName;
        } catch (Throwable ignored) {}
        String eng = (gcVer != null && !gcVer.isEmpty())
                ? ("gctw v2 · Game Cube " + gcVer)
                : "gctw v2";
        mainUiState.setEngineVersion(eng);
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
            public void onOpenUnfreeze() {
                startActivity(new Intent(Main.this, UnfreezeActivity.class));
            }

            @Override
            public void onOpenSetEdit() {
                startActivity(new Intent(Main.this, SetEditActivity.class));
            }

            @Override
            public void onOpenDoublePower() {
                startActivity(new Intent(Main.this, DoublePowerSettingsActivity.class));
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

            @Override
            public void onResetAllChanges() {
                String cmd = MainDeployHelper.buildResetAllChangesCommand(Main.this);
                prefs.edit()
                        .remove("nav_assist_label")
                        .putBoolean("nav_assist_on", false)
                        .apply();
                if (apply(cmd)) {
                    toast(getString(R.string.settings_reset_all_started));
                } else {
                    toast(getString(R.string.settings_reset_all_need_channel));
                }
            }
        });
        mainUiState.setAutoUpdateCheck(AppUpdater.isAutoCheckEnabled(this));
        renderLog();
        refreshCompatAsync();
        if (AppUpdater.shouldAutoCheckNow(this)) {
            checkAppUpdates(false);
        }
        maybeAutoUpdateNavDex();
    }

    private String assetNavDexSha256() {
        try (java.io.InputStream in = getAssets().open("nav_assist.dex")) {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            StringBuilder sb = new StringBuilder(64);
            for (byte b : md.digest()) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private java.io.File stageNavDexFile() throws java.io.IOException {
        java.io.File navDir = getExternalFilesDir(null);
        if (navDir == null) {
            navDir = android.os.Environment.getExternalStoragePublicDirectory(
                    android.os.Environment.DIRECTORY_DOWNLOADS);
        }
        if (!navDir.exists()) navDir.mkdirs();
        java.io.File stage = new java.io.File(navDir, ".gct_nav.dex");
        try (java.io.InputStream in = getAssets().open("nav_assist.dex");
             java.io.FileOutputStream fos = new java.io.FileOutputStream(stage)) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
        }
        return stage;
    }

    private void maybeAutoUpdateNavDex() {
        if (!prefs.getBoolean("daemon_on", true)) return;
        final String curHash = assetNavDexSha256();
        if (curHash == null) return;
        final String savedHash = prefs.getString("nav_dex_sha256", "");
        if (curHash.equals(savedHash)) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                if (!ChannelService.wakeSocket()) return;
                final java.io.File stage;
                try {
                    stage = stageNavDexFile();
                } catch (Throwable t) {
                    DiagLogger.log("NavDex", "stageNavDex failed: " + t.getClass().getSimpleName() + ": " + t.getMessage());
                    return;
                }
                final String qStage = MainDeployHelper.singleQuote(stage.getAbsolutePath());
                final String cmd = "if [ -f /data/bbkcore/theme/.gct_nav.on ] || [ -f /data/bbkcore/theme/.gct_apk.on ] || [ -s /data/bbkcore/theme/.gct_unfreeze.uids ]; then "
                        + MainDeployHelper.KILL_NAV_DAEMON + "sleep 0.4; "
                        + "rm -f /data/bbkcore/theme/nav_assist.dex "
                        + "&& cp " + qStage + " /data/bbkcore/theme/nav_assist.dex "
                        + "&& chmod 444 /data/bbkcore/theme/nav_assist.dex "
                        + "&& rm -f " + qStage + "; "
                        + "setsid app_process -Xms1m -Xmx16m -Xusejit:false -Djava.class.path=/data/bbkcore/theme/nav_assist.dex / NavAssistDaemon "
                        + "</dev/null >/data/bbkcore/theme/.gct_nav.log 2>&1 & "
                        + "echo NAV_DEX_UPDATED; "
                        + "else rm -f " + qStage + "; echo NAV_DEX_SKIP; fi";
                h.post(new Runnable() {
                    @Override
                    public void run() {
                        if (busy || isFinishing() || isDestroyed()) return;
                        if (apply(cmd)) {
                            prefs.edit().putString("nav_dex_sha256", curHash).apply();
                            DiagLogger.log("NavDex", "auto-update queued sha=" + curHash.substring(0, 12));
                        }
                    }
                });
            }
        }, "gct-nav-upd").start();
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
                        mainUiState.setUpdateBannerDismissed(false);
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

        private String copyToDownloads(Uri src, String name) throws Exception { long[] out = {stagedBytes}; String r = MainCommandsHelper.copyToDownloads(this, src, name, STAGE_DIR, out); stagedBytes = out[0]; return r; }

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
        themeStatus(getString(R.string.chan_cmd_sent_game), Ui.ACCENT);
        showHint();
        if (!apply(themeCommand())) {
            themeRun = false;
            hideHint();
            themeStatus("GC Tune не в списке игр — добавьте приложение и повторите", Ui.ERROR);
        }
    }

        private String themeCommand() { return MainCommandsHelper.themeCommand(PKG, STAGE_DIR, STAGE_NAME, stagedPath, stagedMd5); }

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

    
    
    private interface IntSetter { void set(int v); }

    
    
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
        iconsDesat = 100;
        iconsLighten = 0;
        iconsStrength = 100;
        iconsScale = 100;
        iconsFgScale = 76;
        iconsRadius = 25;
        iconsShape = IconsTinter.SHAPE_ROUNDED;
        if (iconsUiState != null) {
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
                    File srcDialer = new File(dir, "com.android.dialer.png");
                    if (!srcDialer.exists()) srcDialer = new File(dir, "com.android.contacts.png");
                    if (!dialer.exists() && srcDialer.exists()) {
                        java.io.FileInputStream in = new java.io.FileInputStream(srcDialer);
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
            try {
                Settings.System.putInt(getContentResolver(), "theme_icons_style_explore", 1);
            } catch (Throwable ignored) {}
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
            int val = Integer.parseInt(old.trim());
            Settings.Global.putInt(getContentResolver(), "theme_icons_style_explore", val);
            try {
                Settings.System.putInt(getContentResolver(), "theme_icons_style_explore", val);
            } catch (Throwable ignored) {}
            int originSize = (iconsScale <= 70) ? 0 : (iconsScale <= 95 ? 1 : (iconsScale <= 125 ? 2 : 3));
            try {
                Settings.System.putInt(getContentResolver(), "current_desktop_iconsize", originSize);
                Settings.System.putInt(getContentResolver(), "deform_icons_size_explore", originSize);
            } catch (Throwable ignored) {}
        } catch (Throwable ignored) {
        }
    }

        private String iconsCommand() { return MainCommandsHelper.iconsCommand(this, iconsColor); }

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

    
    
    /** Material 3 Expressive styled Switch across the app. */
    private void tintSwitch(MaterialSwitch sw) {
        Ui.applyM3Switch(sw);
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

        private static int blendArgb(int base, int overlay, float ratio) { return MainThemeHelper.blendArgb(base, overlay, ratio); }

        private static void appendXmlColor(StringBuilder sb, String name, int argb) { MainThemeHelper.appendXmlColor(sb, name, argb); }

        private static String escapeXmlText(String s) { return MainThemeHelper.escapeXmlText(s); }

        private static byte[] readFileBytes(File f) throws IOException { return MainThemeHelper.readFileBytes(f); }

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

        private String buildSettingsThemeXml() { return MainThemeHelper.buildSettingsThemeXml(this, prefs, stColor, collectSettingsStrings()); }

        private String stageUnifiedSettingsThemeZip() throws IOException { return MainThemeHelper.stageUnifiedSettingsThemeZip(this, prefs, STAGE_DIR, buildSettingsThemeXml()); }

        private String buildSettingsDeployCommand(String stagedZip, String settingsAction, String marker) { return MainDeployHelper.buildSettingsDeployCommand(stagedZip, settingsAction, marker); }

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

        private java.util.List<String[]> resolveAboutImgTargets() { return MainDeployHelper.resolveAboutImgTargets(this); }

        private static void putZipBytes(ZipOutputStream zos, java.util.Set<String> written, String entryName, byte[] data) throws IOException { MainThemeHelper.putZipBytes(zos, written, entryName, data); }

        private static byte[] bytesForImageExt(String name, byte[] png, byte[] webp, byte[] jpg) { return MainThemeHelper.bytesForImageExt(name, png, webp, jpg); }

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

        private String stagePackageThemeZip(String pkg, boolean includeTint) throws IOException { return MainThemeHelper.stagePackageThemeZip(this, STAGE_DIR, pkg, includeTint, stColor, customStrPrefs(pkg), modOverlayOverrideOn, modOverlayOverrideId); }

        private String buildPackageDeployCommand(String pkg, String stagedZip, String marker) { return MainDeployHelper.buildPackageDeployCommand(pkg, stagedZip, marker); }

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
        fontStatus(getString(R.string.chan_cmd_sent_game), Ui.ACCENT);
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

        private String copyFontToDownloads(Uri src) throws Exception { return MainCommandsHelper.copyFontToDownloads(this, cr, src, FONT_STAGE_DIR, FONT_STAGE_NAME); }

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
                + MainDeployHelper.settingsPutCmd("system", "vivo_game_keep_alive", "1") + " >/dev/null 2>&1;"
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

        private String resolveMictsComponent() { return MainAssistantHelper.resolveMictsComponent(this); }

        private java.util.List<com.poc.gctune.ui.AssistantOptionItem> buildAssistantOptions() { return MainAssistantHelper.buildAssistantOptions(this); }

        private void showCustomAppPicker() { MainAssistantHelper.showCustomAppPicker(this, new MainAssistantHelper.TargetCallback() { @Override public void onPick(String p, String t, String l) { applySystemAssistant(p, t, l); } }); }

        private void showCustomIntentDialog() { MainAssistantHelper.showCustomIntentDialog(this, prefs, new MainAssistantHelper.TargetCallback() { @Override public void onPick(String p, String t, String l) { applySystemAssistant(p, t, l); } }); }

        private void pickSystemAssistant() { MainAssistantHelper.pickSystemAssistant(this, new MainAssistantHelper.TargetCallback() { @Override public void onPick(String p, String t, String l) { applySystemAssistant(p, t, l); } }, new Runnable() { @Override public void run() { restoreStockAssistant(); } }); }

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
                + MainDeployHelper.settingsPutCmd("global", "system_navigation_wake_up_switch", "1") + " 2>&1; "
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
            java.io.File stage;
            try {
                stage = stageNavDexFile();
            } catch (Throwable t) {
                String msg = "Ошибка распаковки nav_assist.dex: " + t.getMessage();
                if (miscUiState != null) miscUiState.setAssistStatus(msg);
                if (miscAssistStatus != null) {
                    miscAssistStatus.setText(msg);
                    miscAssistStatus.setTextColor(Ui.ERROR);
                }
                return;
            }
            String qStage = MainDeployHelper.singleQuote(stage.getAbsolutePath());
            String cmd = MainDeployHelper.KILL_NAV_DAEMON + "sleep 0.4; "
                    + "rm -f /data/bbkcore/theme/nav_assist.dex "
                    + "&& cp " + qStage + " /data/bbkcore/theme/nav_assist.dex "
                    + "&& chmod 444 /data/bbkcore/theme/nav_assist.dex "
                    + "&& touch /data/bbkcore/theme/.gct_nav.on "
                    + "&& rm -f " + qStage + "; "
                    + "cur_a=$(settings get secure assistant 2>/dev/null); "
                    + "cur_v=$(settings get secure voice_interaction_service 2>/dev/null); "
                    + "if [ \"$cur_a\" = \"com.google.android.googlequicksearchbox/com.google.android.voiceinteraction.GsaVoiceInteractionService\" ] && { [ -z \"$cur_v\" ] || [ \"$cur_v\" = \"null\" ]; }; then "
                    + MainDeployHelper.settingsPutCmd("secure", "voice_interaction_service", "com.google.android.googlequicksearchbox/com.google.android.voiceinteraction.GsaVoiceInteractionService") + " >/dev/null 2>&1; fi; "
                    + "setsid app_process -Xms1m -Xmx16m -Xusejit:false -Djava.class.path=/data/bbkcore/theme/nav_assist.dex / NavAssistDaemon "
                    + "</dev/null >/data/bbkcore/theme/.gct_nav.log 2>&1 & "
                    + "sleep 0.8; cat /data/bbkcore/theme/.gct_nav.log 2>&1";
            if (apply(cmd)) {
                String curHash = assetNavDexSha256();
                if (curHash != null) prefs.edit().putString("nav_dex_sha256", curHash).apply();
                if (miscUiState != null) miscUiState.setAssistStatus("Запускаю нативный перехват полоски…");
                if (miscAssistStatus != null) {
                    miscAssistStatus.setText("Запускаю нативный перехват полоски…");
                    miscAssistStatus.setTextColor(Ui.ACCENT);
                }
            }
        } else {
            String cmd = "rm -f /data/bbkcore/theme/.gct_nav.on /data/bbkcore/theme/.gct_nav.pid; "
                    + "if [ ! -f /data/bbkcore/theme/.gct_apk.on ]; then "
                    + MainDeployHelper.KILL_NAV_DAEMON + "fi; "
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
        boolean isAssistantTarget = !target.startsWith("app:")
                && !target.startsWith("intent:")
                && !"none".equals(target)
                && pkg != null && pkg.contains(".");
        if (isAssistantTarget) {
            if ("com.google.android.googlequicksearchbox".equals(pkg)) {
                sb.append("for gp in com.google.android.gms com.google.android.gsf; do ");
                sb.append("pm list packages -d 2>/dev/null | grep -qx \"package:$gp\" && { pm enable \"$gp\" >/dev/null 2>&1 && echo GMS_ENABLED=$gp; }; done; ");
            }
            sb.append("cmd role remove-role-holder --user 0 android.app.role.ASSISTANT ").append(pkg).append(" >/dev/null 2>&1; ");
            sb.append("cmd role clear-role-holders --user 0 android.app.role.ASSISTANT 2>&1; ");
            sb.append("sleep 0.3; ");
            sb.append("cmd role add-role-holder --user 0 android.app.role.ASSISTANT ").append(pkg).append(" 2>&1; ");
            if ("com.google.android.googlequicksearchbox".equals(pkg)) {
                String gsaVis = "com.google.android.googlequicksearchbox/com.google.android.voiceinteraction.GsaVoiceInteractionService";
                sb.append(MainDeployHelper.settingsPutCmd("secure", "assistant", gsaVis)).append(" >/dev/null 2>&1; ");
                sb.append(MainDeployHelper.settingsPutCmd("secure", "voice_interaction_service", gsaVis)).append(" >/dev/null 2>&1; ");
            }
            sb.append("echo ROLE_HOLDER=$(cmd role get-role-holders --user 0 android.app.role.ASSISTANT 2>/dev/null); ");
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
        final String nonce = ChannelService.newNonce();
        // Truncate command output BEFORE base64 so base64 is valid and RC_MARK is never cut off.
        String body = "b=$({ __raw=$({ " + grantPrefix + c
                + " } 2>&1); __r=$?; printf '%s' \"$__raw\" | head -c 5500; echo; echo " + RC_MARK + "$__r; } | base64 -w 0);"
                + "b=${b:-Cg==};"
                + "se=$( { settings put system " + ACK_KEY + " " + curAck + "\\|$b 2>&1; echo RC$?; } | base64 -w 0);"
                + "se=${se:-Cg==};"
                + "am broadcast -p " + PKG + " -a com.poc.gctune.ACK --ei n " + curAck
                + " --es t " + nonce + " --es o $b --es e $se >/dev/null 2>&1";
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
        if (!published) {
            logStatus(getString(R.string.chan_no_write_secure));
            DiagLogger.log("Channel", "gc_tune_cmd publish failed (no WRITE_SECURE_SETTINGS)");
        }

        Entry e = new Entry();
        e.cmd = c;
        e.pending = true;
        addEntry(e);

        busy = true;
        deadline = System.currentTimeMillis() + timeoutSec * 1000L;
        // service owns the layer, the ACK receiver and the wake retries
        ChannelService.start(this, curAck, PKG + "/" + payload, deadline, daemon, nonce);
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
        if (unfreezeRun) unfreezeResult(ok, e);
        if (setEditRun) setEditResult(ok, e);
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
        if (!ok) toast(getString(R.string.chan_no_response));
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
