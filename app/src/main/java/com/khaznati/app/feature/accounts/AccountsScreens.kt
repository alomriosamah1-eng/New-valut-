package com.khaznati.app.feature.accounts

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.khaznati.app.R
import com.khaznati.app.core.designsystem.component.AccentGradientButton
import com.khaznati.app.core.designsystem.component.ConfirmDialog
import com.khaznati.app.core.designsystem.component.EmptyState
import com.khaznati.app.core.designsystem.component.GlassCard
import com.khaznati.app.core.designsystem.component.GlassFab
import com.khaznati.app.core.designsystem.component.GlassSearchField
import com.khaznati.app.core.designsystem.component.GlassTextField
import com.khaznati.app.core.designsystem.component.GlassTopBar
import com.khaznati.app.core.designsystem.component.ItemRow
import com.khaznati.app.core.util.Format
import com.khaznati.app.core.util.SensitiveClipboard
import com.khaznati.app.data.model.Account
import com.khaznati.app.data.repository.AccountsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class AccountsViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val accountsRepository: AccountsRepository,
) : ViewModel() {

    val vaultId: Long = savedStateHandle.get<Long>("vaultId") ?: -1L

    private val _search = MutableStateFlow("")
    val search: StateFlow<String> = _search.asStateFlow()

    val accounts: StateFlow<List<Account>> = _search
        .flatMapLatest { q -> accountsRepository.observe(vaultId, q) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setSearch(q: String) {
        _search.value = q
    }

    fun toggleFavorite(account: Account) {
        viewModelScope.launch { accountsRepository.toggleFavorite(vaultId, account.id, !account.favorite) }
    }

    fun softDelete(account: Account) {
        viewModelScope.launch { accountsRepository.softDelete(vaultId, account.id) }
    }
}

@Composable
fun AccountsScreen(
    vaultId: Long,
    onBack: () -> Unit,
    onEditAccount: (Long) -> Unit,
    viewModel: AccountsViewModel = hiltViewModel(),
) {
    val accounts by viewModel.accounts.collectAsState()
    val search by viewModel.search.collectAsState()
    var confirmDelete by remember { mutableStateOf<Account?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        GlassTopBar(title = stringResource(R.string.accounts), onBack = onBack)
        Spacer(Modifier.height(10.dp))
        GlassSearchField(
            query = search,
            onQueryChange = viewModel::setSearch,
            hint = stringResource(R.string.search),
        )
        Spacer(Modifier.height(10.dp))
        if (accounts.isEmpty()) {
            EmptyState(
                icon = Icons.Filled.Add,
                title = stringResource(R.string.empty_accounts),
                subtitle = stringResource(R.string.empty_accounts_hint),
            )
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 96.dp),
            ) {
                items(accounts, key = { it.id }) { account ->
                    ItemRow(
                        iconPainter = painterResource(R.drawable.ic_person),
                        title = account.label,
                        subtitle = account.username,
                        favorite = account.favorite,
                        onFavoriteToggle = { viewModel.toggleFavorite(account) },
                        trailing = {
                            IconButton(onClick = { confirmDelete = account }) {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error.copy(alpha = 0.8f),
                                )
                            }
                        },
                        onClick = { onEditAccount(account.id) },
                    )
                }
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        GlassFab(
            icon = Icons.Filled.Add,
            contentDescription = stringResource(R.string.new_account),
            onClick = { onEditAccount(-1L) },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(24.dp),
        )
    }

    confirmDelete?.let { account ->
        ConfirmDialog(
            title = stringResource(R.string.delete_confirm_title),
            message = stringResource(R.string.delete_confirm_message),
            confirmLabel = stringResource(R.string.delete),
            onConfirm = {
                viewModel.softDelete(account)
                confirmDelete = null
            },
            onDismiss = { confirmDelete = null },
            danger = true,
        )
    }
}

// ---------------- Editor ----------------

@HiltViewModel
class AccountEditViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val accountsRepository: AccountsRepository,
) : ViewModel() {

    val vaultId: Long = savedStateHandle.get<Long>("vaultId") ?: -1L
    val accountId: Long = savedStateHandle.get<Long>("accountId") ?: -1L

    private val _label = MutableStateFlow("")
    val label: StateFlow<String> = _label.asStateFlow()

    private val _username = MutableStateFlow("")
    val username: StateFlow<String> = _username.asStateFlow()

    private val _password = MutableStateFlow("")
    val password: StateFlow<String> = _password.asStateFlow()

    private val _url = MutableStateFlow("")
    val url: StateFlow<String> = _url.asStateFlow()

    private val _notes = MutableStateFlow("")
    val notes: StateFlow<String> = _notes.asStateFlow()

    private val _saved = MutableStateFlow(false)
    val saved: StateFlow<Boolean> = _saved.asStateFlow()

    init {
        viewModelScope.launch {
            if (accountId > 0) {
                accountsRepository.observe(vaultId).first().firstOrNull { it.id == accountId }?.let { a ->
                    _label.value = a.label
                    _username.value = a.username
                    _password.value = a.password
                    _url.value = a.url
                    _notes.value = a.notes
                }
            }
        }
    }

    fun update(field: Int, value: String) {
        when (field) {
            0 -> _label.value = value
            1 -> _username.value = value
            2 -> _password.value = value
            3 -> _url.value = value
            4 -> _notes.value = value
        }
    }

    fun save() {
        if (_label.value.isBlank()) return
        viewModelScope.launch {
            accountsRepository.save(
                vaultId,
                accountId.takeIf { it > 0 },
                _label.value,
                _username.value,
                _password.value,
                _url.value,
                _notes.value,
            )
            _saved.value = true
        }
    }
}

@Composable
fun AccountEditScreen(
    vaultId: Long,
    accountId: Long,
    onBack: () -> Unit,
    viewModel: AccountEditViewModel = hiltViewModel(),
) {
    val label by viewModel.label.collectAsState()
    val username by viewModel.username.collectAsState()
    val password by viewModel.password.collectAsState()
    val url by viewModel.url.collectAsState()
    val notes by viewModel.notes.collectAsState()
    val saved by viewModel.saved.collectAsState()
    val context = LocalContext.current
    var passwordVisible by remember { mutableStateOf(false) }

    LaunchedEffect(saved) {
        if (saved) onBack()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        GlassTopBar(
            title = stringResource(if (accountId > 0) R.string.edit else R.string.new_account),
            onBack = onBack,
        )
        Spacer(Modifier.height(12.dp))
        GlassTextField(
            value = label,
            onValueChange = { viewModel.update(0, it) },
            label = stringResource(R.string.account_label),
        )
        Spacer(Modifier.height(8.dp))
        GlassTextField(
            value = username,
            onValueChange = { viewModel.update(1, it) },
            label = stringResource(R.string.account_username),
            trailingIcon = {
                CopyButton(text = username)
            },
        )
        Spacer(Modifier.height(8.dp))
        GlassTextField(
            value = password,
            onValueChange = { viewModel.update(2, it) },
            label = stringResource(R.string.account_password),
            visualTransformation = if (passwordVisible) {
                VisualTransformation.None
            } else {
                PasswordVisualTransformation()
            },
            trailingIcon = {
                Row {
                    IconButton(onClick = { passwordVisible = !passwordVisible }) {
                        Icon(
                            painter = painterResource(
                                if (passwordVisible) R.drawable.ic_eye_off else R.drawable.ic_eye,
                            ),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    CopyButton(text = password, sensitive = true)
                }
            },
        )
        Spacer(Modifier.height(8.dp))
        GlassTextField(
            value = url,
            onValueChange = { viewModel.update(3, it) },
            label = stringResource(R.string.account_url),
        )
        Spacer(Modifier.height(8.dp))
        GlassTextField(
            value = notes,
            onValueChange = { viewModel.update(4, it) },
            label = stringResource(R.string.account_notes),
            singleLine = false,
            minLines = 3,
        )
        Spacer(Modifier.height(16.dp))
        AccentGradientButton(
            text = stringResource(R.string.save),
            enabled = label.isNotBlank(),
            onClick = viewModel::save,
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun CopyButton(text: String, sensitive: Boolean = false) {
    val context = LocalContext.current
    if (text.isEmpty()) return
    IconButton(onClick = {
        SensitiveClipboard.copy(context, "khaznati", text)
        Toast.makeText(
            context,
            if (sensitive) R.string.password_copied_warning else R.string.copied,
            Toast.LENGTH_SHORT,
        ).show()
    }) {
        Icon(
            painter = painterResource(R.drawable.ic_copy),
            contentDescription = stringResource(R.string.copied),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
