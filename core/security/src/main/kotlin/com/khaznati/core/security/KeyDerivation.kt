package com.khaznati.core.security

import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Key derivation from low-entropy human secrets (PIN, recovery answers) using
 * PBKDF2-HMAC-SHA256.
 *
 * Iteration counts follow the OWASP Password Storage Cheat Sheet minimum for
 * PBKDF2-HMAC-SHA256 (210,000) — tuned so that derivation costs ~100-200 ms on
 * mid/low-end phones, which is acceptable for an interactive unlock and still
 * expensive for offline brute-force of the 4-12 digit PIN space.
 */
object KeyDerivation {

    const val PIN_ITERATIONS: Int = 210_000
    const val RECOVERY_ITERATIONS: Int = 210_000
    const val SALT_BYTES: Int = 16
    const val KEY_BYTES: Int = 32

    fun generateSalt(): ByteArray = AesGcmCrypto.randomBytes(SALT_BYTES)

    /** Derives a 256-bit key from [secret] + [salt] with the given [iterations]. */
    fun deriveKey(secret: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        require(iterations >= 100_000) { "Iteration count too low" }
        require(salt.size >= SALT_BYTES) { "Salt too short" }
        val spec = PBEKeySpec(secret, salt, iterations, KEY_BYTES * 8)
        try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            return factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
