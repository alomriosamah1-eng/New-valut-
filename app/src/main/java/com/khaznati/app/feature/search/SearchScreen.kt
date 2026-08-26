package com.khaznati.app.feature.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import com.khaznati.app.core.designsystem.component.EmptyState
import com.khaznati.app.core.designsystem.component.GlassSearchField
import com.khaznati.app.core.designsystem.component.GlassTopBar
import com.khaznati.app.core.designsystem.component.ItemRow
import com.khaznati.app.data.model.SearchHit
import com.khaznati.app.data.model.SearchHitType
import com.khaznati.app.data.repository.SearchRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SearchViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val searchRepository: SearchRepository,
) : ViewModel() {

    val vaultId: Long = savedStateHandle.get<Long>("vaultId") ?: -1L

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _hits = MutableStateFlow<List<SearchHit>>(emptyList())
    val hits: StateFlow<List<SearchHit>> = _hits.asStateFlow()

    private var job: Job? = null

    fun setQuery(q: String) {
        _query.value = q
        job?.cancel()
        if (q.isBlank()) {
            _hits.value = emptyList()
            return
        }
        job = viewModelScope.launch {
            delay(250)
            _hits.value = try {
                searchRepository.search(vaultId, q)
            } catch (_: IllegalStateException) {
                emptyList()
            }
        }
    }
}

@Composable
fun SearchScreen(
    vaultId: Long,
    onBack: () -> Unit,
    onOpenMedia: (Long) -> Unit,
    onOpenNote: (Long) -> Unit,
    onOpenAccount: (Long) -> Unit,
    onOpenDocuments: () -> Unit,
    onOpenFinance: () -> Unit,
    viewModel: SearchViewModel = hiltViewModel(),
) {
    val query by viewModel.query.collectAsState()
    val hits by viewModel.hits.collectAsState()
    val labelMedia = stringResource(R.string.media)
    val labelNotes = stringResource(R.string.notes)
    val labelDocuments = stringResource(R.string.documents)
    val labelAccounts = stringResource(R.string.accounts)
    val labelExpenses = stringResource(R.string.expenses)
    val labelDebts = stringResource(R.string.debts)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        GlassTopBar(title = stringResource(R.string.search), onBack = onBack)
        Spacer(Modifier.height(10.dp))
        GlassSearchField(
            query = query,
            onQueryChange = viewModel::setQuery,
            hint = stringResource(R.string.search_hint),
        )
        Spacer(Modifier.height(10.dp))
        when {
            query.isBlank() -> Unit
            hits.isEmpty() -> EmptyState(
                icon = Icons.Filled.Search,
                title = stringResource(R.string.search_empty, query),
                subtitle = "",
            )

            else -> LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 32.dp),
            ) {
                items(hits, key = { "${it.type}_${it.id}" }) { hit ->
                    ItemRow(
                        iconPainter = painterResource(
                            when (hit.type) {
                                SearchHitType.MEDIA -> R.drawable.ic_photo
                                SearchHitType.NOTE -> R.drawable.ic_note
                                SearchHitType.DOCUMENT -> R.drawable.ic_folder
                                SearchHitType.ACCOUNT -> R.drawable.ic_key
                                SearchHitType.EXPENSE -> R.drawable.ic_wallet
                                SearchHitType.DEBT -> R.drawable.ic_debt
                            },
                        ),
                        title = hit.title,
                        subtitle = hit.subtitle.ifBlank {
                            when (hit.type) {
                                SearchHitType.MEDIA -> labelMedia
                                SearchHitType.NOTE -> labelNotes
                                SearchHitType.DOCUMENT -> labelDocuments
                                SearchHitType.ACCOUNT -> labelAccounts
                                SearchHitType.EXPENSE -> labelExpenses
                                SearchHitType.DEBT -> labelDebts
                            }
                        },
                        onClick = {
                            when (hit.type) {
                                SearchHitType.MEDIA -> onOpenMedia(hit.id)
                                SearchHitType.NOTE -> onOpenNote(hit.id)
                                SearchHitType.DOCUMENT -> onOpenDocuments()
                                SearchHitType.ACCOUNT -> onOpenAccount(hit.id)
                                SearchHitType.EXPENSE, SearchHitType.DEBT -> onOpenFinance()
                            }
                        },
                    )
                }
            }
        }
    }
}
