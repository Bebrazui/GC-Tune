package com.poc.gctune.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.poc.gctune.R

data class UnfreezeAppItem(
    val pkg: String,
    val label: String,
    val uid: Int,
    val frozen: Boolean,
    val protected: Boolean,
    val icon: Bitmap?,
)

class UnfreezeUiState {
    var apps by mutableStateOf<List<UnfreezeAppItem>>(emptyList())
    var loadingApps by mutableStateOf(true)
    var busy by mutableStateOf(false)
    var statusText by mutableStateOf("")
    var statusError by mutableStateOf(false)
}

interface UnfreezeCallbacks {
    fun onBack()
    fun onRefresh()
    fun onUnfreezeAll()
    fun onUnfreezeApp(pkg: String, uid: Int)
    fun onToggleProtect(pkg: String, uid: Int, protect: Boolean)
}

object UnfreezeHost {
    @JvmStatic
    fun mount(activity: ComponentActivity, state: UnfreezeUiState, callbacks: UnfreezeCallbacks) {
        activity.setContent {
            GctExpressiveTheme {
                UnfreezeScreen(state = state, callbacks = callbacks)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun UnfreezeScreen(
    state: UnfreezeUiState,
    callbacks: UnfreezeCallbacks,
) {
    val cs = MaterialTheme.colorScheme
    var query by remember { mutableStateOf("") }
    // 0 = all, 1 = frozen, 2 = protected
    var filter by remember { mutableIntStateOf(0) }

    val frozenCount = remember(state.apps) { state.apps.count { it.frozen } }
    val protectedCount = remember(state.apps) { state.apps.count { it.protected } }

    val filtered = remember(state.apps, query, filter) {
        val q = query.trim().lowercase()
        state.apps.filter { item ->
            val matchFilter = when (filter) {
                1 -> item.frozen
                2 -> item.protected
                else -> true
            }
            val matchQuery = q.isEmpty()
                || item.label.lowercase().contains(q)
                || item.pkg.lowercase().contains(q)
            matchFilter && matchQuery
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = cs.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 14.dp),
            ) {
                FilledTonalIconButton(
                    onClick = { callbacks.onBack() },
                    shapes = IconButtonDefaults.shapes(),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.common_back),
                    )
                }
                Text(
                    text = stringResource(R.string.unfreeze_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
            // Concise explanation card
            item(key = "intro") {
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
                                .size(48.dp)
                                .clip(MaterialShapes.Pill.toShape())
                                .background(cs.primary),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AcUnit,
                                contentDescription = null,
                                tint = cs.onPrimary,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.unfreeze_intro_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = cs.onPrimaryContainer,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = stringResource(R.string.unfreeze_intro_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onPrimaryContainer.copy(alpha = 0.85f),
                            )
                        }
                    }
                }
            }

            // Quick actions row
            item(key = "actions") {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    FilledTonalButton(
                        onClick = { callbacks.onUnfreezeAll() },
                        enabled = !state.busy && (frozenCount > 0 || protectedCount > 0),
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.AcUnit, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.unfreeze_all_btn),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    FilledTonalButton(
                        onClick = { callbacks.onRefresh() },
                        enabled = !state.busy,
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.unfreeze_refresh))
                    }
                }
            }

            if (state.statusText.isNotEmpty()) {
                item(key = "status") {
                    Text(
                        text = state.statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state.statusError) cs.error else cs.primary,
                        modifier = Modifier.padding(horizontal = 6.dp),
                    )
                }
            }

            // Custom M3E search field
            item(key = "search") {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = cs.surfaceContainerHigh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 14.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Box(modifier = Modifier.weight(1f)) {
                            if (query.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.unfreeze_search_hint),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = cs.onSurfaceVariant,
                                )
                            }
                            BasicTextField(
                                value = query,
                                onValueChange = { query = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(color = cs.onSurface),
                                cursorBrush = SolidColor(cs.primary),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (query.isNotEmpty()) {
                            IconButton(
                                onClick = { query = "" },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = null,
                                    tint = cs.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }

            // Filter chips (horizontally scrollable so labels never wrap vertically)
            item(key = "filters") {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                ) {
                    FilterChip(
                        selected = filter == 0,
                        onClick = { filter = 0 },
                        label = {
                            Text(
                                text = stringResource(R.string.unfreeze_filter_all_fmt, state.apps.size),
                                maxLines = 1,
                                softWrap = false,
                            )
                        },
                        leadingIcon = if (filter == 0) {
                            { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        } else null,
                    )
                    FilterChip(
                        selected = filter == 1,
                        onClick = { filter = 1 },
                        label = {
                            Text(
                                text = stringResource(R.string.unfreeze_filter_frozen_fmt, frozenCount),
                                maxLines = 1,
                                softWrap = false,
                            )
                        },
                        leadingIcon = if (filter == 1) {
                            { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        } else null,
                    )
                    FilterChip(
                        selected = filter == 2,
                        onClick = { filter = 2 },
                        label = {
                            Text(
                                text = stringResource(R.string.unfreeze_filter_protected_fmt, protectedCount),
                                maxLines = 1,
                                softWrap = false,
                            )
                        },
                        leadingIcon = if (filter == 2) {
                            { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        } else null,
                    )
                }
            }

            if (state.loadingApps) {
                item(key = "loading") {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                    ) {
                        LoadingIndicator()
                    }
                }
            } else if (filtered.isEmpty()) {
                item(key = "empty") {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = cs.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.unfreeze_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(20.dp),
                        )
                    }
                }
            } else {
                itemsIndexed(
                    items = filtered,
                    key = { _, item -> item.pkg },
                ) { idx, item ->
                    val topR = if (idx == 0) 22.dp else 8.dp
                    val botR = if (idx == filtered.lastIndex) 22.dp else 8.dp
                    UnfreezeAppRow(
                        item = item,
                        shape = RoundedCornerShape(
                            topStart = topR,
                            topEnd = topR,
                            bottomStart = botR,
                            bottomEnd = botR,
                        ),
                        busy = state.busy,
                        onUnfreeze = { callbacks.onUnfreezeApp(item.pkg, item.uid) },
                        onToggleProtect = { callbacks.onToggleProtect(item.pkg, item.uid, it) },
                    )
                }
            }
        }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun UnfreezeAppRow(
    item: UnfreezeAppItem,
    shape: RoundedCornerShape,
    busy: Boolean,
    onUnfreeze: () -> Unit,
    onToggleProtect: (Boolean) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = shape,
        color = if (item.frozen) cs.secondaryContainer else cs.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(enabled = !busy) { onToggleProtect(!item.protected) },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(cs.surfaceContainerHighest),
            ) {
                if (item.icon != null) {
                    Image(
                        bitmap = item.icon.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Apps,
                        contentDescription = null,
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.label,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = if (item.frozen) cs.onSecondaryContainer else cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = when {
                        item.frozen -> stringResource(R.string.unfreeze_state_frozen) + " · " + item.pkg
                        item.protected -> stringResource(R.string.unfreeze_state_protected) + " · " + item.pkg
                        else -> item.pkg
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = when {
                        item.frozen -> cs.error
                        item.protected -> cs.primary
                        else -> cs.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (item.frozen) {
                Spacer(Modifier.width(6.dp))
                IconButton(
                    onClick = onUnfreeze,
                    enabled = !busy,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AcUnit,
                        contentDescription = stringResource(R.string.unfreeze_one_cd),
                        tint = cs.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Spacer(Modifier.width(4.dp))
            Switch(
                checked = item.protected,
                enabled = !busy,
                onCheckedChange = onToggleProtect,
            )
        }
    }
}
