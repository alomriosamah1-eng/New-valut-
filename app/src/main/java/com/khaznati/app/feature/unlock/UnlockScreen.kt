package com.khaznati.app.feature.unlock

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.khaznati.app.R
import com.khaznati.app.core.designsystem.component.AccentGradientButton
import com.khaznati.app.core.designsystem.component.GlassCard
import com.khaznati.app.core.designsystem.component.GlassSecondaryButton
import com.khaznati.app.core.designsystem.component.GlassTextField
import com.khaznati.app.core.designsystem.component.PinDots
import com.khaznati.app.core.designsystem.component.PinPad
import com.khaznati.app.core.util.Format
import com.khaznati.app.data.model.Vault
import com.khaznati.app.data.repository.UnlockResult
import com.khaznati.app.data.repository.VaultRepository
import com.khaznati.app.feature.onboarding.pinVerdictMessage
import com.khaznati.core.security.PinPolicy
import com.khaznati.core.security.ThrottlePolicy
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.crypto.Cipher
import javax.inject.Inject

data class UnlockUiState(
    val vaultName: String = "",
    val hasBiometric: Boolean = false,
    val hasRecovery: Boolean = false,
    val lockedRemainingMillis: Long = 0,
    val errorRes: Int? = null,
    val unlocked: Boolean = false,
    val attemptsLeft: Int = ThrottlePolicy.FREE_ATTEMPTS,
)

@HiltViewModel
class UnlockViewModel @Inject constructor(
    private val vaultRepository: VaultRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    val vaultId: Long = savedStateHandle.get<Long>("vaultId") ?: -1L

    private val _state = MutableStateFlow(UnlockUiState())
    val state: StateFlow<UnlockUiState> = _state.asStateFlow()

    private var tickJob: Job? = null

    init {
        viewModelScope.launch { loadVault() }
    }

    private suspend fun loadVault() {
        val vault: Vault = vaultRepository.getVault(vaultId) ?: return
        _state.value = _state.value.copy(
            vaultName = vault.name,
            hasBiometric = vault.hasBiometric,
            hasRecovery = vault.hasRecovery,
            attemptsLeft = (ThrottlePolicy.FREE_ATTEMPTS - vault.failCount).coerceAtLeast(0),
        )
        startLockTicker()
    }

    private fun startLockTicker() {
        tickJob?.cancel()
        tickJob = viewModelScope.launch {
            while (true) {
                val remaining = vaultRepository.remainingLockMillis(vaultId)
                _state.value = _state.value.copy(lockedRemainingMillis = remaining)
                if (remaining <= 0) break
                delay(1000)
            }
        }
    }

    fun submitPin(pin: String) {
        viewModelScope.launch {
            when (val result = vaultRepository.unlockWithPin(vaultId, pin)) {
                UnlockResult.Success -> _state.value = _state.value.copy(unlocked = true, errorRes = null)
                UnlockResult.WrongSecret -> {
                    loadVault()
                    _state.value = _state.value.copy(errorRes = R.string.wrong_pin)
                }
                is UnlockResult.TemporarilyLocked ->
                    _state.value = _state.value.copy(lockedRemainingMillis = result.remainingMillis)
                else -> _state.value = _state.value.copy(errorRes = R.string.error_generic)
            }
        }
    }

    suspend fun biometricCipher(): Cipher? = vaultRepository.biometricUnlockCipher(vaultId)

    fun onBiometricSuccess(cipher: Cipher) {
        viewModelScope.launch {
            if (vaultRepository.completeBiometricUnlock(vaultId, cipher) == UnlockResult.Success) {
                _state.value = _state.value.copy(unlocked = true, errorRes = null)
            } else {
                _state.value = _state.value.copy(errorRes = R.string.error_generic)
            }
        }
    }
}

@Composable
fun UnlockScreen(
    onUnlocked: (Long) -> Unit,
    onRecovery: (Long) -> Unit,
    onBack: () -> Unit,
    viewModel: UnlockViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    var pin by remember { mutableStateOf("") }

    LaunchedEffect(state.unlocked) {
        if (state.unlocked) onUnlocked(viewModel.vaultId)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(32.dp))
        Icon(
            painter = painterResource(R.drawable.ic_lock),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(48.dp),
        )
        Spacer(Modifier.height(12.dp))
        Text(state.vaultName, style = MaterialTheme.typography.headlineSmall)
        Text(
            stringResource(R.string.enter_pin),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(20.dp))

        if (state.lockedRemainingMillis > 0) {
            Text(
                stringResource(
                    R.string.locked_until,
                    Format.timeOfDay(System.currentTimeMillis() + state.lockedRemainingMillis),
                ),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(16.dp))
        }

        PinDots(length = pin.length, error = state.errorRes == R.string.wrong_pin)
        state.errorRes?.let {
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(it),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (!state.unlocked && state.lockedRemainingMillis <= 0 &&
            state.attemptsLeft in 1 until ThrottlePolicy.FREE_ATTEMPTS
        ) {
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.attempts_left, state.attemptsLeft),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(18.dp))

        PinPad(
            enabled = state.lockedRemainingMillis <= 0,
            onKey = { key ->
                if (pin.length < PinPolicy.MAX_LENGTH) {
                    pin += key
                    if (pin.length >= PinPolicy.MIN_LENGTH) {
                        // auto-submit at plausible lengths keeps the flow fast; the pad
                        // still allows up to MAX_LENGTH because submit happens on the fly
                    }
                }
            },
            onBackspace = { pin = pin.dropLast(1) },
        )
        Spacer(Modifier.height(14.dp))
        AccentGradientButton(
            text = stringResource(R.string.unlock),
            enabled = pin.length >= PinPolicy.MIN_LENGTH && state.lockedRemainingMillis <= 0,
            onClick = {
                viewModel.submitPin(pin)
                pin = ""
            },
        )

        if (state.hasBiometric && state.lockedRemainingMillis <= 0) {
            Spacer(Modifier.height(12.dp))
            BiometricUnlockButton(
                onClick = { cipher -> viewModel.onBiometricSuccess(cipher) },
                getCipher = { viewModel.biometricCipher() },
            )
        }

        if (state.hasRecovery) {
            TextButton(onClick = { onRecovery(viewModel.vaultId) }) {
                Text(stringResource(R.string.forgot_pin))
            }
        }
        TextButton(onClick = onBack) { Text(stringResource(R.string.cancel)) }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun BiometricUnlockButton(
    onClick: (Cipher) -> Unit,
    getCipher: suspend () -> Cipher?,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val bioTitle = stringResource(R.string.biometric_title)
    val bioSubtitle = stringResource(R.string.biometric_subtitle)
    val bioNegative = stringResource(R.string.biometric_negative)
    val canBiometric = BiometricManager.from(context)
        .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

    if (!canBiometric) return

    GlassSecondaryButton(
        text = stringResource(R.string.use_biometric),
        onClick = {
            scope.launch {
                val cipher = getCipher() ?: return@launch
                val activity = context as? FragmentActivity ?: return@launch
                val prompt = BiometricPrompt(
                    activity,
                    ContextCompat.getMainExecutor(context),
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            result.cryptoObject?.cipher?.let(onClick)
                        }
                    },
                )
                val info = BiometricPrompt.PromptInfo.Builder()
                    .setTitle(bioTitle)
                    .setSubtitle(bioSubtitle)
                    .setNegativeButtonText(bioNegative)
                    .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                    .build()
                prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
            }
        },
    )
}

// ---------------- Recovery ----------------

@HiltViewModel
class RecoveryViewModel @Inject constructor(
    private val vaultRepository: VaultRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    val vaultId: Long = savedStateHandle.get<Long>("vaultId") ?: -1L

    private val _questions = MutableStateFlow<Pair<String, String>?>(null)
    val questions: StateFlow<Pair<String, String>?> = _questions.asStateFlow()

    private val _verified = MutableStateFlow(false)
    val verified: StateFlow<Boolean> = _verified.asStateFlow()

    private val _error = MutableStateFlow(false)
    val error: StateFlow<Boolean> = _error.asStateFlow()

    init {
        viewModelScope.launch { _questions.value = vaultRepository.recoveryQuestions(vaultId) }
    }

    fun submit(answer1: String, answer2: String) {
        viewModelScope.launch {
            when (vaultRepository.unlockWithRecovery(vaultId, answer1, answer2)) {
                UnlockResult.Success -> _verified.value = true
                else -> _error.value = true
            }
        }
    }
}

@Composable
fun RecoveryScreen(
    onVerified: (Long) -> Unit,
    onBack: () -> Unit,
    viewModel: RecoveryViewModel = hiltViewModel(),
) {
    val questions by viewModel.questions.collectAsState()
    val verified by viewModel.verified.collectAsState()
    val error by viewModel.error.collectAsState()
    var a1 by remember { mutableStateOf("") }
    var a2 by remember { mutableStateOf("") }

    LaunchedEffect(verified) { if (verified) onVerified(viewModel.vaultId) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(32.dp))
        Text(stringResource(R.string.recovery_title), style = MaterialTheme.typography.headlineSmall)
        Text(
            stringResource(R.string.recovery_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Text(
                questions?.first ?: stringResource(R.string.recovery_q1),
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(8.dp))
            GlassTextField(value = a1, onValueChange = { a1 = it }, label = stringResource(R.string.recovery_answer))
            Spacer(Modifier.height(16.dp))
            Text(
                questions?.second ?: stringResource(R.string.recovery_q2),
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(8.dp))
            GlassTextField(value = a2, onValueChange = { a2 = it }, label = stringResource(R.string.recovery_answer))
            if (error) {
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.recovery_failed),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Spacer(Modifier.height(16.dp))
            AccentGradientButton(
                text = stringResource(R.string.confirm),
                enabled = a1.isNotBlank() && a2.isNotBlank(),
                onClick = { viewModel.submit(a1, a2) },
            )
            TextButton(onClick = onBack) { Text(stringResource(R.string.cancel)) }
        }
        Spacer(Modifier.height(24.dp))
    }
}

// ---------------- Reset PIN (post-recovery) ----------------

@HiltViewModel
class ResetPinViewModel @Inject constructor(
    private val vaultRepository: VaultRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    val vaultId: Long = savedStateHandle.get<Long>("vaultId") ?: -1L

    private val _done = MutableStateFlow(false)
    val done: StateFlow<Boolean> = _done.asStateFlow()

    private val _errorRes = MutableStateFlow<Int?>(null)
    val errorRes: StateFlow<Int?> = _errorRes.asStateFlow()

    fun setNewPin(pin: String, confirm: String) {
        if (pin != confirm) {
            _errorRes.value = R.string.pin_mismatch
            return
        }
        viewModelScope.launch {
            when (val result = vaultRepository.setPinOnUnlockedVault(vaultId, pin)) {
                UnlockResult.Success -> _done.value = true
                is UnlockResult.InvalidPin -> _errorRes.value = pinVerdictMessage(result.verdict)
                else -> _errorRes.value = R.string.error_generic
            }
        }
    }
}

@Composable
fun ResetPinScreen(
    onDone: (Long) -> Unit,
    onBack: () -> Unit,
    viewModel: ResetPinViewModel = hiltViewModel(),
) {
    val done by viewModel.done.collectAsState()
    val errorRes by viewModel.errorRes.collectAsState()
    var pin by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }

    LaunchedEffect(done) { if (done) onDone(viewModel.vaultId) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(32.dp))
        Text(stringResource(R.string.recovery_success_then_change_pin), style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(20.dp))
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            SectionHeaderLocal(stringResource(R.string.new_pin))
            PinDots(length = pin.length)
            Spacer(Modifier.height(10.dp))
            PinPad(
                onKey = { pin = (pin + it).take(PinPolicy.MAX_LENGTH) },
                onBackspace = { pin = pin.dropLast(1) },
            )
            Spacer(Modifier.height(14.dp))
            SectionHeaderLocal(stringResource(R.string.confirm_pin))
            PinDots(length = confirm.length)
            Spacer(Modifier.height(10.dp))
            PinPad(
                onKey = { confirm = (confirm + it).take(PinPolicy.MAX_LENGTH) },
                onBackspace = { confirm = confirm.dropLast(1) },
            )
            errorRes?.let {
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(it),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Spacer(Modifier.height(14.dp))
            AccentGradientButton(
                text = stringResource(R.string.save),
                enabled = pin.length >= PinPolicy.MIN_LENGTH && confirm.length >= PinPolicy.MIN_LENGTH,
                onClick = { viewModel.setNewPin(pin, confirm) },
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SectionHeaderLocal(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}
