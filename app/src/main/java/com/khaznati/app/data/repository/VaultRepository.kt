package com.khaznati.app.data.repository

import com.khaznati.app.data.crypto.BiometricKeyProvider
import com.khaznati.app.data.crypto.EncryptedFileStore
import com.khaznati.app.data.crypto.VaultKeyManager
import com.khaznati.app.data.local.db.VaultDao
import com.khaznati.app.data.local.db.VaultEntity
import com.khaznati.app.data.model.Vault
import com.khaznati.app.data.model.toDomain
import com.khaznati.core.security.AesGcmCrypto
import com.khaznati.core.security.KeyDerivation
import com.khaznati.core.security.PinPolicy
import com.khaznati.core.security.RecoveryNormalizer
import com.khaznati.core.security.SecureBytes
import com.khaznati.core.security.ThrottlePolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.crypto.Cipher
import javax.inject.Inject
import javax.inject.Singleton

sealed interface UnlockResult {
    data object Success : UnlockResult
    data object WrongSecret : UnlockResult
    data class TemporarilyLocked(val remainingMillis: Long) : UnlockResult
    data class InvalidPin(val verdict: PinPolicy.Verdict) : UnlockResult
    data object Error : UnlockResult
}

/**
 * Vault lifecycle + authentication. All heavy crypto runs on [Dispatchers.Default].
 *
 * Key hierarchy (per vault):
 *   PIN            -> PBKDF2(210k, random salt)  -> KEK_pin  --seal--> vaultKey
 *   Recovery A1+A2 -> PBKDF2(210k, random salt)  -> KEK_rec  --seal--> vaultKey
 *   Biometric      -> Android Keystore auth-bound AES key    --wrap--> vaultKey
 *
 * The 256-bit vaultKey never touches disk in clear form; it lives in RAM only
 * while unlocked (see VaultKeyManager). GCM tag verification doubles as the
 * PIN verifier — no password hash is stored.
 */
@Singleton
class VaultRepository @Inject constructor(
    private val vaultDao: VaultDao,
    private val keyManager: VaultKeyManager,
    private val biometricKeys: BiometricKeyProvider,
    private val fileStore: EncryptedFileStore,
) {

    fun observeVaults(): Flow<List<Vault>> =
        vaultDao.observeAll().map { list -> list.map { it.toDomain() } }

    suspend fun hasAnyVault(): Boolean = vaultDao.count() > 0

    suspend fun getVault(vaultId: Long): Vault? = vaultDao.findById(vaultId)?.toDomain()

    suspend fun createVault(
        name: String,
        pin: String,
        question1: String,
        answer1: String,
        question2: String,
        answer2: String,
    ): Long = withContext(Dispatchers.Default) {
        val verdict = PinPolicy.validate(pin)
        require(verdict == PinPolicy.Verdict.OK) { "Weak PIN: $verdict" }

        val vaultKey = AesGcmCrypto.randomBytes(AesGcmCrypto.KEY_BYTES)
        try {
            // PIN wrapping
            val pinSalt = KeyDerivation.generateSalt()
            val kekPin = KeyDerivation.deriveKey(pin.toCharArray(), pinSalt, KeyDerivation.PIN_ITERATIONS)
            val pinWrapped = AesGcmCrypto.seal(vaultKey, kekPin)
            SecureBytes.wipe(kekPin)

            // Recovery wrapping
            val recSalt = KeyDerivation.generateSalt()
            val recSecret = RecoveryNormalizer.combinedSecret(answer1, answer2)
            val kekRec = KeyDerivation.deriveKey(recSecret, recSalt, KeyDerivation.RECOVERY_ITERATIONS)
            val recWrapped = AesGcmCrypto.seal(vaultKey, kekRec)
            SecureBytes.wipe(kekRec)
            SecureBytes.wipe(recSecret)

            vaultDao.insert(
                VaultEntity(
                    name = name.trim(),
                    createdAt = System.currentTimeMillis(),
                    pinSalt = pinSalt,
                    pinWrappedKey = pinWrapped,
                    pinIterations = KeyDerivation.PIN_ITERATIONS,
                    recoveryQuestion1 = question1.trim(),
                    recoveryQuestion2 = question2.trim(),
                    recoverySalt = recSalt,
                    recoveryWrappedKey = recWrapped,
                    bioKeyAlias = null,
                    bioWrappedKey = null,
                ),
            )
        } finally {
            SecureBytes.wipe(vaultKey)
        }
    }

    suspend fun unlockWithPin(vaultId: Long, pin: String): UnlockResult = withContext(Dispatchers.Default) {
        val vault = vaultDao.findById(vaultId) ?: return@withContext UnlockResult.Error
        val now = System.currentTimeMillis()
        if (ThrottlePolicy.isLocked(vault.lockUntilEpochMillis, now)) {
            return@withContext UnlockResult.TemporarilyLocked(
                ThrottlePolicy.remainingLockMillis(vault.lockUntilEpochMillis, now),
            )
        }
        val kek = KeyDerivation.deriveKey(pin.toCharArray(), vault.pinSalt, vault.pinIterations)
        val vaultKey = try {
            AesGcmCrypto.open(vault.pinWrappedKey, kek)
        } catch (_: java.security.GeneralSecurityException) {
            null
        } finally {
            SecureBytes.wipe(kek)
        }
        if (vaultKey == null) {
            registerFailure(vault)
            return@withContext UnlockResult.WrongSecret
        }
        try {
            keyManager.unlock(vaultId, vaultKey)
            vaultDao.updateThrottle(vaultId, 0, 0)
            vaultDao.touchUnlocked(vaultId, now)
            UnlockResult.Success
        } finally {
            SecureBytes.wipe(vaultKey)
        }
    }

    /** The stored security questions (question text is not secret). */
    suspend fun recoveryQuestions(vaultId: Long): Pair<String, String>? =
        vaultDao.findById(vaultId)?.let { v ->
            val q1 = v.recoveryQuestion1
            val q2 = v.recoveryQuestion2
            if (q1 != null && q2 != null) q1 to q2 else null
        }

    /** Recovery answers unlock the session; UI then forces a PIN change. */
    suspend fun unlockWithRecovery(vaultId: Long, answer1: String, answer2: String): UnlockResult =
        withContext(Dispatchers.Default) {
            val vault = vaultDao.findById(vaultId) ?: return@withContext UnlockResult.Error
            val salt = vault.recoverySalt
            val wrapped = vault.recoveryWrappedKey
            if (salt == null || wrapped == null) return@withContext UnlockResult.Error

            val now = System.currentTimeMillis()
            if (ThrottlePolicy.isLocked(vault.lockUntilEpochMillis, now)) {
                return@withContext UnlockResult.TemporarilyLocked(
                    ThrottlePolicy.remainingLockMillis(vault.lockUntilEpochMillis, now),
                )
            }
            val secret = RecoveryNormalizer.combinedSecret(answer1, answer2)
            val kek = KeyDerivation.deriveKey(secret, salt, KeyDerivation.RECOVERY_ITERATIONS)
            SecureBytes.wipe(secret)
            val vaultKey = try {
                AesGcmCrypto.open(wrapped, kek)
            } catch (_: java.security.GeneralSecurityException) {
                null
            } finally {
                SecureBytes.wipe(kek)
            }
            if (vaultKey == null) {
                registerFailure(vault)
                return@withContext UnlockResult.WrongSecret
            }
            try {
                keyManager.unlock(vaultId, vaultKey)
                UnlockResult.Success
            } finally {
                SecureBytes.wipe(vaultKey)
            }
        }

    /** Sets a fresh PIN on an ALREADY-unlocked vault (post-recovery or change-PIN flow). */
    suspend fun setPinOnUnlockedVault(vaultId: Long, newPin: String): UnlockResult =
        withContext(Dispatchers.Default) {
            val verdict = PinPolicy.validate(newPin)
            if (verdict != PinPolicy.Verdict.OK) return@withContext UnlockResult.InvalidPin(verdict)
            val vault = vaultDao.findById(vaultId) ?: return@withContext UnlockResult.Error
            val vaultKey = try {
                keyManager.requireKey(vaultId)
            } catch (_: IllegalStateException) {
                return@withContext UnlockResult.Error
            }
            val salt = KeyDerivation.generateSalt()
            val kek = KeyDerivation.deriveKey(newPin.toCharArray(), salt, KeyDerivation.PIN_ITERATIONS)
            val wrapped = AesGcmCrypto.seal(vaultKey, kek)
            SecureBytes.wipe(kek)
            vaultDao.update(vault.copy(pinSalt = salt, pinWrappedKey = wrapped, failCount = 0, lockUntilEpochMillis = 0))
            UnlockResult.Success
        }

    suspend fun changePin(vaultId: Long, oldPin: String, newPin: String): UnlockResult =
        withContext(Dispatchers.Default) {
            val verdict = PinPolicy.validate(newPin)
            if (verdict != PinPolicy.Verdict.OK) return@withContext UnlockResult.InvalidPin(verdict)
            val vault = vaultDao.findById(vaultId) ?: return@withContext UnlockResult.Error
            val oldKek = KeyDerivation.deriveKey(oldPin.toCharArray(), vault.pinSalt, vault.pinIterations)
            val vaultKey = try {
                AesGcmCrypto.open(vault.pinWrappedKey, oldKek)
            } catch (_: java.security.GeneralSecurityException) {
                null
            } finally {
                SecureBytes.wipe(oldKek)
            }
            if (vaultKey == null) return@withContext UnlockResult.WrongSecret
            try {
                val salt = KeyDerivation.generateSalt()
                val kek = KeyDerivation.deriveKey(newPin.toCharArray(), salt, KeyDerivation.PIN_ITERATIONS)
                val wrapped = AesGcmCrypto.seal(vaultKey, kek)
                SecureBytes.wipe(kek)
                vaultDao.update(
                    vault.copy(
                        pinSalt = salt,
                        pinWrappedKey = wrapped,
                        failCount = 0,
                        lockUntilEpochMillis = 0,
                    ),
                )
                UnlockResult.Success
            } finally {
                SecureBytes.wipe(vaultKey)
            }
        }

    /** Re-wraps recovery on an unlocked vault. */
    suspend fun changeRecoveryOnUnlockedVault(
        vaultId: Long,
        question1: String,
        answer1: String,
        question2: String,
        answer2: String,
    ): Boolean = withContext(Dispatchers.Default) {
        val vault = vaultDao.findById(vaultId) ?: return@withContext false
        val vaultKey = try {
            keyManager.requireKey(vaultId)
        } catch (_: IllegalStateException) {
            return@withContext false
        }
        val salt = KeyDerivation.generateSalt()
        val secret = RecoveryNormalizer.combinedSecret(answer1, answer2)
        val kek = KeyDerivation.deriveKey(secret, salt, KeyDerivation.RECOVERY_ITERATIONS)
        SecureBytes.wipe(secret)
        val wrapped = AesGcmCrypto.seal(vaultKey, kek)
        SecureBytes.wipe(kek)
        vaultDao.update(
            vault.copy(
                recoveryQuestion1 = question1.trim(),
                recoveryQuestion2 = question2.trim(),
                recoverySalt = salt,
                recoveryWrappedKey = wrapped,
            ),
        )
        true
    }

    // ---------- Biometric ----------

    fun biometricAliasFor(vaultId: Long) = "khaznati_vault_$vaultId"

    suspend fun prepareBiometricEnrollment(vaultId: Long): Cipher? = withContext(Dispatchers.Default) {
        try {
            val alias = biometricAliasFor(vaultId)
            biometricKeys.createAuthBoundKey(alias)
            biometricKeys.encryptCipher(alias)
        } catch (_: Exception) {
            null
        }
    }

    /** Call with the Cipher from a SUCCESSFUL BiometricPrompt CryptoObject (enrollment). */
    suspend fun completeBiometricEnrollment(vaultId: Long, cipher: Cipher): Boolean =
        withContext(Dispatchers.Default) {
            val vault = vaultDao.findById(vaultId) ?: return@withContext false
            val vaultKey = try {
                keyManager.requireKey(vaultId)
            } catch (_: IllegalStateException) {
                return@withContext false
            }
            try {
                val wrapped = biometricKeys.wrap(cipher, vaultKey)
                vaultDao.update(vault.copy(bioKeyAlias = biometricAliasFor(vaultId), bioWrappedKey = wrapped))
                true
            } catch (_: Exception) {
                false
            }
        }

    suspend fun hasBiometric(vaultId: Long): Boolean = vaultDao.findById(vaultId)?.bioWrappedKey != null

    /** Cipher for BiometricPrompt CryptoObject during unlock; null when not enrolled. */
    suspend fun biometricUnlockCipher(vaultId: Long): Cipher? = withContext(Dispatchers.Default) {
        val vault = vaultDao.findById(vaultId) ?: return@withContext null
        val alias = vault.bioKeyAlias ?: return@withContext null
        if (vault.bioWrappedKey == null) return@withContext null
        runCatching { biometricKeys.decryptCipher(alias) }.getOrNull()
    }

    suspend fun completeBiometricUnlock(vaultId: Long, cipher: Cipher): UnlockResult =
        withContext(Dispatchers.Default) {
            val vault = vaultDao.findById(vaultId) ?: return@withContext UnlockResult.Error
            val wrapped = vault.bioWrappedKey ?: return@withContext UnlockResult.Error
            val vaultKey = try {
                biometricKeys.unwrap(cipher, wrapped)
            } catch (_: Exception) {
                null
            }
            if (vaultKey == null) return@withContext UnlockResult.WrongSecret
            try {
                keyManager.unlock(vaultId, vaultKey)
                vaultDao.touchUnlocked(vaultId, System.currentTimeMillis())
                UnlockResult.Success
            } finally {
                SecureBytes.wipe(vaultKey)
            }
        }

    suspend fun disableBiometric(vaultId: Long) {
        val vault = vaultDao.findById(vaultId) ?: return
        vault.bioKeyAlias?.let { biometricKeys.deleteKey(it) }
        vaultDao.update(vault.copy(bioKeyAlias = null, bioWrappedKey = null))
    }

    // ---------- Lifecycle ----------

    fun lock() = keyManager.lock()

    val unlockedVaultId: Long? get() = keyManager.unlockedVaultId

    suspend fun deleteVault(vaultId: Long) {
        val vault = vaultDao.findById(vaultId) ?: return
        if (keyManager.unlockedVaultId == vaultId) keyManager.lock()
        vault.bioKeyAlias?.let { biometricKeys.deleteKey(it) }
        vaultDao.delete(vault) // CASCADE removes all content rows
        fileStore.deleteVault(vaultId) // remove encrypted blobs
    }

    suspend fun remainingLockMillis(vaultId: Long): Long {
        val vault = vaultDao.findById(vaultId) ?: return 0
        return ThrottlePolicy.remainingLockMillis(vault.lockUntilEpochMillis, System.currentTimeMillis())
    }

    private suspend fun registerFailure(vault: VaultEntity) {
        val fails = vault.failCount + 1
        val lockFor = ThrottlePolicy.lockDurationAfterFailure(fails)
        vaultDao.updateThrottle(
            vault.id,
            fails,
            if (lockFor > 0) System.currentTimeMillis() + lockFor else 0,
        )
    }
}
