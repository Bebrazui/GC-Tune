package com.poc.gctune;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.os.Bundle;
import android.provider.MediaStore;
import android.widget.Toast;

/**
 * Transparent trampoline for Vivo/iQOO double-press power button intents.
 * Mechanism discovered and published by dima2220 in VivoWalletToMirPay:
 * https://github.com/dima2220/VivoWalletToMirPay
 */
public class DoublePowerActivity extends Activity {
    static final String PREFS = "gctune_m3";
    static final String KEY_ENABLED = "double_power_on";
    static final String KEY_MODE = "double_power_mode";
    static final String KEY_PKG = "double_power_pkg";
    static final String KEY_TORCH_ON = "double_power_torch_on";

    static final String MODE_APP = "app";
    static final String MODE_TORCH = "torch";
    static final String MODE_CAMERA = "camera";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        overridePendingTransition(0, 0);
        try {
            SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
            String mode = prefs.getString(KEY_MODE, MODE_APP);
            if (MODE_TORCH.equals(mode)) {
                toggleTorch(prefs);
            } else if (MODE_CAMERA.equals(mode)) {
                Intent cam = new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA);
                cam.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(cam);
            } else {
                String pkg = prefs.getString(KEY_PKG, "");
                if (pkg == null || pkg.trim().isEmpty()) {
                    Toast.makeText(this, R.string.dp_no_app, Toast.LENGTH_SHORT).show();
                } else {
                    Intent launch = getPackageManager().getLaunchIntentForPackage(pkg);
                    if (launch != null) {
                        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                        startActivity(launch);
                    } else {
                        Toast.makeText(this, getString(R.string.dp_app_missing, pkg), Toast.LENGTH_SHORT).show();
                    }
                }
            }
        } catch (Throwable t) {
            DiagLogger.log("DoublePower", "exec failed: " + t.getClass().getSimpleName() + ": " + t.getMessage());
            Toast.makeText(this, R.string.dp_launch_err, Toast.LENGTH_SHORT).show();
        } finally {
            finish();
            overridePendingTransition(0, 0);
        }
    }

    private void toggleTorch(SharedPreferences prefs) throws Exception {
        CameraManager cm = (CameraManager) getSystemService(CAMERA_SERVICE);
        if (cm == null) throw new IllegalStateException("CameraManager is null");
        String targetId = null;
        for (String id : cm.getCameraIdList()) {
            CameraCharacteristics cc = cm.getCameraCharacteristics(id);
            Boolean hasFlash = cc.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
            Integer facing = cc.get(CameraCharacteristics.LENS_FACING);
            if (Boolean.TRUE.equals(hasFlash) && facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) {
                targetId = id;
                break;
            }
        }
        if (targetId == null) {
            for (String id : cm.getCameraIdList()) {
                Boolean hasFlash = cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (Boolean.TRUE.equals(hasFlash)) {
                    targetId = id;
                    break;
                }
            }
        }
        if (targetId == null) throw new IllegalStateException("No flash available");
        boolean next = !prefs.getBoolean(KEY_TORCH_ON, false);
        cm.setTorchMode(targetId, next);
        prefs.edit().putBoolean(KEY_TORCH_ON, next).apply();
    }
}
