package com.khaznati.app.feature.vaults

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import com.khaznati.app.R
import com.khaznati.app.core.designsystem.component.GlassCard
import com.khaznati.app.core.designsystem.component.GlassSecondaryButton
import com.khaznati.app.core.designsystem.component.StatusPill
import com.khaznati.app.core.util.Format
import com.khaznati.app.data.model.Vault
import com.khaznati.app.data.repository.VaultRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import androidx.lifecycle.viewModelScope
import javax.inject.Inject

@HiltViewModel
class VaultsViewModel @Inject constructor(
    vaultRepository: VaultRepository,
) : ViewModel() {
    val vaults: StateFlow<List<Vault>> = vaultRepository.observeVaults()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
}

@Composable
fun VaultsScreen(
    onUnlock: (Long) -> Unit,
    onCreateVault: () -> Unit,
    viewModel: VaultsViewModel = hiltViewModel(),
) {
    val vaults by viewModel.vaults.collectAsState()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
    ) {
        Spacer(Modifier.height(24.dp))
        Text(stringResource(R.string.vaults_title), style = MaterialTheme.typography.headlineMedium)
        Text(
            stringResource(R.string.vaults_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(20.dp))
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(vaults, key = { it.id }) { vault ->
                VaultRow(vault = vault, onClick = { onUnlock(vault.id) })
            }
        }
        Spacer(Modifier.height(16.dp))
        GlassSecondaryButton(
            text = stringResource(R.string.create_vault),
            onClick = onCreateVault,
            icon = Icons.Filled.Add,
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun VaultRow(vault: Vault, onClick: () -> Unit) {
    GlassCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painter = painterResource(R.drawable.ic_shield),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(vault.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    Format.date(vault.createdAt),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (vault.hasBiometric) {
                StatusPill(text = stringResource(R.string.biometric_unlock), positive = true)
            }
        }
    }
}
