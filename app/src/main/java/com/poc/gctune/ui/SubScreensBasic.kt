package com.poc.gctune.ui

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.poc.gctune.R
import kotlin.math.roundToInt

// ------------------------------------------------------------------ Shared UI
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SubScreenScaffold(
    title: String,
    onBack: () -> Unit,
    hintVisible: Boolean = false,
    content: @Composable () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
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
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                FilledTonalIconButton(
                    onClick = onBack,
                    shapes = IconButtonDefaults.shapes(),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.common_back),
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            AnimatedVisibility(
                visible = hintVisible,
                enter = expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) + fadeIn(),
                exit = shrinkVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) + fadeOut(),
            ) {
                Surface(
                    shape = RoundedCornerShape(26.dp),
                    color = cs.primaryContainer,
                    contentColor = cs.onPrimaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(16.dp),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(42.dp)
                                .clip(MaterialShapes.Cookie9Sided.toShape())
                                .background(cs.primary),
                        ) {
                            LoadingIndicator(
                                modifier = Modifier.size(26.dp),
                                color = cs.onPrimary,
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.common_open_game_hint_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = cs.onPrimaryContainer,
                            )
                            Text(
                                text = stringResource(R.string.common_open_game_hint_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onPrimaryContainer.copy(alpha = 0.8f),
                            )
                        }
                    }
                }
            }

            content()
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
internal fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

@Composable
internal fun StatusNoteCard(text: String, isError: Boolean = false) {
    if (text.isEmpty()) return
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = if (isError) cs.errorContainer else cs.surfaceContainerLow,
        contentColor = if (isError) cs.onErrorContainer else cs.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
    }
}

@Composable
internal fun TonalTextInput(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String = "",
    singleLine: Boolean = true,
    monospace: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = cs.surfaceContainerLowest,
        modifier = modifier.fillMaxWidth(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            if (value.isEmpty() && placeholder.isNotEmpty()) {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = if (monospace) FontFamily.Monospace else FontFamily.SansSerif,
                    ),
                    color = cs.onSurfaceVariant,
                    maxLines = if (singleLine) 1 else 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = singleLine,
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = if (monospace) FontFamily.Monospace else FontFamily.SansSerif,
                    color = cs.onSurface,
                ),
                cursorBrush = SolidColor(cs.primary),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
internal fun ColorSwatchesGrid(
    colors: List<Int>,
    selectedColor: Int,
    onSelect: (Int) -> Unit,
) {
    val rows = colors.chunked(5)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { row ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                row.forEach { argb ->
                    val isSel = (argb and 0xFFFFFF) == (selectedColor and 0xFFFFFF)
                    val bg = Color(argb or (0xFF shl 24))
                    val lum = 0.299f * bg.red + 0.587f * bg.green + 0.114f * bg.blue
                    val checkTint = if (lum > 0.6f) Color.Black else Color.White
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(bg)
                            .then(
                                if (isSel) {
                                    Modifier.border(
                                        width = 2.dp,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        shape = RoundedCornerShape(14.dp),
                                    )
                                } else {
                                    Modifier
                                },
                            )
                            .clickable { onSelect(argb) },
                    ) {
                        if (isSel) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = checkTint,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ExpressiveSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(text = label, style = MaterialTheme.typography.bodyMedium, color = cs.onSurface)
            Text(text = valueText, style = MaterialTheme.typography.labelLarge, color = cs.primary)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = cs.primary,
                activeTrackColor = cs.primary,
                inactiveTrackColor = cs.surfaceContainerHighest,
            ),
        )
    }
}

// ------------------------------------------------------------ Theme & Font UI
class FileInstallUiState(
    initialStatus: String = "",
) {
    var fileName by mutableStateOf("")
    var statusText by mutableStateOf(initialStatus)
    var statusError by mutableStateOf(false)
    var showHint by mutableStateOf(false)
}

interface FileInstallCallbacks {
    fun onBack()
    fun onPickFile()
    fun onInstall()
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FileInstallScreen(
    titleRes: Int,
    sectionRes: Int,
    pickBtnRes: Int,
    installBtnRes: Int,
    noteRes: Int,
    state: FileInstallUiState,
    callbacks: FileInstallCallbacks,
) {
    val cs = MaterialTheme.colorScheme
    SubScreenScaffold(
        title = stringResource(titleRes),
        onBack = { callbacks.onBack() },
        hintVisible = state.showHint,
    ) {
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
                    text = stringResource(sectionRes),
                    style = MaterialTheme.typography.titleMedium,
                    color = cs.onSurface,
                )
                Text(
                    text = state.fileName.ifEmpty { stringResource(R.string.common_file_none) },
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant,
                )
                FilledTonalButton(
                    onClick = { callbacks.onPickFile() },
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(pickBtnRes))
                }
            }
        }

        Button(
            onClick = { callbacks.onInstall() },
            shapes = ButtonDefaults.shapes(),
            contentPadding = PaddingValues(vertical = 15.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(installBtnRes), style = MaterialTheme.typography.labelLarge)
        }

        StatusNoteCard(text = state.statusText, isError = state.statusError)

        Text(
            text = stringResource(noteRes),
            style = MaterialTheme.typography.bodySmall,
            color = cs.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

// ------------------------------------------------------------------ Icons UI
data class IconShapeOption(
    val id: Int,
    val name: String,
    val thumb: Bitmap?,
)

class IconsUiState {
    var previewBitmaps by mutableStateOf<List<Bitmap>>(emptyList())
    var sourceLabel by mutableStateOf("")
    var monetEnabled by mutableStateOf(false)
    var colorArgb by mutableIntStateOf(0xFF3D7D56.toInt())
    var hexText by mutableStateOf("#3D7D56")
    var desat by mutableIntStateOf(100)
    var lighten by mutableIntStateOf(0)
    var strength by mutableIntStateOf(100)
    var bgEnabled by mutableStateOf(false)
    var bgColorArgb by mutableIntStateOf(0xFFFFFFFF.toInt())
    var bgHexText by mutableStateOf("#FFFFFF")
    var scale by mutableIntStateOf(100)
    var shapeId by mutableIntStateOf(0)
    var shapeName by mutableStateOf("")
    var shapeThumb by mutableStateOf<Bitmap?>(null)
    var shapeOptions by mutableStateOf<List<IconShapeOption>>(emptyList())
    var statusText by mutableStateOf("")
    var statusError by mutableStateOf(false)
    var showHint by mutableStateOf(false)
}

interface IconsCallbacks {
    fun onBack()
    fun onChoosePack()
    fun onToggleMonet(enabled: Boolean)
    fun onSelectColor(argb: Int)
    fun onHexChanged(hex: String)
    fun onDesatChanged(v: Int)
    fun onLightenChanged(v: Int)
    fun onStrengthChanged(v: Int)
    fun onResetTuning()
    fun onToggleLayers(enabled: Boolean)
    fun onSelectBgColor(argb: Int)
    fun onBgHexChanged(hex: String)
    fun onScaleChanged(v: Int)
    fun onSelectShape(shapeId: Int, shapeName: String)
    fun onApply()
}

private val ICON_PRESET_COLORS = listOf(
    0xFF3D7D56.toInt(), 0xFFE53935.toInt(), 0xFF1E88E5.toInt(), 0xFFFDD835.toInt(), 0xFF8E24AA.toInt(),
    0xFFFB8C00.toInt(), 0xFF00ACC1.toInt(), 0xFFF06292.toInt(), 0xFF5D4037.toInt(), 0xFF455A64.toInt(),
)

private val ICON_BG_PRESETS = listOf(
    0xFFFFFFFF.toInt(), 0xFFF5F5F5.toInt(), 0xFF212121.toInt(), 0xFF000000.toInt(), 0xFF3D7D56.toInt(),
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun IconsScreen(
    state: IconsUiState,
    callbacks: IconsCallbacks,
) {
    val cs = MaterialTheme.colorScheme
    var showShapeDialog by remember { mutableStateOf(false) }

    SubScreenScaffold(
        title = stringResource(R.string.icons_title),
        onBack = { callbacks.onBack() },
        hintVisible = state.showHint,
    ) {
        // Preview card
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
                    text = stringResource(R.string.icons_preview),
                    style = MaterialTheme.typography.titleMedium,
                    color = cs.onSurface,
                )
                Row(
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    state.previewBitmaps.forEach { bmp ->
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.size(52.dp),
                        )
                    }
                }
            }
        }

        // Source card
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = cs.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.icons_source),
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                    Text(
                        text = state.sourceLabel.ifEmpty { stringResource(R.string.icons_source_system) },
                        style = MaterialTheme.typography.titleMedium,
                        color = cs.onSurface,
                    )
                }
                FilledTonalButton(
                    onClick = { callbacks.onChoosePack() },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.icons_pick_pack))
                }
            }
        }

        // Color & Monet card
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
                            text = stringResource(R.string.icons_monet_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = cs.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.icons_monet_sub),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = state.monetEnabled,
                        onCheckedChange = { callbacks.onToggleMonet(it) },
                    )
                }

                AnimatedVisibility(visible = !state.monetEnabled) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        ColorSwatchesGrid(
                            colors = ICON_PRESET_COLORS,
                            selectedColor = state.colorArgb,
                            onSelect = { callbacks.onSelectColor(it) },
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

        // Fine tuning card
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = cs.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.icons_tuning_section),
                    style = MaterialTheme.typography.titleMedium,
                    color = cs.onSurface,
                )
                ExpressiveSliderRow(
                    label = stringResource(R.string.icons_desat),
                    valueText = "${state.desat}%",
                    value = state.desat.toFloat(),
                    range = 0f..100f,
                    onValueChange = { callbacks.onDesatChanged(it.roundToInt()) },
                )
                ExpressiveSliderRow(
                    label = stringResource(R.string.icons_lighten),
                    valueText = "${state.lighten}%",
                    value = state.lighten.toFloat(),
                    range = 0f..100f,
                    onValueChange = { callbacks.onLightenChanged(it.roundToInt()) },
                )
                ExpressiveSliderRow(
                    label = stringResource(R.string.icons_strength),
                    valueText = "${state.strength}%",
                    value = state.strength.toFloat(),
                    range = 0f..100f,
                    onValueChange = { callbacks.onStrengthChanged(it.roundToInt()) },
                )
                FilledTonalButton(
                    onClick = { callbacks.onResetTuning() },
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.icons_reset_tuning))
                }
            }
        }

        // Layers & Shape card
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
                            text = stringResource(R.string.icons_layers_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = cs.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.icons_layers_sub),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = state.bgEnabled,
                        onCheckedChange = { callbacks.onToggleLayers(it) },
                    )
                }

                AnimatedVisibility(visible = state.bgEnabled) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = stringResource(R.string.icons_bg_color),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                        ColorSwatchesGrid(
                            colors = ICON_BG_PRESETS,
                            selectedColor = state.bgColorArgb,
                            onSelect = { callbacks.onSelectBgColor(it) },
                        )
                        TonalTextInput(
                            value = state.bgHexText,
                            onValueChange = { callbacks.onBgHexChanged(it) },
                            placeholder = "#FFFFFF",
                            monospace = true,
                        )
                    }
                }

                ExpressiveSliderRow(
                    label = stringResource(R.string.icons_scale),
                    valueText = "${state.scale}%",
                    value = state.scale.toFloat(),
                    range = 40f..160f,
                    onValueChange = { callbacks.onScaleChanged(it.roundToInt()) },
                )

                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = cs.surfaceContainerHighest,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .clickable { showShapeDialog = true },
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        state.shapeThumb?.let { bmp ->
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = null,
                                modifier = Modifier.size(38.dp),
                            )
                            Spacer(Modifier.width(12.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = state.shapeName.ifEmpty { stringResource(R.string.icons_shape_title) },
                                style = MaterialTheme.typography.titleMedium,
                                color = cs.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.icons_shape_sub),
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

        Button(
            onClick = { callbacks.onApply() },
            shapes = ButtonDefaults.shapes(),
            contentPadding = PaddingValues(vertical = 15.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.icons_apply_btn), style = MaterialTheme.typography.labelLarge)
        }

        StatusNoteCard(text = state.statusText, isError = state.statusError)

        Text(
            text = stringResource(R.string.icons_note),
            style = MaterialTheme.typography.bodySmall,
            color = cs.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }

    if (showShapeDialog) {
        AlertDialog(
            onDismissRequest = { showShapeDialog = false },
            title = { Text(stringResource(R.string.icons_shape_dialog_title)) },
            text = {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.height(380.dp),
                ) {
                    itemsIndexed(state.shapeOptions) { idx, opt ->
                        val selected = opt.id == state.shapeId
                        Surface(
                            shape = segmentedCardShape(idx, state.shapeOptions.size),
                            color = if (selected) cs.primaryContainer else cs.surfaceContainerHigh,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(segmentedCardShape(idx, state.shapeOptions.size))
                                .clickable {
                                    callbacks.onSelectShape(opt.id, opt.name)
                                    showShapeDialog = false
                                },
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            ) {
                                opt.thumb?.let { bmp ->
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = null,
                                        modifier = Modifier.size(34.dp),
                                    )
                                    Spacer(Modifier.width(12.dp))
                                }
                                Text(
                                    text = opt.name,
                                    style = MaterialTheme.typography.bodyMedium,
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
                TextButton(onClick = { showShapeDialog = false }) {
                    Text(stringResource(R.string.common_close))
                }
            },
        )
    }
}
