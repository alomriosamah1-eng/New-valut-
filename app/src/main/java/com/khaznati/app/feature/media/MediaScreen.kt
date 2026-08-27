package com.khaznati.app.feature.media

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.navigation.compose.hiltViewModel
import coil3.compose.AsyncImage
import com.khaznati.app.R
import com.khaznati.app.core.designsystem.component.ConfirmDialog
import com.khaznati.app.core.designsystem.component.EmptyState
import com.khaznati.app.core.designsystem.component.FilterChipRow
import com.khaznati.app.core.designsystem.component.GlassFab
import com.khaznati.app.core.designsystem.component.GlassSearchField
import com.khaznati.app.core.designsystem.component.GlassTopBar
import com.khaznati.app.core.util.Format
import com.khaznati.app.data.local.db.MediaSort
import com.khaznati.app.data.local.db.MediaType
import com.khaznati.app.data.media.VaultImageRequest
import com.khaznati.app.data.model.MediaItem
import androidx.compose.foundation.ExperimentalFoundationApi

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaScreen(
    vaultId: Long,
    onBack: () -> Unit,
    onOpenItem: (Long) -> Unit,
    viewModel: MediaViewModel = hiltViewModel(),
) {
    val items by viewModel.items.collectAsState()
    val query by viewModel.query.collectAsState()
    val ui by viewModel.ui.collectAsState()
    val context = LocalContext.current

    var menuFor by remember { mutableStateOf<MediaItem?>(null) }
    var confirmDelete by remember { mutableStateOf<MediaItem?>(null) }
    var exportTarget by remember { mutableStateOf<MediaItem?>(null) }

    // ACTION_GET_CONTENT: opens the system chooser with the device's gallery/apps
    // (PickVisualMedia falls back to the Documents UI — Google Drive — on devices
    // without the Photo Picker, which users perceived as "wrong app, cannot import").
    val pickMedia = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents(),
    ) { uris -> if (uris.isNotEmpty()) viewModel.importUris(uris) }
    var showImportChooser by remember { mutableStateOf(false) }

    val deleteOriginalsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { /* consent result is final either way; vault copies are already encrypted */ }

    val exportTreeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { treeUri ->
        val target = exportTarget
        exportTarget = null
        if (treeUri != null && target != null) viewModel.exportTo(target, treeUri)
    }

    // Ask about deleting originals after a successful import.
    LaunchedEffect(ui.pendingDeleteUris) {
        // dialog shown below when pendingDeleteUris != null
    }

    LaunchedEffect(ui.exportMessageRes) {
        if (ui.exportMessageRes != null) {
            android.widget.Toast.makeText(context, ui.exportMessageRes!!, android.widget.Toast.LENGTH_SHORT).show()
            viewModel.dismissExportMessage()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        GlassTopBar(title = stringResource(R.string.media), onBack = onBack, actions = {
            SortMenu(current = query.sort, onSelect = viewModel::setSort)
        })
        Spacer(Modifier.height(10.dp))
        GlassSearchField(
            query = query.search,
            onQueryChange = viewModel::setSearch,
            hint = stringResource(R.string.search),
        )
        Spacer(Modifier.height(10.dp))
        FilterChipRow(
            options = listOf(
                "-1" to stringResource(R.string.all),
                MediaType.PHOTO.toString() to stringResource(R.string.photos),
                MediaType.VIDEO.toString() to stringResource(R.string.videos),
                MediaType.AUDIO.toString() to stringResource(R.string.audio),
            ),
            selectedId = query.typeFilter.toString(),
            onSelect = { viewModel.setFilter(it.toInt()) },
        )
        Spacer(Modifier.height(10.dp))

        if (items.isEmpty()) {
            EmptyState(
                icon = Icons.Filled.Add,
                title = stringResource(R.string.empty_media),
                subtitle = stringResource(R.string.empty_media_hint),
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 96.dp),
            ) {
                items(items, key = { it.id }) { item ->
                    MediaThumb(
                        item = item,
                        vaultId = vaultId,
                        onClick = { onOpenItem(item.id) },
                        onLongClick = { menuFor = item },
                    )
                }
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        GlassFab(
            icon = Icons.Filled.Add,
            contentDescription = stringResource(R.string.import_media),
            onClick = { showImportChooser = true },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(24.dp),
        )
    }

    // ----- dialogs -----

    if (showImportChooser) {
        AlertDialog(
            onDismissRequest = { showImportChooser = false },
            title = { Text(stringResource(R.string.import_media)) },
            text = {
                Column {
                    ImportOption(
                        iconRes = R.drawable.ic_photo,
                        label = stringResource(R.string.photos),
                        onClick = {
                            showImportChooser = false
                            pickMedia.launch("image/*")
                        },
                    )
                    ImportOption(
                        iconRes = R.drawable.ic_video,
                        label = stringResource(R.string.videos),
                        onClick = {
                            showImportChooser = false
                            pickMedia.launch("video/*")
                        },
                    )
                    ImportOption(
                        iconRes = R.drawable.ic_audio,
                        label = stringResource(R.string.audio),
                        onClick = {
                            showImportChooser = false
                            pickMedia.launch("audio/*")
                        },
                    )
                }
            },
            confirmButton = {},
        )
    }

    if (ui.importing) {
        AlertDialog(
            onDismissRequest = {},
            title = {
                Text(stringResource(R.string.importing, ui.importDone, ui.importTotal))
            },
            text = {
                LinearProgressIndicator(
                    progress = { if (ui.importTotal == 0) 0f else ui.importDone.toFloat() / ui.importTotal },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {},
        )
    }

    val importedText = pluralStringResource(
        R.plurals.import_done,
        ui.importedCount ?: 0,
        ui.importedCount ?: 0,
    )
    val failedText = pluralStringResource(
        R.plurals.import_failed_count,
        ui.failedCount ?: 0,
        ui.failedCount ?: 0,
    )
    if (!ui.importing && (ui.importedCount != null || ui.failedCount != null)) {
        val message = buildString {
            ui.importedCount?.takeIf { it > 0 }?.let { append(importedText) }
            ui.failedCount?.takeIf { it > 0 }?.let {
                if (isNotEmpty()) append("\n")
                append(failedText)
            }
        }
        AlertDialog(
            onDismissRequest = { viewModel.dismissImportResult() },
            title = { Text(stringResource(R.string.import_)) },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = { viewModel.dismissImportResult() }) {
                    Text(stringResource(R.string.ok))
                }
            },
        )
    }

    ui.pendingDeleteUris?.let {
        ConfirmDialog(
            title = stringResource(R.string.import_media_dialog_title),
            message = stringResource(R.string.import_media_dialog_message),
            confirmLabel = stringResource(R.string.delete_originals),
            onConfirm = {
                val pendingIntent = viewModel.requestDeleteOriginals()
                if (pendingIntent != null) {
                    deleteOriginalsLauncher.launch(IntentSenderRequest.Builder(pendingIntent).build())
                }
            },
            onDismiss = { viewModel.dismissDeleteOriginals() },
            danger = true,
        )
    }

    menuFor?.let { item ->
        DropdownMenu(
            expanded = true,
            onDismissRequest = { menuFor = null },
        ) {
            DropdownMenuItem(
                text = {
                    Text(
                        stringResource(
                            if (item.favorite) R.string.remove_favorite else R.string.add_favorite,
                        ),
                    )
                },
                onClick = {
                    viewModel.toggleFavorite(item)
                    menuFor = null
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.export)) },
                onClick = {
                    menuFor = null
                    exportTarget = item
                    exportTreeLauncher.launch(null)
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.delete)) },
                onClick = {
                    confirmDelete = item
                    menuFor = null
                },
            )
        }
    }

    confirmDelete?.let { item ->
        ConfirmDialog(
            title = stringResource(R.string.delete_confirm_title),
            message = stringResource(R.string.delete_confirm_message),
            confirmLabel = stringResource(R.string.delete),
            onConfirm = {
                viewModel.softDelete(item)
                confirmDelete = null
            },
            onDismiss = { confirmDelete = null },
            danger = true,
        )
    }
}

@Composable
private fun SortMenu(current: MediaSort, onSelect: (MediaSort) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { expanded = true }) {
            Text(stringResource(R.string.sort))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            listOf(
                MediaSort.DATE_DESC to R.string.date,
                MediaSort.NAME_ASC to R.string.note_title,
                MediaSort.SIZE_DESC to R.string.storage_used,
                MediaSort.FAVORITES_FIRST to R.string.favorite,
            ).forEach { (sort, labelRes) ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = stringResource(labelRes),
                            color = if (sort == current) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        )
                    },
                    onClick = {
                        onSelect(sort)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
private fun MediaThumb(
    item: MediaItem,
    vaultId: Long,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        val model = remember(item.id, item.thumbRelativePath) {
            VaultImageRequest(
                vaultId = vaultId,
                relativePath = item.thumbRelativePath ?: item.relativePath,
            )
        }
        AsyncImage(
            model = model,
            contentDescription = item.displayName,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        if (item.type != MediaType.PHOTO) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(4.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    text = Format.duration(item.durationMs),
                    color = androidx.compose.ui.graphics.Color.White,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
        if (item.favorite) {
            Icon(
                imageVector = Icons.Filled.Star,
                contentDescription = null,
                tint = com.khaznati.app.core.designsystem.theme.WarnAmber,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp)
                    .size(16.dp),
            )
        }
        if (item.type == MediaType.AUDIO && item.thumbRelativePath == null) {
            Icon(
                painter = androidx.compose.ui.res.painterResource(R.drawable.ic_audio),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(36.dp),
            )
        }
    }
}


@Composable
private fun ImportOption(iconRes: Int, label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = androidx.compose.ui.res.painterResource(iconRes),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}
