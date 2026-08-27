package com.khaznati.app

import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.khaznati.app.data.crypto.EncryptedFileStore
import com.khaznati.app.data.crypto.VaultKeyManager
import com.khaznati.app.data.local.db.AppDatabase
import com.khaznati.app.data.local.db.MediaType
import com.khaznati.app.data.repository.MediaRepository
import com.khaznati.app.data.repository.UnlockResult
import com.khaznati.app.data.repository.VaultRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.util.Base64

/**
 * Import pipeline tests against the real crypto + real (in-memory) Room:
 * - a picked URI whose provider reports NO mime type still imports (extension
 *   fallback -> content sniffing), which previously failed silently;
 * - unsupported files fail gracefully without DB rows;
 * - a locked vault rejects imports without crashing;
 * - imported blobs are ciphertext on disk and decrypt back byte-identical.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MediaImportTest {

    private lateinit var context: android.content.Context
    private lateinit var db: AppDatabase
    private lateinit var keyManager: VaultKeyManager
    private lateinit var fileStore: EncryptedFileStore
    private lateinit var vaults: VaultRepository
    private lateinit var media: MediaRepository

    private val pin = "82193"

    companion object {
        // Real 2x2 JPEG (633 bytes) so BitmapFactory bounds-decoding succeeds.
        val JPEG: ByteArray = Base64.getDecoder().decode(
            "/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAAYEBQYFBAYGBQYHBwYIChAKCgkJChQODwwQFxQYGBcUFhYaHSUfGhsjHBYWICwgIyYnKSopGR8tMC0oMCUoKSj/2wBDAQcHBwoIChMKChMoGhYaKCgoKCgoKCgoKCgoKCgoKCgoKCgoKCgoKCgoKCgoKCgoKCgoKCgoKCgoKCgoKCgoKCj/wAARCAACAAIDASIAAhEBAxEB/8QAHwAAAQUBAQEBAQEAAAAAAAAAAAECAwQFBgcICQoL/8QAtRAAAgEDAwIEAwUFBAQAAAF9AQIDAAQRBRIhMUEGE1FhByJxFDKBkaEII0KxwRVS0fAkM2JyggkKFhcYGRolJicoKSo0NTY3ODk6Q0RFRkdISUpTVFVWV1hZWmNkZWZnaGlqc3R1dnd4eXqDhIWGh4iJipKTlJWWl5iZmqKjpKWmp6ipqrKztLW2t7i5usLDxMXGx8jJytLT1NXW19jZ2uHi4+Tl5ufo6erx8vP09fb3+Pn6/8QAHwEAAwEBAQEBAQEBAQAAAAAAAAECAwQFBgcICQoL/8QAtREAAgECBAQDBAcFBAQAAQJ3AAECAxEEBSExBhJBUQdhcRMiMoEIFEKRobHBCSMzUvAVYnLRChYkNOEl8RcYGRomJygpKjU2Nzg5OkNERUZHSElKU1RVVldYWVpjZGVmZ2hpanN0dXZ3eHl6goOEhYaHiImKkpOUlZaXmJmaoqOkpaanqKmqsrO0tba3uLm6wsPExcbHyMnK0tPU1dbX2Nna4uPk5ebn6Onq8vP09fb3+Pn6/9oADAMBAAIRAxEAPwDhKKKK88/Xz//Z"
        )
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        keyManager = VaultKeyManager()
        fileStore = EncryptedFileStore(context, keyManager)
        vaults = VaultRepository(db.vaultDao(), keyManager, FakeBiometricKeyProvider(), fileStore)
        media = MediaRepository(context, db.mediaDao(), fileStore)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun unlockedVault(): Long {
        val id = vaults.createVault("ميديا", pin, "س1؟", "ج1", "Q2?", "A2")
        assertEquals(UnlockResult.Success, vaults.unlockWithPin(id, pin))
        return id
    }

    /** Registers a URI that always serves [bytes] fresh — like a real content provider. */
    private fun register(name: String, bytes: ByteArray): Uri {
        val uri = Uri.parse("content://khaznati.test/$name")
        shadowOf(context.contentResolver).registerInputStreamSupplier(uri) {
            ByteArrayInputStream(bytes)
        }
        // NOTE: intentionally NO getType registration — simulates providers that
        // return a null mime, exercising the extension/sniffing fallback.
        return uri
    }

    @Test
    fun importsJpegWhenProviderReportsNoMime() = runTest {
        val vaultId = unlockedVault()
        val uri = register("photo.jpg", JPEG)

        val summary = media.importMedia(vaultId, listOf(uri)) { _, _ -> }

        assertEquals(1, summary.imported)
        assertEquals(0, summary.failed)
        val items = media.observeMedia(vaultId).first()
        assertEquals(1, items.size)
        assertEquals(MediaType.PHOTO, items[0].type)
        assertEquals(JPEG.size.toLong(), items[0].sizeBytes)
    }

    @Test
    fun storedBlobIsCiphertext_andDecryptsByteIdentical() = runTest {
        val vaultId = unlockedVault()
        val uri = register("photo.jpg", JPEG)
        media.importMedia(vaultId, listOf(uri)) { _, _ -> }

        val item = media.observeMedia(vaultId).first().single()
        val blob = fileStore.fileFor(vaultId, item.relativePath)
        assertTrue(blob.exists())
        val raw = blob.readBytes()
        // KHZT magic header, and the JPEG payload must NOT appear in the blob.
        assertEquals("KHZT", String(raw.copyOfRange(0, 4)))
        assertFalse(raw.contentEquals(JPEG))

        val out = java.io.ByteArrayOutputStream()
        val sha = fileStore.decryptToHashing(vaultId, item.relativePath, out)
        assertArrayEquals(JPEG, out.toByteArray())
        assertEquals(com.khaznati.core.security.Checksums.sha256Hex(JPEG), sha)
    }

    @Test
    fun unsupportedFileFailsGracefully() = runTest {
        val vaultId = unlockedVault()
        val uri = register("notes.txt", "just text, not media".toByteArray())

        val summary = media.importMedia(vaultId, listOf(uri)) { _, _ -> }

        assertEquals(0, summary.imported)
        assertEquals(1, summary.failed)
        assertTrue(media.observeMedia(vaultId).first().isEmpty())
    }

    @Test
    fun lockedVaultRejectsImportWithoutCrash() = runTest {
        val vaultId = vaults.createVault("مقفلة", pin, "س1؟", "ج1", "Q2?", "A2")
        // no unlock on purpose
        val uri = register("photo.jpg", JPEG)

        val summary = media.importMedia(vaultId, listOf(uri)) { _, _ -> }

        assertEquals(0, summary.imported)
        assertEquals(1, summary.failed)
        assertTrue(media.observeMedia(vaultId).first().isEmpty())
    }

    @Test
    fun mixedBatchReportsImportedAndFailedSeparately() = runTest {
        val vaultId = unlockedVault()
        val good = register("photo.jpg", JPEG)
        val bad = register("doc.pdf", "%PDF-1.4 not media".toByteArray())

        val summary = media.importMedia(vaultId, listOf(good, bad)) { _, _ -> }

        assertEquals(1, summary.imported)
        assertEquals(1, summary.failed)
        assertEquals(listOf(good), summary.importedUris)
    }
}
