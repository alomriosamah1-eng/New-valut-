package com.khaznati.app.data.local.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * DAO conventions:
 * - Every content query takes vaultId as the FIRST parameter (isolation by construction).
 * - `deletedAt IS NULL` = live content; `deletedAt IS NOT NULL` = trash.
 * - List queries return Flow for reactive UI; counts are plain suspend for stats.
 */

@Dao
interface VaultDao {
    @Insert
    suspend fun insert(vault: VaultEntity): Long

    @Update
    suspend fun update(vault: VaultEntity)

    @Query("SELECT * FROM vaults ORDER BY createdAt ASC")
    fun observeAll(): Flow<List<VaultEntity>>

    @Query("SELECT * FROM vaults WHERE id = :id")
    suspend fun findById(id: Long): VaultEntity?

    @Query("SELECT COUNT(*) FROM vaults")
    suspend fun count(): Int

    @Delete
    suspend fun delete(vault: VaultEntity)

    @Query("UPDATE vaults SET failCount = :failCount, lockUntilEpochMillis = :lockUntil WHERE id = :id")
    suspend fun updateThrottle(id: Long, failCount: Int, lockUntil: Long)

    @Query("UPDATE vaults SET lastUnlockedAt = :at WHERE id = :id")
    suspend fun touchUnlocked(id: Long, at: Long)
}

enum class MediaSort { DATE_DESC, DATE_ASC, NAME_ASC, SIZE_DESC, FAVORITES_FIRST }

@Dao
interface MediaDao {
    @Insert
    suspend fun insert(item: MediaItemEntity): Long

    @Update
    suspend fun update(item: MediaItemEntity)

    @Query("SELECT * FROM media WHERE id = :id AND vaultId = :vaultId")
    suspend fun findById(vaultId: Long, id: Long): MediaItemEntity?

    @Query(
        """SELECT * FROM media WHERE vaultId = :vaultId AND deletedAt IS NULL
           AND (:typeFilter = -1 OR type = :typeFilter)
           AND (:query = '' OR displayName LIKE '%' || :query || '%')
           ORDER BY
             CASE WHEN :sort = 4 AND favorite = 1 THEN 0 ELSE 1 END ASC,
             CASE WHEN :sort = 0 THEN COALESCE(originalDateMs, importedAt)
                  WHEN :sort = 1 THEN -COALESCE(originalDateMs, importedAt)
                  WHEN :sort = 3 THEN sizeBytes
                  ELSE NULL END DESC,
             CASE WHEN :sort = 2 THEN displayName ELSE NULL END ASC,
             id DESC""",
    )
    fun observe(
        vaultId: Long,
        typeFilter: Int,
        query: String,
        sort: Int,
    ): Flow<List<MediaItemEntity>>

    @Query("SELECT id FROM media WHERE vaultId = :vaultId AND deletedAt IS NULL AND (:typeFilter = -1 OR type = :typeFilter) AND (:query = '' OR displayName LIKE '%' || :query || '%') ORDER BY id DESC")
    suspend fun visibleIds(vaultId: Long, typeFilter: Int, query: String): List<Long>

    @Query("SELECT * FROM media WHERE vaultId = :vaultId AND deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observeTrash(vaultId: Long): Flow<List<MediaItemEntity>>

    @Query("SELECT COUNT(*) FROM media WHERE vaultId = :vaultId AND deletedAt IS NULL AND type = :type")
    fun observeCountByType(vaultId: Long, type: Int): Flow<Int>

    @Query("SELECT COUNT(*) FROM media WHERE vaultId = :vaultId AND deletedAt IS NULL")
    fun observeCount(vaultId: Long): Flow<Int>

    @Query("SELECT COALESCE(SUM(sizeBytes), 0) FROM media WHERE vaultId = :vaultId AND deletedAt IS NULL")
    fun observeTotalSize(vaultId: Long): Flow<Long>

    @Query("UPDATE media SET favorite = :favorite WHERE id = :id AND vaultId = :vaultId")
    suspend fun setFavorite(vaultId: Long, id: Long, favorite: Boolean)

    @Query("UPDATE media SET deletedAt = :deletedAt WHERE id = :id AND vaultId = :vaultId")
    suspend fun setDeleted(vaultId: Long, id: Long, deletedAt: Long?)

    @Query("DELETE FROM media WHERE id = :id AND vaultId = :vaultId")
    suspend fun deleteById(vaultId: Long, id: Long)

    @Query("DELETE FROM media WHERE vaultId = :vaultId AND deletedAt IS NOT NULL AND deletedAt < :before")
    suspend fun purgeTrashOlderThan(vaultId: Long, before: Long): Int

    @Query("SELECT * FROM media WHERE vaultId = :vaultId AND deletedAt IS NOT NULL")
    suspend fun trashSnapshot(vaultId: Long): List<MediaItemEntity>
}

@Dao
interface NoteDao {
    @Insert
    suspend fun insert(note: NoteEntity): Long

    @Update
    suspend fun update(note: NoteEntity)

    @Query("SELECT * FROM notes WHERE id = :id AND vaultId = :vaultId")
    suspend fun findById(vaultId: Long, id: Long): NoteEntity?

    @Query(
        """SELECT * FROM notes WHERE vaultId = :vaultId AND deletedAt IS NULL
           AND (:query = '' OR title LIKE '%' || :query || '%')
           ORDER BY favorite DESC, updatedAt DESC""",
    )
    fun observe(vaultId: Long, query: String): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE vaultId = :vaultId AND deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observeTrash(vaultId: Long): Flow<List<NoteEntity>>

    @Query("SELECT COUNT(*) FROM notes WHERE vaultId = :vaultId AND deletedAt IS NULL")
    fun observeCount(vaultId: Long): Flow<Int>

    @Query("UPDATE notes SET favorite = :favorite WHERE id = :id AND vaultId = :vaultId")
    suspend fun setFavorite(vaultId: Long, id: Long, favorite: Boolean)

    @Query("UPDATE notes SET deletedAt = :deletedAt WHERE id = :id AND vaultId = :vaultId")
    suspend fun setDeleted(vaultId: Long, id: Long, deletedAt: Long?)

    @Query("DELETE FROM notes WHERE id = :id AND vaultId = :vaultId")
    suspend fun deleteById(vaultId: Long, id: Long)
}

@Dao
interface DocumentDao {
    @Insert
    suspend fun insert(doc: DocumentEntity): Long

    @Query("SELECT * FROM documents WHERE id = :id AND vaultId = :vaultId")
    suspend fun findById(vaultId: Long, id: Long): DocumentEntity?

    @Query(
        """SELECT * FROM documents WHERE vaultId = :vaultId AND deletedAt IS NULL
           AND (:query = '' OR displayName LIKE '%' || :query || '%')
           ORDER BY favorite DESC, importedAt DESC""",
    )
    fun observe(vaultId: Long, query: String): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents WHERE vaultId = :vaultId AND deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observeTrash(vaultId: Long): Flow<List<DocumentEntity>>

    @Query("SELECT COUNT(*) FROM documents WHERE vaultId = :vaultId AND deletedAt IS NULL")
    fun observeCount(vaultId: Long): Flow<Int>

    @Query("UPDATE documents SET favorite = :favorite WHERE id = :id AND vaultId = :vaultId")
    suspend fun setFavorite(vaultId: Long, id: Long, favorite: Boolean)

    @Query("UPDATE documents SET deletedAt = :deletedAt WHERE id = :id AND vaultId = :vaultId")
    suspend fun setDeleted(vaultId: Long, id: Long, deletedAt: Long?)

    @Query("DELETE FROM documents WHERE id = :id AND vaultId = :vaultId")
    suspend fun deleteById(vaultId: Long, id: Long)
}

@Dao
interface AccountDao {
    @Insert
    suspend fun insert(account: AccountEntity): Long

    @Update
    suspend fun update(account: AccountEntity)

    @Query("SELECT * FROM accounts WHERE id = :id AND vaultId = :vaultId")
    suspend fun findById(vaultId: Long, id: Long): AccountEntity?

    @Query(
        """SELECT * FROM accounts WHERE vaultId = :vaultId AND deletedAt IS NULL
           AND (:query = '' OR label LIKE '%' || :query || '%')
           ORDER BY favorite DESC, updatedAt DESC""",
    )
    fun observe(vaultId: Long, query: String): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts WHERE vaultId = :vaultId AND deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observeTrash(vaultId: Long): Flow<List<AccountEntity>>

    @Query("SELECT COUNT(*) FROM accounts WHERE vaultId = :vaultId AND deletedAt IS NULL")
    fun observeCount(vaultId: Long): Flow<Int>

    @Query("UPDATE accounts SET favorite = :favorite WHERE id = :id AND vaultId = :vaultId")
    suspend fun setFavorite(vaultId: Long, id: Long, favorite: Boolean)

    @Query("UPDATE accounts SET deletedAt = :deletedAt WHERE id = :id AND vaultId = :vaultId")
    suspend fun setDeleted(vaultId: Long, id: Long, deletedAt: Long?)

    @Query("DELETE FROM accounts WHERE id = :id AND vaultId = :vaultId")
    suspend fun deleteById(vaultId: Long, id: Long)
}

@Dao
interface ExpenseDao {
    @Insert
    suspend fun insert(expense: ExpenseEntity): Long

    @Update
    suspend fun update(expense: ExpenseEntity)

    @Query("SELECT * FROM expenses WHERE id = :id AND vaultId = :vaultId")
    suspend fun findById(vaultId: Long, id: Long): ExpenseEntity?

    @Query(
        """SELECT * FROM expenses WHERE vaultId = :vaultId AND deletedAt IS NULL
           AND (:incomeFilter = -1 OR isIncome = :incomeFilter)
           AND (:query = '' OR title LIKE '%' || :query || '%' OR category LIKE '%' || :query || '%')
           ORDER BY expenseDateMs DESC, id DESC""",
    )
    fun observe(vaultId: Long, incomeFilter: Int, query: String): Flow<List<ExpenseEntity>>

    @Query("SELECT * FROM expenses WHERE vaultId = :vaultId AND deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observeTrash(vaultId: Long): Flow<List<ExpenseEntity>>

    @Query("SELECT COUNT(*) FROM expenses WHERE vaultId = :vaultId AND deletedAt IS NULL")
    fun observeCount(vaultId: Long): Flow<Int>

    @Query("UPDATE expenses SET favorite = :favorite WHERE id = :id AND vaultId = :vaultId")
    suspend fun setFavorite(vaultId: Long, id: Long, favorite: Boolean)

    @Query("UPDATE expenses SET deletedAt = :deletedAt WHERE id = :id AND vaultId = :vaultId")
    suspend fun setDeleted(vaultId: Long, id: Long, deletedAt: Long?)

    @Query("DELETE FROM expenses WHERE id = :id AND vaultId = :vaultId")
    suspend fun deleteById(vaultId: Long, id: Long)
}

@Dao
interface DebtDao {
    @Insert
    suspend fun insert(debt: DebtEntity): Long

    @Update
    suspend fun update(debt: DebtEntity)

    @Query("SELECT * FROM debts WHERE id = :id AND vaultId = :vaultId")
    suspend fun findById(vaultId: Long, id: Long): DebtEntity?

    @Query(
        """SELECT * FROM debts WHERE vaultId = :vaultId AND deletedAt IS NULL
           AND (:directionFilter = -1 OR direction = :directionFilter)
           AND (:query = '' OR personName LIKE '%' || :query || '%')
           ORDER BY settled ASC, createdAt DESC""",
    )
    fun observe(vaultId: Long, directionFilter: Int, query: String): Flow<List<DebtEntity>>

    @Query("SELECT * FROM debts WHERE vaultId = :vaultId AND deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observeTrash(vaultId: Long): Flow<List<DebtEntity>>

    @Query("SELECT COUNT(*) FROM debts WHERE vaultId = :vaultId AND deletedAt IS NULL")
    fun observeCount(vaultId: Long): Flow<Int>

    @Query("UPDATE debts SET settled = :settled WHERE id = :id AND vaultId = :vaultId")
    suspend fun setSettled(vaultId: Long, id: Long, settled: Boolean)

    @Query("UPDATE debts SET favorite = :favorite WHERE id = :id AND vaultId = :vaultId")
    suspend fun setFavorite(vaultId: Long, id: Long, favorite: Boolean)

    @Query("UPDATE debts SET deletedAt = :deletedAt WHERE id = :id AND vaultId = :vaultId")
    suspend fun setDeleted(vaultId: Long, id: Long, deletedAt: Long?)

    @Query("DELETE FROM debts WHERE id = :id AND vaultId = :vaultId")
    suspend fun deleteById(vaultId: Long, id: Long)
}
