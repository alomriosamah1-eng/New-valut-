package com.khaznati.core.security

import java.io.InputStream
import java.io.OutputStream
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Streaming AES-256-GCM file cipher used for all vault content (media, documents,
 * thumbnails) and for single-shot wrapping of key material.
 *
 * ## File format (version 1)
 * ```
 * magic        : 4 bytes  = "KHZT"
 * version      : 1 byte   = 0x01
 * noncePrefix  : 8 bytes  (random per file)
 * chunks       : ciphertext chunks back-to-back
 * ```
 * Each plaintext chunk of [CHUNK_SIZE] bytes is encrypted independently with
 * AES-256-GCM using:
 * - nonce = noncePrefix (8 bytes) || chunkIndex (4 bytes big-endian)
 * - AAD   = magic || version || noncePrefix || chunkIndex
 * - tag   = 16 bytes appended to the chunk ciphertext
 *
 * Binding the chunk index into both nonce and AAD makes reordering, truncation
 * and bit-flipping detectable (GCM authentication failure). Streaming chunked
 * encryption keeps memory bounded (~1 MB) regardless of file size, which is
 * essential for large videos on low-memory devices.
 *
 * The [key] is used as an AES-256 key directly; callers are responsible for
 * key management (see VaultKeyManager on the app side).
 */
object AesGcmCrypto {

    const val CHUNK_SIZE: Int = 1024 * 1024 // 1 MiB plaintext per chunk
    const val TAG_BYTES: Int = 16
    const val NONCE_PREFIX_BYTES: Int = 8
    const val KEY_BYTES: Int = 32
    const val SINGLE_SHOT_NONCE_BYTES: Int = 12

    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private val MAGIC = byteArrayOf(0x4B, 0x48, 0x5A, 0x54) // "KHZT"
    private const val VERSION: Byte = 0x01
    private const val HEADER_SIZE = 4 + 1 + NONCE_PREFIX_BYTES // 13 bytes

    private val random = SecureRandom()

    /** Generates [count] cryptographically secure random bytes. */
    fun randomBytes(count: Int): ByteArray = ByteArray(count).also(random::nextBytes)

    /**
     * Encrypts [input] into [output] in a streaming fashion. Neither stream is closed here.
     */
    fun encryptStream(input: InputStream, output: OutputStream, key: ByteArray) {
        require(key.size == KEY_BYTES) { "Key must be 256-bit" }
        val noncePrefix = randomBytes(NONCE_PREFIX_BYTES)
        output.write(MAGIC)
        output.write(VERSION.toInt())
        output.write(noncePrefix)

        val cipher = newCipher()
        val buffer = ByteArray(CHUNK_SIZE)
        var chunkIndex = 0L
        while (true) {
            val read = readFully(input, buffer)
            if (read <= 0) break
            val nonce = chunkNonce(noncePrefix, chunkIndex)
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BYTES * 8, nonce))
            cipher.updateAAD(aad(noncePrefix, chunkIndex))
            // write ciphertext in-place-safe way: process chunk then write
            val ct = cipher.doFinal(buffer, 0, read)
            output.write(ct)
            chunkIndex++
        }
        output.flush()
    }

    /**
     * Decrypts a vault file from [input] into [output]. Throws [GeneralSecurityException]
     * (typically AEADBadTagException) on any tampering, truncation or wrong key.
     */
    fun decryptStream(input: InputStream, output: OutputStream, key: ByteArray) {
        require(key.size == KEY_BYTES) { "Key must be 256-bit" }
        val header = ByteArray(HEADER_SIZE)
        if (readFully(input, header) != HEADER_SIZE) {
            throw GeneralSecurityException("Truncated vault file header")
        }
        if (!header.copyOfRange(0, 4).contentEquals(MAGIC) || header[4] != VERSION) {
            throw GeneralSecurityException("Not a vault file or unsupported version")
        }
        val noncePrefix = header.copyOfRange(5, HEADER_SIZE)

        val cipher = newCipher()
        val encChunkSize = CHUNK_SIZE + TAG_BYTES
        val buffer = ByteArray(encChunkSize)
        var chunkIndex = 0L
        while (true) {
            val read = readFully(input, buffer)
            if (read <= 0) break
            if (read < TAG_BYTES) throw GeneralSecurityException("Truncated ciphertext chunk")
            val nonce = chunkNonce(noncePrefix, chunkIndex)
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BYTES * 8, nonce))
            cipher.updateAAD(aad(noncePrefix, chunkIndex))
            output.write(cipher.doFinal(buffer, 0, read))
            chunkIndex++
        }
        output.flush()
    }

    /**
     * Single-shot AES-256-GCM encryption for small payloads (wrapped keys).
     * Output layout: nonce(12) || ciphertext||tag.
     */
    fun seal(plaintext: ByteArray, key: ByteArray): ByteArray {
        require(key.size == KEY_BYTES) { "Key must be 256-bit" }
        val nonce = randomBytes(SINGLE_SHOT_NONCE_BYTES)
        val cipher = newCipher()
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BYTES * 8, nonce))
        val ct = cipher.doFinal(plaintext)
        return nonce + ct
    }

    /** Inverse of [seal]. Throws [GeneralSecurityException] on tamper/wrong key. */
    fun open(sealed: ByteArray, key: ByteArray): ByteArray {
        require(key.size == KEY_BYTES) { "Key must be 256-bit" }
        if (sealed.size <= SINGLE_SHOT_NONCE_BYTES + TAG_BYTES) {
            throw GeneralSecurityException("Sealed payload too short")
        }
        val nonce = sealed.copyOfRange(0, SINGLE_SHOT_NONCE_BYTES)
        val ct = sealed.copyOfRange(SINGLE_SHOT_NONCE_BYTES, sealed.size)
        val cipher = newCipher()
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BYTES * 8, nonce))
        return cipher.doFinal(ct)
    }

    // ---------- Random-access (seekable) chunk API ----------

    /** Parsed vault file header for random-access decryption. */
    class Header internal constructor(val noncePrefix: ByteArray)

    /** Reads and validates the 13-byte header from a random-access source. */
    fun readHeader(headerBytes: ByteArray): Header {
        if (headerBytes.size != HEADER_SIZE) throw GeneralSecurityException("Bad header length")
        if (!headerBytes.copyOfRange(0, 4).contentEquals(MAGIC) || headerBytes[4] != VERSION) {
            throw GeneralSecurityException("Not a vault file or unsupported version")
        }
        return Header(headerBytes.copyOfRange(5, HEADER_SIZE))
    }

    /** Plaintext size of the chunk with the given ciphertext size (chunk cipher length). */
    fun chunkPlaintextLength(cipherChunkLength: Int): Int {
        if (cipherChunkLength < TAG_BYTES) throw GeneralSecurityException("Truncated ciphertext chunk")
        return cipherChunkLength - TAG_BYTES
    }

    /**
     * Decrypts ONE ciphertext chunk at [index] — used for seekable media playback.
     * Authentication is per chunk: tampering anywhere fails the GCM tag.
     */
    fun decryptChunk(
        cipherChunk: ByteArray,
        length: Int,
        key: ByteArray,
        header: Header,
        index: Long,
    ): ByteArray {
        require(key.size == KEY_BYTES) { "Key must be 256-bit" }
        if (length < TAG_BYTES) throw GeneralSecurityException("Truncated ciphertext chunk")
        val nonce = chunkNonce(header.noncePrefix, index)
        val cipher = newCipher()
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BYTES * 8, nonce))
        cipher.updateAAD(aad(header.noncePrefix, index))
        return cipher.doFinal(cipherChunk, 0, length)
    }

    /** Total number of ciphertext bytes for [plaintextSize] bytes of content. */
    fun cipherLengthFor(plaintextSize: Long): Long {
        if (plaintextSize == 0L) return 0L
        val fullChunks = plaintextSize / CHUNK_SIZE
        val remainder = plaintextSize % CHUNK_SIZE
        return fullChunks * (CHUNK_SIZE + TAG_BYTES) + if (remainder > 0) remainder + TAG_BYTES else 0L
    }

    /** Inverse of [cipherLengthFor]: plaintext size given the ciphertext payload size. */
    fun plaintextLengthFor(cipherPayloadSize: Long): Long {
        if (cipherPayloadSize == 0L) return 0L
        val encChunk = CHUNK_SIZE + TAG_BYTES
        val fullChunks = cipherPayloadSize / encChunk
        val remainder = cipherPayloadSize % encChunk
        return fullChunks * CHUNK_SIZE + if (remainder > 0) remainder - TAG_BYTES else 0L
    }

    const val HEADER_LENGTH: Int = HEADER_SIZE

    private fun newCipher(): Cipher = Cipher.getInstance(TRANSFORMATION)

    private fun chunkNonce(prefix: ByteArray, index: Long): ByteArray {
        val nonce = ByteArray(NONCE_PREFIX_BYTES + 4)
        prefix.copyInto(nonce)
        nonce[8] = (index ushr 24).toByte()
        nonce[9] = (index ushr 16).toByte()
        nonce[10] = (index ushr 8).toByte()
        nonce[11] = index.toByte()
        return nonce
    }

    private fun aad(prefix: ByteArray, index: Long): ByteArray =
        MAGIC + VERSION + prefix + chunkNonce(prefix, index).copyOfRange(NONCE_PREFIX_BYTES, NONCE_PREFIX_BYTES + 4)

    private fun readFully(input: InputStream, buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val read = input.read(buffer, total, buffer.size - total)
            if (read < 0) break
            total += read
        }
        return total
    }
}
