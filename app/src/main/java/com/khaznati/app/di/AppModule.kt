package com.khaznati.app.di

import android.content.Context
import androidx.room.Room
import com.khaznati.app.data.crypto.AndroidKeystoreBiometricKeyProvider
import com.khaznati.app.data.crypto.BiometricKeyProvider
import com.khaznati.app.data.local.db.AccountDao
import com.khaznati.app.data.local.db.AppDatabase
import com.khaznati.app.data.local.db.DebtDao
import com.khaznati.app.data.local.db.DocumentDao
import com.khaznati.app.data.local.db.ExpenseDao
import com.khaznati.app.data.local.db.MediaDao
import com.khaznati.app.data.local.db.NoteDao
import com.khaznati.app.data.local.db.VaultDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, AppDatabase.NAME)
            // v1 schema; future versions must add Migration objects (CI fails otherwise
            // because fallbackToDestructiveMigration is intentionally NOT enabled).
            .build()

    @Provides fun vaultDao(db: AppDatabase): VaultDao = db.vaultDao()
    @Provides fun mediaDao(db: AppDatabase): MediaDao = db.mediaDao()
    @Provides fun noteDao(db: AppDatabase): NoteDao = db.noteDao()
    @Provides fun documentDao(db: AppDatabase): DocumentDao = db.documentDao()
    @Provides fun accountDao(db: AppDatabase): AccountDao = db.accountDao()
    @Provides fun expenseDao(db: AppDatabase): ExpenseDao = db.expenseDao()
    @Provides fun debtDao(db: AppDatabase): DebtDao = db.debtDao()
}

@Module
@InstallIn(SingletonComponent::class)
object CryptoModule {

    @Provides
    @Singleton
    fun provideBiometricKeyProvider(): BiometricKeyProvider = AndroidKeystoreBiometricKeyProvider()
}
