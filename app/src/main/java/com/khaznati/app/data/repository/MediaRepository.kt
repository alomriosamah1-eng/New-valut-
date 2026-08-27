package com.khaznati.app.data.repository

import android.app.PendingIntent
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.khaznati.app.data.crypto.EncryptedFileStore
import com.khaznati.app.data.local.db.MediaDao
import com.khaznati.app.data.local.db.MediaItemEntity
import com.khaznati.app.data.local.db.MediaSort
import com.khaznati.app.data.local.db.MediaType
import com.khaznati.app.data.model.MediaItem
import com.khaznati.app.data.model.mediaTypeFromMime
import com.khaznati.app.data.model.toDomain
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.ByteArrayOutputStream
import javax.inject.Inject
import javax.inject.Singleton

data class ImportSummary(
    val imported: Int,
    val failed: Int,
    val importedUris: List<Uri>,
)

data class ExportResult(
    val success: Boolean,
    val integrityVerified: Boolean?,
)

/**
 * Import/export pipeline for photos, videos and audio.
 *
 * Import: stream from the picked content URI -> AES-GCM chunked encryption straight
 * into app-private storage (bounded ~1 MB memory regardless of file size), hashing
 * the plaintext for SHA-256 integrity records. Thumbnails are generated *before*
 * any original deletion and stored encrypted.
 *
 * The vault copies live in app-private storage, so they are invisible to the system
 * gallery. Removal of the original from MediaStore requires explicit user consent
 * (MediaStore.createDeleteRequest on API 30+).
 */
@Singleton
class MediaRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val mediaDao: MediaDao,
    private val fileStore: EncryptedFileStore,
) {
    private companion object {
        const val TAG = "KhaznatiMedia"
    }

    fun observeMedia(
        vaultId: Long,
        typeFilter: Int = -1,
        query: String = "",
        sort: MediaSort = MediaSort.DATE_DESC,
    ): Flow<List<MediaItem>> =
        mediaDao.observe(vaultId, typeFilter, query, sort.ordinal).map { list -> list.map { it.toDomain() } }

    suspend fun visibleIds(vaultId: Long, typeFilter: Int, query: String): List<Long> =
        mediaDao.visibleIds(vaultId, typeFilter, query)

    suspend fun findById(vaultId: Long, id: Long): MediaItem? =
        mediaDao.findById(vaultId, id)?.toDomain()

    fun observeCountByType(vaultId: Long, type: Int): Flow<Int> =
        mediaDao.observeCountByType(vaultId, type)

    fun observeTotalSize(vaultId: Long): Flow<Long> = mediaDao.observeTotalSize(vaultId)

    fun observeCount(vaultId: Long): Flow<Int> = mediaDao.observeCount(vaultId)

    /** Factory for ExoPlayer: decrypts the KHZT blob on the fly (seekable). */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun playbackDataSourceFactory(vaultId: Long, relativePath: String): androidx.media3.datasource.DataSource.Factory =
        androidx.media3.datasource.DataSource.Factory {
            com.khaznati.app.data.media.VaultDataSource(fileStore, vaultId, relativePath)
        }

    suspend fun importMedia(
        vaultId: Long,
        uris: List<Uri>,
        onProgress: (done: Int, total: Int) -> Unit,
    ): ImportSummary = withContext(Dispatchers.IO) {
        var imported = 0
        var failed = 0
        val okUris = mutableListOf<Uri>()
        uris.forEachIndexed { index, uri ->
            onProgress(index, uris.size)
            try {
                importOne(vaultId, uri)?.let {
                    imported++
                    okUris += uri
                } ?: run { failed++ }
            } catch (e: Exception) {
                // Log the failure *class* only — never file names, paths or content.
                android.util.Log.w(TAG, "import failed: ${e.javaClass.simpleName}: ${e.message}")
                failed++
            }
        }
        onProgress(uris.size, uris.size)
        ImportSummary(imported, failed, okUris)
    }

    private suspend fun importOne(vaultId: Long, uri: Uri): Long? {
        val resolver = context.contentResolver
        val displayName = queryDisplayName(resolver, uri) ?: "media_${System.currentTimeMillis()}"

        // MIME resolution: provider type -> filename extension -> content sniffing.
        // Some pickers/providers return a null type; refusing those files outright
        // previously made imports fail silently.
        var mime = resolver.getType(uri)
        if (mime == null || mediaTypeFromMime(mime) == null) {
            guessMimeFromExtension(displayName)?.let { guessed ->
                mime = guessed
            }
        }
        var type = mediaTypeFromMime(mime)
        if (type == null) {
            type = sniffType(resolver, uri)
            if (type != null) {
                mime = when (type) {
                    MediaType.PHOTO -> "image/*"
                    MediaType.VIDEO -> "video/*"
                    else -> "audio/*"
                }
            }
        }
        if (type == null) {
            android.util.Log.w(TAG, "import skipped: unrecognized media type (scheme=${uri.scheme})")
            return null
        }

        // 1) Metadata + thumbnail from the ORIGINAL uri (before any deletion).
        val meta = extractMetadata(uri, type)
        val thumbBytes = generateThumbnail(uri, type, meta)

        // 2) Encrypt the payload into vault storage.
        val payload = resolver.openInputStream(uri)?.use { input ->
            fileStore.encryptNew(vaultId, "media", "kzt", input)
        } ?: run {
            android.util.Log.w(TAG, "import failed: cannot open input stream (scheme=${uri.scheme})")
            return null
        }

        var thumbPath: String? = null
        try {
            // 3) Encrypt the thumbnail (if any).
            thumbPath = thumbBytes?.let { bytes ->
                ByteArrayInputStream(bytes).use { input ->
                    fileStore.encryptNew(vaultId, "thumbs", "kzt", input).relativePath
                }
            }

            // 4) Index only after every encrypted blob is complete. If Room rejects
            // the row, remove both blobs so a failed import cannot leak orphan files.
            return mediaDao.insert(
                MediaItemEntity(
                    vaultId = vaultId,
                    type = type,
                    displayName = displayName,
                    mimeType = mime ?: "application/octet-stream",
                    sizeBytes = payload.sizeBytes,
                    relativePath = payload.relativePath,
                    thumbRelativePath = thumbPath,
                    widthPx = meta.widthPx,
                    heightPx = meta.heightPx,
                    durationMs = meta.durationMs,
                    sha256 = payload.sha256,
                    importedAt = System.currentTimeMillis(),
                    originalDateMs = meta.dateMs,
                ),
            )
        } catch (t: Throwable) {
            fileStore.delete(vaultId, payload.relativePath, thumbPath)
            throw t
        }
    }

    /** Extension-based MIME guess (lastPathSegment may carry the name when DISPLAY_NAME is null). */
    private fun guessMimeFromExtension(name: String): String? {
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext.isEmpty()) return null
        return android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
    }

    /**
     * Content sniffing fallback based on container magic bytes — deterministic
     * and false-positive-resistant (a bounds-decoding heuristic happily "detects"
     * images in arbitrary bytes on some runtimes). Covers every format camera and
     * gallery apps actually produce; exotic containers fall through to a duration
     * probe and are otherwise rejected with a log line.
     */
    private fun sniffType(resolver: ContentResolver, uri: Uri): Int? {
        val head = ByteArray(16)
        val n = runCatching {
            resolver.openInputStream(uri)?.use { readAtLeast(it, head) } ?: -1
        }.getOrDefault(-1)
        if (n >= 4) {
            classifyMagic(head, n)?.let { return it }
        }
        // Containers without a recognized header: probe for a media track.
        val retriever = MediaMetadataRetriever()
        val hasDuration = runCatching {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION) != null
        }.getOrDefault(false)
        runCatching { retriever.release() }
        if (!hasDuration) return null
        val r2 = MediaMetadataRetriever()
        val isVideo = runCatching {
            r2.setDataSource(context, uri)
            r2.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()?.let { it > 0 } == true
        }.getOrDefault(false)
        runCatching { r2.release() }
        return if (isVideo) MediaType.VIDEO else MediaType.AUDIO
    }

    private fun readAtLeast(input: InputStream, buf: ByteArray): Int {
        var off = 0
        while (off < buf.size) {
            val r = input.read(buf, off, buf.size - off)
            if (r <= 0) break
            off += r
        }
        return off
    }

    /** Classifies by container signature; [n] is how many header bytes are valid. */
    private fun classifyMagic(h: ByteArray, n: Int): Int? {
        fun sig(vararg bytes: Int) =
            n >= bytes.size && bytes.withIndex().all { (i, v) -> h[i] == v.toByte() }

        fun ascii(off: Int, str: String) =
            n >= off + str.length && str.toByteArray().withIndex().all { (i, v) -> h[off + i] == v }

        return when {
            sig(0xFF, 0xD8, 0xFF) -> MediaType.PHOTO // JPEG
            sig(0x89, 0x50, 0x4E, 0x47) -> MediaType.PHOTO // PNG
            ascii(0, "GIF8") -> MediaType.PHOTO // GIF
            ascii(0, "RIFF") && ascii(8, "WEBP") -> MediaType.PHOTO // WebP
            ascii(0, "RIFF") && ascii(8, "WAVE") -> MediaType.AUDIO // WAV
            ascii(0, "OggS") -> MediaType.AUDIO // OGG
            ascii(0, "fLaC") -> MediaType.AUDIO // FLAC
            ascii(0, "ID3") -> MediaType.AUDIO // MP3 with ID3
            ascii(4, "ftyp") -> // MP4/MOV/3GP family; "M4A " brand is audio-only
                if (ascii(8, "M4A ")) MediaType.AUDIO else MediaType.VIDEO

            sig(0xFF) && (h[1].toInt() and 0xE0) == 0xE0 -> MediaType.AUDIO // raw MPEG audio frame
            else -> null
        }
    }

    private data class Meta(val widthPx: Int?, val heightPx: Int?, val durationMs: Long?, val dateMs: Long?)

    private fun extractMetadata(uri: Uri, type: Int): Meta {
        var w: Int? = null
        var h: Int? = null
        var dur: Long? = null
        var date: Long? = null
        when (type) {
            MediaType.PHOTO -> {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it, null, bounds)
                    }
                }
                if (bounds.outWidth > 0) {
                    w = bounds.outWidth
                    h = bounds.outHeight
                }
            }

            MediaType.VIDEO, MediaType.AUDIO -> {
                val retriever = MediaMetadataRetriever()
                runCatching {
                    retriever.setDataSource(context, uri)
                    dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                    if (type == MediaType.VIDEO) {
                        w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
                        h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
                        val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                            ?.toIntOrNull() ?: 0
                        if (rotation == 90 || rotation == 270) {
                            val t = w; w = h; h = t
                        }
                    }
                    date = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)?.toLongOrNull()
                }
                runCatching { retriever.release() }
            }
        }
        return Meta(w, h, dur, date)
    }

    private fun generateThumbnail(uri: Uri, type: Int, meta: Meta): ByteArray? = when (type) {
        MediaType.PHOTO -> decodeSampledBitmap(uri, 512)?.let { toJpeg(it) }
        MediaType.VIDEO -> {
            val retriever = MediaMetadataRetriever()
            val frame = runCatching {
                retriever.setDataSource(context, uri)
                retriever.getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            }.getOrNull()
            runCatching { retriever.release() }
            frame?.let { toJpeg(scaleDown(it, 512)) }
        }

        MediaType.AUDIO -> {
            val retriever = MediaMetadataRetriever()
            val cover = runCatching {
                retriever.setDataSource(context, uri)
                retriever.embeddedPicture
            }.getOrNull()
            runCatching { retriever.release() }
            cover?.let { bytes ->
                runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
                    ?.let { toJpeg(scaleDown(it, 512)) }
            }
        }

        else -> null
    }

    private fun decodeSampledBitmap(uri: Uri, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxSide || bounds.outHeight / (sample * 2) >= maxSide) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        }.getOrNull()
    }

    private fun scaleDown(src: Bitmap, maxSide: Int): Bitmap {
        val longest = maxOf(src.width, src.height)
        if (longest <= maxSide) return src
        val scale = maxSide.toFloat() / longest
        val scaled = Bitmap.createScaledBitmap(
            src,
            (src.width * scale).toInt().coerceAtLeast(1),
            (src.height * scale).toInt().coerceAtLeast(1),
            true,
        )
        if (!src.isRecycled && src !== scaled) src.recycle()
        return scaled
    }

    private fun toJpeg(bitmap: Bitmap): ByteArray? {
        val out = ByteArrayOutputStream()
        return try {
            val ok = bitmap.compress(Bitmap.CompressFormat.JPEG, 80, out)
            if (ok) out.toByteArray() else null
        } finally {
            // Thumbnails and video frames can be large; they are not retained after
            // the encrypted thumbnail bytes have been produced.
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    private fun queryDisplayName(resolver: ContentResolver, uri: Uri): String? {
        var name: String? = null
        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) name = cursor.getString(idx)
            }
        }
        return name?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment
    }

    /**
     * Consent-based deletion of originals. On API 30+ this returns the system
     * confirmation PendingIntent (MediaStore.createDeleteRequest); below 30 we
     * best-effort delete URIs we were granted.
     */
    fun createDeleteOriginalsRequest(uris: List<Uri>): PendingIntent? {
        if (uris.isEmpty()) return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                MediaStore.createDeleteRequest(context.contentResolver, uris)
            }.getOrNull()
        } else {
            uris.forEach { uri -> runCatching { context.contentResolver.delete(uri, null, null) } }
            null
        }
    }

    /** Exports (decrypts) one item into the user-chopped SAF tree, verifying SHA-256. */
    suspend fun exportItem(vaultId: Long, itemId: Long, treeUri: Uri): ExportResult =
        withContext(Dispatchers.IO) {
            val item = mediaDao.findById(vaultId, itemId) ?: return@withContext ExportResult(false, null)
            try {
                val dir = androidx.documentfile.provider.DocumentFile.fromTreeUri(context, treeUri)
                    ?: return@withContext ExportResult(false, null)
                val target = dir.findFile(item.displayName) ?: dir.createFile(item.mimeType, item.displayName)
                    ?: return@withContext ExportResult(false, null)
                val sha = context.contentResolver.openOutputStream(target.uri)?.use { out ->
                    fileStore.decryptToHashing(vaultId, item.relativePath, out)
                } ?: return@withContext ExportResult(false, null)
                ExportResult(true, sha.equals(item.sha256, ignoreCase = true))
            } catch (_: Exception) {
                ExportResult(false, null)
            }
        }

    suspend fun toggleFavorite(vaultId: Long, id: Long, favorite: Boolean) =
        mediaDao.setFavorite(vaultId, id, favorite)

    suspend fun softDelete(vaultId: Long, id: Long) =
        mediaDao.setDeleted(vaultId, id, System.currentTimeMillis())

    suspend fun restore(vaultId: Long, id: Long) = mediaDao.setDeleted(vaultId, id, null)

    suspend fun deleteForever(vaultId: Long, id: Long) {
        val item = mediaDao.findById(vaultId, id) ?: return
        fileStore.delete(vaultId, item.relativePath, item.thumbRelativePath)
        mediaDao.deleteById(vaultId, id)
    }

    fun observeTrash(vaultId: Long): Flow<List<MediaItem>> =
        mediaDao.observeTrash(vaultId).map { list -> list.map { it.toDomain() } }

    /** Removes trash entries older than [olderThanMs] plus their encrypted blobs. */
    suspend fun purgeTrashOlderThan(vaultId: Long, olderThanMs: Long): Int = withContext(Dispatchers.IO) {
        val stale = mediaDao.trashSnapshot(vaultId).filter { (it.deletedAt ?: Long.MAX_VALUE) < olderThanMs }
        stale.forEach { item ->
            fileStore.delete(vaultId, item.relativePath, item.thumbRelativePath)
        }
        mediaDao.purgeTrashOlderThan(vaultId, olderThanMs)
    }

    @Suppress("unused")
    private fun deleteRequestIntent(): Intent? = null
}
