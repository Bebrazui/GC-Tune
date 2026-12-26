package com.poc.gctune.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.poc.gctune.R
import kotlin.math.roundToInt

data class ConsoleLogItem(
    val id: Long,
    val timestamp: String,
    val isStatus: Boolean,
    val command: String,
    val output: String,
    val exitCode: Int,
    val hasExitCode: Boolean,
    val pending: Boolean,
    val failed: Boolean,
)

class SetupUiState {
    var showLangPicker by mutableStateOf(false)
    var selectedLang by mutableStateOf("")
    var compat by mutableStateOf(CompatSnapshot())
}

class MainUiState {
    var selectedTab by mutableIntStateOf(0)
    var commandText by mutableStateOf("")
    var busy by mutableStateOf(false)
    var compat by mutableStateOf(CompatSnapshot())
    var logs by mutableStateOf<List<ConsoleLogItem>>(emptyList())
    var requireGame by mutableStateOf(true)
    var daemonOn by mutableStateOf(true)
    var timeoutSec by mutableIntStateOf(60)
    var versionName by mutableStateOf("")
    var navDaemonVersion by mutableStateOf("")
    var engineVersion by mutableStateOf("")
    var currentLang by mutableStateOf("")
    var autoUpdateCheck by mutableStateOf(true)
    var updateAvailable by mutableStateOf("")
    var updateStatus by mutableStateOf("")
    var updateBusy by mutableStateOf(false)
    var updateBannerDismissed by mutableStateOf(false)
}

interface SetupCallbacks {
    fun onSelectLanguage(langCode: String)
    fun onOpenGameCube()
    fun onContinue()
    fun onSkip()
    fun onRunCompatTest()
}

interface MainShellCallbacks {
    fun onRunCommand(command: String)
    fun onStopCommand()
    fun onPaste()
    fun onImportScript()
    fun onClearLog()
    fun onRunCompatTest()
    fun onOpenGameList()
    fun onOpenTheme()
    fun onOpenSettingsTheme()
    fun onOpenIcons()
    fun onOpenFonts()
    fun onOpenMisc()
    fun onOpenModules()
    fun onOpenUnfreeze()
    fun onOpenSetEdit()
    fun onOpenDoublePower()
    fun onOpenApkInstaller()
    fun onToggleRequireGame(enabled: Boolean)
    fun onToggleDaemon(enabled: Boolean)
    fun onChangeTimeout(sec: Int)
    fun onRerunSetup()
    fun onSelectLanguage(langCode: String)
    fun onExportLogs()
    fun onToggleAutoUpdate(enabled: Boolean)
    fun onCheckUpdates()
    fun onInstallUpdate()
    fun onResetAllChanges()
}

object ComposeHosts {
    @JvmStatic
    fun mountSetup(
        activity: ComponentActivity,
        state: SetupUiState,
        callbacks: SetupCallbacks,
    ) {
        activity.setContent {
            GctExpressiveTheme {
                SetupScreen(state = state, callbacks = callbacks)
            }
        }
    }

    @JvmStatic
    fun mountMainShell(
        activity: ComponentActivity,
        state: MainUiState,
        callbacks: MainShellCallbacks,
    ) {
        activity.setContent {
            GctExpressiveTheme {
                MainShellScreen(state = state, callbacks = callbacks)
            }
        }
    }
}

private data class LangOption(
    val code: String,
    val nativeName: String,
    val subtitle: String,
)

private val APP_LANGUAGES = listOf(
    LangOption("ru", "Русский", "Russian"),
    LangOption("en", "English", "English"),
    LangOption("zh", "简体中文", "Chinese"),
    LangOption("vi", "Tiếng Việt", "Vietnamese"),
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SetupScreen(
    state: SetupUiState,
    callbacks: SetupCallbacks,
) {
    val cs = MaterialTheme.colorScheme

    if (state.showLangPicker) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = cs.surface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 28.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(64.dp)
                        .clip(MaterialShapes.Cookie9Sided.toShape())
                        .background(cs.primaryContainer),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Language,
                        contentDescription = null,
                        tint = cs.onPrimaryContainer,
                        modifier = Modifier.size(30.dp),
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.lang_picker_title),
                        style = MaterialTheme.typography.displayMedium,
                        color = cs.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.lang_picker_sub),
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant,
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    APP_LANGUAGES.forEachIndexed { idx, lang ->
                        val shape = segmentedCardShape(idx, APP_LANGUAGES.size)
                        Surface(
                            shape = shape,
                            color = cs.surfaceContainerHigh,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(shape)
                                .clickable { callbacks.onSelectLanguage(lang.code) },
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = lang.nativeName,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = cs.onSurface,
                                    )
                                    Text(
                                        text = lang.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onSurfaceVariant,
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Rounded.ChevronRight,
                                    contentDescription = null,
                                    tint = cs.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
        return
    }

    val steps = listOf(
        stringResource(R.string.setup_step_1),
        stringResource(R.string.setup_step_2),
        stringResource(R.string.setup_step_3),
    )

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = cs.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(64.dp)
                    .clip(MaterialShapes.Cookie9Sided.toShape())
                    .background(cs.primaryContainer),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Terminal,
                    contentDescription = null,
                    tint = cs.onPrimaryContainer,
                    modifier = Modifier.size(30.dp),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.setup_title),
                    style = MaterialTheme.typography.displayMedium,
                    color = cs.onSurface,
                )
                Text(
                    text = stringResource(R.string.setup_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant,
                )
            }

            CompatCard(
                snapshot = state.compat,
                onRunTest = { callbacks.onRunCompatTest() },
                onOpenGameList = { callbacks.onOpenGameCube() },
            )

            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                steps.forEachIndexed { idx, stepText ->
                    Surface(
                        shape = segmentedCardShape(idx, steps.size),
                        color = cs.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(MaterialShapes.Clover4Leaf.toShape())
                                    .background(cs.secondaryContainer),
                            ) {
                                Text(
                                    text = (idx + 1).toString(),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = cs.onSecondaryContainer,
                                )
                            }
                            Spacer(Modifier.width(14.dp))
                            Text(
                                text = stepText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = cs.onSurface,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(4.dp))

            Button(
                onClick = { callbacks.onOpenGameCube() },
                shapes = ButtonDefaults.shapes(),
                contentPadding = PaddingValues(vertical = 15.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.setup_open_gamecube),
                    style = MaterialTheme.typography.labelLarge,
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                FilledTonalButton(
                    onClick = { callbacks.onContinue() },
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(text = stringResource(R.string.setup_continue))
                }
                TextButton(
                    onClick = { callbacks.onSkip() },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(text = stringResource(R.string.setup_skip))
                }
            }
        }
    }
}

private data class NavTabSpec(
    val index: Int,
    val labelRes: Int,
    val icon: ImageVector,
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MainShellScreen(
    state: MainUiState,
    callbacks: MainShellCallbacks,
) {
    val cs = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val tabs = listOf(
        NavTabSpec(0, R.string.nav_console, Icons.Rounded.Terminal),
        NavTabSpec(1, R.string.nav_customize, Icons.Rounded.Palette),
        NavTabSpec(2, R.string.nav_settings, Icons.Rounded.Settings),
    )

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = cs.surface,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // Directional M3 Expressive motion physics transition between tabs
            AnimatedContent(
                targetState = state.selectedTab,
                transitionSpec = {
                    val dir = if (targetState > initialState) 1 else -1
                    val spatial = motion.defaultSpatialSpec<IntOffset>()
                    val effects = motion.fastEffectsSpec<Float>()
                    (slideInHorizontally(animationSpec = spatial) { fullWidth -> dir * (fullWidth / 4) } +
                        fadeIn(animationSpec = effects)) togetherWith
                        (slideOutHorizontally(animationSpec = spatial) { fullWidth -> -dir * (fullWidth / 4) } +
                            fadeOut(animationSpec = effects))
                },
                modifier = Modifier.fillMaxSize(),
                label = "m3e_tab_motion",
            ) { tab ->
                when (tab) {
                    0 -> ConsoleTab(state = state, callbacks = callbacks)
                    1 -> CustomizeHubTab(callbacks = callbacks)
                    else -> AppSettingsTab(state = state, callbacks = callbacks)
                }
            }

            // Compact ease-out bottom card when a newer release is available
            androidx.compose.animation.AnimatedVisibility(
                visible = state.updateAvailable.isNotEmpty() && !state.updateBannerDismissed,
                enter = androidx.compose.animation.slideInVertically(
                    animationSpec = androidx.compose.animation.core.tween(
                        durationMillis = 280,
                        easing = androidx.compose.animation.core.LinearOutSlowInEasing,
                    ),
                ) { it } + fadeIn(
                    animationSpec = androidx.compose.animation.core.tween(durationMillis = 220),
                ),
                exit = androidx.compose.animation.slideOutVertically(
                    animationSpec = androidx.compose.animation.core.tween(durationMillis = 200),
                ) { it } + fadeOut(
                    animationSpec = androidx.compose.animation.core.tween(durationMillis = 150),
                ),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = 16.dp, end = 16.dp, bottom = 92.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = cs.primaryContainer,
                    contentColor = cs.onPrimaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            tint = cs.onPrimaryContainer,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.update_card_title_fmt, state.updateAvailable),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = cs.onPrimaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = state.updateStatus.ifEmpty { stringResource(R.string.update_card_sub) },
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onPrimaryContainer.copy(alpha = 0.78f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = { callbacks.onInstallUpdate() },
                            enabled = !state.updateBusy,
                            shapes = ButtonDefaults.shapes(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = cs.primary,
                                contentColor = cs.onPrimary,
                            ),
                        ) {
                            Text(
                                text = stringResource(R.string.update_card_btn),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                            )
                        }
                        IconButton(
                            onClick = { state.updateBannerDismissed = true },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = null,
                                tint = cs.onPrimaryContainer.copy(alpha = 0.75f),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            // M3 Expressive Floating Toolbar navigation dock
            HorizontalFloatingToolbar(
                expanded = true,
                colors = FloatingToolbarDefaults.standardFloatingToolbarColors(
                    toolbarContainerColor = cs.surfaceContainerHigh,
                ),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 16.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    tabs.forEach { tab ->
                        val selected = state.selectedTab == tab.index
                        ToggleButton(
                            checked = selected,
                            onCheckedChange = { state.selectedTab = tab.index },
                            shapes = ToggleButtonDefaults.shapes(),
                            colors = ToggleButtonDefaults.toggleButtonColors(
                                containerColor = Color.Transparent,
                                contentColor = cs.onSurfaceVariant,
                                checkedContainerColor = cs.primaryContainer,
                                checkedContentColor = cs.onPrimaryContainer,
                            ),
                            contentPadding = PaddingValues(
                                horizontal = if (selected) 18.dp else 14.dp,
                                vertical = 10.dp,
                            ),
                        ) {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = stringResource(tab.labelRes),
                                modifier = Modifier.size(22.dp),
                            )
                            AnimatedVisibility(
                                visible = selected,
                                enter = expandHorizontally(motion.fastSpatialSpec()) + fadeIn(motion.fastEffectsSpec()),
                                exit = shrinkHorizontally(motion.fastSpatialSpec()) + fadeOut(motion.fastEffectsSpec()),
                            ) {
                                Row {
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(tab.labelRes),
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                    )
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
private fun ConsoleTab(
    state: MainUiState,
    callbacks: MainShellCallbacks,
) {
    val cs = MaterialTheme.colorScheme
    val canRun = !state.busy && (!state.requireGame || state.compat.inGameMode || state.compat.daemonAlive)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "header") {
            Text(
                text = stringResource(R.string.console_title),
                style = MaterialTheme.typography.displayMedium,
                color = cs.onSurface,
            )
        }

        item(key = "compat") {
            CompatCard(
                snapshot = state.compat,
                onRunTest = { callbacks.onRunCompatTest() },
                onOpenGameList = { callbacks.onOpenGameList() },
            )
        }

        item(key = "input") {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = cs.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = cs.surfaceContainerLowest,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 14.dp),
                        ) {
                            if (state.commandText.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.console_hint),
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontFamily = FontFamily.Monospace,
                                    ),
                                    color = cs.onSurfaceVariant,
                                )
                            }
                            BasicTextField(
                                value = state.commandText,
                                onValueChange = { state.commandText = it },
                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                    fontFamily = FontFamily.Monospace,
                                    color = cs.onSurface,
                                ),
                                cursorBrush = SolidColor(cs.primary),
                                maxLines = 4,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                keyboardActions = KeyboardActions(
                                    onSend = {
                                        if (canRun) callbacks.onRunCommand(state.commandText)
                                    },
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Button(
                            onClick = {
                                if (state.busy) callbacks.onStopCommand()
                                else callbacks.onRunCommand(state.commandText)
                            },
                            enabled = state.busy || canRun,
                            shapes = ButtonDefaults.shapes(),
                            colors = if (state.busy) {
                                ButtonDefaults.buttonColors(
                                    containerColor = cs.error,
                                    contentColor = cs.onError,
                                )
                            } else {
                                ButtonDefaults.buttonColors()
                            },
                        ) {
                            if (state.busy) {
                                LoadingIndicator(
                                    modifier = Modifier.size(20.dp),
                                    color = cs.onError,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(
                                    if (state.busy) R.string.console_stop else R.string.console_run,
                                ),
                            )
                        }

                        Spacer(Modifier.weight(1f))

                        FilledTonalIconButton(
                            onClick = { callbacks.onPaste() },
                            shapes = IconButtonDefaults.shapes(),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentPaste,
                                contentDescription = stringResource(R.string.console_paste),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        FilledTonalIconButton(
                            onClick = { callbacks.onImportScript() },
                            shapes = IconButtonDefaults.shapes(),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FolderOpen,
                                contentDescription = stringResource(R.string.console_import),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        if (state.logs.isNotEmpty()) {
                            FilledTonalIconButton(
                                onClick = { callbacks.onClearLog() },
                                shapes = IconButtonDefaults.shapes(),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = stringResource(R.string.console_clear),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        if (state.logs.isEmpty()) {
            item(key = "empty_log") {
                Surface(
                    shape = RoundedCornerShape(26.dp),
                    color = cs.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.console_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(18.dp),
                    )
                }
            }
        } else {
            val reversed = state.logs.asReversed()
            itemsIndexed(
                items = reversed,
                key = { idx, item -> "${item.id}_$idx" },
            ) { idx, item ->
                Surface(
                    shape = segmentedCardShape(idx, reversed.size),
                    color = cs.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (item.isStatus) {
                            Text(
                                text = "${item.timestamp}  ${item.output}",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                        } else {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = "uid1000$ ${item.command}",
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Medium,
                                    ),
                                    color = cs.primary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = item.timestamp,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                )
                            }

                            val bodyText = when {
                                item.pending -> stringResource(R.string.console_waiting)
                                item.failed -> stringResource(R.string.console_failed)
                                item.output.isEmpty() -> stringResource(R.string.console_no_output)
                                else -> item.output
                            }
                            val isError = item.failed || (item.hasExitCode && item.exitCode != 0)
                            Text(
                                text = bodyText,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    lineHeight = 17.sp,
                                ),
                                color = when {
                                    isError -> cs.error
                                    item.pending -> cs.tertiary
                                    else -> cs.onSurface
                                },
                            )
                            if (item.pending) {
                                Text(
                                    text = stringResource(R.string.console_pending_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                )
                            } else if (!item.failed && item.hasExitCode) {
                                Text(
                                    text = "rc ${item.exitCode}",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFamily = FontFamily.Monospace,
                                    ),
                                    color = if (item.exitCode == 0) cs.onSurfaceVariant else cs.error,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class HubRowSpec(
    val icon: ImageVector,
    val shape: Shape,
    val titleRes: Int,
    val subRes: Int,
    val onClick: () -> Unit,
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CustomizeHubTab(callbacks: MainShellCallbacks) {
    val cs = MaterialTheme.colorScheme
    val secondarySections = listOf(
        HubRowSpec(
            icon = Icons.Rounded.InstallMobile,
            shape = MaterialShapes.Sunny.toShape(),
            titleRes = R.string.apk_title,
            subRes = R.string.apk_hub_sub,
            onClick = { callbacks.onOpenApkInstaller() },
        ),
        HubRowSpec(
            icon = Icons.Rounded.Apps,
            shape = MaterialShapes.SoftBurst.toShape(),
            titleRes = R.string.custom_icons_title,
            subRes = R.string.custom_icons_sub,
            onClick = { callbacks.onOpenIcons() },
        ),
        HubRowSpec(
            icon = Icons.Rounded.FontDownload,
            shape = MaterialShapes.Oval.toShape(),
            titleRes = R.string.custom_fonts_title,
            subRes = R.string.custom_fonts_sub,
            onClick = { callbacks.onOpenFonts() },
        ),
        HubRowSpec(
            icon = Icons.Rounded.AcUnit,
            shape = MaterialShapes.Pill.toShape(),
            titleRes = R.string.unfreeze_title,
            subRes = R.string.unfreeze_hub_sub,
            onClick = { callbacks.onOpenUnfreeze() },
        ),
        HubRowSpec(
            icon = Icons.Rounded.Edit,
            shape = MaterialShapes.Cookie4Sided.toShape(),
            titleRes = R.string.setedit_title,
            subRes = R.string.setedit_hub_sub,
            onClick = { callbacks.onOpenSetEdit() },
        ),
        HubRowSpec(
            icon = Icons.Rounded.PowerSettingsNew,
            shape = MaterialShapes.Clover4Leaf.toShape(),
            titleRes = R.string.dp_title,
            subRes = R.string.dp_hub_sub,
            onClick = { callbacks.onOpenDoublePower() },
        ),
        HubRowSpec(
            icon = Icons.Rounded.Tune,
            shape = MaterialShapes.Gem.toShape(),
            titleRes = R.string.custom_misc_title,
            subRes = R.string.custom_misc_sub,
            onClick = { callbacks.onOpenMisc() },
        ),
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = stringResource(R.string.custom_title),
            style = MaterialTheme.typography.displayMedium,
            color = cs.onSurface,
        )

        // Large featured Modules card with New badge
        val modulesCardShape = RoundedCornerShape(28.dp)
        Surface(
            shape = modulesCardShape,
            color = cs.primaryContainer,
            contentColor = cs.onPrimaryContainer,
            modifier = Modifier
                .fillMaxWidth()
                .clip(modulesCardShape)
                .clickable { callbacks.onOpenModules() },
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 18.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(54.dp)
                        .clip(MaterialShapes.Cookie9Sided.toShape())
                        .background(cs.primary),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Extension,
                        contentDescription = null,
                        tint = cs.onPrimary,
                        modifier = Modifier.size(28.dp),
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.modules_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = cs.onPrimaryContainer,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = stringResource(R.string.modules_hub_sub),
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onPrimaryContainer.copy(alpha = 0.82f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = cs.onPrimaryContainer,
                    modifier = Modifier.size(24.dp),
                )
            }
        }

        // Expressive contrasting hero tiles
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            HeroHubCard(
                title = stringResource(R.string.custom_settings_title),
                subtitle = stringResource(R.string.custom_settings_sub),
                icon = Icons.Rounded.Settings,
                badgeShape = MaterialShapes.Cookie9Sided.toShape(),
                containerColor = cs.primaryContainer,
                contentColor = cs.onPrimaryContainer,
                badgeBg = cs.primary,
                badgeFg = cs.onPrimary,
                onClick = { callbacks.onOpenSettingsTheme() },
                modifier = Modifier.weight(1f),
            )
            HeroHubCard(
                title = stringResource(R.string.custom_theme_title),
                subtitle = stringResource(R.string.custom_theme_sub),
                icon = Icons.Rounded.Palette,
                badgeShape = MaterialShapes.Clover4Leaf.toShape(),
                containerColor = cs.secondaryContainer,
                contentColor = cs.onSecondaryContainer,
                badgeBg = cs.secondary,
                badgeFg = cs.onSecondary,
                onClick = { callbacks.onOpenTheme() },
                modifier = Modifier.weight(1f),
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            secondarySections.forEachIndexed { idx, item ->
                val cardShape = segmentedCardShape(idx, secondarySections.size)
                Surface(
                    shape = cardShape,
                    color = cs.surfaceContainerHigh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(cardShape)
                        .clickable(onClick = item.onClick),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(46.dp)
                                .clip(item.shape)
                                .background(cs.primaryContainer),
                        ) {
                            Icon(
                                imageVector = item.icon,
                                contentDescription = null,
                                tint = cs.onPrimaryContainer,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(item.titleRes),
                                style = MaterialTheme.typography.titleMedium,
                                color = cs.onSurface,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = stringResource(item.subRes),
                                style = MaterialTheme.typography.bodyMedium,
                                color = cs.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroHubCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    badgeShape: Shape,
    containerColor: Color,
    contentColor: Color,
    badgeBg: Color,
    badgeFg: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cardShape = RoundedCornerShape(28.dp)
    Surface(
        shape = cardShape,
        color = containerColor,
        contentColor = contentColor,
        modifier = modifier
            .height(176.dp)
            .clip(cardShape)
            .clickable(onClick = onClick),
    ) {
        Column(
            verticalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(48.dp)
                    .clip(badgeShape)
                    .background(badgeBg),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = badgeFg,
                    modifier = Modifier.size(24.dp),
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = contentColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = contentColor.copy(alpha = 0.78f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AppSettingsTab(
    state: MainUiState,
    callbacks: MainShellCallbacks,
) {
    val cs = MaterialTheme.colorScheme
    val uriHandler = LocalUriHandler.current
    var showLangDialog by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }
    val activeLangName = APP_LANGUAGES.firstOrNull { it.code == state.currentLang }?.nativeName
        ?: stringResource(R.string.settings_lang_auto)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = stringResource(R.string.settings_title),
            style = MaterialTheme.typography.displayMedium,
            color = cs.onSurface,
        )

        // Expressive numeric hero card for timeout (neutral tonal surface, high-contrast primary)
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = cs.surfaceContainerHigh,
            contentColor = cs.onSurface,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(42.dp)
                                .clip(MaterialShapes.Sunny.toShape())
                                .background(cs.primaryContainer),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Timer,
                                contentDescription = null,
                                tint = cs.onPrimaryContainer,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_timeout_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = cs.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.settings_timeout_sub),
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.settings_timeout_value, state.timeoutSec),
                        style = MaterialTheme.typography.displaySmall,
                        color = cs.primary,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                Spacer(Modifier.height(10.dp))
                Slider(
                    value = state.timeoutSec.toFloat().coerceIn(5f, 90f),
                    onValueChange = { callbacks.onChangeTimeout(it.roundToInt()) },
                    valueRange = 5f..90f,
                    colors = SliderDefaults.colors(
                        thumbColor = cs.primary,
                        activeTrackColor = cs.primary,
                        inactiveTrackColor = cs.surfaceContainerHighest,
                    ),
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            SettingsSwitchItem(
                shape = segmentedCardShape(0, 2),
                icon = Icons.Rounded.SportsEsports,
                title = stringResource(R.string.settings_require_game_title),
                subtitle = stringResource(R.string.settings_require_game_sub),
                checked = state.requireGame,
                onCheckedChange = { callbacks.onToggleRequireGame(it) },
            )
            SettingsSwitchItem(
                shape = segmentedCardShape(1, 3),
                icon = Icons.Rounded.Memory,
                title = stringResource(R.string.settings_daemon_title),
                subtitle = stringResource(R.string.settings_daemon_sub),
                checked = state.daemonOn,
                onCheckedChange = { callbacks.onToggleDaemon(it) },
            )
            SettingsSwitchItem(
                shape = segmentedCardShape(2, 3),
                icon = Icons.Rounded.Refresh,
                title = stringResource(R.string.settings_auto_update_title),
                subtitle = stringResource(R.string.settings_auto_update_sub),
                checked = state.autoUpdateCheck,
                onCheckedChange = { callbacks.onToggleAutoUpdate(it) },
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            SettingsActionItem(
                shape = segmentedCardShape(0, 5),
                icon = Icons.Rounded.Language,
                title = stringResource(R.string.settings_lang_title),
                subtitle = activeLangName,
                onClick = { showLangDialog = true },
            )
            SettingsActionItem(
                shape = segmentedCardShape(1, 5),
                icon = Icons.Rounded.SportsEsports,
                title = stringResource(R.string.settings_supported_games),
                subtitle = stringResource(R.string.settings_supported_games_sub),
                onClick = { callbacks.onOpenGameList() },
            )
            SettingsActionItem(
                shape = segmentedCardShape(2, 6),
                icon = Icons.Rounded.Refresh,
                title = stringResource(R.string.settings_rerun_setup),
                subtitle = stringResource(R.string.settings_rerun_setup_sub),
                onClick = { callbacks.onRerunSetup() },
            )
            SettingsActionItem(
                shape = segmentedCardShape(3, 6),
                icon = Icons.Rounded.BugReport,
                title = stringResource(R.string.settings_export_logs),
                subtitle = stringResource(R.string.settings_export_logs_sub),
                onClick = { callbacks.onExportLogs() },
            )
            SettingsActionItem(
                shape = segmentedCardShape(4, 6),
                icon = Icons.Rounded.Refresh,
                title = if (state.updateAvailable.isNotEmpty()) {
                    stringResource(R.string.settings_install_update_fmt, state.updateAvailable)
                } else {
                    stringResource(R.string.settings_check_update_title)
                },
                subtitle = state.updateStatus.ifEmpty { stringResource(R.string.settings_check_update_sub) },
                onClick = {
                    if (state.updateAvailable.isNotEmpty()) callbacks.onInstallUpdate()
                    else callbacks.onCheckUpdates()
                },
            )
            SettingsActionItem(
                shape = segmentedCardShape(5, 6),
                icon = Icons.Rounded.Refresh,
                title = stringResource(R.string.settings_reset_all_title),
                subtitle = stringResource(R.string.settings_reset_all_sub),
                onClick = { showResetDialog = true },
            )
        }

        if (showResetDialog) {
            AlertDialog(
                onDismissRequest = { showResetDialog = false },
                title = { Text(stringResource(R.string.settings_reset_all_title)) },
                text = { Text(stringResource(R.string.settings_reset_all_confirm)) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showResetDialog = false
                            callbacks.onResetAllChanges()
                        },
                    ) {
                        Text(stringResource(R.string.settings_reset_all_btn))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showResetDialog = false }) {
                        Text(stringResource(android.R.string.cancel))
                    }
                },
            )
        }

        if (showLangDialog) {
            AlertDialog(
                onDismissRequest = { showLangDialog = false },
                title = { Text(stringResource(R.string.settings_lang_title)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        APP_LANGUAGES.forEachIndexed { idx, lang ->
                            val selected = lang.code == state.currentLang
                            val shape = segmentedCardShape(idx, APP_LANGUAGES.size)
                            Surface(
                                shape = shape,
                                color = if (selected) cs.primaryContainer else cs.surfaceContainerHigh,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(shape)
                                    .clickable {
                                        showLangDialog = false
                                        callbacks.onSelectLanguage(lang.code)
                                    },
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                ) {
                                    Text(
                                        text = lang.nativeName,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = if (selected) cs.onPrimaryContainer else cs.onSurface,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (selected) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = cs.onPrimaryContainer,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showLangDialog = false }) {
                        Text(stringResource(R.string.common_close))
                    }
                },
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            SettingsActionItem(
                shape = segmentedCardShape(0, 3),
                icon = Icons.Rounded.Code,
                title = stringResource(R.string.settings_link_github),
                subtitle = "github.com/Bebrazui/GC-Tune",
                onClick = { runCatching { uriHandler.openUri("https://github.com/Bebrazui/GC-Tune") } },
            )
            SettingsActionItem(
                shape = segmentedCardShape(1, 3),
                icon = Icons.Rounded.Person,
                title = stringResource(R.string.settings_link_author),
                subtitle = "@Qxora",
                onClick = { runCatching { uriHandler.openUri("https://t.me/Qxora") } },
            )
            SettingsActionItem(
                shape = segmentedCardShape(2, 3),
                icon = Icons.Rounded.Campaign,
                title = stringResource(R.string.settings_link_channel),
                subtitle = "@GCTune",
                onClick = { runCatching { uriHandler.openUri("https://t.me/GCTune") } },
            )
        }

        Column(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.padding(horizontal = 6.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_about_footer, state.versionName),
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
            )
            if (state.navDaemonVersion.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.settings_nav_daemon_fmt, state.navDaemonVersion),
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
            }
            if (state.engineVersion.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.settings_engine_fmt, state.engineVersion),
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SettingsSwitchItem(
    shape: RoundedCornerShape,
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = shape,
        color = cs.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable { onCheckedChange(!checked) },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = cs.primary,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = cs.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
            )
        }
    }
}

@Composable
private fun SettingsActionItem(
    shape: RoundedCornerShape,
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = shape,
        color = cs.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClick = onClick),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = cs.primary,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = cs.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = cs.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}
