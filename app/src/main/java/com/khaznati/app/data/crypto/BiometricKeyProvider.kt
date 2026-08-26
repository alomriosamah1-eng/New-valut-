package com.khaznati.app.data.crypto

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Abstraction over the biometric-wrapping mechanism so vault logic can be unit
 * tested without the Android Keystore (Robolectric does not emulate StrongBox /
 * auth-bound keys). Production implementation: [AndroidKeystoreBiometricKeyProvider].
 */
interface BiometricKeyProvider {
    /** Creates (or recreates) an auth-bound AES key under [alias]. */
    fun createAuthBoundKey(alias: String)

    fun deleteKey(alias: String)

    /** Cipher in ENCRYPT_MODE for wrapping the vault key during an authenticated session. */
    fun encryptCipher(alias: String): Cipher

    /** Cipher in DECRYPT_MODE to be passed to BiometricPrompt as a CryptoObject. */
    fun decryptCipher(alias: String): Cipher

    /** Wraps with the cipher obtained from [encryptCipher] (post-authentication). */
    fun wrap(cipher: Cipher, vaultKey: ByteArray): ByteArray

    /** Unwraps with the cipher returned by the successful BiometricPrompt CryptoObject. */
    fun unwrap(cipher: Cipher, wrapped: ByteArray): ByteArray
}

/**
 * Android Keystore implementation.
 *
 * Key properties:
 * - AES-256-GCM, hardware-backed where available (StrongBox on supported devices).
 * - setUserAuthenticationRequired(true) + setUserAuthenticationParameters(0, BIOMETRIC_STRONG):
 *   the key is usable ONLY while a fresh strong-biometric authentication is presented
 *   through BiometricPrompt's CryptoObject.
 * - setInvalidatedByBiometricEnrollment(true): enrolling a new fingerprint/face
 *   invalidates the key, so a newly enrolled biometric cannot open the vault.
 */
class AndroidKeystoreBiometricKeyProvider : BiometricKeyProvider {

    private val keyStore: KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    override fun createAuthBoundKey(alias: String) {
        deleteKey(alias)
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val baseSpec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
            .build()
        // setUserAuthenticationParameters (auth-per-use, BIOMETRIC_STRONG) needs API 30+;
        // on API 26-29 the base spec still enforces auth-bound usage.
        val finalSpec = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setUserAuthenticationRequired(true)
                .setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
                .setInvalidatedByBiometricEnrollment(true)
                .build()
        } else {
            baseSpec
        }
        generator.init(finalSpec)
        generator.generateKey()
    }

    override fun deleteKey(alias: String) {
        runCatching { keyStore.deleteEntry(alias) }
    }

    override fun encryptCipher(alias: String): Cipher = cipher(alias, Cipher.ENCRYPT_MODE)

    override fun decryptCipher(alias: String): Cipher = cipher(alias, Cipher.DECRYPT_MODE)

    override fun wrap(cipher: Cipher, vaultKey: ByteArray): ByteArray = cipher.doFinal(vaultKey)

    override fun unwrap(cipher: Cipher, wrapped: ByteArray): ByteArray = cipher.doFinal(wrapped)

    private fun cipher(alias: String, mode: Int): Cipher {
        val secretKey = keyStore.getKey(alias, null) as? SecretKey
            ?: throw IllegalStateException("Biometric key $alias not found")
        return Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, secretKey) }
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
    }
}
