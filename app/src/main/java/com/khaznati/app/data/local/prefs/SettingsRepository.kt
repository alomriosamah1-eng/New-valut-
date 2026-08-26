package com.khaznati.app.data.local.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

enum class ThemeMode { SYSTEM, LIGHT, DARK }
enum class AppLanguage { SYSTEM, AR, EN }

enum class AutoLockDelay(val millis: Long) {
    IMMEDIATE(0L),
    ONE_MINUTE(60_000L),
    FIVE_MINUTES(300_000L),
    FIFTEEN_MINUTES(900_000L),
}

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val language: AppLanguage = AppLanguage.SYSTEM,
    val autoLockDelay: AutoLockDelay = AutoLockDelay.IMMEDIATE,
    val screenshotsAllowed: Boolean = false,
)

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "khaznati_settings")

/**
 * Non-sensitive application settings. Secrets never live here — only the vault
 * rows (wrapped keys) and the encrypted files hold protected material.
 */
@Singleton
class SettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private object Keys {
        val THEME = stringPreferencesKey("theme_mode")
        val LANGUAGE = stringPreferencesKey("language")
        val AUTO_LOCK = stringPreferencesKey("auto_lock")
        val SCREENSHOTS = booleanPreferencesKey("screenshots_allowed")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        AppSettings(
            themeMode = prefs[Keys.THEME]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                ?: ThemeMode.SYSTEM,
            language = prefs[Keys.LANGUAGE]?.let { runCatching { AppLanguage.valueOf(it) }.getOrNull() }
                ?: AppLanguage.SYSTEM,
            autoLockDelay = prefs[Keys.AUTO_LOCK]?.let { runCatching { AutoLockDelay.valueOf(it) }.getOrNull() }
                ?: AutoLockDelay.IMMEDIATE,
            screenshotsAllowed = prefs[Keys.SCREENSHOTS] ?: false,
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) = context.dataStore.edit { it[Keys.THEME] = mode.name }
    suspend fun setLanguage(language: AppLanguage) = context.dataStore.edit { it[Keys.LANGUAGE] = language.name }
    suspend fun setAutoLock(delay: AutoLockDelay) = context.dataStore.edit { it[Keys.AUTO_LOCK] = delay.name }
    suspend fun setScreenshotsAllowed(allowed: Boolean) =
        context.dataStore.edit { it[Keys.SCREENSHOTS] = allowed }
}
