package com.poc.gctune.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.poc.gctune.ApkInstallerBackend
import com.poc.gctune.R

class ApkInstallerUiState {
    var parsing by mutableStateOf(false)
    var installing by mutableStateOf(false)
    var showHint by mutableStateOf(false)
    var hasPackage by mutableStateOf(false)
    var overlayMode by mutableStateOf(false)

    var formatLabel by mutableStateOf("")
    var fileName by mutableStateOf("")
    var appLabel by mutableStateOf("")
    var packageName by mutableStateOf("")
    var versionName by mutableStateOf("")
    var versionCode by mutableLongStateOf(0L)
    var installedVersionName by mutableStateOf("")
    var installedVersionCode by mutableLongStateOf(0L)
    var installKind by mutableStateOf(ApkInstallerBackend.InstallKind.NEW)
    var totalSizeText by mutableStateOf("")
    var splitCount by mutableIntStateOf(1)
    var obbCount by mutableIntStateOf(0)
    var icon by mutableStateOf<Bitmap?>(null)
    var permissions by mutableStateOf<List<String>>(emptyList())

    var allowDowngrade by mutableStateOf(false)
    var bypassLowTargetSdk by mutableStateOf(true)
    var grantAllPermissions by mutableStateOf(false)
    var allowTest by mutableStateOf(false)

    var defaultInstallerEnabled by mutableStateOf(false)
    var defaultInstallerBusy by mutableStateOf(false)

    var statusText by mutableStateOf("")
    var statusError by mutableStateOf(false)
    var installSuccess by mutableStateOf(false)
}

interface ApkInstallerCallbacks {
    fun onBack()
    fun onPickFile()
    fun onInstall()
    fun onOpenInstalledApp()
    fun onToggleDowngrade(v: Boolean)
    fun onToggleBypassTargetSdk(v: Boolean)
    fun onToggleGrantAll(v: Boolean)
    fun onToggleAllowTest(v: Boolean)
    fun onToggleDefaultInstaller(enable: Boolean)
}

object ApkInstallerHost {
    @JvmStatic
    fun mount(
        activity: ComponentActivity,
        state: ApkInstallerUiState,
        callbacks: ApkInstallerCallbacks,
    ) {
        activity.setContent {
            GctExpressiveTheme {
                ApkInstallerDialog(state = state, callbacks = callbacks)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ApkInstallerDialog(
    state: ApkInstallerUiState,
    callbacks: ApkInstallerCallbacks,
) {
    val cs = MaterialTheme.colorScheme
    val maxCardHeight = (LocalConfiguration.current.screenHeightDp * 0.80f).dp
    var optsExpanded by remember { mutableStateOf(true) }
    val backdropInteraction = remember { MutableInteractionSource() }
    val cardInteraction = remember { MutableInteractionSource() }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.42f))
            .statusBarsPadding()
            .navigationBarsPadding()
            .clickable(
                interactionSource = backdropInteraction,
                indication = null,
            ) {
                if (!state.installing) callbacks.onBack()
            }
            .padding(horizontal = 20.dp, vertical = 24.dp),
    ) {
        val motion = MaterialTheme.motionScheme
        Surface(
            shape = RoundedCornerShape(30.dp),
            color = cs.surfaceContainer,
            tonalElevation = 2.dp,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 420.dp)
                .heightIn(max = maxCardHeight)
                .animateContentSize(animationSpec = motion.defaultSpatialSpec())
                .clickable(
                    interactionSource = cardInteraction,
                    indication = null,
                ) {},
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
            ) {
                // Header row
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.apk_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = cs.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = { if (!state.installing) callbacks.onBack() },
                        enabled = !state.installing,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.common_close),
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                // GameCube hint when daemon isn't awake
                AnimatedVisibility(
                    visible = state.showHint,
                    enter = expandVertically(motion.fastSpatialSpec()) + fadeIn(motion.fastEffectsSpec()),
                    exit = shrinkVertically(motion.fastSpatialSpec()) + fadeOut(motion.fastEffectsSpec()),
                ) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = cs.secondaryContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.common_open_game_hint_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }
                }

                val bodyMode = when {
                    state.parsing -> 0
                    !state.hasPackage -> 1
                    else -> 2
                }
                AnimatedContent(
                    targetState = bodyMode,
                    transitionSpec = {
                        fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec())
                    },
                    label = "apk_body_mode",
                ) { mode ->
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (mode == 0) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 14.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            LoadingIndicator(modifier = Modifier.size(30.dp))
                            Text(
                                text = stringResource(R.string.apk_parsing),
                                style = MaterialTheme.typography.titleMedium,
                                color = cs.onSurface,
                            )
                        }
                        LinearWavyProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = cs.primary,
                            trackColor = cs.surfaceContainerHighest,
                        )
                    }
                } else if (mode == 1) {
                    // Compact empty picker view
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(56.dp)
                                .clip(MaterialShapes.Cookie9Sided.toShape())
                                .background(cs.primaryContainer),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.InstallMobile,
                                contentDescription = null,
                                tint = cs.onPrimaryContainer,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                        Text(
                            text = stringResource(R.string.apk_empty_sub),
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurfaceVariant,
                        )
                        Button(
                            onClick = { callbacks.onPickFile() },
                            shapes = ButtonDefaults.shapes(),
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 13.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(text = stringResource(R.string.apk_pick_btn))
                        }
                    }

                    // Default installer toggle visible in empty state
                    DefaultInstallerCard(state = state, callbacks = callbacks)

                    if (state.statusText.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (state.statusError) cs.errorContainer else cs.surfaceContainerHighest,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            ) {
                                if (state.statusError) {
                                    Icon(
                                        imageVector = Icons.Rounded.ErrorOutline,
                                        contentDescription = null,
                                        tint = cs.onErrorContainer,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                Text(
                                    text = state.statusText,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = if (state.statusError) cs.onErrorContainer else cs.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    // Saved install options (configured in-app, applied automatically in overlay)
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = cs.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { optsExpanded = !optsExpanded },
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Tune,
                                    contentDescription = null,
                                    tint = cs.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.apk_opts_title),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = cs.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(
                                    imageVector = if (optsExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = null,
                                    tint = cs.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            AnimatedVisibility(visible = optsExpanded) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                    modifier = Modifier.padding(top = 8.dp),
                                ) {
                                    CompactOptionRow(
                                        title = stringResource(R.string.apk_opt_downgrade),
                                        checked = state.allowDowngrade,
                                        enabled = !state.installing,
                                        onCheckedChange = { callbacks.onToggleDowngrade(it) },
                                    )
                                    CompactOptionRow(
                                        title = stringResource(R.string.apk_opt_bypass_sdk),
                                        checked = state.bypassLowTargetSdk,
                                        enabled = !state.installing,
                                        onCheckedChange = { callbacks.onToggleBypassTargetSdk(it) },
                                    )
                                    CompactOptionRow(
                                        title = stringResource(R.string.apk_opt_grant_all),
                                        checked = state.grantAllPermissions,
                                        enabled = !state.installing,
                                        onCheckedChange = { callbacks.onToggleGrantAll(it) },
                                    )
                                    CompactOptionRow(
                                        title = stringResource(R.string.apk_opt_test),
                                        checked = state.allowTest,
                                        enabled = !state.installing,
                                        onCheckedChange = { callbacks.onToggleAllowTest(it) },
                                    )
                                }
                            }
                        }
                    }
                } else {
                    // Compact loaded package hero
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        val bmp = state.icon
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(RoundedCornerShape(16.dp)),
                            )
                        } else {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(MaterialShapes.Cookie9Sided.toShape())
                                    .background(cs.primaryContainer),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Android,
                                    contentDescription = null,
                                    tint = cs.onPrimaryContainer,
                                    modifier = Modifier.size(28.dp),
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = state.appLabel.ifEmpty { state.fileName },
                                    style = MaterialTheme.typography.titleMedium,
                                    color = cs.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = cs.secondaryContainer,
                                ) {
                                    Text(
                                        text = state.formatLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = cs.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp),
                                    )
                                }
                            }
                            if (state.packageName.isNotEmpty()) {
                                Text(
                                    text = state.packageName,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    // Compact version / size / contents chip row
                    val kindLabel = when (state.installKind) {
                        ApkInstallerBackend.InstallKind.NEW -> stringResource(R.string.apk_kind_new)
                        ApkInstallerBackend.InstallKind.UPDATE -> stringResource(R.string.apk_kind_update)
                        ApkInstallerBackend.InstallKind.DOWNGRADE -> stringResource(R.string.apk_kind_downgrade)
                        ApkInstallerBackend.InstallKind.SAME -> stringResource(R.string.apk_kind_same)
                    }
                    val verText = if (state.installKind == ApkInstallerBackend.InstallKind.NEW) {
                        state.versionName.ifEmpty { state.versionCode.toString() }
                    } else {
                        "${state.installedVersionName.ifEmpty { "?" }} → ${state.versionName.ifEmpty { "?" }}"
                    }
                    val isDowngrade = state.installKind == ApkInstallerBackend.InstallKind.DOWNGRADE
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = if (isDowngrade) cs.errorContainer else cs.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = kindLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isDowngrade) cs.onErrorContainer else cs.onSurfaceVariant,
                                )
                                Text(
                                    text = verText,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = if (isDowngrade) cs.onErrorContainer else cs.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = buildString {
                                    append(state.totalSizeText)
                                    if (state.splitCount > 1) append(" · ${state.splitCount} APK")
                                    if (state.obbCount > 0) append(" · ${state.obbCount} OBB")
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = FontFamily.Monospace,
                                color = if (isDowngrade) cs.onErrorContainer else cs.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }

                    // Show options only in in-app mode; overlay dialog stays clean and minimal
                    if (!state.overlayMode) {
                        val optShape = RoundedCornerShape(18.dp)
                        Surface(
                            shape = optShape,
                            color = cs.surfaceContainerHigh,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(optShape)
                                .clickable { optsExpanded = !optsExpanded },
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Tune,
                                        contentDescription = null,
                                        tint = cs.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.apk_opts_title),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = cs.onSurface,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Icon(
                                        imageVector = if (optsExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                        contentDescription = null,
                                        tint = cs.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                AnimatedVisibility(visible = optsExpanded) {
                                    Column(
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                        modifier = Modifier.padding(top = 8.dp),
                                    ) {
                                        CompactOptionRow(
                                            title = stringResource(R.string.apk_opt_downgrade),
                                            checked = state.allowDowngrade,
                                            enabled = !state.installing,
                                            onCheckedChange = { callbacks.onToggleDowngrade(it) },
                                        )
                                        CompactOptionRow(
                                            title = stringResource(R.string.apk_opt_bypass_sdk),
                                            checked = state.bypassLowTargetSdk,
                                            enabled = !state.installing,
                                            onCheckedChange = { callbacks.onToggleBypassTargetSdk(it) },
                                        )
                                        CompactOptionRow(
                                            title = stringResource(R.string.apk_opt_grant_all),
                                            checked = state.grantAllPermissions,
                                            enabled = !state.installing,
                                            onCheckedChange = { callbacks.onToggleGrantAll(it) },
                                        )
                                        CompactOptionRow(
                                            title = stringResource(R.string.apk_opt_test),
                                            checked = state.allowTest,
                                            enabled = !state.installing,
                                            onCheckedChange = { callbacks.onToggleAllowTest(it) },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Expressive wavy progress while installing
                    AnimatedVisibility(
                        visible = state.installing,
                        enter = expandVertically(motion.fastSpatialSpec()) + fadeIn(motion.fastEffectsSpec()),
                        exit = shrinkVertically(motion.fastSpatialSpec()) + fadeOut(motion.fastEffectsSpec()),
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            LinearWavyProgressIndicator(
                                modifier = Modifier.fillMaxWidth(),
                                color = cs.primary,
                                trackColor = cs.surfaceContainerHighest,
                            )
                            Text(
                                text = stringResource(R.string.apk_installing),
                                style = MaterialTheme.typography.labelMedium,
                                color = cs.primary,
                            )
                        }
                    }

                    // Status / error inline
                    AnimatedVisibility(
                        visible = state.statusText.isNotEmpty(),
                        enter = expandVertically(motion.fastSpatialSpec()) + fadeIn(motion.fastEffectsSpec()),
                        exit = shrinkVertically(motion.fastSpatialSpec()) + fadeOut(motion.fastEffectsSpec()),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = when {
                                state.statusError -> cs.errorContainer
                                state.installSuccess -> cs.primaryContainer
                                else -> cs.surfaceContainerHighest
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            ) {
                                if (state.installSuccess || state.statusError) {
                                    Icon(
                                        imageVector = if (state.statusError) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = if (state.statusError) cs.onErrorContainer else cs.onPrimaryContainer,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    if (state.statusError) {
                                        val hint = when {
                                            state.statusText.contains("INSTALL_PARSE_FAILED_NO_CERTIFICATES") ||
                                                state.statusText.contains("SHA-256") ->
                                                stringResource(R.string.apk_hint_corrupt)
                                            state.statusText.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE") ->
                                                stringResource(R.string.apk_hint_signature)
                                            state.statusText.contains("INSTALL_FAILED_VERSION_DOWNGRADE") ->
                                                stringResource(R.string.apk_hint_downgrade)
                                            state.statusText.contains("INSTALL_FAILED_DEPRECATED_SDK_VERSION") ->
                                                stringResource(R.string.apk_hint_old_sdk)
                                            else -> null
                                        }
                                        if (hint != null) {
                                            Text(
                                                text = hint,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.Medium,
                                                color = cs.onErrorContainer,
                                            )
                                        }
                                    }
                                    Text(
                                        text = state.statusText,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = when {
                                            state.statusError -> cs.onErrorContainer
                                            state.installSuccess -> cs.onPrimaryContainer
                                            else -> cs.onSurfaceVariant
                                        },
                                    )
                                }
                            }
                        }
                    }

                    // Primary action row
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (state.installSuccess && state.packageName.isNotEmpty()) {
                            FilledTonalButton(
                                onClick = { callbacks.onBack() },
                                shapes = ButtonDefaults.shapes(),
                                contentPadding = PaddingValues(vertical = 13.dp),
                                modifier = Modifier.weight(0.9f),
                            ) {
                                Text(text = stringResource(R.string.common_close))
                            }
                            Button(
                                onClick = { callbacks.onOpenInstalledApp() },
                                shapes = ButtonDefaults.shapes(),
                                contentPadding = PaddingValues(vertical = 13.dp),
                                modifier = Modifier.weight(1.3f),
                            ) {
                                Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(text = stringResource(R.string.apk_open_app))
                            }
                        } else {
                            FilledTonalButton(
                                onClick = { callbacks.onBack() },
                                enabled = !state.installing,
                                shapes = ButtonDefaults.shapes(),
                                contentPadding = PaddingValues(vertical = 13.dp),
                                modifier = Modifier.weight(0.9f),
                            ) {
                                Text(text = stringResource(R.string.modules_terminal_cancel))
                            }
                            Button(
                                onClick = { callbacks.onInstall() },
                                enabled = !state.installing,
                                shapes = ButtonDefaults.shapes(),
                                contentPadding = PaddingValues(vertical = 13.dp),
                                modifier = Modifier.weight(1.4f),
                            ) {
                                if (state.installing) {
                                    LoadingIndicator(modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(text = stringResource(R.string.apk_installing))
                                } else {
                                    Text(text = stringResource(R.string.apk_install_btn))
                                }
                            }
                        }
                    }
                }
                }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DefaultInstallerCard(
    state: ApkInstallerUiState,
    callbacks: ApkInstallerCallbacks,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = cs.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.VerifiedUser,
                contentDescription = null,
                tint = if (state.defaultInstallerEnabled) cs.primary else cs.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.apk_default_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = cs.onSurface,
                )
                Text(
                    text = stringResource(R.string.apk_default_sub),
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            if (state.defaultInstallerBusy) {
                LoadingIndicator(modifier = Modifier.size(24.dp))
            } else {
                Switch(
                    checked = state.defaultInstallerEnabled,
                    enabled = !state.installing,
                    onCheckedChange = { callbacks.onToggleDefaultInstaller(it) },
                )
            }
        }
    }
}

@Composable
private fun CompactOptionRow(
    title: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(vertical = 4.dp, horizontal = 4.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            color = cs.onSurface,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
        )
    }
}
