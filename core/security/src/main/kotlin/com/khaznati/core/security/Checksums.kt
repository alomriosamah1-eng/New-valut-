package com.khaznati.core.security

import java.io.InputStream
import java.security.MessageDigest

/** Streaming SHA-256 helpers used for import/export integrity verification. */
object Checksums {

    private const val BUFFER_SIZE = 64 * 1024

    /** Computes the SHA-256 of [input] without closing it. */
    fun sha256Hex(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BUFFER_SIZE)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
        return digest.digest().toHex()
    }

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

    /** Hex-encodes an already-computed digest (avoids accidental double hashing). */
    fun hex(digestBytes: ByteArray): String = digestBytes.toHex()

    fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
