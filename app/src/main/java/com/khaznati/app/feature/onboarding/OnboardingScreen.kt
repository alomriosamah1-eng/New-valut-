package com.khaznati.app.feature.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.khaznati.app.R
import com.khaznati.app.core.designsystem.component.AccentGradientButton
import com.khaznati.app.core.designsystem.component.GlassCard
import com.khaznati.app.core.designsystem.component.GlassTextField
import com.khaznati.app.core.designsystem.component.PinDots
import com.khaznati.app.core.designsystem.component.PinPad
import com.khaznati.app.core.designsystem.component.SectionHeader
import com.khaznati.app.data.repository.VaultRepository
import com.khaznati.core.security.PinPolicy
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface OnboardingUiState {
    data object Editing : OnboardingUiState
    data object Creating : OnboardingUiState
    data object Done : OnboardingUiState

    /**
     * [token] makes every error instance unique so MutableStateFlow re-emits
     * even when the same error happens twice in a row (StateFlow conflates
     * equal values, which previously hid repeated errors from the UI).
     */
    data class Error(val messageRes: Int, val token: Long = System.nanoTime()) : OnboardingUiState
}

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val vaultRepository: VaultRepository,
) : ViewModel() {

    private val _state = MutableStateFlow<OnboardingUiState>(OnboardingUiState.Editing)
    val state: StateFlow<OnboardingUiState> = _state.asStateFlow()

    fun create(
        name: String,
        pin: String,
        pinConfirm: String,
        question1: String,
        answer1: String,
        question2: String,
        answer2: String,
    ) {
        if (name.isBlank() || question1.isBlank() || question2.isBlank() ||
            answer1.isBlank() || answer2.isBlank()
        ) {
            _state.value = OnboardingUiState.Error(R.string.error_generic)
            return
        }
        if (pin != pinConfirm) {
            _state.value = OnboardingUiState.Error(R.string.pin_mismatch)
            return
        }
        val verdict = PinPolicy.validate(pin)
        if (verdict != PinPolicy.Verdict.OK) {
            _state.value = OnboardingUiState.Error(pinVerdictMessage(verdict))
            return
        }
        _state.value = OnboardingUiState.Creating
        viewModelScope.launch {
            try {
                vaultRepository.createVault(name, pin, question1, answer1, question2, answer2)
                _state.value = OnboardingUiState.Done
            } catch (_: Exception) {
                _state.value = OnboardingUiState.Error(R.string.error_generic)
            }
        }
    }
}

fun pinVerdictMessage(verdict: PinPolicy.Verdict): Int = when (verdict) {
    PinPolicy.Verdict.TOO_SHORT -> R.string.pin_weak_short
    PinPolicy.Verdict.TOO_LONG -> R.string.pin_weak_long
    PinPolicy.Verdict.NOT_DIGITS -> R.string.pin_weak_not_digits
    PinPolicy.Verdict.ALL_SAME_DIGITS -> R.string.pin_weak_same
    PinPolicy.Verdict.SEQUENTIAL -> R.string.pin_weak_sequential
    PinPolicy.Verdict.OK -> R.string.ok
}

@Composable
fun OnboardingScreen(
    showWelcome: Boolean,
    onDone: () -> Unit,
    viewModel: OnboardingViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current

    var step by remember { mutableIntStateOf(if (showWelcome) 0 else 1) }
    var name by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var pinConfirm by remember { mutableStateOf("") }
    var q1 by remember { mutableStateOf("") }
    var a1 by remember { mutableStateOf("") }
    var q2 by remember { mutableStateOf("") }
    var a2 by remember { mutableStateOf("") }
    var errorRes by remember { mutableStateOf<Int?>(null) }

    val vaultCreatedText = stringResource(R.string.vault_created)
    androidx.compose.runtime.LaunchedEffect(state) {
        when (val s = state) {
            OnboardingUiState.Done -> {
                android.widget.Toast.makeText(context, vaultCreatedText, android.widget.Toast.LENGTH_SHORT).show()
                onDone()
            }
            is OnboardingUiState.Error -> errorRes = s.messageRes
            else -> errorRes = null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(32.dp))
        if (step > 0) {
            StepIndicator(current = step)
            Spacer(Modifier.height(20.dp))
        } else {
            Spacer(Modifier.height(8.dp))
        }
        when (step) {
            0 -> {
                Text(stringResource(R.string.onboarding_welcome), style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(R.string.onboarding_pitch),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(32.dp))
                AccentGradientButton(
                    text = stringResource(R.string.onboarding_start),
                    onClick = { step = 1 },
                )
            }

            1 -> {
                Text(stringResource(R.string.create_vault), style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(20.dp))
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    GlassTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = stringResource(R.string.vault_name_label),
                    )
                    Spacer(Modifier.height(16.dp))
                    SectionHeader(stringResource(R.string.choose_pin))
                    PinDots(length = pin.length, error = errorRes != null)
                    Spacer(Modifier.height(12.dp))
                    PinPad(
                        onKey = { pin = (pin + it).take(PinPolicy.MAX_LENGTH) },
                        onBackspace = { pin = pin.dropLast(1) },
                    )
                    Spacer(Modifier.height(16.dp))
                    SectionHeader(stringResource(R.string.confirm_pin))
                    PinDots(length = pinConfirm.length, error = errorRes != null)
                    Spacer(Modifier.height(12.dp))
                    PinPad(
                        onKey = { pinConfirm = (pinConfirm + it).take(PinPolicy.MAX_LENGTH) },
                        onBackspace = { pinConfirm = pinConfirm.dropLast(1) },
                    )
                    errorRes?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(it),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    AccentGradientButton(
                        text = stringResource(R.string.confirm),
                        enabled = pin.length >= PinPolicy.MIN_LENGTH && pinConfirm.length >= PinPolicy.MIN_LENGTH &&
                            state !is OnboardingUiState.Creating,
                        onClick = {
                            if (pin == pinConfirm) {
                                errorRes = null
                                step = 2
                            } else {
                                errorRes = R.string.pin_mismatch
                            }
                        },
                    )
                }
            }

            2 -> {
                Text(stringResource(R.string.recovery_setup_title), style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.recovery_setup_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(20.dp))
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    GlassTextField(value = q1, onValueChange = { q1 = it }, label = stringResource(R.string.recovery_q1))
                    Spacer(Modifier.height(8.dp))
                    GlassTextField(value = a1, onValueChange = { a1 = it }, label = stringResource(R.string.recovery_a1_hint))
                    Spacer(Modifier.height(16.dp))
                    GlassTextField(value = q2, onValueChange = { q2 = it }, label = stringResource(R.string.recovery_q2))
                    Spacer(Modifier.height(8.dp))
                    GlassTextField(value = a2, onValueChange = { a2 = it }, label = stringResource(R.string.recovery_a2_hint))
                    errorRes?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(it),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    AccentGradientButton(
                        text = if (state is OnboardingUiState.Creating) {
                            stringResource(R.string.creating_vault)
                        } else {
                            stringResource(R.string.finish)
                        },
                        enabled = state !is OnboardingUiState.Creating,
                        onClick = {
                            errorRes = null
                            viewModel.create(name, pin, pinConfirm, q1, a1, q2, a2)
                        },
                    )
                }
            }
        }
        Spacer(Modifier.height(32.dp))
    }
}


@Composable
private fun StepIndicator(current: Int, modifier: Modifier = Modifier) {
    val total = 2
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        for (i in 1..total) {
            val active = i <= current
            val base = Modifier
                .weight(1f)
                .height(6.dp)
                .clip(RoundedCornerShape(50))
            Box(
                modifier = if (active) {
                    base.background(com.khaznati.app.core.designsystem.theme.KhaznatiBrushes.accent)
                } else {
                    base.background(MaterialTheme.colorScheme.surfaceVariant)
                },
            )
        }
    }
}
