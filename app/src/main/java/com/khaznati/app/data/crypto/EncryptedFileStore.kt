package com.khaznati.app.data.crypto

import android.content.Context
import com.khaznati.core.security.AesGcmCrypto
import com.khaznati.core.security.Checksums
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Encrypted file layout (app-private storage, never media-scanned):
 *
 *   filesDir/vaults/{vaultId}/media/{uuid}.kzt      encrypted media blobs
 *   filesDir/vaults/{vaultId}/thumbs/{uuid}.kzt     encrypted thumbnails
 *   filesDir/vaults/{vaultId}/docs/{uuid}.kzt       encrypted documents
 *
 * Because everything lives in app-private storage, vault copies are invisible to
 * the system gallery/MediaStore by construction. Decryption happens strictly
 * in-memory or into cacheDir/open (wiped on lock) for external viewers.
 */
@Singleton
class EncryptedFileStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val keyManager: VaultKeyManager,
) {

    fun vaultDir(vaultId: Long): File = File(context.filesDir, "vaults/$vaultId")

    /** Key access for the playback DataSource; throws when the vault is not unlocked. */
    fun requireKeyForPlayback(vaultId: Long): ByteArray = keyManager.requireKey(vaultId)

    /**
     * Resolves a vault-relative path without allowing traversal outside the vault.
     * Paths originate in Room, but the database itself is not a trust boundary.
     */
    fun fileFor(vaultId: Long, relativePath: String): File {
        require(relativePath.isNotBlank()) { "Vault-relative path must not be blank" }
        val root = vaultDir(vaultId).canonicalFile
        val candidate = File(root, relativePath).canonicalFile
        require(candidate.toPath().startsWith(root.toPath())) {
            "Vault-relative path escapes vault directory"
        }
        return candidate
    }

    /**
     * Encrypts [source] into a new blob under [subDir] and returns the vault-relative path.
     * Also returns the SHA-256 of the *plaintext* for later integrity verification.
     */
    fun encryptNew(vaultId: Long, subDir: String, extension: String, source: InputStream): EncryptResult {
        val key = keyManager.requireKey(vaultId)
        val dir = File(vaultDir(vaultId), subDir).apply { mkdirs() }
        val target = File(dir, "${java.util.UUID.randomUUID()}.$extension")
        val temp = File(dir, "${target.name}.tmp")
        try {
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            var plaintextBytes = 0L
            val hashing = object : InputStream() {
                override fun read(): Int = source.read().also {
                    if (it >= 0) {
                        digest.update(it.toByte())
                        plaintextBytes++
                    }
                }

                override fun read(b: ByteArray, off: Int, len: Int): Int =
                    source.read(b, off, len).also {
                        if (it > 0) {
                            digest.update(b, off, it)
                            plaintextBytes += it
                        }
                    }

                override fun close() = source.close()
            }
            temp.outputStream().use { out ->
                AesGcmCrypto.encryptStream(hashing, out, key)
            }
            if (!temp.renameTo(target)) error("Could not finalize encrypted file")
            return EncryptResult(
                relativePath = "$subDir/${target.name}",
                sha256 = Checksums.hex(digest.digest()),
                sizeBytes = plaintextBytes,
            )
        } catch (t: Throwable) {
            temp.delete()
            throw t
        }
    }

    /** Decrypts the blob at [relativePath] fully into memory (bounded by [maxBytes]). */
    fun decryptToBytes(vaultId: Long, relativePath: String, maxBytes: Int): ByteArray {
        val key = keyManager.requireKey(vaultId)
        val file = fileFor(vaultId, relativePath)
        if (!file.exists()) throw java.io.FileNotFoundException("Vault file missing")
        if (file.length() > maxBytes + 64) throw IllegalArgumentException("Blob exceeds size limit")
        val out = java.io.ByteArrayOutputStream()
        file.inputStream().use { input ->
            AesGcmCrypto.decryptStream(input, out, key)
        }
        return out.toByteArray()
    }

    /** Streaming decrypt into [out]; memory stays bounded for arbitrarily large files. */
    fun decryptTo(vaultId: Long, relativePath: String, out: OutputStream) {
        val key = keyManager.requireKey(vaultId)
        val file = fileFor(vaultId, relativePath)
        if (!file.exists()) throw java.io.FileNotFoundException("Vault file missing")
        file.inputStream().use { input ->
            AesGcmCrypto.decryptStream(input, out, key)
        }
    }

    /**
     * Streaming decrypt that also hashes the plaintext; returns the SHA-256 so export
     * can verify integrity against the value captured at import time.
     */
    fun decryptToHashing(vaultId: Long, relativePath: String, out: OutputStream): String {
        val key = keyManager.requireKey(vaultId)
        val file = fileFor(vaultId, relativePath)
        if (!file.exists()) throw java.io.FileNotFoundException("Vault file missing")
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        val hashingOut = object : OutputStream() {
            override fun write(b: Int) {
                digest.update(b.toByte()); out.write(b)
            }

            override fun write(b: ByteArray, off: Int, len: Int) {
                digest.update(b, off, len); out.write(b, off, len)
            }

            override fun flush() = out.flush()
            override fun close() = out.close()
        }
        file.inputStream().use { input ->
            AesGcmCrypto.decryptStream(input, hashingOut, key)
        }
        return Checksums.hex(digest.digest())
    }

    /** Random-access decrypted view used by media players and image loaders. */
    fun openDecrypted(vaultId: Long, relativePath: String): File {
        // Only used for the cache-open flow (documents); media uses DecryptDataSource.
        val out = File(context.cacheDir, "open").apply { mkdirs() }
        val target = File(out, relativePath.substringAfterLast('/').removeSuffix(".kzt"))
        target.outputStream().use { decryptTo(vaultId, relativePath, it) }
        return target
    }

    fun delete(vaultId: Long, vararg relativePaths: String?) {
        relativePaths.filterNotNull().forEach { path ->
            runCatching { fileFor(vaultId, path).delete() }
        }
    }

    fun deleteVault(vaultId: Long) {
        vaultDir(vaultId).deleteRecursively()
    }

    fun vaultStorageBytes(vaultId: Long): Long =
        vaultDir(vaultId).walkTopDown().filter { it.isFile }.sumOf { it.length() }

    fun wipeOpenCache() {
        runCatching { File(context.cacheDir, "open").deleteRecursively() }
    }

    data class EncryptResult(
        val relativePath: String,
        val sha256: String,
        val sizeBytes: Long,
    )
}
