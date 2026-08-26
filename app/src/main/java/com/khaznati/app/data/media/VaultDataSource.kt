package com.khaznati.app.data.media

import androidx.media3.common.C
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import com.khaznati.app.data.crypto.EncryptedFileStore
import com.khaznati.core.security.AesGcmCrypto
import java.io.File
import java.io.RandomAccessFile

/**
 * Seekable read-only DataSource that decrypts KHZT chunks on demand so ExoPlayer
 * can stream arbitrarily large encrypted videos/audio with ~1 MB working memory.
 *
 * One instance per playback (one file). The decrypted chunk buffer holds a single
 * plaintext chunk at a time; seeking re-decrypts the target chunk (GCM keeps this
 * cheap) — trading a little CPU for a small memory footprint, exactly what the
 * low-device budget calls for.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class VaultDataSource(
    private val fileStore: EncryptedFileStore,
    private val vaultId: Long,
    private val relativePath: String,
) : BaseDataSource(/* isNetwork = */ false) {

    private var raf: RandomAccessFile? = null
    private var header: AesGcmCrypto.Header? = null
    private var contentLength: Long = -1L
    private var absolutePosition: Long = 0
    private var loadedChunkIndex: Long = -1
    private var chunkPlain: ByteArray? = null
    private var positionInChunk: Int = 0

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        val file: File = fileStore.fileFor(vaultId, relativePath)
        if (!file.exists()) throw java.io.FileNotFoundException("Vault blob missing")
        val access = RandomAccessFile(file, "r")
        raf = access

        val headerBytes = ByteArray(AesGcmCrypto.HEADER_LENGTH)
        access.readFully(headerBytes)
        header = AesGcmCrypto.readHeader(headerBytes)
        val payloadSize = access.length() - AesGcmCrypto.HEADER_LENGTH
        contentLength = AesGcmCrypto.plaintextLengthFor(payloadSize)

        val start = dataSpec.position
        if (start > 0) seekTo(start)
        transferStarted(dataSpec)
        return if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.length else contentLength - start
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (absolutePosition >= contentLength) return C.RESULT_END_OF_INPUT
        ensureChunkLoaded()
        val plain = chunkPlain ?: return C.RESULT_END_OF_INPUT
        val available = plain.size - positionInChunk
        if (available <= 0) {
            if (plain.isEmpty()) return C.RESULT_END_OF_INPUT
            // move to the next chunk boundary and reload
            seekTo((loadedChunkIndex + 1) * AesGcmCrypto.CHUNK_SIZE)
            return read(buffer, offset, length)
        }
        val toRead = minOf(length, available, (contentLength - absolutePosition).toInt())
        System.arraycopy(plain, positionInChunk, buffer, offset, toRead)
        positionInChunk += toRead
        absolutePosition += toRead
        bytesTransferred(toRead)
        return toRead
    }

    override fun getUri(): android.net.Uri? = null

    override fun close() {
        chunkPlain = null
        loadedChunkIndex = -1
        runCatching { raf?.close() }
        raf = null
    }

    private fun seekTo(position: Long) {
        absolutePosition = position.coerceIn(0, contentLength)
        loadedChunkIndex = -1
        chunkPlain = null
        positionInChunk = 0
    }

    private fun ensureChunkLoaded() {
        val index = absolutePosition / AesGcmCrypto.CHUNK_SIZE
        if (index == loadedChunkIndex && chunkPlain != null) {
            positionInChunk = (absolutePosition % AesGcmCrypto.CHUNK_SIZE).toInt()
            return
        }
        val access = raf ?: throw IllegalStateException("DataSource not open")
        val hdr = header ?: throw IllegalStateException("Header not read")
        val key = fileStore.requireKeyForPlayback(vaultId)
        val encChunkSize = AesGcmCrypto.CHUNK_SIZE + AesGcmCrypto.TAG_BYTES
        val fileOffset = AesGcmCrypto.HEADER_LENGTH + index * encChunkSize
        access.seek(fileOffset)
        val remainingPayload = access.length() - fileOffset
        val readLen = minOf(encChunkSize.toLong(), remainingPayload).toInt()
        if (readLen <= 0) {
            chunkPlain = ByteArray(0)
            loadedChunkIndex = index
            positionInChunk = 0
            return
        }
        val cipherChunk = ByteArray(readLen)
        access.readFully(cipherChunk)
        chunkPlain = AesGcmCrypto.decryptChunk(cipherChunk, readLen, key, hdr, index)
        loadedChunkIndex = index
        positionInChunk = (absolutePosition % AesGcmCrypto.CHUNK_SIZE).toInt()
    }
}
