package com.khaznati.app

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import coil3.request.crossfade
import com.khaznati.app.data.crypto.EncryptedFileStore
import com.khaznati.app.data.media.VaultImageFetcher
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class KhaznatiApplication : Application(), SingletonImageLoader.Factory {

    @Inject
    lateinit var encryptedFileStore: EncryptedFileStore

    /**
     * Coil configuration for a vault:
     * - NO disk cache (decrypted pixels must never touch storage).
     * - Memory cache capped at 15% of the app heap for large-library smoothness.
     * - Custom fetcher decrypts KHZT blobs in memory.
     */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, percent = 0.15)
                    .build()
            }
            .components {
                add(VaultImageFetcher.Factory(encryptedFileStore))
            }
            .crossfade(false)
            .build()
}
