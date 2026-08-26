package com.khaznati.app.data.model

import com.khaznati.app.data.local.db.AccountEntity
import com.khaznati.app.data.local.db.DebtDirection
import com.khaznati.app.data.local.db.DebtEntity
import com.khaznati.app.data.local.db.DocumentEntity
import com.khaznati.app.data.local.db.ExpenseEntity
import com.khaznati.app.data.local.db.MediaItemEntity
import com.khaznati.app.data.local.db.MediaType
import com.khaznati.app.data.local.db.NoteEntity
import com.khaznati.app.data.local.db.VaultEntity
import com.khaznati.core.security.AesGcmCrypto
import java.math.BigDecimal
import java.nio.charset.StandardCharsets

/** Domain models. Content fields arrive already decrypted by the repositories. */

data class Vault(
    val id: Long,
    val name: String,
    val createdAt: Long,
    val hasRecovery: Boolean,
    val hasBiometric: Boolean,
    val failCount: Int,
    val lockUntilEpochMillis: Long,
)

data class MediaItem(
    val id: Long,
    val vaultId: Long,
    val type: Int,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val relativePath: String,
    val thumbRelativePath: String?,
    val widthPx: Int?,
    val heightPx: Int?,
    val durationMs: Long?,
    val favorite: Boolean,
    val deletedAt: Long?,
    val importedAt: Long,
    val originalDateMs: Long?,
)

data class Note(
    val id: Long,
    val title: String,
    val body: String,
    val favorite: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long?,
)

data class DocumentItem(
    val id: Long,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val relativePath: String,
    val favorite: Boolean,
    val deletedAt: Long?,
    val importedAt: Long,
)

data class Account(
    val id: Long,
    val label: String,
    val username: String,
    val password: String,
    val url: String,
    val notes: String,
    val favorite: Boolean,
    val deletedAt: Long?,
    val updatedAt: Long,
)

data class Expense(
    val id: Long,
    val title: String,
    val amount: BigDecimal,
    val currency: String,
    val category: String,
    val isIncome: Boolean,
    val note: String,
    val expenseDateMs: Long,
    val favorite: Boolean,
    val deletedAt: Long?,
)

data class Debt(
    val id: Long,
    val personName: String,
    val amount: BigDecimal,
    val currency: String,
    val owedToMe: Boolean,
    val dueDateMs: Long?,
    val note: String,
    val settled: Boolean,
    val favorite: Boolean,
    val deletedAt: Long?,
    val createdAt: Long,
)

enum class SearchHitType { MEDIA, NOTE, DOCUMENT, ACCOUNT, EXPENSE, DEBT }

data class SearchHit(
    val type: SearchHitType,
    val id: Long,
    val title: String,
    val subtitle: String,
    val mediaKind: Int = -1,
)

// ----- ciphers for at-rest field encryption -----

fun encryptText(key: ByteArray, text: String?): ByteArray? =
    text?.takeIf { it.isNotEmpty() }?.let { AesGcmCrypto.seal(it.toByteArray(StandardCharsets.UTF_8), key) }

fun decryptText(key: ByteArray, cipher: ByteArray?): String =
    cipher?.let { String(AesGcmCrypto.open(it, key), StandardCharsets.UTF_8) } ?: ""

// ----- mappers -----

fun VaultEntity.toDomain() = Vault(
    id = id,
    name = name,
    createdAt = createdAt,
    hasRecovery = recoveryWrappedKey != null,
    hasBiometric = bioWrappedKey != null,
    failCount = failCount,
    lockUntilEpochMillis = lockUntilEpochMillis,
)

fun MediaItemEntity.toDomain() = MediaItem(
    id = id,
    vaultId = vaultId,
    type = type,
    displayName = displayName,
    mimeType = mimeType,
    sizeBytes = sizeBytes,
    relativePath = relativePath,
    thumbRelativePath = thumbRelativePath,
    widthPx = widthPx,
    heightPx = heightPx,
    durationMs = durationMs,
    favorite = favorite,
    deletedAt = deletedAt,
    importedAt = importedAt,
    originalDateMs = originalDateMs,
)

fun NoteEntity.toDomain(key: ByteArray) = Note(
    id = id,
    title = title,
    body = decryptText(key, bodyCipher),
    favorite = favorite,
    createdAt = createdAt,
    updatedAt = updatedAt,
    deletedAt = deletedAt,
)

fun DocumentEntity.toDomain() = DocumentItem(
    id = id,
    displayName = displayName,
    mimeType = mimeType,
    sizeBytes = sizeBytes,
    relativePath = relativePath,
    favorite = favorite,
    deletedAt = deletedAt,
    importedAt = importedAt,
)

fun AccountEntity.toDomain(key: ByteArray) = Account(
    id = id,
    label = label,
    username = decryptText(key, usernameCipher),
    password = decryptText(key, passwordCipher),
    url = decryptText(key, urlCipher),
    notes = decryptText(key, notesCipher),
    favorite = favorite,
    deletedAt = deletedAt,
    updatedAt = updatedAt,
)

fun ExpenseEntity.toDomain(key: ByteArray) = Expense(
    id = id,
    title = title,
    amount = amountText.toBigDecimalOrNull() ?: BigDecimal.ZERO,
    currency = currency,
    category = category,
    isIncome = isIncome,
    note = decryptText(key, noteCipher),
    expenseDateMs = expenseDateMs,
    favorite = favorite,
    deletedAt = deletedAt,
)

fun DebtEntity.toDomain(key: ByteArray) = Debt(
    id = id,
    personName = personName,
    amount = amountText.toBigDecimalOrNull() ?: BigDecimal.ZERO,
    currency = currency,
    owedToMe = direction == DebtDirection.OWED_TO_ME,
    dueDateMs = dueDateMs,
    note = decryptText(key, noteCipher),
    settled = settled,
    favorite = favorite,
    deletedAt = deletedAt,
    createdAt = createdAt,
)

/** Money helper: exact decimal totals (never float). */
object Money {
    fun sum(values: Iterable<BigDecimal>): BigDecimal =
        values.fold(BigDecimal.ZERO) { acc, v -> acc.add(v) }
}

fun mediaTypeFromMime(mime: String?): Int? = when {
    mime == null -> null
    mime.startsWith("image/") -> MediaType.PHOTO
    mime.startsWith("video/") -> MediaType.VIDEO
    mime.startsWith("audio/") -> MediaType.AUDIO
    else -> null
}
