package com.khaznati.app.feature.gate

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.khaznati.app.R
import com.khaznati.app.core.designsystem.component.LoadingBox
import com.khaznati.app.core.session.SessionManager
import com.khaznati.app.data.repository.VaultRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface GateState {
    data object Loading : GateState
    data object GoOnboarding : GateState
    data object GoLock : GateState
    data class GoHome(val vaultId: Long) : GateState
}

@HiltViewModel
class GateViewModel @Inject constructor(
    private val vaultRepository: VaultRepository,
    sessionManager: SessionManager,
) : ViewModel() {

    private val _state = MutableStateFlow<GateState>(GateState.Loading)
    val state: StateFlow<GateState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            _state.value = when {
                !vaultRepository.hasAnyVault() -> GateState.GoOnboarding
                sessionManager.isUnlocked -> GateState.GoHome(sessionManager.unlockedVaultId.value ?: -1L)
                else -> GateState.GoLock
            }
        }
    }
}

/**
 * Splash-like entry gate: decides between onboarding, lock screen and home
 * without rendering any vault content.
 */
@Composable
fun GateScreen(
    onNoVaults: () -> Unit,
    onLocked: () -> Unit,
    onUnlocked: (Long) -> Unit,
    viewModel: GateViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    LaunchedEffect(state) {
        when (val s = state) {
            GateState.GoOnboarding -> onNoVaults()
            GateState.GoLock -> onLocked()
            is GateState.GoHome -> onUnlocked(s.vaultId)
            GateState.Loading -> Unit
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(120.dp))
        Icon(
            painter = painterResource(R.drawable.ic_launcher_foreground),
            contentDescription = null,
            modifier = Modifier.size(120.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(24.dp))
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineMedium,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.gate_tagline),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state == GateState.Loading) LoadingBox()
    }
}
