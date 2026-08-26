package com.khaznati.app.data.repository

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.khaznati.app.data.crypto.EncryptedFileStore
import com.khaznati.app.data.crypto.VaultKeyManager
import com.khaznati.app.data.local.db.AccountDao
import com.khaznati.app.data.local.db.AccountEntity
import com.khaznati.app.data.local.db.DebtDao
import com.khaznati.app.data.local.db.DebtDirection
import com.khaznati.app.data.local.db.DebtEntity
import com.khaznati.app.data.local.db.DocumentDao
import com.khaznati.app.data.local.db.DocumentEntity
import com.khaznati.app.data.local.db.ExpenseDao
import com.khaznati.app.data.local.db.ExpenseEntity
import com.khaznati.app.data.local.db.MediaDao
import com.khaznati.app.data.local.db.NoteDao
import com.khaznati.app.data.local.db.NoteEntity
import com.khaznati.app.data.model.Account
import com.khaznati.app.data.model.Debt
import com.khaznati.app.data.model.DocumentItem
import com.khaznati.app.data.model.Expense
import com.khaznati.app.data.model.Note
import com.khaznati.app.data.model.SearchHit
import com.khaznati.app.data.model.SearchHitType
import com.khaznati.app.data.model.encryptText
import com.khaznati.app.data.model.toDomain
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NotesRepository @Inject constructor(
    private val noteDao: NoteDao,
    private val keyManager: VaultKeyManager,
) {
    fun observe(vaultId: Long, query: String = ""): Flow<List<Note>> =
        noteDao.observe(vaultId, query).map { list ->
            val key = keyManager.requireKey(vaultId)
            list.map { it.toDomain(key) }
        }

    suspend fun findById(vaultId: Long, id: Long): Note? {
        val key = keyManager.requireKey(vaultId)
        return noteDao.findById(vaultId, id)?.toDomain(key)
    }

    suspend fun save(vaultId: Long, id: Long?, title: String, body: String): Long {
        val key = keyManager.requireKey(vaultId)
        val now = System.currentTimeMillis()
        val cipher = encryptText(key, body) ?: ByteArray(0)
        return if (id == null) {
            noteDao.insert(
                NoteEntity(
                    vaultId = vaultId,
                    title = title.trim().ifEmpty { "…" },
                    bodyCipher = cipher,
                    createdAt = now,
                    updatedAt = now,
                ),
            )
        } else {
            val existing = noteDao.findById(vaultId, id) ?: return -1
            noteDao.update(
                existing.copy(title = title.trim().ifEmpty { existing.title }, bodyCipher = cipher, updatedAt = now),
            )
            id
        }
    }

    suspend fun toggleFavorite(vaultId: Long, id: Long, favorite: Boolean) =
        noteDao.setFavorite(vaultId, id, favorite)

    suspend fun softDelete(vaultId: Long, id: Long) = noteDao.setDeleted(vaultId, id, System.currentTimeMillis())
    suspend fun restore(vaultId: Long, id: Long) = noteDao.setDeleted(vaultId, id, null)
    suspend fun deleteForever(vaultId: Long, id: Long) = noteDao.deleteById(vaultId, id)
    fun observeTrash(vaultId: Long): Flow<List<Note>> =
        noteDao.observeTrash(vaultId).map { list ->
            val key = keyManager.requireKey(vaultId)
            list.map { it.toDomain(key) }
        }

    fun observeCount(vaultId: Long): Flow<Int> = noteDao.observeCount(vaultId)
}

@Singleton
class DocumentsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val documentDao: DocumentDao,
    private val fileStore: EncryptedFileStore,
) {
    fun observe(vaultId: Long, query: String = ""): Flow<List<DocumentItem>> =
        documentDao.observe(vaultId, query).map { list -> list.map { it.toDomain() } }

    fun observeTrash(vaultId: Long): Flow<List<DocumentItem>> =
        documentDao.observeTrash(vaultId).map { list -> list.map { it.toDomain() } }

    fun observeCount(vaultId: Long): Flow<Int> = documentDao.observeCount(vaultId)

    suspend fun importDocument(vaultId: Long, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri) ?: "application/octet-stream"
        var name: String? = null
        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) name = c.getString(idx)
            }
        }
        val displayName = name?.takeIf { it.isNotBlank() } ?: "document_${System.currentTimeMillis()}"
        val payload = resolver.openInputStream(uri)?.use { input ->
            fileStore.encryptNew(vaultId, "docs", "kzt", input)
        } ?: return@withContext false
        documentDao.insert(
            DocumentEntity(
                vaultId = vaultId,
                displayName = displayName,
                mimeType = mime,
                sizeBytes = payload.sizeBytes,
                relativePath = payload.relativePath,
                sha256 = payload.sha256,
                importedAt = System.currentTimeMillis(),
            ),
        )
        true
    }

    /** Decrypts into cacheDir/open for ACTION_VIEW via FileProvider. Wiped on lock. */
    suspend fun openForView(vaultId: Long, id: Long): Uri? = withContext(Dispatchers.IO) {
        val doc = documentDao.findById(vaultId, id) ?: return@withContext null
        try {
            val file = fileStore.openDecrypted(vaultId, doc.relativePath)
            androidx.core.content.FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file,
            )
        } catch (_: Exception) {
            null
        }
    }

    suspend fun exportItem(vaultId: Long, id: Long, treeUri: Uri): ExportResult = withContext(Dispatchers.IO) {
        val doc = documentDao.findById(vaultId, id) ?: return@withContext ExportResult(false, null)
        try {
            val dir = DocumentFile.fromTreeUri(context, treeUri) ?: return@withContext ExportResult(false, null)
            val target = dir.findFile(doc.displayName) ?: dir.createFile(doc.mimeType, doc.displayName)
                ?: return@withContext ExportResult(false, null)
            val sha = context.contentResolver.openOutputStream(target.uri)?.use { out ->
                fileStore.decryptToHashing(vaultId, doc.relativePath, out)
            } ?: return@withContext ExportResult(false, null)
            ExportResult(true, sha.equals(doc.sha256, ignoreCase = true))
        } catch (_: Exception) {
            ExportResult(false, null)
        }
    }

    suspend fun toggleFavorite(vaultId: Long, id: Long, favorite: Boolean) =
        documentDao.setFavorite(vaultId, id, favorite)

    suspend fun softDelete(vaultId: Long, id: Long) =
        documentDao.setDeleted(vaultId, id, System.currentTimeMillis())

    suspend fun restore(vaultId: Long, id: Long) = documentDao.setDeleted(vaultId, id, null)

    suspend fun deleteForever(vaultId: Long, id: Long) {
        val doc = documentDao.findById(vaultId, id) ?: return
        fileStore.delete(vaultId, doc.relativePath)
        documentDao.deleteById(vaultId, id)
    }
}

@Singleton
class AccountsRepository @Inject constructor(
    private val accountDao: AccountDao,
    private val keyManager: VaultKeyManager,
) {
    fun observe(vaultId: Long, query: String = ""): Flow<List<Account>> =
        accountDao.observe(vaultId, query).map { list ->
            val key = keyManager.requireKey(vaultId)
            list.map { it.toDomain(key) }
        }

    fun observeTrash(vaultId: Long): Flow<List<Account>> =
        accountDao.observeTrash(vaultId).map { list ->
            val key = keyManager.requireKey(vaultId)
            list.map { it.toDomain(key) }
        }

    fun observeCount(vaultId: Long): Flow<Int> = accountDao.observeCount(vaultId)

    suspend fun save(
        vaultId: Long,
        id: Long?,
        label: String,
        username: String,
        password: String,
        url: String,
        notes: String,
    ): Long {
        val key = keyManager.requireKey(vaultId)
        val now = System.currentTimeMillis()
        return if (id == null) {
            accountDao.insert(
                AccountEntity(
                    vaultId = vaultId,
                    label = label.trim(),
                    usernameCipher = encryptText(key, username) ?: ByteArray(0),
                    passwordCipher = encryptText(key, password) ?: ByteArray(0),
                    urlCipher = encryptText(key, url),
                    notesCipher = encryptText(key, notes),
                    createdAt = now,
                    updatedAt = now,
                ),
            )
        } else {
            val existing = accountDao.findById(vaultId, id) ?: return -1
            accountDao.update(
                existing.copy(
                    label = label.trim().ifEmpty { existing.label },
                    usernameCipher = encryptText(key, username) ?: existing.usernameCipher,
                    passwordCipher = encryptText(key, password) ?: existing.passwordCipher,
                    urlCipher = encryptText(key, url),
                    notesCipher = encryptText(key, notes),
                    updatedAt = now,
                ),
            )
            id
        }
    }

    suspend fun toggleFavorite(vaultId: Long, id: Long, favorite: Boolean) =
        accountDao.setFavorite(vaultId, id, favorite)

    suspend fun softDelete(vaultId: Long, id: Long) =
        accountDao.setDeleted(vaultId, id, System.currentTimeMillis())

    suspend fun restore(vaultId: Long, id: Long) = accountDao.setDeleted(vaultId, id, null)
    suspend fun deleteForever(vaultId: Long, id: Long) = accountDao.deleteById(vaultId, id)
}

@Singleton
class FinanceRepository @Inject constructor(
    private val expenseDao: ExpenseDao,
    private val debtDao: DebtDao,
    private val keyManager: VaultKeyManager,
) {
    fun observeExpenses(vaultId: Long, incomeFilter: Int = -1, query: String = ""): Flow<List<Expense>> =
        expenseDao.observe(vaultId, incomeFilter, query).map { list ->
            val key = keyManager.requireKey(vaultId)
            list.map { it.toDomain(key) }
        }

    fun observeDebts(vaultId: Long, directionFilter: Int = -1, query: String = ""): Flow<List<Debt>> =
        debtDao.observe(vaultId, directionFilter, query).map { list ->
            val key = keyManager.requireKey(vaultId)
            list.map { it.toDomain(key) }
        }

    fun observeExpenseTrash(vaultId: Long): Flow<List<Expense>> =
        expenseDao.observeTrash(vaultId).map { list ->
            val key = keyManager.requireKey(vaultId)
            list.map { it.toDomain(key) }
        }

    fun observeDebtTrash(vaultId: Long): Flow<List<Debt>> =
        debtDao.observeTrash(vaultId).map { list ->
            val key = keyManager.requireKey(vaultId)
            list.map { it.toDomain(key) }
        }

    fun observeExpenseCount(vaultId: Long): Flow<Int> = expenseDao.observeCount(vaultId)
    fun observeDebtCount(vaultId: Long): Flow<Int> = debtDao.observeCount(vaultId)

    suspend fun saveExpense(
        vaultId: Long,
        id: Long?,
        title: String,
        amount: String,
        currency: String,
        category: String,
        isIncome: Boolean,
        note: String,
        dateMs: Long,
    ): Long {
        val key = keyManager.requireKey(vaultId)
        val now = System.currentTimeMillis()
        return if (id == null) {
            expenseDao.insert(
                ExpenseEntity(
                    vaultId = vaultId,
                    title = title.trim(),
                    amountText = amount,
                    currency = currency.trim().ifEmpty { "YER" },
                    category = category.trim(),
                    isIncome = isIncome,
                    noteCipher = encryptText(key, note),
                    expenseDateMs = dateMs,
                    createdAt = now,
                ),
            )
        } else {
            val existing = expenseDao.findById(vaultId, id) ?: return -1
            expenseDao.update(
                existing.copy(
                    title = title.trim().ifEmpty { existing.title },
                    amountText = amount,
                    currency = currency.trim().ifEmpty { existing.currency },
                    category = category.trim(),
                    isIncome = isIncome,
                    noteCipher = encryptText(key, note),
                    expenseDateMs = dateMs,
                ),
            )
            id
        }
    }

    suspend fun saveDebt(
        vaultId: Long,
        id: Long?,
        person: String,
        amount: String,
        currency: String,
        owedToMe: Boolean,
        dueDateMs: Long?,
        note: String,
    ): Long {
        val key = keyManager.requireKey(vaultId)
        val now = System.currentTimeMillis()
        return if (id == null) {
            debtDao.insert(
                DebtEntity(
                    vaultId = vaultId,
                    personName = person.trim(),
                    amountText = amount,
                    currency = currency.trim().ifEmpty { "YER" },
                    direction = if (owedToMe) DebtDirection.OWED_TO_ME else DebtDirection.I_OWE,
                    dueDateMs = dueDateMs,
                    noteCipher = encryptText(key, note),
                    createdAt = now,
                ),
            )
        } else {
            val existing = debtDao.findById(vaultId, id) ?: return -1
            debtDao.update(
                existing.copy(
                    personName = person.trim().ifEmpty { existing.personName },
                    amountText = amount,
                    currency = currency.trim().ifEmpty { existing.currency },
                    direction = if (owedToMe) DebtDirection.OWED_TO_ME else DebtDirection.I_OWE,
                    dueDateMs = dueDateMs,
                    noteCipher = encryptText(key, note),
                ),
            )
            id
        }
    }

    suspend fun setDebtSettled(vaultId: Long, id: Long, settled: Boolean) =
        debtDao.setSettled(vaultId, id, settled)

    suspend fun toggleExpenseFavorite(vaultId: Long, id: Long, favorite: Boolean) =
        expenseDao.setFavorite(vaultId, id, favorite)

    suspend fun toggleDebtFavorite(vaultId: Long, id: Long, favorite: Boolean) =
        debtDao.setFavorite(vaultId, id, favorite)

    suspend fun softDeleteExpense(vaultId: Long, id: Long) =
        expenseDao.setDeleted(vaultId, id, System.currentTimeMillis())

    suspend fun softDeleteDebt(vaultId: Long, id: Long) =
        debtDao.setDeleted(vaultId, id, System.currentTimeMillis())

    suspend fun restoreExpense(vaultId: Long, id: Long) = expenseDao.setDeleted(vaultId, id, null)
    suspend fun restoreDebt(vaultId: Long, id: Long) = debtDao.setDeleted(vaultId, id, null)
    suspend fun deleteExpenseForever(vaultId: Long, id: Long) = expenseDao.deleteById(vaultId, id)
    suspend fun deleteDebtForever(vaultId: Long, id: Long) = debtDao.deleteById(vaultId, id)
}

/** Cross-feature search over the unlocked vault. Encrypted fields are decrypted in memory. */
@Singleton
class SearchRepository @Inject constructor(
    private val mediaDao: MediaDao,
    private val noteDao: NoteDao,
    private val documentDao: DocumentDao,
    private val accountDao: AccountDao,
    private val expenseDao: ExpenseDao,
    private val debtDao: DebtDao,
    private val keyManager: VaultKeyManager,
) {
    suspend fun search(vaultId: Long, rawQuery: String, limitPerType: Int = 50): List<SearchHit> =
        withContext(Dispatchers.Default) {
            val query = rawQuery.trim()
            if (query.isEmpty()) return@withContext emptyList()
            val key = keyManager.requireKey(vaultId)
            val hits = mutableListOf<SearchHit>()

            mediaDao.observe(vaultId, -1, query, 0).first().take(limitPerType).forEach { m ->
                hits += SearchHit(SearchHitType.MEDIA, m.id, m.displayName, "", m.type)
            }
            noteDao.observe(vaultId, query).first().take(limitPerType).forEach { n ->
                val body = com.khaznati.app.data.model.decryptText(key, n.bodyCipher)
                if (n.title.contains(query, true) || body.contains(query, true)) {
                    hits += SearchHit(SearchHitType.NOTE, n.id, n.title, body.take(80))
                }
            }
            documentDao.observe(vaultId, query).first().take(limitPerType).forEach { d ->
                hits += SearchHit(SearchHitType.DOCUMENT, d.id, d.displayName, d.mimeType)
            }
            accountDao.observe(vaultId, "").first().take(500)
                .filter { a ->
                    val username = com.khaznati.app.data.model.decryptText(key, a.usernameCipher)
                    a.label.contains(query, true) || username.contains(query, true)
                }
                .take(limitPerType)
                .forEach { a ->
                    hits += SearchHit(
                        SearchHitType.ACCOUNT,
                        a.id,
                        a.label,
                        com.khaznati.app.data.model.decryptText(key, a.usernameCipher),
                    )
                }
            expenseDao.observe(vaultId, -1, query).first().take(limitPerType)
                .forEach { e -> hits += SearchHit(SearchHitType.EXPENSE, e.id, e.title, e.category) }
            debtDao.observe(vaultId, -1, query).first().take(limitPerType)
                .forEach { d -> hits += SearchHit(SearchHitType.DEBT, d.id, d.personName, "") }

            hits
        }
}

/** Money helper: exact decimal totals (never float). */
object Money {
    fun sum(values: Iterable<BigDecimal>): BigDecimal =
        values.fold(BigDecimal.ZERO) { acc, v -> acc.add(v) }
}
