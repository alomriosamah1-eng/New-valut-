package com.khaznati.app.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.khaznati.app.R
import com.khaznati.app.core.designsystem.component.GlassCard
import com.khaznati.app.core.designsystem.component.GlassTopBar
import com.khaznati.app.core.navigation.Routes
import com.khaznati.app.core.util.Format
import com.khaznati.app.data.repository.MediaRepository
import com.khaznati.app.data.repository.NotesRepository
import com.khaznati.app.data.repository.AccountsRepository
import com.khaznati.app.data.repository.DocumentsRepository
import com.khaznati.app.data.repository.FinanceRepository
import com.khaznati.app.data.repository.VaultRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HomeStats(
    val media: Int = 0,
    val notes: Int = 0,
    val documents: Int = 0,
    val accounts: Int = 0,
    val finance: Int = 0,
    val storageBytes: Long = 0,
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    vaultRepository: VaultRepository,
    mediaRepository: MediaRepository,
    notesRepository: NotesRepository,
    documentsRepository: DocumentsRepository,
    accountsRepository: AccountsRepository,
    financeRepository: FinanceRepository,
) : ViewModel() {

    val vaultId: Long = savedStateHandle.get<Long>("vaultId") ?: -1L

    private val _vaultName = MutableStateFlow("")
    val vaultName: StateFlow<String> = _vaultName.asStateFlow()

    val stats: StateFlow<HomeStats> = combine(
        mediaRepository.observeCount(vaultId),
        notesRepository.observeCount(vaultId),
        documentsRepository.observeCount(vaultId),
        accountsRepository.observeCount(vaultId),
        combine(
            financeRepository.observeExpenseCount(vaultId),
            financeRepository.observeDebtCount(vaultId),
        ) { e, d -> e + d },
    ) { media, notes, docs, accounts, finance ->
        HomeStats(media = media, notes = notes, documents = docs, accounts = accounts, finance = finance)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeStats())

    init {
        viewModelScope.launch {
            _vaultName.value = vaultRepository.getVault(vaultId)?.name ?: ""
        }
    }
}

@Composable
fun HomeScreen(
    vaultId: Long,
    onNavigate: (String) -> Unit,
    onLock: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val stats by viewModel.stats.collectAsState()
    val vaultName by viewModel.vaultName.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        GlassTopBar(
            title = stringResource(R.string.app_name),
            actions = {
                IconButton(onClick = { onNavigate(Routes.settings(vaultId)) }) {
                    Icon(
                        Icons.Filled.Settings,
                        contentDescription = stringResource(R.string.settings),
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
                IconButton(onClick = onLock) {
                    Icon(
                        Icons.Filled.Lock,
                        contentDescription = stringResource(R.string.lock_now),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            },
        )
        Spacer(Modifier.height(14.dp))

        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_shield),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.home_greeting, vaultName),
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        stringResource(R.string.gate_tagline),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item {
                FeatureTile(
                    iconRes = R.drawable.ic_photo,
                    title = stringResource(R.string.media),
                    count = stats.media,
                    onClick = { onNavigate(Routes.media(vaultId)) },
                )
            }
            item {
                FeatureTile(
                    iconRes = R.drawable.ic_note,
                    title = stringResource(R.string.notes),
                    count = stats.notes,
                    onClick = { onNavigate(Routes.notes(vaultId)) },
                )
            }
            item {
                FeatureTile(
                    iconRes = R.drawable.ic_folder,
                    title = stringResource(R.string.documents),
                    count = stats.documents,
                    onClick = { onNavigate(Routes.documents(vaultId)) },
                )
            }
            item {
                FeatureTile(
                    iconRes = R.drawable.ic_key,
                    title = stringResource(R.string.accounts),
                    count = stats.accounts,
                    onClick = { onNavigate(Routes.accounts(vaultId)) },
                )
            }
            item {
                FeatureTile(
                    iconRes = R.drawable.ic_wallet,
                    title = stringResource(R.string.finance),
                    count = stats.finance,
                    onClick = { onNavigate(Routes.finance(vaultId)) },
                )
            }
            item {
                FeatureTile(
                    icon = Icons.Filled.Search,
                    title = stringResource(R.string.search),
                    count = null,
                    onClick = { onNavigate(Routes.search(vaultId)) },
                )
            }
            item {
                FeatureTile(
                    iconRes = R.drawable.ic_restore,
                    title = stringResource(R.string.trash),
                    count = null,
                    onClick = { onNavigate(Routes.trash(vaultId)) },
                )
            }
            item {
                FeatureTile(
                    icon = Icons.Filled.Settings,
                    title = stringResource(R.string.settings),
                    count = null,
                    onClick = { onNavigate(Routes.settings(vaultId)) },
                )
            }
        }
    }
}

@Composable
private fun FeatureTile(
    title: String,
    count: Int?,
    onClick: () -> Unit,
    iconRes: Int? = null,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
) {
    GlassCard(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .height(128.dp),
        shape = RoundedCornerShape(22.dp),
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            if (iconRes != null) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
            } else if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1)
        if (count != null) {
            Spacer(Modifier.height(2.dp))
            Text(
                pluralStringResource(R.plurals.items_count, count, count),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
