package com.poc.gctune.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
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
import com.poc.gctune.ChannelService
import com.poc.gctune.R

enum class CompatProbeState {
    IDLE,
    RUNNING,
    OK_UID1000,
    FAILED_NO_RESPONSE,
    FAILED_WRONG_UID,
}

data class CompatSnapshot(
    val deviceSummary: String = "",
    val gameCubeInstalled: Boolean = false,
    val gameCubeVersion: String = "",
    val gameCubeVersionCode: Long = 0L,
    val gameCubeUid: Int = -1,
    val inGameMode: Boolean = false,
    val daemonAlive: Boolean = false,
    val hasWriteSecure: Boolean = false,
    val probeState: CompatProbeState = CompatProbeState.IDLE,
    val probeOutput: String = "",
)

object DeviceCompat {
    private const val PKG = "com.poc.gctune"
    private const val GAME_PKG = "com.vivo.gamecube"

    fun inspect(
        context: Context,
        probeState: CompatProbeState = CompatProbeState.IDLE,
        probeOutput: String = "",
    ): CompatSnapshot {
        val deviceSummary = buildDeviceSummary()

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

        val inGame = try {
            PKG == Settings.System.getString(context.contentResolver, "current_game_package")
        } catch (_: Throwable) {
            false
        }

        val daemonAlive = ChannelService.wakeSocket()

        val hasWriteSecure = try {
            context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) ==
                PackageManager.PERMISSION_GRANTED
        } catch (_: Throwable) {
            false
        }

        return CompatSnapshot(
            deviceSummary = deviceSummary,
            gameCubeInstalled = gcInstalled,
            gameCubeVersion = gcVer,
            gameCubeVersionCode = gcCode,
            gameCubeUid = gcUid,
            inGameMode = inGame,
            daemonAlive = daemonAlive,
            hasWriteSecure = hasWriteSecure,
            probeState = probeState,
            probeOutput = probeOutput,
        )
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

    val isHardUnsupported = !snapshot.gameCubeInstalled ||
        (snapshot.gameCubeUid != -1 && snapshot.gameCubeUid != 1000)
    val isReady = snapshot.probeState == CompatProbeState.OK_UID1000 || snapshot.daemonAlive
    val isFailed = snapshot.probeState == CompatProbeState.FAILED_NO_RESPONSE ||
        snapshot.probeState == CompatProbeState.FAILED_WRONG_UID ||
        isHardUnsupported

    val containerColor: Color = when {
        isReady -> cs.primaryContainer
        isFailed -> cs.errorContainer
        else -> cs.surfaceContainerHigh
    }
    val contentColor: Color = when {
        isReady -> cs.onPrimaryContainer
        isFailed -> cs.onErrorContainer
        else -> cs.onSurface
    }
    val subtleColor: Color = contentColor.copy(alpha = 0.78f)
    val badgeBg: Color = when {
        isReady -> cs.primary
        isFailed -> cs.error
        else -> cs.surfaceContainerHighest
    }
    val badgeFg: Color = when {
        isReady -> cs.onPrimary
        isFailed -> cs.onError
        else -> cs.primary
    }

    val badgeShape = when {
        isReady -> MaterialShapes.Cookie9Sided.toShape()
        isFailed -> MaterialShapes.SoftBurst.toShape()
        else -> MaterialShapes.Clover4Leaf.toShape()
    }

    val titleText = when {
        isFailed -> stringResource(R.string.compat_title_unsupported)
        snapshot.probeState == CompatProbeState.RUNNING -> stringResource(R.string.compat_title_checking)
        isReady -> stringResource(R.string.compat_title_ready)
        !snapshot.inGameMode -> stringResource(R.string.compat_title_add_game)
        else -> stringResource(R.string.compat_title_unverified)
    }
    val subtitleText = when {
        !snapshot.gameCubeInstalled -> stringResource(R.string.compat_sub_no_gamecube)
        snapshot.gameCubeUid != 1000 -> stringResource(R.string.compat_sub_not_uid1000, snapshot.gameCubeUid)
        snapshot.probeState == CompatProbeState.RUNNING -> stringResource(R.string.compat_sub_checking)
        isReady -> stringResource(R.string.compat_sub_ready)
        snapshot.probeState == CompatProbeState.FAILED_NO_RESPONSE ||
            snapshot.probeState == CompatProbeState.FAILED_WRONG_UID ->
            stringResource(R.string.compat_sub_patched)
        !snapshot.inGameMode -> stringResource(R.string.compat_sub_add_game)
        else -> stringResource(R.string.compat_sub_unverified)
    }

    val showAddGame = !isHardUnsupported && !snapshot.inGameMode && !snapshot.daemonAlive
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
                    if (snapshot.probeState == CompatProbeState.RUNNING) {
                        LoadingIndicator(
                            modifier = Modifier.size(28.dp),
                            color = badgeFg,
                        )
                    } else {
                        Icon(
                            imageVector = when {
                                isReady -> Icons.Rounded.Check
                                isFailed -> Icons.Rounded.PriorityHigh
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
                        enabled = snapshot.probeState != CompatProbeState.RUNNING,
                        shapes = ButtonDefaults.shapes(),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isFailed) cs.error else cs.primary,
                            contentColor = if (isFailed) cs.onError else cs.onPrimary,
                        ),
                    ) {
                        Text(
                            text = stringResource(
                                when {
                                    showAddGame -> R.string.compat_btn_add_game
                                    snapshot.probeState == CompatProbeState.RUNNING -> R.string.compat_btn_testing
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
                CompatInfoRow(
                    label = stringResource(R.string.compat_row_device),
                    value = snapshot.deviceSummary.ifEmpty { Build.MODEL },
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
                        else -> stringResource(R.string.compat_channel_idle)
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

                if (!isHardUnsupported && isReady) {
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = onRunTest,
                        enabled = snapshot.probeState != CompatProbeState.RUNNING,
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
