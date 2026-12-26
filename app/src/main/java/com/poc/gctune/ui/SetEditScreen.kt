package com.poc.gctune.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.poc.gctune.R

data class SetEditEntry(
    val key: String,
    val value: String,
)

class SetEditUiState {
    var table by mutableStateOf("system")
    var entries by mutableStateOf<List<SetEditEntry>>(emptyList())
    var loading by mutableStateOf(true)
    var busy by mutableStateOf(false)
    var statusText by mutableStateOf("")
    var statusError by mutableStateOf(false)
}

interface SetEditCallbacks {
    fun onBack()
    fun onSelectTable(table: String)
    fun onRefresh()
    fun onPut(table: String, key: String, value: String)
    fun onDelete(table: String, key: String)
}

object SetEditHost {
    @JvmStatic
    fun mount(activity: ComponentActivity, state: SetEditUiState, callbacks: SetEditCallbacks) {
        activity.setContent {
            GctExpressiveTheme {
                SetEditScreen(state = state, callbacks = callbacks)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SetEditScreen(
    state: SetEditUiState,
    callbacks: SetEditCallbacks,
) {
    val cs = MaterialTheme.colorScheme
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<SetEditEntry?>(null) }
    var isNew by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<SetEditEntry?>(null) }

    val filtered = remember(state.entries, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) {
            state.entries
        } else {
            state.entries.filter {
                it.key.lowercase().contains(q) || it.value.lowercase().contains(q)
            }
        }
    }

    val tables = remember {
        listOf(
            "system" to "System",
            "secure" to "Secure",
            "global" to "Global",
        )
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
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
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
                    text = stringResource(R.string.setedit_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = { callbacks.onRefresh() },
                    enabled = !state.busy && !state.loading,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.setedit_refresh),
                    )
                }
                FilledTonalIconButton(
                    onClick = {
                        isNew = true
                        editing = SetEditEntry("", "")
                    },
                    enabled = !state.busy,
                    shapes = IconButtonDefaults.shapes(),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = stringResource(R.string.setedit_add),
                    )
                }
            }

            // Table selector chips
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
            ) {
                tables.forEach { (id, label) ->
                    FilterChip(
                        selected = state.table == id,
                        onClick = {
                            if (state.table != id) {
                                callbacks.onSelectTable(id)
                            }
                        },
                        enabled = !state.busy,
                        label = {
                            Text(
                                text = label,
                                maxLines = 1,
                                softWrap = false,
                            )
                        },
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            // Search bar
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = cs.surfaceContainerHigh,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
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
                                text = stringResource(R.string.setedit_search_hint),
                                style = MaterialTheme.typography.bodyMedium,
                                color = cs.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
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
                            modifier = Modifier.size(24.dp),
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

            Spacer(Modifier.height(6.dp))

            if (state.statusText.isNotEmpty()) {
                Text(
                    text = state.statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (state.statusError) cs.error else cs.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }

            if (state.loading) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                ) {
                    LoadingIndicator()
                }
            } else if (filtered.isEmpty()) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(24.dp),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = null,
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(32.dp),
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.setedit_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    itemsIndexed(
                        items = filtered,
                        key = { _, item -> item.key },
                    ) { index, item ->
                        val shape = when {
                            filtered.size == 1 -> RoundedCornerShape(18.dp)
                            index == 0 -> RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 6.dp, bottomEnd = 6.dp)
                            index == filtered.lastIndex -> RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 18.dp, bottomEnd = 18.dp)
                            else -> RoundedCornerShape(6.dp)
                        }
                        Surface(
                            shape = shape,
                            color = cs.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(shape)
                                .clickable(enabled = !state.busy) {
                                    isNew = false
                                    editing = item
                                },
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                            ) {
                                Text(
                                    text = item.key,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                                    color = cs.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = if (item.value.isEmpty()) "—" else item.value,
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    color = cs.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val activeEdit = editing
    if (activeEdit != null) {
        var keyText by remember(activeEdit) { mutableStateOf(activeEdit.key) }
        var valText by remember(activeEdit) { mutableStateOf(activeEdit.value) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = {
                Text(
                    text = if (isNew) {
                        stringResource(R.string.setedit_add_title)
                    } else {
                        stringResource(R.string.setedit_edit_title)
                    },
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.setedit_warn),
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.error,
                    )
                    OutlinedTextField(
                        value = keyText,
                        onValueChange = { keyText = it },
                        label = { Text(stringResource(R.string.setedit_key_label)) },
                        singleLine = true,
                        enabled = isNew,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = valText,
                        onValueChange = { valText = it },
                        label = { Text(stringResource(R.string.setedit_value_label)) },
                        minLines = 1,
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            dismissButton = {
                Row {
                    if (!isNew) {
                        TextButton(
                            onClick = {
                                editing = null
                                confirmDelete = activeEdit
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Delete,
                                contentDescription = null,
                                tint = cs.error,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.setedit_delete),
                                color = cs.error,
                            )
                        }
                    }
                    TextButton(onClick = { editing = null }) {
                        Text(stringResource(R.string.setedit_cancel))
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = keyText.trim().isNotEmpty(),
                    onClick = {
                        val k = keyText.trim()
                        editing = null
                        callbacks.onPut(state.table, k, valText)
                    },
                ) {
                    Text(stringResource(R.string.setedit_save))
                }
            },
        )
    }

    val pendingDelete = confirmDelete
    if (pendingDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text(stringResource(R.string.setedit_delete_title)) },
            text = {
                Text(
                    text = "${state.table}/${pendingDelete.key}",
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                )
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = null }) {
                    Text(stringResource(R.string.setedit_cancel))
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val k = pendingDelete.key
                        confirmDelete = null
                        callbacks.onDelete(state.table, k)
                    },
                ) {
                    Text(
                        text = stringResource(R.string.setedit_delete),
                        color = cs.error,
                    )
                }
            },
        )
    }
}
