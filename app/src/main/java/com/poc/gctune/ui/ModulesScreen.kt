package com.poc.gctune.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.PriorityHigh
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.poc.gctune.R

data class ModuleRowItem(
    val id: String,
    val name: String,
    val version: String,
    val author: String,
    val description: String,
    val enabled: Boolean,
    val applyCode: String,
    val revertCode: String,
    val overlaysLabel: String,
    val icon: Bitmap?,
)

class ModulesUiState {
    var modules by mutableStateOf<List<ModuleRowItem>>(emptyList())
    var busy by mutableStateOf(false)
    var showHint by mutableStateOf(false)
    var statusText by mutableStateOf("")
    var statusError by mutableStateOf(false)

    // Interactive Magisk-style terminal installer state
    var terminalVisible by mutableStateOf(false)
    var terminalTitle by mutableStateOf("")
    var terminalSubtitle by mutableStateOf("")
    var terminalRunning by mutableStateOf(false)
    var terminalFailed by mutableStateOf(false)
    var waitingVolKey by mutableStateOf(false)
    var terminalLines by mutableStateOf<List<String>>(emptyList())
}

interface ModulesCallbacks {
    fun onBack()
    fun onInstallZip()
    fun onToggleModule(id: String, enable: Boolean)
    fun onDeleteModule(id: String)
    fun onCloseTerminal()
    fun onCancelTerminal()
    fun onCopyTerminalLog()
    fun onVolumeKey(up: Boolean)
}

object ModulesHost {
    @JvmStatic
    fun mount(activity: ComponentActivity, state: ModulesUiState, callbacks: ModulesCallbacks) {
        activity.setContent {
            GctExpressiveTheme {
                ModulesScreen(state = state, callbacks = callbacks)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ModulesScreen(
    state: ModulesUiState,
    callbacks: ModulesCallbacks,
) {
    val cs = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    var inspectMod by remember { mutableStateOf<ModuleRowItem?>(null) }

    AnimatedContent(
        targetState = state.terminalVisible,
        transitionSpec = {
            val spatial = motion.defaultSpatialSpec<IntOffset>()
            val effects = motion.fastEffectsSpec<Float>()
            if (targetState) {
                (slideInVertically(spatial) { it / 5 } + fadeIn(effects)) togetherWith fadeOut(effects)
            } else {
                fadeIn(effects) togetherWith (slideOutVertically(spatial) { it / 5 } + fadeOut(effects))
            }
        },
        label = "modules_terminal_switch",
    ) { showTerm ->
        if (showTerm) {
            ModuleTerminalScreen(state = state, callbacks = callbacks)
        } else {
            SubScreenScaffold(
                title = stringResource(R.string.modules_title),
                onBack = { callbacks.onBack() },
                hintVisible = state.showHint,
            ) {
                Button(
                    onClick = { callbacks.onInstallZip() },
                    shapes = ButtonDefaults.shapes(),
                    contentPadding = PaddingValues(vertical = 15.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.modules_install_zip),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }

                StatusNoteCard(text = state.statusText, isError = state.statusError)

                if (state.modules.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(26.dp),
                        color = cs.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.modules_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(18.dp),
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        state.modules.forEachIndexed { idx, mod ->
                            val shape = segmentedCardShape(idx, state.modules.size)
                            Surface(
                                shape = shape,
                                color = cs.surfaceContainerHigh,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        if (mod.icon != null) {
                                            Image(
                                                bitmap = mod.icon.asImageBitmap(),
                                                contentDescription = null,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier
                                                    .size(48.dp)
                                                    .clip(RoundedCornerShape(16.dp)),
                                            )
                                        } else {
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier
                                                    .size(48.dp)
                                                    .clip(MaterialShapes.Clover4Leaf.toShape())
                                                    .background(cs.primaryContainer),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Extension,
                                                    contentDescription = null,
                                                    tint = cs.onPrimaryContainer,
                                                    modifier = Modifier.size(24.dp),
                                                )
                                            }
                                        }
                                        Spacer(Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = mod.name,
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = cs.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            val meta = buildString {
                                                append("v")
                                                append(mod.version)
                                                if (mod.author.isNotEmpty()) {
                                                    append(" · ")
                                                    append(mod.author)
                                                }
                                            }
                                            Text(
                                                text = meta,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = cs.primary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        Switch(
                                            checked = mod.enabled,
                                            enabled = !state.busy,
                                            onCheckedChange = { callbacks.onToggleModule(mod.id, it) },
                                        )
                                    }

                                    if (mod.description.isNotEmpty()) {
                                        Text(
                                            text = mod.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = cs.onSurfaceVariant,
                                        )
                                    }

                                    if (mod.overlaysLabel.isNotEmpty()) {
                                        Text(
                                            text = stringResource(R.string.modules_overlays_fmt, mod.overlaysLabel),
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontFamily = FontFamily.Monospace,
                                            ),
                                            color = cs.onSurfaceVariant,
                                        )
                                    }

                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        FilledTonalButton(
                                            onClick = { inspectMod = mod },
                                            shapes = ButtonDefaults.shapes(),
                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                        ) {
                                            Icon(Icons.Rounded.Code, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = stringResource(R.string.modules_view_code),
                                                style = MaterialTheme.typography.labelMedium,
                                            )
                                        }
                                        Spacer(Modifier.weight(1f))
                                        TextButton(
                                            onClick = { callbacks.onDeleteModule(mod.id) },
                                            enabled = !state.busy,
                                            shapes = ButtonDefaults.shapes(),
                                            colors = ButtonDefaults.textButtonColors(contentColor = cs.error),
                                        ) {
                                            Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(
                                                text = stringResource(R.string.modules_delete),
                                                style = MaterialTheme.typography.labelMedium,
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
    }

    inspectMod?.let { mod ->
        AlertDialog(
            onDismissRequest = { inspectMod = null },
            title = { Text("${mod.name} — ${stringResource(R.string.modules_code_dialog_title)}") },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    if (mod.applyCode.isEmpty() && mod.revertCode.isEmpty()) {
                        Text(
                            text = stringResource(R.string.modules_no_code),
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    if (mod.applyCode.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.modules_apply_label),
                            style = MaterialTheme.typography.labelLarge,
                            color = cs.primary,
                        )
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = cs.surfaceContainerLowest,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = mod.applyCode,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    lineHeight = 16.sp,
                                ),
                                color = cs.onSurface,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }
                    if (mod.revertCode.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.modules_revert_label),
                            style = MaterialTheme.typography.labelLarge,
                            color = cs.primary,
                        )
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = cs.surfaceContainerLowest,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = mod.revertCode,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    lineHeight = 16.sp,
                                ),
                                color = cs.onSurface,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { inspectMod = null }) {
                    Text(stringResource(R.string.common_close))
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ModuleTerminalScreen(
    state: ModulesUiState,
    callbacks: ModulesCallbacks,
) {
    val cs = MaterialTheme.colorScheme
    val listState = rememberLazyListState()

    LaunchedEffect(state.terminalLines.size) {
        if (state.terminalLines.isNotEmpty()) {
            listState.animateScrollToItem(state.terminalLines.lastIndex)
        }
    }

    val badgeShape = when {
        state.terminalFailed -> MaterialShapes.SoftBurst.toShape()
        else -> MaterialShapes.Cookie9Sided.toShape()
    }
    val badgeBg = when {
        state.terminalFailed -> cs.error
        state.terminalRunning -> cs.primaryContainer
        else -> cs.primary
    }
    val badgeFg = when {
        state.terminalFailed -> cs.onError
        state.terminalRunning -> cs.onPrimaryContainer
        else -> cs.onPrimary
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = cs.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Header banner
            Surface(
                shape = RoundedCornerShape(26.dp),
                color = if (state.terminalFailed) cs.errorContainer else cs.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(16.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(46.dp)
                            .clip(badgeShape)
                            .background(badgeBg),
                    ) {
                        when {
                            state.terminalRunning -> LoadingIndicator(
                                modifier = Modifier.size(26.dp),
                                color = badgeFg,
                            )
                            state.terminalFailed -> Icon(
                                imageVector = Icons.Rounded.PriorityHigh,
                                contentDescription = null,
                                tint = badgeFg,
                                modifier = Modifier.size(24.dp),
                            )
                            else -> Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = badgeFg,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.terminalTitle,
                            style = MaterialTheme.typography.titleLarge,
                            color = if (state.terminalFailed) cs.onErrorContainer else cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (state.terminalSubtitle.isNotEmpty()) {
                            Text(
                                text = state.terminalSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (state.terminalFailed) {
                                    cs.onErrorContainer.copy(alpha = 0.8f)
                                } else {
                                    cs.onSurfaceVariant
                                },
                            )
                        }
                    }
                }
            }

            // Magisk-style live console log surface
            Surface(
                shape = RoundedCornerShape(26.dp),
                color = cs.surfaceContainerLowest,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(state.terminalLines) { line ->
                        val lineColor = when {
                            line.startsWith("!") || line.startsWith("ERROR") -> cs.error
                            line.startsWith("*") || line.startsWith("- Done") || line.startsWith("- Revert") -> cs.primary
                            line.startsWith("-") -> cs.onSurface
                            else -> cs.onSurfaceVariant
                        }
                        Text(
                            text = line,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace,
                                lineHeight = 18.sp,
                                fontWeight = if (line.startsWith("*")) FontWeight.Bold else FontWeight.Normal,
                            ),
                            color = lineColor,
                        )
                    }
                }
            }

            // Interactive Vol+ / Vol- controls when script calls chooseport
            if (state.waitingVolKey) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Button(
                        onClick = { callbacks.onVolumeKey(true) },
                        shapes = ButtonDefaults.shapes(),
                        contentPadding = PaddingValues(vertical = 14.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.VolumeUp, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Vol+", style = MaterialTheme.typography.labelLarge)
                    }
                    FilledTonalButton(
                        onClick = { callbacks.onVolumeKey(false) },
                        shapes = ButtonDefaults.shapes(),
                        contentPadding = PaddingValues(vertical = 14.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.VolumeDown, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Vol-", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            // Bottom action bar
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                FilledTonalButton(
                    onClick = { callbacks.onCopyTerminalLog() },
                    shapes = ButtonDefaults.shapes(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.modules_terminal_copy))
                }

                if (state.terminalRunning) {
                    Button(
                        onClick = { callbacks.onCancelTerminal() },
                        shapes = ButtonDefaults.shapes(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = cs.error,
                            contentColor = cs.onError,
                        ),
                        contentPadding = PaddingValues(vertical = 14.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.modules_terminal_cancel))
                    }
                } else {
                    Button(
                        onClick = { callbacks.onCloseTerminal() },
                        shapes = ButtonDefaults.shapes(),
                        contentPadding = PaddingValues(vertical = 14.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.modules_terminal_done))
                    }
                }
            }
        }
    }
}
