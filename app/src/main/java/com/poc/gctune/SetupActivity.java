package com.poc.gctune;

import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Toast;

import androidx.activity.ComponentActivity;

import com.poc.gctune.ui.CompatProbeState;
import com.poc.gctune.ui.CompatSnapshot;
import com.poc.gctune.ui.ComposeHosts;
import com.poc.gctune.ui.DeviceCompat;
import com.poc.gctune.ui.SetupCallbacks;
import com.poc.gctune.ui.SetupUiState;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * First run onboarding: guides the user to add GC Tune to Game Cube
 * and displays live device compatibility diagnostics.
 */
public class SetupActivity extends ComponentActivity {

    private static final String PKG = "com.poc.gctune";
    private static final String GAME_PKG = "com.vivo.gamecube";

    private Handler h;
    private ContentResolver cr;
    private SharedPreferences prefs;
    private final SetupUiState uiState = new SetupUiState();
    private final ExecutorService compatExec = Executors.newSingleThreadExecutor();

    private final Runnable autoJump = new Runnable() {
        @Override
        public void run() {
            if (!isGame()) openGameSettings();
        }
    };

    private final Runnable statusTicker = new Runnable() {
        @Override
        public void run() {
            refreshStatus();
            h.postDelayed(this, 1800L);
        }
    };

    /** "Поддерживаемые игры" screen of Game Cube (exported, verified on device). */
    static Intent gameSettingsIntent() {
        Intent i = new Intent();
        i.setComponent(new ComponentName(GAME_PKG,
                GAME_PKG + ".GameCubeSettings$AddGameActivity"));
        return i;
    }

    /** Fallback: the "Ультраигровой режим" main screen. */
    static Intent gameMainIntent() {
        Intent i = new Intent();
        i.setComponent(new ComponentName(GAME_PKG, GAME_PKG + ".GameCubeMainActivity"));
        return i;
    }

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleHelper.attach(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        h = new Handler(Looper.getMainLooper());
        cr = getContentResolver();
        prefs = getSharedPreferences("gctune_m3", MODE_PRIVATE);

        boolean langChosen = LocaleHelper.isChosen(this);
        if (langChosen && prefs.getBoolean("setup_done", false)) {
            goMain(false);
            return;
        }

        uiState.setShowLangPicker(!langChosen);
        uiState.setSelectedLang(LocaleHelper.effectiveLang(this));

        ComposeHosts.mountSetup(this, uiState, new SetupCallbacks() {
            @Override
            public void onSelectLanguage(String langCode) {
                LocaleHelper.setLang(SetupActivity.this, langCode);
                recreate();
            }

            @Override
            public void onOpenGameCube() {
                openGameSettings();
            }

            @Override
            public void onContinue() {
                if (!LocaleHelper.isChosen(SetupActivity.this)) {
                    LocaleHelper.setLang(SetupActivity.this, LocaleHelper.detectRegionLang());
                }
                prefs.edit().putBoolean("setup_done", true).apply();
                goMain(false);
            }

            @Override
            public void onSkip() {
                if (!LocaleHelper.isChosen(SetupActivity.this)) {
                    LocaleHelper.setLang(SetupActivity.this, LocaleHelper.detectRegionLang());
                }
                prefs.edit().putBoolean("setup_done", true).apply();
                goMain(false);
            }

            @Override
            public void onRunCompatTest() {
                if (!LocaleHelper.isChosen(SetupActivity.this)) {
                    LocaleHelper.setLang(SetupActivity.this, LocaleHelper.detectRegionLang());
                }
                prefs.edit().putBoolean("setup_done", true).apply();
                goMain(true);
            }
        });

        refreshStatus();

        if (langChosen && !prefs.getBoolean("auto_jumped", false)) {
            prefs.edit().putBoolean("auto_jumped", true).apply();
            h.postDelayed(autoJump, 1500L);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
        h.postDelayed(statusTicker, 1200L);
    }

    @Override
    protected void onPause() {
        super.onPause();
        h.removeCallbacks(statusTicker);
        h.removeCallbacks(autoJump);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        compatExec.shutdownNow();
    }

    private void openGameSettings() {
        try {
            startActivity(gameSettingsIntent());
        } catch (Throwable t) {
            try {
                startActivity(gameMainIntent());
            } catch (Throwable t2) {
                Toast.makeText(this, R.string.setup_open_gamecube, Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void goMain(boolean runCompatTest) {
        Intent i = new Intent(this, Main.class);
        if (runCompatTest) i.putExtra("run_compat_test", true);
        startActivity(i);
        finish();
    }

    private boolean isGame() {
        try {
            return PKG.equals(Settings.System.getString(cr, "current_game_package"));
        } catch (Throwable t) {
            return false;
        }
    }

    private void refreshStatus() {
        compatExec.execute(new Runnable() {
            @Override
            public void run() {
                final CompatSnapshot snap = DeviceCompat.INSTANCE.inspect(
                        SetupActivity.this, CompatProbeState.IDLE, "");
                h.post(new Runnable() {
                    @Override
                    public void run() {
                        uiState.setCompat(snap);
                    }
                });
            }
        });
    }
}
