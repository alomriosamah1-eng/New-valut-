package com.khaznati.app.data.crypto

import com.khaznati.core.security.SecureBytes
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Holds the decrypted vault key of the *currently unlocked* vault in memory only.
 *
 * Design rules:
 * - The raw 256-bit vault key exists in RAM only between unlock and lock.
 * - [lock] zeroes the key material; it is never written to disk in clear form.
 * - One vault is unlocked at a time: unlocking another vault wipes the previous key,
 *   which enforces strict isolation at the session layer as well as the data layer.
 *
 * Residual risk: a memory-dumping attacker with root on a running unlocked device can
 * extract the key. This is an inherent limit of any software vault and is documented
 * in the threat model (docs/SECURITY.md).
 */
@Singleton
class VaultKeyManager @Inject constructor() {

    @Volatile
    private var key: ByteArray? = null

    @Volatile
    var unlockedVaultId: Long? = null
        private set

    val isUnlocked: Boolean get() = key != null && unlockedVaultId != null

    fun unlock(vaultId: Long, vaultKey: ByteArray) {
        require(vaultKey.size == 32) { "Vault key must be 256-bit" }
        lock() // wipe any previous session first
        key = vaultKey.copyOf()
        unlockedVaultId = vaultId
    }

    /**
     * Returns the key for [vaultId] or throws if that vault is not the unlocked one.
     * Callers must NOT hold onto the reference beyond the operation; the array is
     * owned by this manager.
     */
    fun requireKey(vaultId: Long): ByteArray {
        val current = key
        if (current == null || unlockedVaultId != vaultId) {
            throw IllegalStateException("Vault $vaultId is not unlocked")
        }
        return current
    }

    fun lock() {
        SecureBytes.wipe(key)
        key = null
        unlockedVaultId = null
    }
}
