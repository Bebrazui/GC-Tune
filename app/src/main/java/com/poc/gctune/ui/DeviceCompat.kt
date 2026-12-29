package com.poc.gctune.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PriorityHigh
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import com.poc.gctune.ChannelService
import com.poc.gctune.DiagLogger
import com.poc.gctune.R
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class CompatProbeState {
    IDLE,
    RUNNING,
    OK_UID1000,
    FAILED_NO_RESPONSE,
    FAILED_WRONG_UID,
}

enum class CompatVerdict {
    HARD_UNSUPPORTED,
    CHECKING,
    READY,
    NO_RESPONSE,
    VERIFIED_IDLE,
    NEEDS_GAME_MODE,
    READY_TO_TEST,
}

enum class CompatBlocker(val critical: Boolean) {
    NO_GAMECUBE(true),
    GAMECUBE_WRONG_UID(true),
    GAMECUBE_UNSUPPORTED_VERSION(true),
    PROBE_WRONG_UID(true),
    NO_WRITE_SECURE(true),
    DAEMON_DISABLED(true),
    NOT_IN_GAME_LIST(true),
    OTHER_GAME_ACTIVE(true),
    PROBE_NO_RESPONSE(true),
    DAEMON_SLEEPING(false),
    BATTERY_RESTRICTED(false),
    NOTIFICATIONS_BLOCKED(false),
    NO_ALL_FILES(false),
    PARTIAL_STORAGE(false),
    ACCESSIBILITY_OFF(false),
}

data class CompatSnapshot(
    val deviceSummary: String = "",
    val securityPatch: String = "",
    val gameCubeInstalled: Boolean = false,
    val gameCubeVersion: String = "",
    val gameCubeVersionCode: Long = 0L,
    val gameCubeUid: Int = -1,
    val inGameMode: Boolean = false,
    val currentGamePkg: String = "",
    val daemonAlive: Boolean = false,
    val daemonEnabled: Boolean = true,
    val requireGame: Boolean = true,
    val hasWriteSecure: Boolean = false,
    val hasAllFilesAccess: Boolean = false,
    val stagingWritable: Boolean = false,
    val accessibilityEnabled: Boolean = false,
    val notificationsEnabled: Boolean = true,
    val ignoringBatteryOpt: Boolean = true,
    val hasGcTuneCmd: Boolean = false,
    val hasGcTuneAck: Boolean = false,
    val gcTuneAckRaw: String = "",
    val lastVerifiedMs: Long = 0L,
    val probeState: CompatProbeState = CompatProbeState.IDLE,
    val probeOutput: String = "",
    val blockers: List<CompatBlocker> = emptyList(),
    val primaryBlocker: CompatBlocker? = null,
)

object DeviceCompat {
    private const val PKG = "com.poc.gctune"
    private const val GAME_PKG = "com.vivo.gamecube"
    private const val PREFS_NAME = "gctune_m3"
    private const val KEY_LAST_UID1000_OK = "last_uid1000_ok_ms"
    private const val ACCESS_SERVICE = "com.poc.gctune/com.poc.gctune.AutoStartAccessibilityService"

    @Volatile
    private var lastLoggedSignature: String = ""

    fun markVerified(context: Context) {
        try {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putLong(KEY_LAST_UID1000_OK, System.currentTimeMillis())
                .apply()
        } catch (_: Throwable) {
        }
    }

    /**
     * Supported Game Cube window: 15.0.00 <= version < 15.0.09.01 (strictly exclusive).
     * 14.x does not trigger the channel; 15.0.09.01_ex / 15.0.09.02_de+ removed /system/bin/sh.
     */
    fun isSupportedGameCubeVersion(versionName: String, versionCode: Long): Boolean {
        val nums = Regex("\\d+").findAll(versionName).map { it.value.toIntOrNull() ?: 0 }.toList()
        if (nums.size >= 2) {
            val a = nums[0]
            val b = nums[1]
            val c = nums.getOrElse(2) { 0 }
            val d = nums.getOrElse(3) { 0 }
            if (a != 15 || b != 0) return false
            return c < 9 || (c == 9 && d < 1)
        }
        return versionCode in 1500000L until 1500901L
    }

    fun resolveVerdict(snapshot: CompatSnapshot): CompatVerdict {
        val unsupportedVer = snapshot.gameCubeInstalled &&
            !isSupportedGameCubeVersion(snapshot.gameCubeVersion, snapshot.gameCubeVersionCode)
        val hardUnsupported = !snapshot.gameCubeInstalled ||
            (snapshot.gameCubeUid != -1 && snapshot.gameCubeUid != 1000) ||
            unsupportedVer ||
            snapshot.probeState == CompatProbeState.FAILED_WRONG_UID
        return when {
            hardUnsupported -> CompatVerdict.HARD_UNSUPPORTED
            snapshot.probeState == CompatProbeState.RUNNING -> CompatVerdict.CHECKING
            snapshot.probeState == CompatProbeState.OK_UID1000 || snapshot.daemonAlive -> CompatVerdict.READY
            snapshot.probeState == CompatProbeState.FAILED_NO_RESPONSE -> CompatVerdict.NO_RESPONSE
            snapshot.lastVerifiedMs > 0L -> CompatVerdict.VERIFIED_IDLE
            snapshot.requireGame && !snapshot.inGameMode -> CompatVerdict.NEEDS_GAME_MODE
            else -> CompatVerdict.READY_TO_TEST
        }
    }

    fun inspect(
        context: Context,
        probeState: CompatProbeState = CompatProbeState.IDLE,
        probeOutput: String = "",
    ): CompatSnapshot {
        val deviceSummary = buildDeviceSummary()
        val patch = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) Build.VERSION.SECURITY_PATCH else ""

        var gcInstalled = false
        var gcVer = ""
        var gcCode = 0L
        var gcUid = -1
        try {
            val pi = context.packageManager.getPackageInfo(GAME_PKG, 0)
            gcInstalled = true
            gcVer = pi.versionName ?: "?"
            gcCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pi.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                pi.versionCode.toLong()
            }
            gcUid = pi.applicationInfo?.uid ?: -1
        } catch (_: Throwable) {
            gcInstalled = false
        }

        val prefs = try {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        } catch (_: Throwable) {
            null
        }
        val daemonEnabled = prefs?.getBoolean("daemon_on", true) ?: true
        val requireGame = prefs?.getBoolean("require_game", true) ?: true
        val lastVerifiedMs = prefs?.getLong(KEY_LAST_UID1000_OK, 0L) ?: 0L

        val cr = context.contentResolver
        val currentGamePkg = try {
            Settings.System.getString(cr, "current_game_package")?.trim().orEmpty()
        } catch (_: Throwable) {
            ""
        }
        val inGame = PKG == currentGamePkg

        val daemonAlive = ChannelService.wakeSocket()

        val hasWriteSecure = try {
            context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) ==
                PackageManager.PERMISSION_GRANTED
        } catch (_: Throwable) {
            false
        }

        val hasGcTuneCmd = try {
            !Settings.Secure.getString(cr, "gc_tune_cmd").isNullOrEmpty()
        } catch (_: Throwable) {
            false
        }

        val gcTuneAckRaw = try {
            Settings.System.getString(cr, "gc_tune_ack")?.trim().orEmpty()
        } catch (_: Throwable) {
            ""
        }
        val hasGcTuneAck = gcTuneAckRaw.isNotEmpty()

        val hasAllFilesAccess = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Environment.isExternalStorageManager()
            } else {
                context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                    PackageManager.PERMISSION_GRANTED
            }
        } catch (_: Throwable) {
            false
        }

        val stagingWritable = try {
            val dir = context.getExternalFilesDir(null)
            if (dir != null) {
                if (!dir.exists()) dir.mkdirs()
                val probe = File(dir, ".gct_write_probe")
                val ok = probe.createNewFile() || probe.exists()
                if (ok) probe.delete()
                ok
            } else {
                false
            }
        } catch (_: Throwable) {
            false
        }

        val accessibilityEnabled = try {
            val enabled = Settings.Secure.getString(
                cr,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ).orEmpty()
            enabled.contains(ACCESS_SERVICE) || enabled.contains("AutoStartAccessibilityService")
        } catch (_: Throwable) {
            false
        }

        val notificationsEnabled = try {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        } catch (_: Throwable) {
            true
        }

        val ignoringBatteryOpt = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                pm?.isIgnoringBatteryOptimizations(PKG) ?: true
            } else {
                true
            }
        } catch (_: Throwable) {
            true
        }

        val blockers = buildList {
            if (!gcInstalled) {
                add(CompatBlocker.NO_GAMECUBE)
            } else if (gcUid != -1 && gcUid != 1000) {
                add(CompatBlocker.GAMECUBE_WRONG_UID)
            } else if (!isSupportedGameCubeVersion(gcVer, gcCode)) {
                add(CompatBlocker.GAMECUBE_UNSUPPORTED_VERSION)
            }
            if (probeState == CompatProbeState.FAILED_WRONG_UID) {
                add(CompatBlocker.PROBE_WRONG_UID)
            }
            if (!hasWriteSecure) {
                add(CompatBlocker.NO_WRITE_SECURE)
            }
            if (!daemonEnabled) {
                add(CompatBlocker.DAEMON_DISABLED)
            }
            if (requireGame && !inGame && !daemonAlive) {
                if (currentGamePkg.isNotEmpty()) {
                    add(CompatBlocker.OTHER_GAME_ACTIVE)
                } else {
                    add(CompatBlocker.NOT_IN_GAME_LIST)
                }
            }
            if (probeState == CompatProbeState.FAILED_NO_RESPONSE) {
                add(CompatBlocker.PROBE_NO_RESPONSE)
            } else if (!daemonAlive && gcInstalled && (gcUid == -1 || gcUid == 1000)) {
                add(CompatBlocker.DAEMON_SLEEPING)
            }
            if (!ignoringBatteryOpt) {
                add(CompatBlocker.BATTERY_RESTRICTED)
            }
            if (!notificationsEnabled) {
                add(CompatBlocker.NOTIFICATIONS_BLOCKED)
            }
            if (!hasAllFilesAccess && !stagingWritable) {
                add(CompatBlocker.NO_ALL_FILES)
            } else if (!hasAllFilesAccess) {
                add(CompatBlocker.PARTIAL_STORAGE)
            }
            if (!accessibilityEnabled) {
                add(CompatBlocker.ACCESSIBILITY_OFF)
            }
        }

        val primaryBlocker = blockers.firstOrNull {
            it.critical && !(it == CompatBlocker.NO_WRITE_SECURE && lastVerifiedMs == 0L)
        }
            ?: blockers.firstOrNull { it == CompatBlocker.DAEMON_SLEEPING && !daemonAlive }
            ?: blockers.firstOrNull()

        val snap = CompatSnapshot(
            deviceSummary = deviceSummary,
            securityPatch = patch,
            gameCubeInstalled = gcInstalled,
            gameCubeVersion = gcVer,
            gameCubeVersionCode = gcCode,
            gameCubeUid = gcUid,
            inGameMode = inGame,
            currentGamePkg = currentGamePkg,
            daemonAlive = daemonAlive,
            daemonEnabled = daemonEnabled,
            requireGame = requireGame,
            hasWriteSecure = hasWriteSecure,
            hasAllFilesAccess = hasAllFilesAccess,
            stagingWritable = stagingWritable,
            accessibilityEnabled = accessibilityEnabled,
            notificationsEnabled = notificationsEnabled,
            ignoringBatteryOpt = ignoringBatteryOpt,
            hasGcTuneCmd = hasGcTuneCmd,
            hasGcTuneAck = hasGcTuneAck,
            gcTuneAckRaw = gcTuneAckRaw,
            lastVerifiedMs = lastVerifiedMs,
            probeState = probeState,
            probeOutput = probeOutput,
            blockers = blockers,
            primaryBlocker = primaryBlocker,
        )

        val sig = "${resolveVerdict(snap)}|${blockers.joinToString(",")}"
        if (sig != lastLoggedSignature) {
            lastLoggedSignature = sig
            DiagLogger.log(
                "Compat",
                "verdict=${resolveVerdict(snap)} primary=$primaryBlocker blockers=${blockers.joinToString(",")}" +
                    " daemon=$daemonAlive daemonOn=$daemonEnabled reqGame=$requireGame inGame=$inGame" +
                    " writeSecure=$hasWriteSecure cmdPresent=$hasGcTuneCmd ackPresent=$hasGcTuneAck" +
                    " batteryOk=$ignoringBatteryOpt notifOk=$notificationsEnabled" +
                    " allFiles=$hasAllFilesAccess staging=$stagingWritable access=$accessibilityEnabled",
            )
        }

        return snap
    }

    private fun buildDeviceSummary(): String {
        val osName = sysProp("ro.vivo.os.name")
        val osVer = sysProp("ro.vivo.os.version")
        val osPart = when {
            osName.isNotEmpty() && osVer.isNotEmpty() -> "$osName $osVer"
            osName.isNotEmpty() -> osName
            else -> "Android ${Build.VERSION.RELEASE}"
        }
        return "${Build.MODEL} / $osPart"
    }

    private fun sysProp(key: String): String {
        return try {
            val cls = Class.forName("android.os.SystemProperties")
            val get = cls.getMethod("get", String::class.java, String::class.java)
            (get.invoke(null, key, "") as? String)?.trim().orEmpty()
        } catch (_: Throwable) {
            ""
        }
    }
}

@Composable
private fun blockerText(blocker: CompatBlocker, snapshot: CompatSnapshot): String {
    return when (blocker) {
        CompatBlocker.NO_GAMECUBE -> stringResource(R.string.compat_sub_no_gamecube)
        CompatBlocker.GAMECUBE_WRONG_UID -> stringResource(R.string.compat_sub_not_uid1000, snapshot.gameCubeUid)
        CompatBlocker.GAMECUBE_UNSUPPORTED_VERSION -> stringResource(
            R.string.compat_sub_unsupported_gc_ver,
            snapshot.gameCubeVersion.ifEmpty { snapshot.gameCubeVersionCode.toString() },
        )
        CompatBlocker.PROBE_WRONG_UID -> stringResource(R.string.compat_sub_wrong_uid)
        CompatBlocker.NO_WRITE_SECURE -> stringResource(R.string.compat_blocker_no_write_secure)
        CompatBlocker.DAEMON_DISABLED -> stringResource(R.string.compat_blocker_daemon_off)
        CompatBlocker.NOT_IN_GAME_LIST -> stringResource(R.string.compat_sub_add_game)
        CompatBlocker.OTHER_GAME_ACTIVE -> stringResource(R.string.compat_sub_other_game, snapshot.currentGamePkg)
        CompatBlocker.PROBE_NO_RESPONSE -> {
            if (snapshot.lastVerifiedMs > 0L) {
                stringResource(R.string.compat_sub_no_response_verified)
            } else {
                stringResource(R.string.compat_sub_no_response)
            }
        }
        CompatBlocker.DAEMON_SLEEPING -> stringResource(R.string.compat_blocker_daemon_sleeping)
        CompatBlocker.BATTERY_RESTRICTED -> stringResource(R.string.compat_blocker_battery)
        CompatBlocker.NOTIFICATIONS_BLOCKED -> stringResource(R.string.compat_blocker_notif)
        CompatBlocker.NO_ALL_FILES -> stringResource(R.string.compat_blocker_no_storage)
        CompatBlocker.PARTIAL_STORAGE -> stringResource(R.string.compat_blocker_partial_storage)
        CompatBlocker.ACCESSIBILITY_OFF -> stringResource(R.string.compat_blocker_access_off)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CompatCard(
    snapshot: CompatSnapshot,
    onRunTest: () -> Unit,
    onOpenGameList: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    var expanded by remember { mutableStateOf(false) }

    val verdict = DeviceCompat.resolveVerdict(snapshot)
    val isReady = verdict == CompatVerdict.READY
    val isVerifiedIdle = verdict == CompatVerdict.VERIFIED_IDLE
    val isNoResponse = verdict == CompatVerdict.NO_RESPONSE
    val isHardUnsupported = verdict == CompatVerdict.HARD_UNSUPPORTED

    val containerColor: Color = when {
        isReady -> cs.primaryContainer
        isVerifiedIdle -> cs.secondaryContainer
        isNoResponse -> cs.tertiaryContainer
        isHardUnsupported -> cs.errorContainer
        else -> cs.surfaceContainerHigh
    }
    val contentColor: Color = when {
        isReady -> cs.onPrimaryContainer
        isVerifiedIdle -> cs.onSecondaryContainer
        isNoResponse -> cs.onTertiaryContainer
        isHardUnsupported -> cs.onErrorContainer
        else -> cs.onSurface
    }
    val subtleColor: Color = contentColor.copy(alpha = 0.78f)
    val badgeBg: Color = when {
        isReady -> cs.primary
        isVerifiedIdle -> cs.secondary
        isNoResponse -> cs.tertiary
        isHardUnsupported -> cs.error
        else -> cs.surfaceContainerHighest
    }
    val badgeFg: Color = when {
        isReady -> cs.onPrimary
        isVerifiedIdle -> cs.onSecondary
        isNoResponse -> cs.onTertiary
        isHardUnsupported -> cs.onError
        else -> cs.primary
    }

    val badgeShape = when {
        isReady || isVerifiedIdle -> MaterialShapes.Cookie9Sided.toShape()
        isHardUnsupported -> MaterialShapes.SoftBurst.toShape()
        else -> MaterialShapes.Clover4Leaf.toShape()
    }

    val titleText = when (verdict) {
        CompatVerdict.HARD_UNSUPPORTED -> stringResource(R.string.compat_title_unsupported)
        CompatVerdict.CHECKING -> stringResource(R.string.compat_title_checking)
        CompatVerdict.READY -> stringResource(R.string.compat_title_ready)
        CompatVerdict.VERIFIED_IDLE -> stringResource(R.string.compat_title_verified_idle)
        CompatVerdict.NO_RESPONSE -> stringResource(R.string.compat_title_no_response)
        CompatVerdict.NEEDS_GAME_MODE -> stringResource(R.string.compat_title_add_game)
        CompatVerdict.READY_TO_TEST -> stringResource(R.string.compat_title_unverified)
    }

    val primary = snapshot.primaryBlocker
    val subtitleText = when {
        verdict == CompatVerdict.CHECKING -> stringResource(R.string.compat_sub_checking)
        isHardUnsupported && primary != null -> blockerText(primary, snapshot)
        primary != null && primary.critical -> blockerText(primary, snapshot)
        isReady -> stringResource(R.string.compat_sub_ready)
        isVerifiedIdle -> stringResource(R.string.compat_sub_verified_idle)
        primary != null -> blockerText(primary, snapshot)
        else -> stringResource(R.string.compat_sub_unverified)
    }

    val showAddGame = !isHardUnsupported &&
        (snapshot.primaryBlocker == CompatBlocker.NOT_IN_GAME_LIST ||
            snapshot.primaryBlocker == CompatBlocker.OTHER_GAME_ACTIVE)
    val showTest = !isHardUnsupported && !showAddGame && !isReady

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .clickable { expanded = !expanded }
            .animateContentSize(animationSpec = motion.defaultSpatialSpec()),
        shape = RoundedCornerShape(28.dp),
        color = containerColor,
        contentColor = contentColor,
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(46.dp)
                        .clip(badgeShape)
                        .background(badgeBg),
                ) {
                    if (verdict == CompatVerdict.CHECKING) {
                        LoadingIndicator(
                            modifier = Modifier.size(28.dp),
                            color = badgeFg,
                        )
                    } else {
                        Icon(
                            imageVector = when {
                                isReady || isVerifiedIdle -> Icons.Rounded.Check
                                isNoResponse -> Icons.Rounded.Refresh
                                isHardUnsupported -> Icons.Rounded.PriorityHigh
                                else -> Icons.Rounded.Shield
                            },
                            contentDescription = null,
                            tint = badgeFg,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = titleText,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = contentColor,
                    )
                    Text(
                        text = subtitleText,
                        style = MaterialTheme.typography.bodySmall,
                        color = subtleColor,
                    )
                }

                if (showAddGame || showTest) {
                    Spacer(Modifier.width(10.dp))
                    Button(
                        onClick = { if (showAddGame) onOpenGameList() else onRunTest() },
                        enabled = verdict != CompatVerdict.CHECKING,
                        shapes = ButtonDefaults.shapes(),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = when {
                                isNoResponse -> cs.tertiary
                                isVerifiedIdle -> cs.secondary
                                else -> cs.primary
                            },
                            contentColor = when {
                                isNoResponse -> cs.onTertiary
                                isVerifiedIdle -> cs.onSecondary
                                else -> cs.onPrimary
                            },
                        ),
                    ) {
                        Text(
                            text = stringResource(
                                when {
                                    showAddGame -> R.string.compat_btn_add_game
                                    verdict == CompatVerdict.CHECKING -> R.string.compat_btn_testing
                                    isNoResponse -> R.string.compat_btn_retry
                                    else -> R.string.compat_btn_test
                                },
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                }
            }

            if (expanded) {
                Spacer(Modifier.height(12.dp))
                if (snapshot.blockers.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.compat_section_blockers),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = subtleColor,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                    snapshot.blockers.forEach { blocker ->
                        Text(
                            text = "• ${blockerText(blocker, snapshot)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = contentColor,
                            modifier = Modifier.padding(vertical = 1.dp),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                }

                val deviceText = buildString {
                    append(snapshot.deviceSummary.ifEmpty { Build.MODEL })
                    if (snapshot.securityPatch.isNotEmpty()) {
                        append(" · ")
                        append(snapshot.securityPatch)
                    }
                }
                CompatInfoRow(
                    label = stringResource(R.string.compat_row_device),
                    value = deviceText,
                    labelColor = subtleColor,
                    valueColor = contentColor,
                )
                CompatInfoRow(
                    label = stringResource(R.string.compat_row_gamecube),
                    value = if (snapshot.gameCubeInstalled) {
                        stringResource(
                            R.string.compat_row_gamecube_fmt,
                            snapshot.gameCubeVersion,
                            snapshot.gameCubeUid,
                        )
                    } else {
                        stringResource(R.string.compat_row_gamecube_missing)
                    },
                    labelColor = subtleColor,
                    valueColor = contentColor,
                )
                CompatInfoRow(
                    label = stringResource(R.string.compat_row_channel),
                    value = when {
                        snapshot.daemonAlive -> stringResource(R.string.compat_channel_daemon)
                        snapshot.inGameMode -> stringResource(R.string.compat_channel_game)
                        snapshot.currentGamePkg.isNotEmpty() ->
                            stringResource(R.string.compat_channel_other_game, snapshot.currentGamePkg)
                        else -> stringResource(R.string.compat_channel_idle)
                    },
                    labelColor = subtleColor,
                    valueColor = contentColor,
                )
                CompatInfoRow(
                    label = stringResource(R.string.compat_row_verified),
                    value = if (snapshot.lastVerifiedMs > 0L) {
                        remember(snapshot.lastVerifiedMs) {
                            SimpleDateFormat("dd.MM HH:mm", Locale.getDefault())
                                .format(Date(snapshot.lastVerifiedMs))
                        }
                    } else {
                        stringResource(R.string.compat_verified_never)
                    },
                    labelColor = subtleColor,
                    valueColor = contentColor,
                )
                CompatInfoRow(
                    label = stringResource(R.string.compat_row_secure),
                    value = stringResource(
                        if (snapshot.hasWriteSecure) R.string.compat_state_ok else R.string.compat_state_no,
                    ),
                    labelColor = subtleColor,
                    valueColor = contentColor,
                )
                CompatInfoRow(
                    label = stringResource(R.string.compat_row_cmd_state),
                    value = stringResource(
                        if (snapshot.hasGcTuneCmd) R.string.compat_state_present else R.string.compat_state_no,
                    ),
                    labelColor = subtleColor,
                    valueColor = contentColor,
                )
                CompatInfoRow(
                    label = stringResource(R.string.compat_row_battery),
                    value = stringResource(
                        if (snapshot.ignoringBatteryOpt) R.string.compat_state_ok else R.string.compat_state_restricted,
                    ),
                    labelColor = subtleColor,
                    valueColor = contentColor,
                )
                CompatInfoRow(
                    label = stringResource(R.string.compat_row_notif),
                    value = stringResource(
                        if (snapshot.notificationsEnabled) R.string.compat_state_ok else R.string.compat_state_no,
                    ),
                    labelColor = subtleColor,
                    valueColor = contentColor,
                )
                CompatInfoRow(
                    label = stringResource(R.string.compat_row_storage),
                    value = stringResource(
                        when {
                            snapshot.hasAllFilesAccess && snapshot.stagingWritable -> R.string.compat_state_ok
                            snapshot.stagingWritable -> R.string.compat_state_partial
                            else -> R.string.compat_state_no
                        },
                    ),
                    labelColor = subtleColor,
                    valueColor = contentColor,
                )
                CompatInfoRow(
                    label = stringResource(R.string.compat_row_access),
                    value = stringResource(
                        if (snapshot.accessibilityEnabled) R.string.compat_state_ok else R.string.compat_state_no,
                    ),
                    labelColor = subtleColor,
                    valueColor = contentColor,
                )

                if (!isHardUnsupported && isReady) {
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = onRunTest,
                        enabled = verdict != CompatVerdict.CHECKING,
                        shapes = ButtonDefaults.shapes(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = cs.primary,
                            contentColor = cs.onPrimary,
                        ),
                    ) {
                        Text(
                            text = stringResource(R.string.compat_btn_test),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompatInfoRow(
    label: String,
    value: String,
    labelColor: Color,
    valueColor: Color,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = labelColor,
            modifier = Modifier.padding(end = 12.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
