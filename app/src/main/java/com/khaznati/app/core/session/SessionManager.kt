package com.khaznati.app.core.session

import com.khaznati.app.data.crypto.VaultKeyManager
import com.khaznati.app.data.local.prefs.AutoLockDelay
import com.khaznati.app.data.repository.VaultRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Owns lock-state transitions and the auto-lock timer.
 *
 * The countdown starts when the app leaves the foreground; if the user returns
 * after [AutoLockDelay], the key is wiped and the lock screen is shown. With
 * IMMEDIATE the vault locks as soon as the activity stops.
 */
@Singleton
class SessionManager @Inject constructor(
    private val keyManager: VaultKeyManager,
    private val vaultRepository: VaultRepository,
) {
    private val _unlockedVaultId = MutableStateFlow<Long?>(null)
    val unlockedVaultId: StateFlow<Long?> = _unlockedVaultId.asStateFlow()

    private var backgroundedAt: Long? = null

    val isUnlocked: Boolean get() = keyManager.isUnlocked

    fun onVaultUnlocked(vaultId: Long) {
        _unlockedVaultId.value = vaultId
        backgroundedAt = null
    }

    fun onAppBackgrounded() {
        if (keyManager.isUnlocked) backgroundedAt = System.currentTimeMillis()
    }

    /** Returns true when the session was locked while away. */
    fun onAppForegrounded(autoLockDelay: AutoLockDelay): Boolean {
        val since = backgroundedAt
        backgroundedAt = null
        if (!keyManager.isUnlocked || since == null) return !keyManager.isUnlocked
        val elapsed = System.currentTimeMillis() - since
        return if (elapsed >= autoLockDelay.millis) {
            lock()
            true
        } else {
            false
        }
    }

    /** Immediate background lock (AutoLockDelay.IMMEDIATE). */
    fun lockIfImmediate(autoLockDelay: AutoLockDelay) {
        if (autoLockDelay == AutoLockDelay.IMMEDIATE && keyManager.isUnlocked) {
            lock()
        }
    }

    fun lock() {
        keyManager.lock()
        _unlockedVaultId.value = null
    }

    @Suppress("unused")
    private val repoRef = vaultRepository // reserved for session-scoped stats
}
