package com.khaznati.app.feature.trash

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.khaznati.app.R
import com.khaznati.app.core.designsystem.component.ConfirmDialog
import com.khaznati.app.core.designsystem.component.EmptyState
import com.khaznati.app.core.designsystem.component.GlassTopBar
import com.khaznati.app.core.designsystem.component.ItemRow
import com.khaznati.app.core.designsystem.component.SectionHeader
import com.khaznati.app.data.model.Account
import com.khaznati.app.data.model.Debt
import com.khaznati.app.data.model.DocumentItem
import com.khaznati.app.data.model.Expense
import com.khaznati.app.data.model.MediaItem
import com.khaznati.app.data.model.Note
import com.khaznati.app.data.repository.AccountsRepository
import com.khaznati.app.data.repository.DocumentsRepository
import com.khaznati.app.data.repository.FinanceRepository
import com.khaznati.app.data.repository.MediaRepository
import com.khaznati.app.data.repository.NotesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import javax.inject.Inject

data class TrashState(
    val media: List<MediaItem> = emptyList(),
    val notes: List<Note> = emptyList(),
    val documents: List<DocumentItem> = emptyList(),
    val accounts: List<Account> = emptyList(),
    val expenses: List<Expense> = emptyList(),
    val debts: List<Debt> = emptyList(),
) {
    val isEmpty: Boolean
        get() = media.isEmpty() && notes.isEmpty() && documents.isEmpty() &&
            accounts.isEmpty() && expenses.isEmpty() && debts.isEmpty()
}

@HiltViewModel
class TrashViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val mediaRepository: MediaRepository,
    private val notesRepository: NotesRepository,
    private val documentsRepository: DocumentsRepository,
    private val accountsRepository: AccountsRepository,
    private val financeRepository: FinanceRepository,
) : ViewModel() {

    val vaultId: Long = savedStateHandle.get<Long>("vaultId") ?: -1L

    val state: StateFlow<TrashState> = combine(
        mediaRepository.observeTrash(vaultId),
        notesRepository.observeTrash(vaultId),
        documentsRepository.observeTrash(vaultId),
        accountsRepository.observeTrash(vaultId),
        combine(
            financeRepository.observeExpenseTrash(vaultId),
            financeRepository.observeDebtTrash(vaultId),
        ) { e, d -> e to d },
    ) { media, notes, docs, accounts, finance ->
        TrashState(
            media = media,
            notes = notes,
            documents = docs,
            accounts = accounts,
            expenses = finance.first,
            debts = finance.second,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TrashState())

    fun restoreMedia(item: MediaItem) = viewModelScope.launch { mediaRepository.restore(vaultId, item.id) }
    fun deleteMediaForever(item: MediaItem) =
        viewModelScope.launch { mediaRepository.deleteForever(vaultId, item.id) }

    fun restoreNote(item: Note) = viewModelScope.launch { notesRepository.restore(vaultId, item.id) }
    fun deleteNoteForever(item: Note) =
        viewModelScope.launch { notesRepository.deleteForever(vaultId, item.id) }

    fun restoreDocument(item: DocumentItem) =
        viewModelScope.launch { documentsRepository.restore(vaultId, item.id) }

    fun deleteDocumentForever(item: DocumentItem) =
        viewModelScope.launch { documentsRepository.deleteForever(vaultId, item.id) }

    fun restoreAccount(item: Account) = viewModelScope.launch { accountsRepository.restore(vaultId, item.id) }
    fun deleteAccountForever(item: Account) =
        viewModelScope.launch { accountsRepository.deleteForever(vaultId, item.id) }

    fun restoreExpense(item: Expense) = viewModelScope.launch { financeRepository.restoreExpense(vaultId, item.id) }
    fun deleteExpenseForever(item: Expense) =
        viewModelScope.launch { financeRepository.deleteExpenseForever(vaultId, item.id) }

    fun restoreDebt(item: Debt) = viewModelScope.launch { financeRepository.restoreDebt(vaultId, item.id) }
    fun deleteDebtForever(item: Debt) = viewModelScope.launch { financeRepository.deleteDebtForever(vaultId, item.id) }

    /** Empties every trash section (media blobs included). */
    fun emptyTrash() {
        viewModelScope.launch {
            state.value.media.forEach { mediaRepository.deleteForever(vaultId, it.id) }
            state.value.notes.forEach { notesRepository.deleteForever(vaultId, it.id) }
            state.value.documents.forEach { documentsRepository.deleteForever(vaultId, it.id) }
            state.value.accounts.forEach { accountsRepository.deleteForever(vaultId, it.id) }
            state.value.expenses.forEach { financeRepository.deleteExpenseForever(vaultId, it.id) }
            state.value.debts.forEach { financeRepository.deleteDebtForever(vaultId, it.id) }
        }
    }

    companion object {
        const val RETENTION_DAYS = 30L
    }
}

@Composable
fun TrashScreen(
    vaultId: Long,
    onBack: () -> Unit,
    viewModel: TrashViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    var confirmEmpty by remember { mutableStateOf(false) }
    var pendingForever by remember { mutableStateOf<(() -> Unit)?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        GlassTopBar(
            title = stringResource(R.string.trash),
            onBack = onBack,
            actions = {
                if (!state.isEmpty) {
                    IconButton(onClick = { confirmEmpty = true }) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = stringResource(R.string.empty_trash_now),
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
        )
        Spacer(Modifier.height(10.dp))
        if (state.isEmpty) {
            EmptyState(
                icon = Icons.Filled.Delete,
                title = stringResource(R.string.empty_trash),
                subtitle = stringResource(R.string.empty_trash_hint),
            )
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 32.dp),
            ) {
                if (state.media.isNotEmpty()) {
                    item { SectionHeader(stringResource(R.string.media)) }
                    state.media.forEach { item ->
                        item {
                            TrashRow(
                                iconRes = R.drawable.ic_photo,
                                title = item.displayName,
                                deletedAt = item.deletedAt,
                                onRestore = { viewModel.restoreMedia(item) },
                                onDeleteForever = { pendingForever = { viewModel.deleteMediaForever(item) } },
                            )
                        }
                    }
                }
                if (state.notes.isNotEmpty()) {
                    item { SectionHeader(stringResource(R.string.notes)) }
                    state.notes.forEach { note ->
                        item {
                            TrashRow(
                                iconRes = R.drawable.ic_note,
                                title = note.title,
                                deletedAt = note.deletedAt,
                                onRestore = { viewModel.restoreNote(note) },
                                onDeleteForever = { pendingForever = { viewModel.deleteNoteForever(note) } },
                            )
                        }
                    }
                }
                if (state.documents.isNotEmpty()) {
                    item { SectionHeader(stringResource(R.string.documents)) }
                    state.documents.forEach { doc ->
                        item {
                            TrashRow(
                                iconRes = R.drawable.ic_folder,
                                title = doc.displayName,
                                deletedAt = doc.deletedAt,
                                onRestore = { viewModel.restoreDocument(doc) },
                                onDeleteForever = { pendingForever = { viewModel.deleteDocumentForever(doc) } },
                            )
                        }
                    }
                }
                if (state.accounts.isNotEmpty()) {
                    item { SectionHeader(stringResource(R.string.accounts)) }
                    state.accounts.forEach { account ->
                        item {
                            TrashRow(
                                iconRes = R.drawable.ic_key,
                                title = account.label,
                                deletedAt = account.deletedAt,
                                onRestore = { viewModel.restoreAccount(account) },
                                onDeleteForever = { pendingForever = { viewModel.deleteAccountForever(account) } },
                            )
                        }
                    }
                }
                if (state.expenses.isNotEmpty()) {
                    item { SectionHeader(stringResource(R.string.expenses)) }
                    state.expenses.forEach { expense ->
                        item {
                            TrashRow(
                                iconRes = R.drawable.ic_wallet,
                                title = expense.title,
                                deletedAt = expense.deletedAt,
                                onRestore = { viewModel.restoreExpense(expense) },
                                onDeleteForever = { pendingForever = { viewModel.deleteExpenseForever(expense) } },
                            )
                        }
                    }
                }
                if (state.debts.isNotEmpty()) {
                    item { SectionHeader(stringResource(R.string.debts)) }
                    state.debts.forEach { debt ->
                        item {
                            TrashRow(
                                iconRes = R.drawable.ic_debt,
                                title = debt.personName,
                                deletedAt = debt.deletedAt,
                                onRestore = { viewModel.restoreDebt(debt) },
                                onDeleteForever = { pendingForever = { viewModel.deleteDebtForever(debt) } },
                            )
                        }
                    }
                }
            }
        }
    }

    if (confirmEmpty) {
        ConfirmDialog(
            title = stringResource(R.string.empty_trash_now),
            message = stringResource(R.string.empty_trash_confirm),
            confirmLabel = stringResource(R.string.delete_forever),
            onConfirm = {
                viewModel.emptyTrash()
                confirmEmpty = false
            },
            onDismiss = { confirmEmpty = false },
            danger = true,
        )
    }

    pendingForever?.let { action ->
        ConfirmDialog(
            title = stringResource(R.string.delete_forever),
            message = stringResource(R.string.delete_forever_confirm),
            confirmLabel = stringResource(R.string.delete_forever),
            onConfirm = {
                action()
                pendingForever = null
            },
            onDismiss = { pendingForever = null },
            danger = true,
        )
    }
}

@Composable
private fun TrashRow(
    iconRes: Int,
    title: String,
    deletedAt: Long?,
    onRestore: () -> Unit,
    onDeleteForever: () -> Unit,
) {
    val days = deletedAt?.let {
        TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis() - it).toInt().coerceAtLeast(0)
    }
    ItemRow(
        iconPainter = painterResource(iconRes),
        title = title,
        subtitle = days?.let { pluralStringResource(R.plurals.deleted_days_ago, it, it) },
        trailing = {
            Row {
                IconButton(onClick = onRestore) {
                    Icon(
                        painter = painterResource(R.drawable.ic_restore),
                        contentDescription = stringResource(R.string.restore),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
                IconButton(onClick = onDeleteForever) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = stringResource(R.string.delete_forever),
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
    )
}
