package com.khaznati.app.feature.media

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem as M3MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import coil3.compose.AsyncImage
import com.khaznati.app.R
import com.khaznati.app.core.designsystem.component.ConfirmDialog
import com.khaznati.app.core.designsystem.component.GlassCard
import com.khaznati.app.core.designsystem.component.GlassTopBar
import com.khaznati.app.core.util.Format
import com.khaznati.app.data.local.db.MediaType
import com.khaznati.app.data.media.VaultImageRequest
import com.khaznati.app.data.model.MediaItem
import com.khaznati.app.data.repository.ExportResult
import com.khaznati.app.data.repository.MediaRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class MediaViewerViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val mediaRepository: MediaRepository,
    private val queryState: MediaQueryState,
) : ViewModel() {

    val vaultId: Long = savedStateHandle.get<Long>("vaultId") ?: -1L
    val initialItemId: Long = savedStateHandle.get<Long>("itemId") ?: -1L

    private val _ids = MutableStateFlow<List<Long>>(emptyList())
    val ids: StateFlow<List<Long>> = _ids.asStateFlow()

    private val _messageRes = MutableStateFlow<Int?>(null)
    val messageRes: StateFlow<Int?> = _messageRes.asStateFlow()

    init {
        viewModelScope.launch {
            val q = queryState.query.value
            val list = mediaRepository.visibleIds(vaultId, q.typeFilter, q.search)
            _ids.value = if (initialItemId in list) list else listOf(initialItemId)
        }
    }

    fun itemAt(index: Int): Long? = _ids.value.getOrNull(index)

    suspend fun loadItem(id: Long): MediaItem? = mediaRepository.findById(vaultId, id)

    fun dataSourceFactoryFor(item: MediaItem) =
        mediaRepository.playbackDataSourceFactory(vaultId, item.relativePath)

    fun toggleFavorite(item: MediaItem) {
        viewModelScope.launch { mediaRepository.toggleFavorite(vaultId, item.id, !item.favorite) }
    }

    fun softDelete(item: MediaItem, onDone: () -> Unit) {
        viewModelScope.launch {
            mediaRepository.softDelete(vaultId, item.id)
            _ids.value = _ids.value.filterNot { it == item.id }
            onDone()
        }
    }

    fun exportTo(item: MediaItem, treeUri: android.net.Uri) {
        viewModelScope.launch {
            val result: ExportResult = mediaRepository.exportItem(vaultId, item.id, treeUri)
            _messageRes.value = when {
                !result.success -> R.string.export_failed
                result.integrityVerified == true -> R.string.export_integrity_ok
                else -> R.string.export_integrity_bad
            }
        }
    }

    fun consumeMessage() {
        _messageRes.value = null
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun MediaViewerScreen(
    vaultId: Long,
    initialItemId: Long,
    onBack: () -> Unit,
    viewModel: MediaViewerViewModel = hiltViewModel(),
) {
    val ids by viewModel.ids.collectAsState()
    val messageRes by viewModel.messageRes.collectAsState()
    val context = LocalContext.current

    var currentItem by remember { mutableStateOf<MediaItem?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var exportTarget by remember { mutableStateOf<MediaItem?>(null) }

    val exportTreeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { treeUri ->
        val target = exportTarget
        exportTarget = null
        if (treeUri != null && target != null) viewModel.exportTo(target, treeUri)
    }

    LaunchedEffect(messageRes) {
        messageRes?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            viewModel.consumeMessage()
        }
    }

    val initialIndex = remember(ids) { ids.indexOf(initialItemId).coerceAtLeast(0) }

    Column(modifier = Modifier.fillMaxSize()) {
        Spacer(Modifier.height(8.dp))
        Box(modifier = Modifier.padding(horizontal = 16.dp)) {
            GlassTopBar(
                title = currentItem?.displayName ?: stringResource(R.string.media),
                onBack = onBack,
                actions = {
                    currentItem?.let { item ->
                        IconButton(onClick = { viewModel.toggleFavorite(item) }) {
                            Icon(
                                Icons.Filled.Star,
                                contentDescription = null,
                                tint = if (item.favorite) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                        IconButton(onClick = {
                            exportTarget = item
                            exportTreeLauncher.launch(null)
                        }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_export),
                                contentDescription = stringResource(R.string.export),
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        IconButton(onClick = { confirmDelete = true }) {
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = stringResource(R.string.delete),
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                },
            )
        }

        if (ids.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(R.string.error_file_missing),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            val pagerState = rememberPagerState(
                initialPage = initialIndex,
                pageCount = { ids.size },
            )
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                val id = ids[page]
                var item by remember(id) { mutableStateOf<MediaItem?>(null) }
                LaunchedEffect(id) {
                    item = viewModel.loadItem(id)
                    if (pagerState.currentPage == page) currentItem = item
                }
                LaunchedEffect(pagerState.currentPage) {
                    if (pagerState.currentPage == page) currentItem = item
                }
                item?.let { media ->
                    when (media.type) {
                        MediaType.PHOTO -> PhotoPage(vaultId = vaultId, item = media)
                        MediaType.VIDEO -> VideoPage(viewModel = viewModel, item = media)
                        else -> AudioPage(viewModel = viewModel, item = media)
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        ConfirmDialog(
            title = stringResource(R.string.delete_confirm_title),
            message = stringResource(R.string.delete_confirm_message),
            confirmLabel = stringResource(R.string.delete),
            onConfirm = {
                confirmDelete = false
                currentItem?.let { item ->
                    viewModel.softDelete(item) {
                        if (viewModel.ids.value.isEmpty()) onBack()
                    }
                }
            },
            onDismiss = { confirmDelete = false },
            danger = true,
        )
    }
}

@Composable
private fun PhotoPage(vaultId: Long, item: MediaItem) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AsyncImage(
            model = remember(item.id) {
                VaultImageRequest(
                    vaultId = vaultId,
                    relativePath = item.relativePath,
                    maxBytes = VaultImageRequest.MAX_FULL_BYTES,
                )
            },
            contentDescription = item.displayName,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun VideoPage(viewModel: MediaViewerViewModel, item: MediaItem) {
    val context = LocalContext.current
    val player = remember(item.id) {
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(
                androidx.media3.exoplayer.source.DefaultMediaSourceFactory(
                    viewModel.dataSourceFactoryFor(item),
                ),
            )
            .build()
            .apply {
                setMediaItem(M3MediaItem.fromUri("vault://media/${item.id}"))
                prepare()
            }
    }
    DisposableEffect(item.id) {
        onDispose { player.release() }
    }
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AndroidView(
            factory = { ctx ->
                androidx.media3.ui.PlayerView(ctx).apply {
                    this.player = player
                    useController = true
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun AudioPage(viewModel: MediaViewerViewModel, item: MediaItem) {
    val context = LocalContext.current
    val player = remember(item.id) {
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(
                androidx.media3.exoplayer.source.DefaultMediaSourceFactory(
                    viewModel.dataSourceFactoryFor(item),
                ),
            )
            .build()
            .apply {
                setMediaItem(M3MediaItem.fromUri("vault://audio/${item.id}"))
                prepare()
            }
    }
    DisposableEffect(item.id) {
        onDispose { player.release() }
    }

    var playing by remember { mutableStateOf(false) }
    var positionMs by remember { mutableStateOf(0L) }
    val durationMs = item.durationMs ?: 0L

    DisposableEffect(item.id) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    LaunchedEffect(item.id, playing) {
        while (playing) {
            positionMs = player.currentPosition
            delay(500)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (item.thumbRelativePath != null) {
                    AsyncImage(
                        model = remember(item.id) {
                            VaultImageRequest(
                                vaultId = viewModel.vaultId,
                                relativePath = item.thumbRelativePath,
                            )
                        },
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(180.dp)
                            .clip(RoundedCornerShape(20.dp)),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(180.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_audio),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(64.dp),
                        )
                    }
                }
                Spacer(Modifier.size(16.dp))
                Text(item.displayName, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                Spacer(Modifier.size(8.dp))
                Slider(
                    value = if (durationMs > 0) {
                        (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
                    } else {
                        0f
                    },
                    onValueChange = { fraction ->
                        if (durationMs > 0) {
                            player.seekTo((fraction * durationMs).toLong())
                            positionMs = (fraction * durationMs).toLong()
                        }
                    },
                )
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        Format.duration(positionMs),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        Format.duration(durationMs),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.size(8.dp))
                Row(horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth()) {
                    IconButton(onClick = { if (player.isPlaying) player.pause() else player.play() }) {
                        Icon(
                            painter = painterResource(
                                if (playing) R.drawable.ic_pause else R.drawable.ic_play,
                            ),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(40.dp),
                        )
                    }
                }
            }
        }
    }
}
