package com.poc.gctune.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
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
    var debloatInstalled by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var showHint by mutableStateOf(false)
    var statusText by mutableStateOf("")
    var statusError by mutableStateOf(false)
}

interface ModulesCallbacks {
    fun onBack()
    fun onInstallZip()
    fun onInstallBundledDebloat()
    fun onToggleModule(id: String, enable: Boolean)
    fun onDeleteModule(id: String)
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
    var inspectMod by remember { mutableStateOf<ModuleRowItem?>(null) }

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

        if (!state.debloatInstalled) {
            FilledTonalButton(
                onClick = { callbacks.onInstallBundledDebloat() },
                shapes = ButtonDefaults.shapes(),
                contentPadding = PaddingValues(vertical = 13.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Rounded.Shield, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(text = stringResource(R.string.modules_install_debloat))
            }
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
