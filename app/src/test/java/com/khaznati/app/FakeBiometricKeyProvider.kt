package com.khaznati.app

import com.khaznati.app.data.crypto.BiometricKeyProvider
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * In-memory stand-in for the Android Keystore auth-bound key. Robolectric cannot
 * emulate StrongBox/user-auth-bound keys, so vault logic is tested against this
 * fake through the BiometricKeyProvider seam.
 */
class FakeBiometricKeyProvider : BiometricKeyProvider {

    private val keys = mutableMapOf<String, SecretKey>()

    override fun createAuthBoundKey(alias: String) {
        keys[alias] = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    }

    override fun deleteKey(alias: String) {
        keys.remove(alias)
    }

    override fun encryptCipher(alias: String): Cipher = cipher(alias, Cipher.ENCRYPT_MODE)

    override fun decryptCipher(alias: String): Cipher = cipher(alias, Cipher.DECRYPT_MODE)

    override fun wrap(cipher: Cipher, vaultKey: ByteArray): ByteArray = cipher.doFinal(vaultKey)

    override fun unwrap(cipher: Cipher, wrapped: ByteArray): ByteArray = cipher.doFinal(wrapped)

    private fun cipher(alias: String, mode: Int): Cipher {
        val key = keys[alias] ?: throw IllegalStateException("No key for $alias")
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key.encoded, "AES"), GCMParameterSpec(128, ByteArray(12)))
        }
    }
}
