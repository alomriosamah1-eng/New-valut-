package com.khaznati.app.data.local.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        VaultEntity::class,
        MediaItemEntity::class,
        NoteEntity::class,
        DocumentEntity::class,
        AccountEntity::class,
        ExpenseEntity::class,
        DebtEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun vaultDao(): VaultDao
    abstract fun mediaDao(): MediaDao
    abstract fun noteDao(): NoteDao
    abstract fun documentDao(): DocumentDao
    abstract fun accountDao(): AccountDao
    abstract fun expenseDao(): ExpenseDao
    abstract fun debtDao(): DebtDao

    companion object {
        const val NAME = "khaznati.db"
    }
}
