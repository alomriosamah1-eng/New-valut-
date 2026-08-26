package com.khaznati.app.feature.settings

import android.widget.Toast
import androidx.appcompat.app.AppCompatDelegate
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.os.LocaleListCompat
import androidx.fragment.app.FragmentActivity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.khaznati.app.R
import com.khaznati.app.core.designsystem.component.AccentGradientButton
import com.khaznati.app.core.designsystem.component.ConfirmDialog
import com.khaznati.app.core.designsystem.component.GlassCard
import com.khaznati.app.core.designsystem.component.GlassTextField
import com.khaznati.app.core.designsystem.component.GlassTopBar
import com.khaznati.app.core.designsystem.component.SectionHeader
import com.khaznati.app.core.util.Format
import com.khaznati.app.data.crypto.EncryptedFileStore
import com.khaznati.app.data.local.prefs.AppLanguage
import com.khaznati.app.data.local.prefs.AppSettings
import com.khaznati.app.data.local.prefs.AutoLockDelay
import com.khaznati.app.data.local.prefs.SettingsRepository
import com.khaznati.app.data.local.prefs.ThemeMode
import com.khaznati.app.data.repository.MediaRepository
import com.khaznati.app.data.repository.UnlockResult
import com.khaznati.app.data.repository.VaultRepository
import com.khaznati.app.feature.onboarding.pinVerdictMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.crypto.Cipher
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val settingsRepository: SettingsRepository,
    private val vaultRepository: VaultRepository,
    private val mediaRepository: MediaRepository,
    private val fileStore: EncryptedFileStore,
) : ViewModel() {

    val vaultId: Long = savedStateHandle.get<Long>("vaultId") ?: -1L

    val settings: StateFlow<AppSettings> = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    private val _vaultName = MutableStateFlow("")
    val vaultName: StateFlow<String> = _vaultName.asStateFlow()

    private val _hasBiometric = MutableStateFlow(false)
    val hasBiometric: StateFlow<Boolean> = _hasBiometric.asStateFlow()

    private val _storageBytes = MutableStateFlow(0L)
    val storageBytes: StateFlow<Long> = _storageBytes.asStateFlow()

    private val _messageRes = MutableStateFlow<Int?>(null)
    val messageRes: StateFlow<Int?> = _messageRes.asStateFlow()

    private val _vaultDeleted = MutableStateFlow(false)
    val vaultDeleted: StateFlow<Boolean> = _vaultDeleted.asStateFlow()

    init {
        refresh()
    }

    private fun refresh() {
        viewModelScope.launch {
            _vaultName.value = vaultRepository.getVault(vaultId)?.name ?: ""
            _hasBiometric.value = vaultRepository.hasBiometric(vaultId)
            _storageBytes.value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                fileStore.vaultStorageBytes(vaultId)
            }
        }
    }

    fun setTheme(mode: ThemeMode) = viewModelScope.launch { settingsRepository.setThemeMode(mode) }

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch { settingsRepository.setLanguage(language) }
        val locales = when (language) {
            AppLanguage.SYSTEM -> LocaleListCompat.getEmptyLocaleList()
            AppLanguage.AR -> LocaleListCompat.forLanguageTags("ar")
            AppLanguage.EN -> LocaleListCompat.forLanguageTags("en")
        }
        AppCompatDelegate.setApplicationLocales(locales)
    }

    fun setAutoLock(delay: AutoLockDelay) = viewModelScope.launch { settingsRepository.setAutoLock(delay) }

    fun setScreenshots(allowed: Boolean) =
        viewModelScope.launch { settingsRepository.setScreenshotsAllowed(allowed) }

    /** Step 1 of enabling biometrics: creates the auth-bound key and returns the enroll cipher. */
    suspend fun prepareBiometricEnrollment(): Cipher? =
        vaultRepository.prepareBiometricEnrollment(vaultId)

    /** Step 2: called with the cipher from the successful BiometricPrompt result. */
    fun completeBiometricEnrollment(cipher: Cipher) {
        viewModelScope.launch {
            val ok = vaultRepository.completeBiometricEnrollment(vaultId, cipher)
            _hasBiometric.value = ok
            _messageRes.value = if (ok) R.string.ok else R.string.error_generic
        }
    }

    fun disableBiometric() {
        viewModelScope.launch {
            vaultRepository.disableBiometric(vaultId)
            _hasBiometric.value = false
        }
    }

    fun changePin(oldPin: String, newPin: String, confirm: String) {
        if (newPin != confirm) {
            _messageRes.value = R.string.pin_mismatch
            return
        }
        viewModelScope.launch {
            _messageRes.value = when (val result = vaultRepository.changePin(vaultId, oldPin, newPin)) {
                UnlockResult.Success -> R.string.pin_changed
                UnlockResult.WrongSecret -> R.string.wrong_pin
                is UnlockResult.InvalidPin -> pinVerdictMessage(result.verdict)
                else -> R.string.error_generic
            }
        }
    }

    fun changeRecovery(q1: String, a1: String, q2: String, a2: String) {
        if (q1.isBlank() || q2.isBlank() || a1.isBlank() || a2.isBlank()) {
            _messageRes.value = R.string.error_generic
            return
        }
        viewModelScope.launch {
            val ok = vaultRepository.changeRecoveryOnUnlockedVault(vaultId, q1, a1, q2, a2)
            _messageRes.value = if (ok) R.string.recovery_changed else R.string.error_generic
        }
    }

    fun purgeTrashFiles() {
        viewModelScope.launch {
            mediaRepository.purgeTrashOlderThan(vaultId, System.currentTimeMillis() + 1)
            refresh()
        }
    }

    fun deleteVault() {
        viewModelScope.launch {
            vaultRepository.deleteVault(vaultId)
            _vaultDeleted.value = true
        }
    }

    fun consumeMessage() {
        _messageRes.value = null
    }
}

@Composable
fun SettingsScreen(
    vaultId: Long,
    onBack: () -> Unit,
    onAbout: () -> Unit,
    onLock: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val settings by viewModel.settings.collectAsState()
    val vaultName by viewModel.vaultName.collectAsState()
    val hasBiometric by viewModel.hasBiometric.collectAsState()
    val storageBytes by viewModel.storageBytes.collectAsState()
    val messageRes by viewModel.messageRes.collectAsState()
    val vaultDeleted by viewModel.vaultDeleted.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showThemeDialog by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var showAutoLockDialog by remember { mutableStateOf(false) }
    var showPinCard by remember { mutableStateOf(false) }
    var showRecoveryCard by remember { mutableStateOf(false) }
    var confirmDeleteVault by remember { mutableStateOf(false) }

    var oldPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var q1 by remember { mutableStateOf("") }
    var a1 by remember { mutableStateOf("") }
    var q2 by remember { mutableStateOf("") }
    var a2 by remember { mutableStateOf("") }

    LaunchedEffect(messageRes) {
        messageRes?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            viewModel.consumeMessage()
        }
    }
    LaunchedEffect(vaultDeleted) {
        if (vaultDeleted) onLock()
    }

    val canBiometric = BiometricManager.from(context)
        .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS
    val bioTitle = stringResource(R.string.biometric_title)
    val bioSummary = stringResource(R.string.biometric_unlock_summary)
    val bioCancel = stringResource(R.string.cancel)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        GlassTopBar(title = stringResource(R.string.settings), onBack = onBack)
        Spacer(Modifier.height(12.dp))

        SectionHeader(stringResource(R.string.settings_appearance))
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            SettingsRow(
                title = stringResource(R.string.theme),
                subtitle = stringResource(
                    when (settings.themeMode) {
                        ThemeMode.SYSTEM -> R.string.theme_system
                        ThemeMode.LIGHT -> R.string.theme_light
                        ThemeMode.DARK -> R.string.theme_dark
                    },
                ),
                onClick = { showThemeDialog = true },
            )
            SettingsRow(
                title = stringResource(R.string.language),
                subtitle = stringResource(
                    when (settings.language) {
                        AppLanguage.SYSTEM -> R.string.language_system
                        AppLanguage.AR -> R.string.language_ar
                        AppLanguage.EN -> R.string.language_en
                    },
                ),
                onClick = { showLanguageDialog = true },
            )
        }

        Spacer(Modifier.height(12.dp))
        SectionHeader(stringResource(R.string.settings_security))
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            SettingsRow(
                title = stringResource(R.string.auto_lock),
                subtitle = stringResource(
                    when (settings.autoLockDelay) {
                        AutoLockDelay.IMMEDIATE -> R.string.auto_lock_immediate
                        AutoLockDelay.ONE_MINUTE -> R.string.auto_lock_1m
                        AutoLockDelay.FIVE_MINUTES -> R.string.auto_lock_5m
                        AutoLockDelay.FIFTEEN_MINUTES -> R.string.auto_lock_15m
                    },
                ),
                onClick = { showAutoLockDialog = true },
            )
            SettingsSwitchRow(
                title = stringResource(R.string.screenshots),
                subtitle = stringResource(R.string.screenshots_summary),
                checked = settings.screenshotsAllowed,
                onCheckedChange = viewModel::setScreenshots,
            )
            if (canBiometric) {
                SettingsSwitchRow(
                    title = stringResource(R.string.biometric_unlock),
                    subtitle = vaultName,
                    checked = hasBiometric,
                    onCheckedChange = { enable ->
                        if (enable) {
                            scope.launch {
                                val cipher = viewModel.prepareBiometricEnrollment() ?: return@launch
                                val activity = context as? FragmentActivity ?: return@launch
                                val prompt = BiometricPrompt(
                                    activity,
                                    ContextCompat.getMainExecutor(context),
                                    object : BiometricPrompt.AuthenticationCallback() {
                                        override fun onAuthenticationSucceeded(
                                            result: BiometricPrompt.AuthenticationResult,
                                        ) {
                                            result.cryptoObject?.cipher?.let {
                                                viewModel.completeBiometricEnrollment(it)
                                            }
                                        }
                                    },
                                )
                                val info = BiometricPrompt.PromptInfo.Builder()
                                    .setTitle(bioTitle)
                                    .setSubtitle(bioSummary)
                                    .setNegativeButtonText(bioCancel)
                                    .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                                    .build()
                                prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
                            }
                        } else {
                            viewModel.disableBiometric()
                        }
                    },
                )
            }
            SettingsRow(
                title = stringResource(R.string.change_pin),
                subtitle = null,
                onClick = { showPinCard = !showPinCard },
            )
            SettingsRow(
                title = stringResource(R.string.change_recovery),
                subtitle = null,
                onClick = { showRecoveryCard = !showRecoveryCard },
            )
        }

        if (showPinCard) {
            Spacer(Modifier.height(8.dp))
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                GlassTextField(
                    value = oldPin,
                    onValueChange = { oldPin = it.filter(Char::isDigit) },
                    label = stringResource(R.string.old_pin),
                    keyboardType = KeyboardType.NumberPassword,
                    visualTransformation = PasswordVisualTransformation(),
                )
                Spacer(Modifier.height(8.dp))
                GlassTextField(
                    value = newPin,
                    onValueChange = { newPin = it.filter(Char::isDigit) },
                    label = stringResource(R.string.new_pin),
                    keyboardType = KeyboardType.NumberPassword,
                    visualTransformation = PasswordVisualTransformation(),
                )
                Spacer(Modifier.height(8.dp))
                GlassTextField(
                    value = confirmPin,
                    onValueChange = { confirmPin = it.filter(Char::isDigit) },
                    label = stringResource(R.string.confirm_pin),
                    keyboardType = KeyboardType.NumberPassword,
                    visualTransformation = PasswordVisualTransformation(),
                )
                Spacer(Modifier.height(12.dp))
                AccentGradientButton(
                    text = stringResource(R.string.save),
                    enabled = oldPin.isNotEmpty() && newPin.length >= 4 && confirmPin.length >= 4,
                    onClick = {
                        viewModel.changePin(oldPin, newPin, confirmPin)
                        oldPin = ""; newPin = ""; confirmPin = ""
                        showPinCard = false
                    },
                )
            }
        }

        if (showRecoveryCard) {
            Spacer(Modifier.height(8.dp))
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                GlassTextField(value = q1, onValueChange = { q1 = it }, label = stringResource(R.string.recovery_q1))
                Spacer(Modifier.height(8.dp))
                GlassTextField(value = a1, onValueChange = { a1 = it }, label = stringResource(R.string.recovery_a1_hint))
                Spacer(Modifier.height(8.dp))
                GlassTextField(value = q2, onValueChange = { q2 = it }, label = stringResource(R.string.recovery_q2))
                Spacer(Modifier.height(8.dp))
                GlassTextField(value = a2, onValueChange = { a2 = it }, label = stringResource(R.string.recovery_a2_hint))
                Spacer(Modifier.height(12.dp))
                AccentGradientButton(
                    text = stringResource(R.string.save),
                    enabled = q1.isNotBlank() && a1.isNotBlank() && q2.isNotBlank() && a2.isNotBlank(),
                    onClick = {
                        viewModel.changeRecovery(q1, a1, q2, a2)
                        showRecoveryCard = false
                    },
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        SectionHeader(stringResource(R.string.settings_storage))
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            SettingsRow(
                title = stringResource(R.string.storage_used),
                subtitle = com.khaznati.app.core.util.formatBytes(storageBytes),
                onClick = null,
            )
            SettingsRow(
                title = stringResource(R.string.purge_deleted_files),
                subtitle = null,
                onClick = viewModel::purgeTrashFiles,
            )
        }

        Spacer(Modifier.height(12.dp))
        SectionHeader(stringResource(R.string.vault_management))
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            SettingsRow(
                title = stringResource(R.string.lock_now),
                subtitle = vaultName,
                onClick = onLock,
            )
            SettingsRow(
                title = stringResource(R.string.delete_vault),
                subtitle = null,
                onClick = { confirmDeleteVault = true },
                danger = true,
            )
        }

        Spacer(Modifier.height(12.dp))
        SectionHeader(stringResource(R.string.settings_about))
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            SettingsRow(
                title = stringResource(R.string.about),
                subtitle = stringResource(R.string.about_rights),
                onClick = onAbout,
            )
        }
        Spacer(Modifier.height(32.dp))
    }

    if (showThemeDialog) {
        ChoiceDialog(
            title = stringResource(R.string.theme),
            options = listOf(
                stringResource(R.string.theme_system) to { viewModel.setTheme(ThemeMode.SYSTEM) },
                stringResource(R.string.theme_light) to { viewModel.setTheme(ThemeMode.LIGHT) },
                stringResource(R.string.theme_dark) to { viewModel.setTheme(ThemeMode.DARK) },
            ),
            onDismiss = { showThemeDialog = false },
        )
    }

    if (showLanguageDialog) {
        ChoiceDialog(
            title = stringResource(R.string.language),
            options = listOf(
                stringResource(R.string.language_system) to { viewModel.setLanguage(AppLanguage.SYSTEM) },
                stringResource(R.string.language_ar) to { viewModel.setLanguage(AppLanguage.AR) },
                stringResource(R.string.language_en) to { viewModel.setLanguage(AppLanguage.EN) },
            ),
            onDismiss = { showLanguageDialog = false },
        )
    }

    if (showAutoLockDialog) {
        ChoiceDialog(
            title = stringResource(R.string.auto_lock),
            options = listOf(
                stringResource(R.string.auto_lock_immediate) to { viewModel.setAutoLock(AutoLockDelay.IMMEDIATE) },
                stringResource(R.string.auto_lock_1m) to { viewModel.setAutoLock(AutoLockDelay.ONE_MINUTE) },
                stringResource(R.string.auto_lock_5m) to { viewModel.setAutoLock(AutoLockDelay.FIVE_MINUTES) },
                stringResource(R.string.auto_lock_15m) to { viewModel.setAutoLock(AutoLockDelay.FIFTEEN_MINUTES) },
            ),
            onDismiss = { showAutoLockDialog = false },
        )
    }

    if (confirmDeleteVault) {
        ConfirmDialog(
            title = stringResource(R.string.delete_vault),
            message = stringResource(R.string.delete_vault_confirm, vaultName),
            confirmLabel = stringResource(R.string.delete_forever),
            onConfirm = {
                confirmDeleteVault = false
                viewModel.deleteVault()
            },
            onDismiss = { confirmDeleteVault = false },
            danger = true,
        )
    }
}

@Composable
private fun SettingsRow(
    title: String,
    subtitle: String?,
    onClick: (() -> Unit)?,
    danger: Boolean = false,
) {
    val modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    Column(modifier = modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
        if (subtitle != null) {
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun ChoiceDialog(
    title: String,
    options: List<Pair<String, () -> Unit>>,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEach { (label, action) ->
                    TextButton(
                        onClick = {
                            action()
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(label)
                    }
                }
            }
        },
        confirmButton = {},
    )
}
