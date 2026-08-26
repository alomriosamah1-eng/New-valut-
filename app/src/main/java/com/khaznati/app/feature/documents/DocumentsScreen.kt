package com.khaznati.app.feature.documents

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.khaznati.app.R
import com.khaznati.app.core.designsystem.component.ConfirmDialog
import com.khaznati.app.core.designsystem.component.EmptyState
import com.khaznati.app.core.designsystem.component.GlassFab
import com.khaznati.app.core.designsystem.component.GlassSearchField
import com.khaznati.app.core.designsystem.component.GlassTopBar
import com.khaznati.app.core.designsystem.component.ItemRow
import com.khaznati.app.core.util.Format
import com.khaznati.app.data.model.DocumentItem
import com.khaznati.app.data.repository.DocumentsRepository
import com.khaznati.app.data.repository.ExportResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class DocumentsViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val documentsRepository: DocumentsRepository,
) : ViewModel() {

    val vaultId: Long = savedStateHandle.get<Long>("vaultId") ?: -1L

    private val _search = MutableStateFlow("")
    val search: StateFlow<String> = _search.asStateFlow()

    val documents: StateFlow<List<DocumentItem>> = _search
        .flatMapLatest { q -> documentsRepository.observe(vaultId, q) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _messageRes = MutableStateFlow<Int?>(null)
    val messageRes: StateFlow<Int?> = _messageRes.asStateFlow()

    fun setSearch(q: String) {
        _search.value = q
    }

    fun importDocument(uri: android.net.Uri) {
        viewModelScope.launch {
            val ok = documentsRepository.importDocument(vaultId, uri)
            if (!ok) _messageRes.value = R.string.error_import
        }
    }

    fun openExternally(doc: DocumentItem) {
        viewModelScope.launch {
            val uri = documentsRepository.openForView(vaultId, doc.id)
            if (uri == null) {
                _messageRes.value = R.string.error_file_missing
                return@launch
            }
            _openIntent.value = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, doc.mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }

    // The composable launches this intent (needs an Activity context).
    private val _openIntent = MutableStateFlow<Intent?>(null)
    val openIntent: StateFlow<Intent?> = _openIntent.asStateFlow()

    fun consumeOpenIntent() {
        _openIntent.value = null
    }

    fun exportTo(doc: DocumentItem, treeUri: android.net.Uri) {
        viewModelScope.launch {
            val result: ExportResult = documentsRepository.exportItem(vaultId, doc.id, treeUri)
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

    fun toggleFavorite(doc: DocumentItem) {
        viewModelScope.launch { documentsRepository.toggleFavorite(vaultId, doc.id, !doc.favorite) }
    }

    fun softDelete(doc: DocumentItem) {
        viewModelScope.launch { documentsRepository.softDelete(vaultId, doc.id) }
    }
}

@Composable
fun DocumentsScreen(
    vaultId: Long,
    onBack: () -> Unit,
    viewModel: DocumentsViewModel = hiltViewModel(),
) {
    val documents by viewModel.documents.collectAsState()
    val search by viewModel.search.collectAsState()
    val messageRes by viewModel.messageRes.collectAsState()
    val openIntent by viewModel.openIntent.collectAsState()
    val context = LocalContext.current

    var menuFor by remember { mutableStateOf<DocumentItem?>(null) }
    var confirmDelete by remember { mutableStateOf<DocumentItem?>(null) }
    var exportTarget by remember { mutableStateOf<DocumentItem?>(null) }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let(viewModel::importDocument) }

    val exportTreeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { treeUri ->
        val target = exportTarget
        exportTarget = null
        if (treeUri != null && target != null) viewModel.exportTo(target, treeUri)
    }

    androidx.compose.runtime.LaunchedEffect(messageRes) {
        messageRes?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            viewModel.consumeMessage()
        }
    }
    androidx.compose.runtime.LaunchedEffect(openIntent) {
        openIntent?.let { intent ->
            try {
                context.startActivity(intent)
            } catch (_: Exception) {
                Toast.makeText(context, R.string.error_generic, Toast.LENGTH_SHORT).show()
            }
            viewModel.consumeOpenIntent()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        GlassTopBar(title = stringResource(R.string.documents), onBack = onBack)
        Spacer(Modifier.height(10.dp))
        GlassSearchField(
            query = search,
            onQueryChange = viewModel::setSearch,
            hint = stringResource(R.string.search),
        )
        Spacer(Modifier.height(10.dp))
        if (documents.isEmpty()) {
            EmptyState(
                icon = Icons.Filled.Add,
                title = stringResource(R.string.empty_docs),
                subtitle = stringResource(R.string.empty_docs_hint),
            )
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 96.dp),
            ) {
                items(documents, key = { it.id }) { doc ->
                    ItemRow(
                        iconPainter = painterResource(R.drawable.ic_info),
                        title = doc.displayName,
                        subtitle = "${com.khaznati.app.core.util.formatBytes(doc.sizeBytes)} • ${doc.mimeType}",
                        favorite = doc.favorite,
                        onFavoriteToggle = { viewModel.toggleFavorite(doc) },
                        trailing = {
                            IconButton(onClick = { menuFor = doc }) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_more_vert),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        },
                        onClick = { viewModel.openExternally(doc) },
                    )
                }
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        GlassFab(
            icon = Icons.Filled.Add,
            contentDescription = stringResource(R.string.import_document),
            onClick = { importLauncher.launch(arrayOf("*/*")) },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(24.dp),
        )
    }

    menuFor?.let { doc ->
        DropdownMenu(expanded = true, onDismissRequest = { menuFor = null }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.open_document)) },
                onClick = {
                    menuFor = null
                    viewModel.openExternally(doc)
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.export)) },
                onClick = {
                    menuFor = null
                    exportTarget = doc
                    exportTreeLauncher.launch(null)
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.delete)) },
                onClick = {
                    menuFor = null
                    confirmDelete = doc
                },
            )
        }
    }

    confirmDelete?.let { doc ->
        ConfirmDialog(
            title = stringResource(R.string.delete_confirm_title),
            message = stringResource(R.string.delete_confirm_message),
            confirmLabel = stringResource(R.string.delete),
            onConfirm = {
                viewModel.softDelete(doc)
                confirmDelete = null
            },
            onDismiss = { confirmDelete = null },
            danger = true,
        )
    }
}
