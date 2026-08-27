package com.khaznati.app.feature.notes

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.khaznati.app.core.designsystem.component.GlassTextField
import com.khaznati.app.core.designsystem.component.GlassTopBar
import com.khaznati.app.core.designsystem.component.ItemRow
import com.khaznati.app.core.util.Format
import com.khaznati.app.data.model.Note
import com.khaznati.app.data.repository.NotesRepository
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
class NotesViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val notesRepository: NotesRepository,
) : ViewModel() {

    val vaultId: Long = savedStateHandle.get<Long>("vaultId") ?: -1L

    private val _search = MutableStateFlow("")
    val search: StateFlow<String> = _search.asStateFlow()

    val notes: StateFlow<List<Note>> = _search
        .flatMapLatest { q -> notesRepository.observe(vaultId, q) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setSearch(q: String) {
        _search.value = q
    }

    fun toggleFavorite(note: Note) {
        viewModelScope.launch { notesRepository.toggleFavorite(vaultId, note.id, !note.favorite) }
    }

    fun softDelete(note: Note) {
        viewModelScope.launch { notesRepository.softDelete(vaultId, note.id) }
    }
}

@Composable
fun NotesScreen(
    vaultId: Long,
    onBack: () -> Unit,
    onEditNote: (Long) -> Unit,
    viewModel: NotesViewModel = hiltViewModel(),
) {
    val notes by viewModel.notes.collectAsState()
    val search by viewModel.search.collectAsState()
    var confirmDelete by remember { mutableStateOf<Note?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        GlassTopBar(title = stringResource(R.string.notes), onBack = onBack)
        Spacer(Modifier.height(10.dp))
        GlassSearchField(
            query = search,
            onQueryChange = viewModel::setSearch,
            hint = stringResource(R.string.search),
        )
        Spacer(Modifier.height(10.dp))
        if (notes.isEmpty()) {
            EmptyState(
                icon = Icons.Filled.Add,
                title = stringResource(R.string.empty_notes),
                subtitle = stringResource(R.string.empty_notes_hint),
            )
        } else {
            LazyColumn(
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 96.dp),
            ) {
                items(notes, key = { it.id }) { note ->
                    ItemRow(
                        icon = Icons.Filled.Edit,
                        title = note.title,
                        subtitle = note.body.take(60).ifBlank { Format.dateTime(note.updatedAt) },
                        favorite = note.favorite,
                        onFavoriteToggle = { viewModel.toggleFavorite(note) },
                        trailing = {
                            IconButton(onClick = { confirmDelete = note }) {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error.copy(alpha = 0.8f),
                                )
                            }
                        },
                        onClick = { onEditNote(note.id) },
                    )
                }
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        GlassFab(
            icon = Icons.Filled.Add,
            contentDescription = stringResource(R.string.new_note),
            onClick = { onEditNote(-1L) },
            modifier = Modifier
                .align(androidx.compose.ui.Alignment.BottomEnd)
                .padding(24.dp),
        )
    }

    confirmDelete?.let { note ->
        ConfirmDialog(
            title = stringResource(R.string.delete_confirm_title),
            message = stringResource(R.string.delete_confirm_message),
            confirmLabel = stringResource(R.string.delete),
            onConfirm = {
                viewModel.softDelete(note)
                confirmDelete = null
            },
            onDismiss = { confirmDelete = null },
            danger = true,
        )
    }
}

// ---------------- Editor ----------------

@HiltViewModel
class NoteEditViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val notesRepository: NotesRepository,
) : ViewModel() {

    val vaultId: Long = savedStateHandle.get<Long>("vaultId") ?: -1L
    val noteId: Long = savedStateHandle.get<Long>("noteId") ?: -1L

    private val _title = MutableStateFlow("")
    val title: StateFlow<String> = _title.asStateFlow()

    private val _body = MutableStateFlow("")
    val body: StateFlow<String> = _body.asStateFlow()

    private val _saved = MutableStateFlow(false)
    val saved: StateFlow<Boolean> = _saved.asStateFlow()

    private val _favorite = MutableStateFlow(false)
    val favorite: StateFlow<Boolean> = _favorite.asStateFlow()

    init {
        viewModelScope.launch {
            if (noteId > 0) {
                notesRepository.findById(vaultId, noteId)?.let { note ->
                    _title.value = note.title
                    _body.value = note.body
                    _favorite.value = note.favorite
                }
            }
        }
    }

    fun updateTitle(v: String) { _title.value = v }
    fun updateBody(v: String) { _body.value = v }

    fun save() {
        viewModelScope.launch {
            val savedId = notesRepository.save(
                vaultId,
                noteId.takeIf { it > 0 },
                _title.value,
                _body.value,
            )
            // A newly inserted note has no route id yet; use the returned Room id
            // so its favorite state is persisted just like an edited note.
            notesRepository.toggleFavorite(vaultId, savedId, _favorite.value)
            _saved.value = true
        }
    }

    fun toggleFavorite() {
        _favorite.value = !_favorite.value
        if (noteId > 0) {
            viewModelScope.launch { notesRepository.toggleFavorite(vaultId, noteId, _favorite.value) }
        }
    }
}

@Composable
fun NoteEditScreen(
    vaultId: Long,
    noteId: Long,
    onBack: () -> Unit,
    viewModel: NoteEditViewModel = hiltViewModel(),
) {
    val title by viewModel.title.collectAsState()
    val body by viewModel.body.collectAsState()
    val saved by viewModel.saved.collectAsState()
    val favorite by viewModel.favorite.collectAsState()
    val context = LocalContext.current

    LaunchedEffect(saved) {
        if (saved) {
            android.widget.Toast.makeText(context, R.string.note_saved, android.widget.Toast.LENGTH_SHORT).show()
            onBack()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        GlassTopBar(
            title = stringResource(if (noteId > 0) R.string.edit else R.string.new_note),
            onBack = onBack,
            actions = {
                IconButton(onClick = viewModel::toggleFavorite) {
                    Icon(
                        imageVector = Icons.Filled.Star,
                        contentDescription = null,
                        tint = if (favorite) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            },
        )
        Spacer(Modifier.height(12.dp))
        GlassTextField(
            value = title,
            onValueChange = viewModel::updateTitle,
            label = stringResource(R.string.note_title),
        )
        Spacer(Modifier.height(10.dp))
        GlassTextField(
            value = body,
            onValueChange = viewModel::updateBody,
            label = stringResource(R.string.note_body),
            singleLine = false,
            minLines = 10,
        )
        Spacer(Modifier.height(16.dp))
        com.khaznati.app.core.designsystem.component.AccentGradientButton(
            text = stringResource(R.string.save),
            onClick = viewModel::save,
        )
        Spacer(Modifier.height(24.dp))
    }
}
