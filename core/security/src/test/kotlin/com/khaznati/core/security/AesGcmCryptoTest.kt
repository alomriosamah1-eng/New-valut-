package com.khaznati.core.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.GeneralSecurityException
import java.security.SecureRandom

class AesGcmCryptoTest {

    private val key = AesGcmCrypto.randomBytes(AesGcmCrypto.KEY_BYTES)

    private fun roundTrip(plaintext: ByteArray, keyOverride: ByteArray? = null): ByteArray {
        val encrypted = ByteArrayOutputStream()
        AesGcmCrypto.encryptStream(ByteArrayInputStream(plaintext), encrypted, key)
        val decrypted = ByteArrayOutputStream()
        AesGcmCrypto.decryptStream(ByteArrayInputStream(encrypted.toByteArray()), decrypted, keyOverride ?: key)
        return decrypted.toByteArray()
    }

    @Test
    fun `empty file round-trips`() {
        assertArrayEquals(ByteArray(0), roundTrip(ByteArray(0)))
    }

    @Test
    fun `small file round-trips`() {
        val data = "خزنتي - Khaznati vault".toByteArray()
        assertArrayEquals(data, roundTrip(data))
    }

    @Test
    fun `exact chunk boundary round-trips`() {
        val data = SecureRandom().generateSeed(AesGcmCrypto.CHUNK_SIZE)
        assertArrayEquals(data, roundTrip(data))
    }

    @Test
    fun `two full chunks plus remainder round-trips`() {
        val data = SecureRandom().generateSeed(AesGcmCrypto.CHUNK_SIZE * 2 + 12345)
        assertArrayEquals(data, roundTrip(data))
    }

    @Test
    fun `encryption is non-deterministic across runs`() {
        val data = "same plaintext".toByteArray()
        val e1 = ByteArrayOutputStream().also { AesGcmCrypto.encryptStream(ByteArrayInputStream(data), it, key) }
        val e2 = ByteArrayOutputStream().also { AesGcmCrypto.encryptStream(ByteArrayInputStream(data), it, key) }
        assertNotEquals(e1.toByteArray().toList(), e2.toByteArray().toList())
    }

    @Test
    fun `tampered ciphertext is rejected`() {
        val plaintext = SecureRandom().generateSeed(4096)
        val encrypted = ByteArrayOutputStream()
        AesGcmCrypto.encryptStream(ByteArrayInputStream(plaintext), encrypted, key)
        val bytes = encrypted.toByteArray()
        bytes[bytes.size / 2] = (bytes[bytes.size / 2].toInt() xor 0xFF).toByte()
        assertThrows(GeneralSecurityException::class.java) {
            AesGcmCrypto.decryptStream(ByteArrayInputStream(bytes), ByteArrayOutputStream(), key)
        }
    }

    @Test
    fun `truncated file is rejected`() {
        val plaintext = SecureRandom().generateSeed(AesGcmCrypto.CHUNK_SIZE + 100)
        val encrypted = ByteArrayOutputStream()
        AesGcmCrypto.encryptStream(ByteArrayInputStream(plaintext), encrypted, key)
        val bytes = encrypted.toByteArray().copyOfRange(0, encrypted.size() - 50)
        assertThrows(GeneralSecurityException::class.java) {
            AesGcmCrypto.decryptStream(ByteArrayInputStream(bytes), ByteArrayOutputStream(), key)
        }
    }

    @Test
    fun `wrong key is rejected`() {
        val data = "secret".toByteArray()
        val wrongKey = AesGcmCrypto.randomBytes(AesGcmCrypto.KEY_BYTES)
        assertThrows(GeneralSecurityException::class.java) { roundTrip(data, wrongKey) }
    }

    @Test
    fun `chunk reordering is rejected`() {
        // Two full chunks: swapping them must fail authentication (AAD binds index).
        val data = SecureRandom().generateSeed(AesGcmCrypto.CHUNK_SIZE * 2)
        val encrypted = ByteArrayOutputStream()
        AesGcmCrypto.encryptStream(ByteArrayInputStream(data), encrypted, key)
        val bytes = encrypted.toByteArray()
        val header = 13
        val chunkSize = AesGcmCrypto.CHUNK_SIZE + AesGcmCrypto.TAG_BYTES
        val c0 = bytes.copyOfRange(header, header + chunkSize)
        val c1 = bytes.copyOfRange(header + chunkSize, header + 2 * chunkSize)
        val swapped = bytes.copyOfRange(0, header) + c1 + c0
        assertThrows(GeneralSecurityException::class.java) {
            AesGcmCrypto.decryptStream(ByteArrayInputStream(swapped), ByteArrayOutputStream(), key)
        }
    }

    @Test
    fun `non-vault header is rejected`() {
        assertThrows(GeneralSecurityException::class.java) {
            AesGcmCrypto.decryptStream(ByteArrayInputStream("not a vault file!!".toByteArray()), ByteArrayOutputStream(), key)
        }
    }

    @Test
    fun `seal and open round-trip`() {
        val payload = AesGcmCrypto.randomBytes(64)
        val sealed = AesGcmCrypto.seal(payload, key)
        assertArrayEquals(payload, AesGcmCrypto.open(sealed, key))
    }

    @Test
    fun `seal rejects tampering and wrong key`() {
        val sealed = AesGcmCrypto.seal("key material".toByteArray(), key)
        sealed[sealed.size - 1] = (sealed[sealed.size - 1].toInt() xor 0x01).toByte()
        assertThrows(GeneralSecurityException::class.java) { AesGcmCrypto.open(sealed, key) }
        val sealed2 = AesGcmCrypto.seal("key material".toByteArray(), key)
        assertThrows(GeneralSecurityException::class.java) {
            AesGcmCrypto.open(sealed2, AesGcmCrypto.randomBytes(AesGcmCrypto.KEY_BYTES))
        }
    }

    @Test
    fun `rejects wrong key size`() {
        assertThrows(IllegalArgumentException::class.java) {
            roundTrip("x".toByteArray(), keyOverride = ByteArray(16))
        }
        assertTrue(true)
    }
}
