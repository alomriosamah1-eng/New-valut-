package com.khaznati.app

import androidx.test.core.app.ApplicationProvider
import com.khaznati.app.data.crypto.EncryptedFileStore
import com.khaznati.app.data.crypto.VaultKeyManager
import com.khaznati.core.security.AesGcmCrypto
import com.khaznati.core.security.Checksums
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.SecureRandom

/**
 * Verifies the app-side encrypted file store against the pure-JVM cipher:
 * round-trip fidelity, SHA-256 integrity records, tamper detection on stored
 * blobs, size-limit guard, deletion, and lock enforcement.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EncryptedFileStoreTest {

    private lateinit var keyManager: VaultKeyManager
    private lateinit var store: EncryptedFileStore
    private val vaultId = 42L

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        keyManager = VaultKeyManager()
        keyManager.unlock(vaultId, AesGcmCrypto.randomBytes(32))
        store = EncryptedFileStore(context, keyManager)
    }

    @After
    fun tearDown() {
        keyManager.lock()
    }

    @Test
    fun `encrypt then decrypt round-trips exactly`() {
        val plaintext = SecureRandom().generateSeed(300_000) // spans no chunk boundary? 300k < 1MB, single chunk
        val result = plaintext.inputStream().use {
            store.encryptNew(vaultId, "media", "kzt", it)
        }
        assertEquals(plaintext.size.toLong(), result.sizeBytes)
        assertEquals(Checksums.sha256Hex(plaintext), result.sha256)

        val out = ByteArrayOutputStream()
        store.decryptTo(vaultId, result.relativePath, out)
        assertArrayEquals(plaintext, out.toByteArray())
    }

    @Test
    fun `multi-chunk file round-trips`() {
        val plaintext = SecureRandom().generateSeed(AesGcmCrypto.CHUNK_SIZE + 4096)
        val result = plaintext.inputStream().use { store.encryptNew(vaultId, "docs", "kzt", it) }
        val out = ByteArrayOutputStream()
        store.decryptTo(vaultId, result.relativePath, out)
        assertArrayEquals(plaintext, out.toByteArray())
    }

    @Test
    fun `decryptToHashing verifies stored sha256`() {
        val plaintext = "خزنتي — integrity".toByteArray()
        val result = plaintext.inputStream().use { store.encryptNew(vaultId, "media", "kzt", it) }
        val out = ByteArrayOutputStream()
        val sha = store.decryptToHashing(vaultId, result.relativePath, out)
        assertEquals(result.sha256, sha)
        assertArrayEquals(plaintext, out.toByteArray())
    }

    @Test
    fun `stored blob does not contain plaintext`() {
        val plaintext = "TOP-SECRET-CONTENT".repeat(100).toByteArray()
        val result = plaintext.inputStream().use { store.encryptNew(vaultId, "docs", "kzt", it) }
        val blob = store.fileFor(vaultId, result.relativePath).readBytes()
        assertFalse(String(blob, Charsets.ISO_8859_1).contains("TOP-SECRET-CONTENT"))
    }

    @Test
    fun `tampered blob fails decryption`() {
        val plaintext = SecureRandom().generateSeed(2048)
        val result = plaintext.inputStream().use { store.encryptNew(vaultId, "media", "kzt", it) }
        val file = store.fileFor(vaultId, result.relativePath)
        val bytes = file.readBytes()
        bytes[bytes.size / 2] = (bytes[bytes.size / 2].toInt() xor 0xFF).toByte()
        file.writeBytes(bytes)
        var failed = false
        try {
            store.decryptTo(vaultId, result.relativePath, ByteArrayOutputStream())
        } catch (_: java.security.GeneralSecurityException) {
            failed = true
        }
        assertTrue(failed)
    }

    @Test
    fun `decryptToBytes enforces size limit`() {
        val plaintext = SecureRandom().generateSeed(4096)
        val result = plaintext.inputStream().use { store.encryptNew(vaultId, "thumbs", "kzt", it) }
        var failed = false
        try {
            store.decryptToBytes(vaultId, result.relativePath, 1024)
        } catch (_: IllegalArgumentException) {
            failed = true
        }
        assertTrue(failed)
        assertArrayEquals(plaintext, store.decryptToBytes(vaultId, result.relativePath, 8192))
    }

    @Test
    fun `locked vault refuses file operations`() {
        val plaintext = "data".toByteArray()
        val result = plaintext.inputStream().use { store.encryptNew(vaultId, "media", "kzt", it) }
        keyManager.lock()
        var failed = false
        try {
            store.decryptTo(vaultId, result.relativePath, ByteArrayOutputStream())
        } catch (_: IllegalStateException) {
            failed = true
        }
        assertTrue(failed)
    }

    @Test
    fun `vault paths cannot escape the vault directory`() {
        var failed = false
        try {
            store.fileFor(vaultId, "../outside.kzt")
        } catch (_: IllegalArgumentException) {
            failed = true
        }
        assertTrue(failed)
    }

    @Test
    fun `delete removes blobs and deleteVault wipes directory`() {
        val a = "aaa".toByteArray().inputStream().use { store.encryptNew(vaultId, "media", "kzt", it) }
        val b = "bbb".toByteArray().inputStream().use { store.encryptNew(vaultId, "thumbs", "kzt", it) }
        assertTrue(store.fileFor(vaultId, a.relativePath).exists())
        store.delete(vaultId, a.relativePath, b.relativePath)
        assertFalse(store.fileFor(vaultId, a.relativePath).exists())
        assertFalse(store.fileFor(vaultId, b.relativePath).exists())

        val c = "ccc".toByteArray().inputStream().use { store.encryptNew(vaultId, "docs", "kzt", it) }
        assertTrue(store.vaultStorageBytes(vaultId) > 0)
        store.deleteVault(vaultId)
        assertFalse(File(store.vaultDir(vaultId), c.relativePath).exists())
        assertEquals(0L, store.vaultStorageBytes(vaultId))
    }
}
