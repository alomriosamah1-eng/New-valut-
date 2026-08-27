package com.khaznati.app.feature.finance

import android.widget.Toast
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.khaznati.app.R
import com.khaznati.app.core.designsystem.component.ConfirmDialog
import com.khaznati.app.core.designsystem.component.EmptyState
import com.khaznati.app.core.designsystem.component.FilterChipRow
import com.khaznati.app.core.designsystem.component.GlassCard
import com.khaznati.app.core.designsystem.component.GlassFab
import com.khaznati.app.core.designsystem.component.GlassTextField
import com.khaznati.app.core.designsystem.component.GlassTopBar
import com.khaznati.app.core.designsystem.component.ItemRow
import com.khaznati.app.core.designsystem.component.SectionHeader
import com.khaznati.app.core.designsystem.component.StatusPill
import com.khaznati.app.core.util.Format
import com.khaznati.app.data.model.Debt
import com.khaznati.app.data.model.Expense
import com.khaznati.app.data.model.Money
import com.khaznati.app.data.repository.FinanceRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.math.BigDecimal
import javax.inject.Inject

@HiltViewModel
class FinanceViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val financeRepository: FinanceRepository,
) : ViewModel() {

    val vaultId: Long = savedStateHandle.get<Long>("vaultId") ?: -1L

    private val _tab = MutableStateFlow(0) // 0 = expenses, 1 = debts
    val tab: StateFlow<Int> = _tab.asStateFlow()

    private val _expenseFilter = MutableStateFlow(-1) // -1 all, 0 expense, 1 income
    val expenseFilter: StateFlow<Int> = _expenseFilter

    private val _messageRes = MutableStateFlow<Int?>(null)
    val messageRes: StateFlow<Int?> = _messageRes.asStateFlow()

    val expenses: StateFlow<List<Expense>> = _expenseFilter
        .flatMapLatest { f -> financeRepository.observeExpenses(vaultId, f) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val debts: StateFlow<List<Debt>> = financeRepository.observeDebts(vaultId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setTab(tab: Int) { _tab.value = tab }
    fun setExpenseFilter(filter: Int) { _expenseFilter.value = filter }

    fun saveExpense(
        id: Long?,
        title: String,
        amount: String,
        currency: String,
        category: String,
        isIncome: Boolean,
        note: String,
    ): Boolean {
        val amountValue = amount.toBigDecimalOrNull()
        if (amountValue == null || amountValue <= BigDecimal.ZERO) {
            _messageRes.value = R.string.invalid_amount
            return false
        }
        if (title.isBlank()) {
            _messageRes.value = R.string.required_title
            return false
        }
        viewModelScope.launch {
            runCatching {
                financeRepository.saveExpense(
                    vaultId, id, title, amountValue.toPlainString(), currency,
                    category.ifBlank { "—" }, isIncome, note, System.currentTimeMillis(),
                )
            }.onFailure { _messageRes.value = R.string.error_generic }
        }
        return true
    }

    fun saveDebt(
        id: Long?,
        person: String,
        amount: String,
        currency: String,
        owedToMe: Boolean,
        note: String,
    ): Boolean {
        val amountValue = amount.toBigDecimalOrNull()
        if (amountValue == null || amountValue <= BigDecimal.ZERO) {
            _messageRes.value = R.string.invalid_amount
            return false
        }
        if (person.isBlank()) {
            _messageRes.value = R.string.required_title
            return false
        }
        viewModelScope.launch {
            runCatching {
                financeRepository.saveDebt(
                    vaultId, id, person, amountValue.toPlainString(), currency,
                    owedToMe, null, note,
                )
            }.onFailure { _messageRes.value = R.string.error_generic }
        }
        return true
    }

    fun consumeMessage() {
        _messageRes.value = null
    }

    fun toggleDebtSettled(debt: Debt) {
        viewModelScope.launch { financeRepository.setDebtSettled(vaultId, debt.id, !debt.settled) }
    }

    fun toggleExpenseFavorite(expense: Expense) {
        viewModelScope.launch {
            financeRepository.toggleExpenseFavorite(vaultId, expense.id, !expense.favorite)
        }
    }

    fun toggleDebtFavorite(debt: Debt) {
        viewModelScope.launch {
            financeRepository.toggleDebtFavorite(vaultId, debt.id, !debt.favorite)
        }
    }

    fun softDeleteExpense(expense: Expense) {
        viewModelScope.launch { financeRepository.softDeleteExpense(vaultId, expense.id) }
    }

    fun softDeleteDebt(debt: Debt) {
        viewModelScope.launch { financeRepository.softDeleteDebt(vaultId, debt.id) }
    }
}

private fun formatMoney(value: BigDecimal, currency: String): String =
    "${value.stripTrailingZeros().toPlainString()} $currency"

@Composable
fun FinanceScreen(
    vaultId: Long,
    onBack: () -> Unit,
    viewModel: FinanceViewModel = hiltViewModel(),
) {
    val tab by viewModel.tab.collectAsState()
    val expenses by viewModel.expenses.collectAsState()
    val debts by viewModel.debts.collectAsState()
    val expenseFilter by viewModel.expenseFilter.collectAsState()
    val messageRes by viewModel.messageRes.collectAsState()
    val context = LocalContext.current

    LaunchedEffect(messageRes) {
        messageRes?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            viewModel.consumeMessage()
        }
    }

    var editingExpense by remember { mutableStateOf<Expense?>(null) }
    var editingDebt by remember { mutableStateOf<Debt?>(null) }
    var adding by remember { mutableStateOf(false) }
    var confirmDeleteExpense by remember { mutableStateOf<Expense?>(null) }
    var confirmDeleteDebt by remember { mutableStateOf<Debt?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        GlassTopBar(title = stringResource(R.string.finance), onBack = onBack)
        Spacer(Modifier.height(10.dp))
        FilterChipRow(
            options = listOf(
                "0" to stringResource(R.string.expenses),
                "1" to stringResource(R.string.debts),
            ),
            selectedId = tab.toString(),
            onSelect = { viewModel.setTab(it.toInt()) },
        )
        Spacer(Modifier.height(10.dp))

        if (tab == 0) {
            val income = Money.sum(expenses.filter { it.isIncome }.map { it.amount })
            val outcome = Money.sum(expenses.filterNot { it.isIncome }.map { it.amount })
            val currency = expenses.firstOrNull()?.currency ?: ""
            SummaryCard(
                income = formatMoney(income, currency),
                expenses = formatMoney(outcome, currency),
                balance = formatMoney(income.subtract(outcome), currency),
            )
            Spacer(Modifier.height(8.dp))
            FilterChipRow(
                options = listOf(
                    "-1" to stringResource(R.string.all),
                    "0" to stringResource(R.string.expense),
                    "1" to stringResource(R.string.income),
                ),
                selectedId = expenseFilter.toString(),
                onSelect = { viewModel.setExpenseFilter(it.toInt()) },
            )
            Spacer(Modifier.height(8.dp))
            if (expenses.isEmpty()) {
                EmptyState(
                    icon = Icons.Filled.Add,
                    title = stringResource(R.string.empty_finance),
                    subtitle = stringResource(R.string.empty_finance_hint),
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 96.dp),
                ) {
                    items(expenses, key = { it.id }) { expense ->
                        ItemRow(
                            iconPainter = painterResource(R.drawable.ic_cart),
                            title = expense.title,
                            subtitle = listOf(
                                Format.date(expense.expenseDateMs),
                                expense.category,
                                formatMoney(expense.amount, expense.currency),
                            ).joinToString(" • "),
                            favorite = expense.favorite,
                            onFavoriteToggle = { viewModel.toggleExpenseFavorite(expense) },
                            trailing = {
                                Text(
                                    text = (if (expense.isIncome) "+" else "-") +
                                        formatMoney(expense.amount, expense.currency),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (expense.isIncome) {
                                        MaterialTheme.colorScheme.tertiary
                                    } else {
                                        MaterialTheme.colorScheme.error
                                    },
                                )
                                IconButton(onClick = { confirmDeleteExpense = expense }) {
                                    Icon(
                                        Icons.Filled.Delete,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error.copy(alpha = 0.8f),
                                    )
                                }
                            },
                            onClick = { editingExpense = expense },
                        )
                    }
                }
            }
        } else {
            val owedToMe = Money.sum(debts.filter { it.owedToMe && !it.settled }.map { it.amount })
            val iOwe = Money.sum(debts.filterNot { it.owedToMe || it.settled }.map { it.amount })
            val currency = debts.firstOrNull()?.currency ?: ""
            SummaryCard(
                income = formatMoney(owedToMe, currency),
                expenses = formatMoney(iOwe, currency),
                balance = formatMoney(owedToMe.subtract(iOwe), currency),
                incomeLabel = stringResource(R.string.debt_direction_owed_to_me),
                expensesLabel = stringResource(R.string.debt_direction_i_owe),
            )
            Spacer(Modifier.height(8.dp))
            if (debts.isEmpty()) {
                EmptyState(
                    icon = Icons.Filled.Add,
                    title = stringResource(R.string.empty_finance),
                    subtitle = stringResource(R.string.empty_finance_hint),
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 96.dp),
                ) {
                    items(debts, key = { it.id }) { debt ->
                        ItemRow(
                            iconPainter = painterResource(R.drawable.ic_debt),
                            title = debt.personName,
                            subtitle = listOfNotNull(
                                formatMoney(debt.amount, debt.currency),
                                debt.dueDateMs?.let { Format.date(it) },
                            ).joinToString(" • "),
                            favorite = debt.favorite,
                            onFavoriteToggle = { viewModel.toggleDebtFavorite(debt) },
                            trailing = {
                                Column(horizontalAlignment = Alignment.End) {
                                    StatusPill(
                                        text = stringResource(
                                            if (debt.settled) R.string.settled else R.string.not_settled,
                                        ),
                                        positive = debt.settled,
                                    )
                                    Row {
                                        IconButton(onClick = { viewModel.toggleDebtSettled(debt) }) {
                                            Icon(
                                                painter = painterResource(R.drawable.ic_check),
                                                contentDescription = stringResource(R.string.mark_settled),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        IconButton(onClick = { confirmDeleteDebt = debt }) {
                                            Icon(
                                                Icons.Filled.Delete,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.error.copy(alpha = 0.8f),
                                            )
                                        }
                                    }
                                }
                            },
                            onClick = { editingDebt = debt },
                        )
                    }
                }
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        GlassFab(
            icon = Icons.Filled.Add,
            contentDescription = null,
            onClick = { adding = true },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(24.dp),
        )
    }

    if ((adding && tab == 0) || editingExpense != null) {
        ExpenseDialog(
            initial = editingExpense,
            onDismiss = {
                adding = false
                editingExpense = null
            },
            onSave = { title, amount, currency, category, isIncome, note ->
                if (viewModel.saveExpense(editingExpense?.id, title, amount, currency, category, isIncome, note)) {
                    adding = false
                    editingExpense = null
                }
            },
        )
    }

    if ((adding && tab == 1) || editingDebt != null) {
        DebtDialog(
            initial = editingDebt,
            onDismiss = {
                adding = false
                editingDebt = null
            },
            onSave = { person, amount, currency, owedToMe, note ->
                if (viewModel.saveDebt(editingDebt?.id, person, amount, currency, owedToMe, note)) {
                    adding = false
                    editingDebt = null
                }
            },
        )
    }

    confirmDeleteExpense?.let { expense ->
        ConfirmDialog(
            title = stringResource(R.string.delete_confirm_title),
            message = stringResource(R.string.delete_confirm_message),
            confirmLabel = stringResource(R.string.delete),
            onConfirm = {
                viewModel.softDeleteExpense(expense)
                confirmDeleteExpense = null
            },
            onDismiss = { confirmDeleteExpense = null },
            danger = true,
        )
    }

    confirmDeleteDebt?.let { debt ->
        ConfirmDialog(
            title = stringResource(R.string.delete_confirm_title),
            message = stringResource(R.string.delete_confirm_message),
            confirmLabel = stringResource(R.string.delete),
            onConfirm = {
                viewModel.softDeleteDebt(debt)
                confirmDeleteDebt = null
            },
            onDismiss = { confirmDeleteDebt = null },
            danger = true,
        )
    }
}

@Composable
private fun SummaryCard(
    income: String,
    expenses: String,
    balance: String,
    incomeLabel: String? = null,
    expensesLabel: String? = null,
) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    incomeLabel ?: stringResource(R.string.total_income),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(income, style = MaterialTheme.typography.titleMedium)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    expensesLabel ?: stringResource(R.string.total_expenses),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(expenses, style = MaterialTheme.typography.titleMedium)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.balance),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    balance,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun ExpenseDialog(
    initial: Expense?,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, Boolean, String) -> Unit,
) {
    var title by remember { mutableStateOf(initial?.title ?: "") }
    var amount by remember { mutableStateOf(initial?.amount?.toPlainString() ?: "") }
    var currency by remember { mutableStateOf(initial?.currency ?: "YER") }
    var category by remember { mutableStateOf(initial?.category ?: "") }
    var isIncome by remember { mutableStateOf(initial?.isIncome ?: false) }
    var note by remember { mutableStateOf(initial?.note ?: "") }

    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Text(
                stringResource(if (initial == null) R.string.new_expense else R.string.edit),
                style = MaterialTheme.typography.titleLarge,
            )
            Spacer(Modifier.height(12.dp))
            GlassTextField(value = title, onValueChange = { title = it }, label = stringResource(R.string.expense_title))
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassTextField(
                    value = amount,
                    onValueChange = { amount = it.filter { c -> c.isDigit() || c == '.' } },
                    label = stringResource(R.string.amount),
                    keyboardType = KeyboardType.Decimal,
                    modifier = Modifier.weight(2f),
                )
                GlassTextField(
                    value = currency,
                    onValueChange = { currency = it },
                    label = stringResource(R.string.currency),
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(8.dp))
            GlassTextField(value = category, onValueChange = { category = it }, label = stringResource(R.string.category))
            Spacer(Modifier.height(8.dp))
            GlassTextField(value = note, onValueChange = { note = it }, label = stringResource(R.string.account_notes), singleLine = false, minLines = 2)
            Spacer(Modifier.height(8.dp))
            FilterChipRow(
                options = listOf(
                    "0" to stringResource(R.string.expense),
                    "1" to stringResource(R.string.income),
                ),
                selectedId = if (isIncome) "1" else "0",
                onSelect = { isIncome = it == "1" },
            )
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                com.khaznati.app.core.designsystem.component.GlassSecondaryButton(
                    text = stringResource(R.string.cancel),
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
                com.khaznati.app.core.designsystem.component.GlassButton(
                    text = stringResource(R.string.save),
                    onClick = { onSave(title, amount, currency, category, isIncome, note) },
                    enabled = title.isNotBlank() && amount.toBigDecimalOrNull() != null,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun DebtDialog(
    initial: Debt?,
    onDismiss: () -> Unit,
    onSave: (String, String, String, Boolean, String) -> Unit,
) {
    var person by remember { mutableStateOf(initial?.personName ?: "") }
    var amount by remember { mutableStateOf(initial?.amount?.toPlainString() ?: "") }
    var currency by remember { mutableStateOf(initial?.currency ?: "YER") }
    var owedToMe by remember { mutableStateOf(initial?.owedToMe ?: true) }
    var note by remember { mutableStateOf(initial?.note ?: "") }

    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Text(
                stringResource(if (initial == null) R.string.new_debt else R.string.edit),
                style = MaterialTheme.typography.titleLarge,
            )
            Spacer(Modifier.height(12.dp))
            GlassTextField(value = person, onValueChange = { person = it }, label = stringResource(R.string.debt_person))
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassTextField(
                    value = amount,
                    onValueChange = { amount = it.filter { c -> c.isDigit() || c == '.' } },
                    label = stringResource(R.string.amount),
                    keyboardType = KeyboardType.Decimal,
                    modifier = Modifier.weight(2f),
                )
                GlassTextField(
                    value = currency,
                    onValueChange = { currency = it },
                    label = stringResource(R.string.currency),
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(8.dp))
            FilterChipRow(
                options = listOf(
                    "1" to stringResource(R.string.debt_direction_owed_to_me),
                    "0" to stringResource(R.string.debt_direction_i_owe),
                ),
                selectedId = if (owedToMe) "1" else "0",
                onSelect = { owedToMe = it == "1" },
            )
            Spacer(Modifier.height(8.dp))
            GlassTextField(value = note, onValueChange = { note = it }, label = stringResource(R.string.account_notes), singleLine = false, minLines = 2)
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                com.khaznati.app.core.designsystem.component.GlassSecondaryButton(
                    text = stringResource(R.string.cancel),
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
                com.khaznati.app.core.designsystem.component.GlassButton(
                    text = stringResource(R.string.save),
                    onClick = { onSave(person, amount, currency, owedToMe, note) },
                    enabled = person.isNotBlank() && amount.toBigDecimalOrNull() != null,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
