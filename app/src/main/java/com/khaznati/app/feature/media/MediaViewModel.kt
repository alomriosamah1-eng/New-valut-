package com.khaznati.app.feature.media

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.khaznati.app.data.local.db.MediaSort
import com.khaznati.app.data.model.MediaItem
import com.khaznati.app.data.repository.ExportResult
import com.khaznati.app.data.repository.MediaRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class MediaUiState(
    val importing: Boolean = false,
    val importDone: Int = 0,
    val importTotal: Int = 0,
    val importedCount: Int? = null,
    val failedCount: Int? = null,
    val exportMessageRes: Int? = null,
    val pendingDeleteUris: List<Uri>? = null,
)

@HiltViewModel
class MediaViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val mediaRepository: MediaRepository,
    private val queryState: MediaQueryState,
) : ViewModel() {

    val vaultId: Long = savedStateHandle.get<Long>("vaultId") ?: -1L

    val query: StateFlow<MediaQuery> = queryState.query

    val items: StateFlow<List<MediaItem>> = queryState.query
        .flatMapLatest { q ->
            mediaRepository.observeMedia(vaultId, q.typeFilter, q.search, q.sort)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _ui = MutableStateFlow(MediaUiState())
    val ui: StateFlow<MediaUiState> = _ui.asStateFlow()

    private var importJob: Job? = null

    fun setFilter(typeFilter: Int) = queryState.update(queryState.query.value.copy(typeFilter = typeFilter))
    fun setSort(sort: MediaSort) = queryState.update(queryState.query.value.copy(sort = sort))
    fun setSearch(search: String) {
        // light debounce keeps typing smooth over large libraries
        importJob?.let { /* separate job below */ }
        searchDebounce?.cancel()
        searchDebounce = viewModelScope.launch {
            delay(200)
            queryState.update(queryState.query.value.copy(search = search))
        }
    }

    private var searchDebounce: Job? = null

    fun importUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        _ui.value = MediaUiState(importing = true, importTotal = uris.size)
        viewModelScope.launch {
            val summary = mediaRepository.importMedia(vaultId, uris) { done, total ->
                _ui.value = _ui.value.copy(importDone = done, importTotal = total)
            }
            _ui.value = MediaUiState(
                importedCount = summary.imported,
                failedCount = summary.failed,
                pendingDeleteUris = summary.importedUris.takeIf { it.isNotEmpty() },
            )
        }
    }

    /** User chose to delete originals: returns the system consent PendingIntent if needed. */
    fun requestDeleteOriginals(): android.app.PendingIntent? {
        val uris = _ui.value.pendingDeleteUris ?: return null
        _ui.value = _ui.value.copy(pendingDeleteUris = null)
        return mediaRepository.createDeleteOriginalsRequest(uris)
    }

    fun dismissDeleteOriginals() {
        _ui.value = _ui.value.copy(pendingDeleteUris = null)
    }

    fun dismissImportResult() {
        _ui.value = MediaUiState()
    }

    fun exportTo(item: MediaItem, treeUri: Uri) {
        viewModelScope.launch {
            val result: ExportResult = mediaRepository.exportItem(vaultId, item.id, treeUri)
            _ui.value = _ui.value.copy(
                exportMessageRes = when {
                    !result.success -> com.khaznati.app.R.string.export_failed
                    result.integrityVerified == true -> com.khaznati.app.R.string.export_integrity_ok
                    else -> com.khaznati.app.R.string.export_integrity_bad
                },
            )
        }
    }

    fun dismissExportMessage() {
        _ui.value = _ui.value.copy(exportMessageRes = null)
    }

    fun toggleFavorite(item: MediaItem) {
        viewModelScope.launch { mediaRepository.toggleFavorite(vaultId, item.id, !item.favorite) }
    }

    fun softDelete(item: MediaItem) {
        viewModelScope.launch { mediaRepository.softDelete(vaultId, item.id) }
    }
}
