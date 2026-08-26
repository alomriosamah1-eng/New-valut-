package com.khaznati.app.data.local.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Data model & isolation contract
 * --------------------------------
 * Every content entity carries a [vaultId] foreign key with CASCADE delete and an
 * index on (vaultId, deletedAt). All DAO queries filter by vaultId — cross-vault
 * reads are structurally impossible through the DAO layer, which is covered by
 * dedicated isolation unit tests.
 *
 * Sensitive *content* (note bodies, credentials, debt notes, files) is stored
 * AES-GCM encrypted with the vault key; navigational metadata (names, sizes,
 * dates) stays plaintext so lists stay queryable and fast. See docs/SECURITY.md.
 */

@Entity(tableName = "vaults")
data class VaultEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long,
    // PIN-derived wrapping of the vault key
    val pinSalt: ByteArray,
    val pinWrappedKey: ByteArray,
    val pinIterations: Int,
    // Recovery-answers wrapping of the vault key
    val recoveryQuestion1: String?,
    val recoveryQuestion2: String?,
    val recoverySalt: ByteArray?,
    val recoveryWrappedKey: ByteArray?,
    // Biometric (Android Keystore, auth-bound) wrapping of the vault key
    val bioKeyAlias: String?,
    val bioWrappedKey: ByteArray?,
    // Throttling state
    val failCount: Int = 0,
    val lockUntilEpochMillis: Long = 0L,
    val lastUnlockedAt: Long = 0L,
)

object MediaType {
    const val PHOTO = 0
    const val VIDEO = 1
    const val AUDIO = 2
}

@Entity(
    tableName = "media",
    foreignKeys = [
        ForeignKey(
            entity = VaultEntity::class,
            parentColumns = arrayOf("id"),
            childColumns = arrayOf("vaultId"),
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("vaultId"), Index("vaultId", "deletedAt")],
)
data class MediaItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vaultId: Long,
    val type: Int, // MediaType
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    @ColumnInfo(name = "relativePath") val relativePath: String, // encrypted blob, vault-relative
    val thumbRelativePath: String?,
    val widthPx: Int? = null,
    val heightPx: Int? = null,
    val durationMs: Long? = null,
    val sha256: String,
    val favorite: Boolean = false,
    val deletedAt: Long? = null,
    val importedAt: Long,
    val originalDateMs: Long? = null,
)

@Entity(
    tableName = "notes",
    foreignKeys = [
        ForeignKey(
            entity = VaultEntity::class,
            parentColumns = arrayOf("id"),
            childColumns = arrayOf("vaultId"),
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("vaultId"), Index("vaultId", "deletedAt")],
)
data class NoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vaultId: Long,
    val title: String,
    val bodyCipher: ByteArray, // AES-GCM(nonce||ct) of UTF-8 body
    val favorite: Boolean = false,
    val deletedAt: Long? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "documents",
    foreignKeys = [
        ForeignKey(
            entity = VaultEntity::class,
            parentColumns = arrayOf("id"),
            childColumns = arrayOf("vaultId"),
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("vaultId"), Index("vaultId", "deletedAt")],
)
data class DocumentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vaultId: Long,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val relativePath: String,
    val sha256: String,
    val favorite: Boolean = false,
    val deletedAt: Long? = null,
    val importedAt: Long,
)

@Entity(
    tableName = "accounts",
    foreignKeys = [
        ForeignKey(
            entity = VaultEntity::class,
            parentColumns = arrayOf("id"),
            childColumns = arrayOf("vaultId"),
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("vaultId"), Index("vaultId", "deletedAt")],
)
data class AccountEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vaultId: Long,
    val label: String,
    val usernameCipher: ByteArray,
    val passwordCipher: ByteArray,
    val urlCipher: ByteArray?,
    val notesCipher: ByteArray?,
    val favorite: Boolean = false,
    val deletedAt: Long? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "expenses",
    foreignKeys = [
        ForeignKey(
            entity = VaultEntity::class,
            parentColumns = arrayOf("id"),
            childColumns = arrayOf("vaultId"),
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("vaultId"), Index("vaultId", "deletedAt")],
)
data class ExpenseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vaultId: Long,
    val title: String,
    val amountText: String, // exact decimal string; avoids float precision bugs on money
    val currency: String,
    val category: String,
    val isIncome: Boolean,
    val noteCipher: ByteArray?,
    val expenseDateMs: Long,
    val favorite: Boolean = false,
    val deletedAt: Long? = null,
    val createdAt: Long,
)

object DebtDirection {
    const val OWED_TO_ME = 0
    const val I_OWE = 1
}

@Entity(
    tableName = "debts",
    foreignKeys = [
        ForeignKey(
            entity = VaultEntity::class,
            parentColumns = arrayOf("id"),
            childColumns = arrayOf("vaultId"),
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("vaultId"), Index("vaultId", "deletedAt")],
)
data class DebtEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vaultId: Long,
    val personName: String,
    val amountText: String,
    val currency: String,
    val direction: Int, // DebtDirection
    val dueDateMs: Long? = null,
    val noteCipher: ByteArray?,
    val settled: Boolean = false,
    val favorite: Boolean = false,
    val deletedAt: Long? = null,
    val createdAt: Long,
)
