package com.khaznati.app.data.media

import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import com.khaznati.app.data.crypto.EncryptedFileStore
import okio.Buffer

/**
 * Coil data key for encrypted vault images (thumbnails and full-size frames).
 * Decryption happens in memory; Coil is configured WITHOUT a disk cache so
 * plaintext pixels are never written to storage.
 */
data class VaultImageRequest(
    val vaultId: Long,
    val relativePath: String,
    val maxBytes: Int = MAX_THUMB_BYTES,
) {
    companion object {
        const val MAX_THUMB_BYTES = 8 * 1024 * 1024
        const val MAX_FULL_BYTES = 512 * 1024 * 1024
    }
}

class VaultImageFetcher(
    private val request: VaultImageRequest,
    private val fileStore: EncryptedFileStore,
) : Fetcher {

    override suspend fun fetch(): FetchResult {
        val bytes = fileStore.decryptToBytes(request.vaultId, request.relativePath, request.maxBytes)
        return SourceFetchResult(
            source = ImageSource(source = Buffer().write(bytes), fileSystem = okio.FileSystem.SYSTEM),
            mimeType = "image/*",
            dataSource = DataSource.MEMORY,
        )
    }

    class Factory(
        private val fileStore: EncryptedFileStore,
    ) : Fetcher.Factory<VaultImageRequest> {
        override fun create(
            data: VaultImageRequest,
            options: Options,
            imageLoader: ImageLoader,
        ): Fetcher = VaultImageFetcher(data, fileStore)
    }
}
