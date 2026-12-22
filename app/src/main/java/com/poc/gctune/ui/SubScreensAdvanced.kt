package com.poc.gctune.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FindReplace
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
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
import kotlin.math.roundToInt

// -------------------------------------------------------- Settings Theme UI
data class SettingsStringRowItem(
    val resName: String,
    val origValue: String,
    val overrideValue: String?,
)

class SettingsThemeUiState {
    var showHint by mutableStateOf(false)
    var accentArgb by mutableIntStateOf(0xFF3D7D56.toInt())
    var hexText by mutableStateOf("#3D7D56")
    var hue by mutableFloatStateOf(140f)
    var sat by mutableFloatStateOf(50f)
    var value by mutableFloatStateOf(50f)
    var monet by mutableStateOf(true)
    var tintBg by mutableStateOf(true)
    var tintText by mutableStateOf(true)
    var colorStatus by mutableStateOf("")
    var colorStatusError by mutableStateOf(false)

    var aboutPhoto by mutableStateOf<Bitmap?>(null)
    var aboutPhotoStatus by mutableStateOf("")
    var aboutPhotoError by mutableStateOf(false)

    var devName by mutableStateOf("")
    var strDevLabel by mutableStateOf("")
    var strChipLabel by mutableStateOf("")
    var strDisplayLabel by mutableStateOf("")
    var aboutStringsStatus by mutableStateOf("")
    var aboutStringsError by mutableStateOf(false)

    var searchQuery by mutableStateOf("")
    var searchStatus by mutableStateOf("")
    var searchResults by mutableStateOf<List<SettingsStringRowItem>>(emptyList())
    var showBulkReplace by mutableStateOf(false)
    var targetPkg by mutableStateOf("com.android.settings")
    var targetTint by mutableStateOf(false)

    // M3E in-screen dialogs (replaces legacy Android AlertDialogs)
    var editingString by mutableStateOf<SettingsStringRowItem?>(null)
    var showPickPkgDialog by mutableStateOf(false)

    var presetStatus by mutableStateOf("")
}

interface SettingsThemeCallbacks {
    fun onBack()
    fun onToggleMonet(enabled: Boolean)
    fun onSelectColor(argb: Int)
    fun onHsvChanged(h: Float, s: Float, v: Float)
    fun onHexChanged(hex: String)
    fun onToggleTintBg(enabled: Boolean)
    fun onToggleTintText(enabled: Boolean)
    fun onApplyColor()
    fun onResetColor()

    fun onPickPhoto()
    fun onApplyPhoto()
    fun onResetPhoto()

    fun onApplyAboutStrings(devName: String, devLabel: String, chipLabel: String, dispLabel: String)
    fun onResetAboutStrings()

    fun onSearchQueryChanged(query: String)
    fun onEditStringRow(resName: String, origValue: String)
    fun onBulkReplace()
    fun onApplyCustomStrings()
    fun onResetCustomStrings()
    fun onSelectTargetPkg(pkg: String)
    fun onPickCustomTargetPkg()
    fun onToggleTargetTint(enabled: Boolean)
    fun onSaveStringOverride(resName: String, newValue: String, applyNow: Boolean)

    fun onExportJson()
    fun onImportJson()
}

private val ST_PRESETS = listOf(
    0xFF3D7D56.toInt(), 0xFFE53935.toInt(), 0xFF1E88E5.toInt(), 0xFFFDD835.toInt(), 0xFF8E24AA.toInt(),
    0xFFFB8C00.toInt(), 0xFF00ACC1.toInt(), 0xFFF06292.toInt(), 0xFF5D4037.toInt(), 0xFF455A64.toInt(),
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsThemeScreen(
    state: SettingsThemeUiState,
    callbacks: SettingsThemeCallbacks,
) {
    val cs = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val accentColor = Color(state.accentArgb or (0xFF shl 24))
    var subTab by remember { mutableIntStateOf(0) }
    val tabLabels = listOf(
        stringResource(R.string.st_tab_colors),
        stringResource(R.string.st_tab_about),
        stringResource(R.string.st_tab_texts),
    )

    SubScreenScaffold(
        title = stringResource(R.string.st_title),
        onBack = { callbacks.onBack() },
        hintVisible = state.showHint,
    ) {
        // M3 Expressive segmented tab bar
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = cs.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(4.dp),
            ) {
                tabLabels.forEachIndexed { idx, label ->
                    val selected = subTab == idx
                    ToggleButton(
                        checked = selected,
                        onCheckedChange = { subTab = idx },
                        shapes = ToggleButtonDefaults.shapes(),
                        colors = ToggleButtonDefaults.toggleButtonColors(
                            containerColor = Color.Transparent,
                            contentColor = cs.onSurfaceVariant,
                            checkedContainerColor = cs.primaryContainer,
                            checkedContentColor = cs.onPrimaryContainer,
                        ),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        AnimatedContent(
            targetState = subTab,
            transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                val spatial = motion.defaultSpatialSpec<IntOffset>()
                val effects = motion.fastEffectsSpec<Float>()
                (slideInHorizontally(spatial) { dir * (it / 4) } + fadeIn(effects)) togetherWith
                    (slideOutHorizontally(spatial) { -dir * (it / 4) } + fadeOut(effects))
            },
            label = "st_subtab",
        ) { tab ->
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                when (tab) {
                    0 -> SettingsColorsSection(state, accentColor, callbacks)
                    1 -> SettingsAboutSection(state, callbacks)
                    else -> SettingsTextsSection(state, callbacks)
                }
            }
        }
    }

    // M3E dialog: edit single string override
    state.editingString?.let { editing ->
        var text by remember(editing.resName) { mutableStateOf(editing.overrideValue ?: editing.origValue) }
        AlertDialog(
            onDismissRequest = { state.editingString = null },
            title = { Text(stringResource(R.string.st_edit_str_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = editing.resName,
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                        color = cs.onSurfaceVariant,
                    )
                    if (editing.origValue.isNotEmpty()) {
                        Text(
                            text = editing.origValue,
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    TonalTextInput(
                        value = text,
                        onValueChange = { text = it },
                        placeholder = stringResource(R.string.st_edit_str_hint),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        state.editingString = null
                        callbacks.onSaveStringOverride(editing.resName, text, true)
                    },
                    shapes = ButtonDefaults.shapes(),
                ) { Text(stringResource(R.string.st_edit_apply_now)) }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        state.editingString = null
                        callbacks.onSaveStringOverride(editing.resName, text, false)
                    }) { Text(stringResource(R.string.st_edit_save_only)) }
                    TextButton(onClick = { state.editingString = null }) {
                        Text(stringResource(R.string.common_cancel))
                    }
                }
            },
        )
    }

    // M3E dialog: pick custom package name for universal theme/text editor
    if (state.showPickPkgDialog) {
        var pkgInput by remember { mutableStateOf(state.targetPkg) }
        AlertDialog(
            onDismissRequest = { state.showPickPkgDialog = false },
            title = { Text(stringResource(R.string.st_pick_pkg_title)) },
            text = {
                TonalTextInput(
                    value = pkgInput,
                    onValueChange = { pkgInput = it },
                    placeholder = "com.android.dialer",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cleaned = pkgInput.trim()
                        if (cleaned.contains(".")) {
                            state.showPickPkgDialog = false
                            callbacks.onSelectTargetPkg(cleaned)
                        }
                    },
                    shapes = ButtonDefaults.shapes(),
                ) { Text(stringResource(R.string.st_edit_apply_now)) }
            },
            dismissButton = {
                TextButton(onClick = { state.showPickPkgDialog = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SettingsColorsSection(
    state: SettingsThemeUiState,
    accentColor: Color,
    callbacks: SettingsThemeCallbacks,
) {
    val cs = MaterialTheme.colorScheme

    // Live Before / After preview card
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        val stockBlue = Color(0xFF2979FF)
        val afterBg = if (state.tintBg) {
            lerp(Color(0xFF141416), accentColor, 0.14f)
        } else {
            Color(0xFF141416)
        }
        val afterCardBg = if (state.tintBg) {
            lerp(Color(0xFF222226), accentColor, 0.22f)
        } else {
            Color(0xFF222226)
        }
        val afterTitleColor = if (state.tintText) accentColor else Color(0xFFECECEE)

        SettingsColorMiniPreview(
            badge = stringResource(R.string.st_before),
            bg = Color(0xFF141416),
            cardBg = Color(0xFF222226),
            accent = stockBlue,
            titleColor = Color(0xFFECECEE),
            hexLabel = "#2979FF",
            modifier = Modifier.weight(1f),
        )
        SettingsColorMiniPreview(
            badge = stringResource(R.string.st_after),
            bg = afterBg,
            cardBg = afterCardBg,
            accent = accentColor,
            titleColor = afterTitleColor,
            hexLabel = state.hexText,
            modifier = Modifier.weight(1f),
        )
    }

    // Color picker card
    Surface(
        shape = RoundedCornerShape(26.dp),
        color = cs.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.st_monet_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = cs.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.st_monet_sub),
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = state.monet,
                    onCheckedChange = { callbacks.onToggleMonet(it) },
                )
            }

            AnimatedVisibility(visible = !state.monet) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ColorSwatchesGrid(
                        colors = ST_PRESETS,
                        selectedColor = state.accentArgb,
                        onSelect = { callbacks.onSelectColor(it) },
                    )
                    ExpressiveSliderRow(
                        label = stringResource(R.string.st_hue),
                        valueText = "${state.hue.roundToInt()}°",
                        value = state.hue,
                        range = 0f..360f,
                        onValueChange = { callbacks.onHsvChanged(it, state.sat, state.value) },
                    )
                    ExpressiveSliderRow(
                        label = stringResource(R.string.st_sat),
                        valueText = "${state.sat.roundToInt()}%",
                        value = state.sat,
                        range = 0f..100f,
                        onValueChange = { callbacks.onHsvChanged(state.hue, it, state.value) },
                    )
                    ExpressiveSliderRow(
                        label = stringResource(R.string.st_val),
                        valueText = "${state.value.roundToInt()}%",
                        value = state.value,
                        range = 15f..100f,
                        onValueChange = { callbacks.onHsvChanged(state.hue, state.sat, it) },
                    )
                    TonalTextInput(
                        value = state.hexText,
                        onValueChange = { callbacks.onHexChanged(it) },
                        placeholder = "#3D7D56",
                        monospace = true,
                    )
                }
            }
        }
    }

    // Scope switches (segmented)
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Surface(
            shape = segmentedCardShape(0, 2),
            color = cs.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.st_tint_bg_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = cs.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.st_tint_bg_sub),
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = state.tintBg,
                    onCheckedChange = { callbacks.onToggleTintBg(it) },
                )
            }
        }
        Surface(
            shape = segmentedCardShape(1, 2),
            color = cs.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.st_tint_text_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = cs.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.st_tint_text_sub),
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = state.tintText,
                    onCheckedChange = { callbacks.onToggleTintText(it) },
                )
            }
        }
    }

    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Button(
            onClick = { callbacks.onApplyColor() },
            shapes = ButtonDefaults.shapes(),
            contentPadding = PaddingValues(vertical = 14.dp),
            modifier = Modifier.weight(1f),
        ) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.st_apply_color))
        }
        FilledTonalButton(
            onClick = { callbacks.onResetColor() },
            shapes = ButtonDefaults.shapes(),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        ) {
            Text(stringResource(R.string.common_reset))
        }
    }

    StatusNoteCard(text = state.colorStatus, isError = state.colorStatusError)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SettingsAboutSection(
    state: SettingsThemeUiState,
    callbacks: SettingsThemeCallbacks,
) {
    val cs = MaterialTheme.colorScheme

    // Live Before / After About Phone preview
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        AboutMiniPreview(
            badge = stringResource(R.string.st_before),
            photo = null,
            logoText = "OriginOS",
            deviceName = "vivo",
            chipLabel = "CPU",
            modifier = Modifier.weight(1f),
        )
        AboutMiniPreview(
            badge = stringResource(R.string.st_after),
            photo = state.aboutPhoto,
            logoText = "OriginOS",
            deviceName = state.devName.ifEmpty { state.strDevLabel.ifEmpty { "vivo" } },
            chipLabel = state.strChipLabel.ifEmpty { "CPU" },
            modifier = Modifier.weight(1f),
        )
    }

    // Compatibility notice: About photo replacement depends on firmware ThemeResources
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = cs.secondaryContainer,
        contentColor = cs.onSecondaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Info,
                contentDescription = null,
                tint = cs.onSecondaryContainer,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = stringResource(R.string.st_photo_compat_note),
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSecondaryContainer,
            )
        }
    }

    // About Phone photo card
    Surface(
        shape = RoundedCornerShape(26.dp),
        color = cs.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.st_about_photo_section),
                style = MaterialTheme.typography.titleMedium,
                color = cs.onSurface,
            )
            Text(
                text = stringResource(R.string.st_about_photo_sub),
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
            )
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = cs.surfaceContainerLowest,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(150.dp),
            ) {
                val bmp = state.aboutPhoto
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Image,
                            contentDescription = null,
                            tint = cs.onSurfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.size(36.dp),
                        )
                    }
                }
            }
            FilledTonalButton(
                onClick = { callbacks.onPickPhoto() },
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.st_pick_photo))
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Button(
                    onClick = { callbacks.onApplyPhoto() },
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.st_install_photo))
                }
                FilledTonalButton(
                    onClick = { callbacks.onResetPhoto() },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(stringResource(R.string.common_reset))
                }
            }
            if (state.aboutPhotoStatus.isNotEmpty()) {
                Text(
                    text = state.aboutPhotoStatus,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (state.aboutPhotoError) cs.error else cs.onSurfaceVariant,
                )
            }
        }
    }

    // About Phone strings card
    Surface(
        shape = RoundedCornerShape(26.dp),
        color = cs.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.st_about_strings_section),
                style = MaterialTheme.typography.titleMedium,
                color = cs.onSurface,
            )
            Text(
                text = stringResource(R.string.st_about_strings_sub),
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
            )
            LabeledInput(stringResource(R.string.st_field_device_name), state.devName) { state.devName = it }
            LabeledInput(stringResource(R.string.st_field_device_label), state.strDevLabel) { state.strDevLabel = it }
            LabeledInput(stringResource(R.string.st_field_chip_label), state.strChipLabel) { state.strChipLabel = it }
            LabeledInput(stringResource(R.string.st_field_display_label), state.strDisplayLabel) { state.strDisplayLabel = it }
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Button(
                    onClick = {
                        callbacks.onApplyAboutStrings(
                            state.devName,
                            state.strDevLabel,
                            state.strChipLabel,
                            state.strDisplayLabel,
                        )
                    },
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.st_apply_strings))
                }
                FilledTonalButton(
                    onClick = { callbacks.onResetAboutStrings() },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(stringResource(R.string.common_reset))
                }
            }
            if (state.aboutStringsStatus.isNotEmpty()) {
                Text(
                    text = state.aboutStringsStatus,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (state.aboutStringsError) cs.error else cs.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SettingsTextsSection(
    state: SettingsThemeUiState,
    callbacks: SettingsThemeCallbacks,
) {
    val cs = MaterialTheme.colorScheme

    // Search & replace Settings strings card
    Surface(
        shape = RoundedCornerShape(26.dp),
        color = cs.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.st_search_section),
                style = MaterialTheme.typography.titleMedium,
                color = cs.onSurface,
            )
            Text(
                text = stringResource(R.string.st_search_sub),
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
            )
            // Target package selector
            val pkgOptions = listOf(
                "com.android.settings" to "Settings",
                "com.android.systemui" to "SystemUI",
                "com.vivo.upslide" to "UpSlide",
                "com.bbk.launcher2" to "Launcher",
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
            ) {
                pkgOptions.forEach { (pkg, label) ->
                    val selected = state.targetPkg == pkg
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) cs.primaryContainer else cs.surfaceContainerLow,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { callbacks.onSelectTargetPkg(pkg) },
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) cs.onPrimaryContainer else cs.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        )
                    }
                }
                val isCustom = pkgOptions.none { it.first == state.targetPkg }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isCustom) cs.primaryContainer else cs.surfaceContainerLow,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { callbacks.onPickCustomTargetPkg() },
                ) {
                    Text(
                        text = if (isCustom) state.targetPkg else stringResource(R.string.st_pkg_other),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isCustom) cs.onPrimaryContainer else cs.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    )
                }
            }
            if (state.targetPkg != "com.android.settings") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.st_pkg_tint_fmt, state.targetPkg),
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = state.targetTint,
                        onCheckedChange = { callbacks.onToggleTargetTint(it) },
                    )
                }
            }
            TonalTextInput(
                value = state.searchQuery,
                onValueChange = {
                    state.searchQuery = it
                    callbacks.onSearchQueryChanged(it)
                },
                placeholder = stringResource(R.string.st_search_hint),
            )
            if (state.searchStatus.isNotEmpty()) {
                Text(
                    text = state.searchStatus,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
            }
            if (state.searchResults.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    state.searchResults.forEachIndexed { idx, row ->
                        val shape = segmentedCardShape(idx, state.searchResults.size)
                        Surface(
                            shape = shape,
                            color = if (row.overrideValue != null) cs.primaryContainer else cs.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(shape)
                                .clickable { callbacks.onEditStringRow(row.resName, row.origValue) },
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                Text(
                                    text = row.overrideValue ?: row.origValue,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (row.overrideValue != null) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (row.overrideValue != null) cs.onPrimaryContainer else cs.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = if (row.overrideValue != null) "${row.resName} (${row.origValue})" else row.resName,
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    color = if (row.overrideValue != null) cs.onPrimaryContainer.copy(alpha = 0.75f) else cs.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
            if (state.showBulkReplace) {
                FilledTonalButton(
                    onClick = { callbacks.onBulkReplace() },
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.FindReplace, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.st_bulk_replace))
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Button(
                    onClick = { callbacks.onApplyCustomStrings() },
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.st_apply_custom_strings))
                }
                FilledTonalButton(
                    onClick = { callbacks.onResetCustomStrings() },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(stringResource(R.string.st_reset_custom_strings))
                }
            }
        }
    }

    // JSON Preset export / import card
    Surface(
        shape = RoundedCornerShape(26.dp),
        color = cs.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.st_preset_section),
                style = MaterialTheme.typography.titleMedium,
                color = cs.onSurface,
            )
            Text(
                text = stringResource(R.string.st_preset_sub),
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                FilledTonalButton(
                    onClick = { callbacks.onExportJson() },
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.st_export_json))
                }
                FilledTonalButton(
                    onClick = { callbacks.onImportJson() },
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.st_import_json))
                }
            }
            if (state.presetStatus.isNotEmpty()) {
                Text(
                    text = state.presetStatus,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SettingsColorMiniPreview(
    badge: String,
    bg: Color,
    cardBg: Color,
    accent: Color,
    titleColor: Color,
    hexLabel: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = bg,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelMedium,
                    color = titleColor,
                )
                Text(
                    text = hexLabel,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                    ),
                    color = accent,
                )
            }
            // Mini settings row with active pill switch
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = cardBg,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(
                            modifier = Modifier
                                .width(52.dp)
                                .height(6.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(titleColor.copy(alpha = 0.85f)),
                        )
                        Box(
                            modifier = Modifier
                                .width(34.dp)
                                .height(4.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color.White.copy(alpha = 0.35f)),
                        )
                    }
                    // Mini active toggle
                    Box(
                        contentAlignment = Alignment.CenterEnd,
                        modifier = Modifier
                            .width(30.dp)
                            .height(17.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(accent)
                            .padding(2.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(13.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color.White),
                        )
                    }
                }
            }
            // Mini slider bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(cardBg),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.68f)
                        .height(6.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(accent),
                )
            }
        }
    }
}

@Composable
private fun AboutMiniPreview(
    badge: String,
    photo: Bitmap?,
    logoText: String,
    deviceName: String,
    chipLabel: String,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = cs.surfaceContainerHigh,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = badge,
                style = MaterialTheme.typography.labelMedium,
                color = cs.primary,
            )
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = cs.surfaceContainerLowest,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp),
            ) {
                if (photo != null) {
                    Image(
                        bitmap = photo.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = logoText,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = cs.onSurface.copy(alpha = 0.75f),
                        )
                    }
                }
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = cs.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = deviceName,
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = chipLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun LabeledInput(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TonalTextInput(value = value, onValueChange = onValueChange)
    }
}

// ------------------------------------------------------------------ Misc UI
data class AssistantOptionItem(
    val label: String,
    val subtitle: String,
    val pkg: String,
    val target: String,
)

class MiscUiState {
    var hardenTargetLabel by mutableStateOf("GC Tune")
    var hardenProtected by mutableStateOf(true)
    var hardenStatus by mutableStateOf("")
    var keepAlive by mutableStateOf(false)
    var keepStatus by mutableStateOf("")

    var bridgeEnabled by mutableStateOf(true)
    var bridgeStatus by mutableStateOf("")
    var adbExamples by mutableStateOf("")

    var a11yFull by mutableStateOf(false)
    var a11yStatus by mutableStateOf("")

    var assistantLabel by mutableStateOf("")
    var assistantOptions by mutableStateOf<List<AssistantOptionItem>>(emptyList())
    var navAssistOn by mutableStateOf(false)
    var copilotDisabled by mutableStateOf(false)
    var assistStatus by mutableStateOf("")

    var noSafeVol by mutableStateOf(false)
    var noUnplugWake by mutableStateOf(false)
    var headsUpSec by mutableIntStateOf(5)
    var tweaksStatus by mutableStateOf("")

    // Live system flags
    var freeformRadius by mutableIntStateOf(84)
    var iconBlacklist by mutableStateOf("")
    var fullScreenAod by mutableStateOf(false)
    var fullScreenAodBattery by mutableStateOf(false)
    var aodClickSupport by mutableStateOf(false)
    var forceMultiWindow by mutableStateOf(false)
    var widgetBlur by mutableStateOf(false)
    var folderBlurStyle by mutableIntStateOf(3)
    var flagsStatus by mutableStateOf("")
}

interface MiscCallbacks {
    fun onBack()
    fun onToggleHarden(enabled: Boolean)
    fun onPickHardenApp()
    fun onFreezeApp()
    fun onToggleKeepAlive(enabled: Boolean)

    fun onToggleBridge(enabled: Boolean)
    fun onCopyAdbExamples()

    fun onToggleA11yFull(enabled: Boolean)

    fun onPickAssistant()
    fun onRestoreStockAssistant()
    fun onSelectAssistantOption(pkg: String, target: String, label: String)
    fun onToggleNavAssist(enabled: Boolean)
    fun onToggleCopilotOff(enabled: Boolean)

    fun onToggleSafeVol(enabled: Boolean)
    fun onToggleUnplugWake(enabled: Boolean)
    fun onChangeHeadsUpSec(sec: Int)
    fun onApplyTweaks()
    fun onResetTweaks()

    fun onSetIntFlag(scope: String, key: String, value: Int)
    fun onSetStringFlag(scope: String, key: String, value: String)
    fun onRestartLauncher()
    fun onRestartSystemUi()
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MiscScreen(
    state: MiscUiState,
    callbacks: MiscCallbacks,
) {
    val cs = MaterialTheme.colorScheme

    SubScreenScaffold(
        title = stringResource(R.string.misc_title),
        onBack = { callbacks.onBack() },
    ) {
        // Background guard card
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = cs.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.misc_guard_section),
                    style = MaterialTheme.typography.titleMedium,
                    color = cs.onSurface,
                )
                Text(
                    text = stringResource(R.string.misc_guard_sub),
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )

                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = cs.surfaceContainerLowest,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.misc_target_fmt, state.hardenTargetLabel),
                            style = MaterialTheme.typography.titleMedium,
                            color = cs.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = state.hardenProtected,
                            onCheckedChange = { callbacks.onToggleHarden(it) },
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    FilledTonalButton(
                        onClick = { callbacks.onPickHardenApp() },
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.misc_pick_app), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    FilledTonalButton(
                        onClick = { callbacks.onFreezeApp() },
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Icon(Icons.Rounded.AcUnit, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.misc_freeze_app))
                    }
                }

                if (state.hardenStatus.isNotEmpty()) {
                    Text(
                        text = state.hardenStatus,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.primary,
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.misc_keep_alive),
                            style = MaterialTheme.typography.titleMedium,
                            color = cs.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.misc_keep_alive_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                        if (state.keepStatus.isNotEmpty()) {
                            Text(
                                text = state.keepStatus,
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.primary,
                            )
                        }
                    }
                    Switch(
                        checked = state.keepAlive,
                        onCheckedChange = { callbacks.onToggleKeepAlive(it) },
                    )
                }
            }
        }

        // System assistant card
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = cs.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.misc_assist_section),
                    style = MaterialTheme.typography.titleMedium,
                    color = cs.onSurface,
                )
                var assistExpanded by remember { mutableStateOf(false) }
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = cs.surfaceContainerLowest,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .clickable { assistExpanded = !assistExpanded },
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.misc_pick_assist),
                                style = MaterialTheme.typography.labelMedium,
                                color = cs.onSurfaceVariant,
                            )
                            Text(
                                text = state.assistantLabel.removePrefix("Выбран: ").ifEmpty {
                                    stringResource(R.string.misc_restore_assist)
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = cs.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Icon(
                            imageVector = if (assistExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = cs.onSurfaceVariant,
                        )
                    }
                }
                AnimatedVisibility(visible = assistExpanded) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        val opts = state.assistantOptions
                        opts.forEachIndexed { idx, opt ->
                            val shape = segmentedCardShape(idx, opts.size)
                            val curLabel = state.assistantLabel.removePrefix("Выбран: ")
                            val selected = curLabel == opt.label
                                || (opt.target == "stock" && curLabel.equals("встроенный", ignoreCase = true))
                            Surface(
                                shape = shape,
                                color = if (selected) cs.primaryContainer else cs.surfaceContainerLow,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(shape)
                                    .clickable {
                                        assistExpanded = false
                                        callbacks.onSelectAssistantOption(opt.pkg, opt.target, opt.label)
                                    },
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = opt.label,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (selected) cs.onPrimaryContainer else cs.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (opt.subtitle.isNotEmpty()) {
                                            Text(
                                                text = opt.subtitle,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = if (selected) cs.onPrimaryContainer.copy(alpha = 0.78f) else cs.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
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
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.misc_nav_assist),
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.misc_nav_assist_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = state.navAssistOn,
                        onCheckedChange = { callbacks.onToggleNavAssist(it) },
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.misc_copilot_off),
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.misc_copilot_off_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = state.copilotDisabled,
                        onCheckedChange = { callbacks.onToggleCopilotOff(it) },
                    )
                }
                if (state.assistStatus.isNotEmpty()) {
                    Text(
                        text = state.assistStatus,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
        }

        // System tweaks card
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = cs.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.misc_tweaks_section),
                    style = MaterialTheme.typography.titleMedium,
                    color = cs.onSurface,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.misc_safe_vol_title),
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.misc_safe_vol_sub),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = state.noSafeVol,
                        onCheckedChange = { callbacks.onToggleSafeVol(it) },
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.misc_unplug_title),
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.misc_unplug_sub),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = state.noUnplugWake,
                        onCheckedChange = { callbacks.onToggleUnplugWake(it) },
                    )
                }

                ExpressiveSliderRow(
                    label = stringResource(R.string.misc_headsup_title),
                    valueText = if (state.headsUpSec == 5) {
                        stringResource(R.string.misc_headsup_stock)
                    } else {
                        stringResource(R.string.settings_timeout_value, state.headsUpSec)
                    },
                    value = state.headsUpSec.toFloat(),
                    range = 2f..30f,
                    onValueChange = { callbacks.onChangeHeadsUpSec(it.roundToInt()) },
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Button(
                        onClick = { callbacks.onApplyTweaks() },
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.misc_apply_tweaks))
                    }
                    FilledTonalButton(
                        onClick = { callbacks.onResetTweaks() },
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Text(stringResource(R.string.common_reset))
                    }
                }
                if (state.tweaksStatus.isNotEmpty()) {
                    Text(
                        text = state.tweaksStatus,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
        }

        // Hidden system flags card (written directly via ContentResolver)
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = cs.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.misc_flags_section),
                    style = MaterialTheme.typography.titleMedium,
                    color = cs.onSurface,
                )
                ExpressiveSliderRow(
                    label = stringResource(R.string.misc_flag_freeform_radius),
                    valueText = "${state.freeformRadius} px",
                    value = state.freeformRadius.toFloat(),
                    range = 0f..160f,
                    onValueChange = {
                        val v = it.roundToInt()
                        state.freeformRadius = v
                        callbacks.onSetIntFlag("global", "freeform_corner_radius", v)
                    },
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.misc_flag_icon_blacklist),
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurface,
                    )
                    val curSet = remember(state.iconBlacklist) {
                        state.iconBlacklist.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                    }
                    val chips = listOf(
                        "headset", "vpn", "wifi", "bluetooth", "alarm_clock",
                        "nfc", "volume", "zen", "cast", "rotate", "data_saver", "hotspot",
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                    ) {
                        chips.forEach { key ->
                            val hidden = curSet.contains(key)
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (hidden) cs.primaryContainer else cs.surfaceContainerLow,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        val next = if (hidden) curSet - key else curSet + key
                                        val joined = next.joinToString(",")
                                        state.iconBlacklist = joined
                                        callbacks.onSetStringFlag("secure", "icon_blacklist", joined)
                                    },
                            ) {
                                Text(
                                    text = key,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (hidden) cs.onPrimaryContainer else cs.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.misc_flag_fs_aod),
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = state.fullScreenAod,
                        onCheckedChange = {
                            state.fullScreenAod = it
                            callbacks.onSetIntFlag("secure", "full_screen_aod_enabled", if (it) 1 else 0)
                        },
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.misc_flag_fs_aod_bat),
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = state.fullScreenAodBattery,
                        onCheckedChange = {
                            state.fullScreenAodBattery = it
                            callbacks.onSetIntFlag("secure", "full_screen_aod_battery", if (it) 1 else 0)
                        },
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.misc_flag_aod_click),
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = state.aodClickSupport,
                        onCheckedChange = {
                            state.aodClickSupport = it
                            callbacks.onSetIntFlag("system", "aod_click_support_switch", if (it) 1 else 0)
                        },
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.misc_flag_multiwin),
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = state.forceMultiWindow,
                        onCheckedChange = {
                            state.forceMultiWindow = it
                            callbacks.onSetIntFlag("global", "enable_non_resizable_multi_window", if (it) 1 else 0)
                        },
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.misc_flag_widget_blur),
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = state.widgetBlur,
                        onCheckedChange = {
                            state.widgetBlur = it
                            callbacks.onSetIntFlag("secure", "launcher_widget_support_blur", if (it) 1 else 0)
                        },
                    )
                }
                ExpressiveSliderRow(
                    label = stringResource(R.string.misc_flag_folder_blur),
                    valueText = "${state.folderBlurStyle}",
                    value = state.folderBlurStyle.toFloat(),
                    range = 0f..4f,
                    onValueChange = {
                        val v = it.roundToInt()
                        state.folderBlurStyle = v
                        callbacks.onSetIntFlag("secure", "launcher_folder_blur_style", v)
                    },
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    FilledTonalButton(
                        onClick = { callbacks.onRestartLauncher() },
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.misc_restart_launcher), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    FilledTonalButton(
                        onClick = { callbacks.onRestartSystemUi() },
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.misc_restart_sysui), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (state.flagsStatus.isNotEmpty()) {
                    Text(
                        text = state.flagsStatus,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
        }

        // ADB bridge card
        Surface(
            shape = RoundedCornerShape(26.dp),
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
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.misc_bridge_section),
                            style = MaterialTheme.typography.titleMedium,
                            color = cs.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.misc_bridge_sub),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = state.bridgeEnabled,
                        onCheckedChange = { callbacks.onToggleBridge(it) },
                    )
                }
                if (state.bridgeStatus.isNotEmpty()) {
                    Text(
                        text = state.bridgeStatus,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.primary,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = cs.surfaceContainerLowest,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = state.adbExamples,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                            lineHeight = 16.sp,
                        ),
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp),
                    )
                }
                FilledTonalButton(
                    onClick = { callbacks.onCopyAdbExamples() },
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.misc_copy_cmds))
                }
            }
        }

        // Extended Accessibility card
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = cs.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.misc_a11y_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = cs.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.misc_a11y_sub),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = state.a11yFull,
                        onCheckedChange = { callbacks.onToggleA11yFull(it) },
                    )
                }
                if (state.a11yStatus.isNotEmpty()) {
                    Text(
                        text = state.a11yStatus,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

// ------------------------------------------------------------ Compose Hosts
object SubScreenHosts {
    @JvmStatic
    fun mountTheme(activity: ComponentActivity, state: FileInstallUiState, callbacks: FileInstallCallbacks) {
        activity.setContent {
            GctExpressiveTheme {
                FileInstallScreen(
                    titleRes = R.string.theme_title,
                    sectionRes = R.string.theme_file_section,
                    pickBtnRes = R.string.theme_pick_btn,
                    installBtnRes = R.string.theme_install_btn,
                    noteRes = R.string.theme_note,
                    state = state,
                    callbacks = callbacks,
                )
            }
        }
    }

    @JvmStatic
    fun mountFont(activity: ComponentActivity, state: FileInstallUiState, callbacks: FileInstallCallbacks) {
        activity.setContent {
            GctExpressiveTheme {
                FileInstallScreen(
                    titleRes = R.string.font_title,
                    sectionRes = R.string.font_file_section,
                    pickBtnRes = R.string.font_pick_btn,
                    installBtnRes = R.string.font_install_btn,
                    noteRes = R.string.font_note,
                    state = state,
                    callbacks = callbacks,
                )
            }
        }
    }

    @JvmStatic
    fun mountIcons(activity: ComponentActivity, state: IconsUiState, callbacks: IconsCallbacks) {
        activity.setContent {
            GctExpressiveTheme {
                IconsScreen(state = state, callbacks = callbacks)
            }
        }
    }

    @JvmStatic
    fun mountSettingsTheme(
        activity: ComponentActivity,
        state: SettingsThemeUiState,
        callbacks: SettingsThemeCallbacks,
    ) {
        activity.setContent {
            GctExpressiveTheme {
                SettingsThemeScreen(state = state, callbacks = callbacks)
            }
        }
    }

    @JvmStatic
    fun mountMisc(activity: ComponentActivity, state: MiscUiState, callbacks: MiscCallbacks) {
        activity.setContent {
            GctExpressiveTheme {
                MiscScreen(state = state, callbacks = callbacks)
            }
        }
    }
}
