package com.zuraruldev.mikusongstracker.data.art

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import androidx.core.content.ContextCompat
import com.zuraruldev.mikusongstracker.data.db.ArtCacheEntity
import com.zuraruldev.mikusongstracker.data.db.StatsDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import kotlin.math.roundToInt

private const val MAX_ART_EDGE_PX = 1024
private const val WEBP_QUALITY = 90
private const val MIN_HIGH_RES_EDGE_PX = 256
private const val UPGRADE_THRESHOLD_EDGE_PX = 512
private const val MAX_IMAGE_BYTES = 4 * 1024 * 1024 // 4 MB
private const val REMOTE_TIMEOUT_MS = 5_000
private const val STREAM_BUFFER_SIZE = 8 * 1024

/**
 * Fetches remote cover-art bitmaps for HTTPS album-art URIs.
 */
interface RemoteArtFetcher {
    suspend fun fetchBitmap(url: String): Bitmap?
}

/**
 * Default [RemoteArtFetcher] using [HttpURLConnection] restricted to HTTPS with
 * 5-second connect/read timeouts and a 4 MB response ceiling to protect memory.
 */
class HttpRemoteArtFetcher(
    private val connectTimeoutMs: Int = REMOTE_TIMEOUT_MS,
    private val readTimeoutMs: Int = REMOTE_TIMEOUT_MS,
    private val maxBytes: Int = MAX_IMAGE_BYTES,
) : RemoteArtFetcher {
    override suspend fun fetchBitmap(url: String): Bitmap? = withContext(Dispatchers.IO) {
        val trimmed = url.trim()
        val parsedUri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return@withContext null
        if (!parsedUri.scheme.equals("https", ignoreCase = true)) {
            return@withContext null
        }

        val parsedUrl = runCatching { URL(trimmed) }.getOrNull() ?: return@withContext null
        if (!parsedUrl.protocol.equals("https", ignoreCase = true)) {
            return@withContext null
        }

        var connection: HttpURLConnection? = null
        try {
            connection = (parsedUrl.openConnection() as? HttpURLConnection) ?: return@withContext null
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = readTimeoutMs
            connection.instanceFollowRedirects = true
            connection.doInput = true
            connection.setRequestProperty("User-Agent", "MikuSongsTracker/1.0")

            val status = connection.responseCode
            if (status !in 200..299) {
                return@withContext null
            }
            // Reject any redirect that left HTTPS.
            if (!connection.url.protocol.equals("https", ignoreCase = true)) {
                return@withContext null
            }
            if (connection.contentLengthLong > maxBytes) {
                return@withContext null
            }

            val bytes = connection.inputStream.use { stream ->
                readStreamBounded(stream, maxBytes)
            } ?: return@withContext null

            decodeSampledBitmapFromBytes(bytes, MAX_ART_EDGE_PX)
        } catch (_: OutOfMemoryError) {
            null
        } finally {
            connection?.disconnect()
        }
    }
}

/**
 * Inputs for resolving and caching cover art for a tracked song.
 */
data class CoverArtRequest(
    val trackKey: String,
    val albumKey: String?,
    val inlineBitmap: Bitmap?,
    val notificationLargeIcon: Bitmap?,
    val artUri: String?,
    val title: String,
    val artist: String,
)

/**
 * 4-tier offline-safe cover art caching pipeline storing up to 1024px WebP artwork in `filesDir/art/`.
 *
 * Resolution prefers high-resolution sources (>= 256px short edge) before tiny icons:
 * 1. High-resolution inline metadata bitmap (`ALBUM_ART` / `ART`)
 * 2. `content://` URI or local `MediaStore` audio file (`MediaMetadataRetriever.getEmbeddedPicture()`,
 *    then `loadThumbnail(1024x1024)`, then legacy album art URI)
 * 3. `https://` URI via [RemoteArtFetcher]
 * 4. Low-resolution fallback (`inlineBitmap < 256px` / `notificationLargeIcon` / small URI thumbnail)
 * 5. `null` (caller renders bundled high-res Miku art fallback)
 *
 * Cached files smaller than 512px are automatically upgraded when a higher-resolution source arrives.
 */
class CoverArtRepository(
    private val context: Context,
    private val statsDao: StatsDao,
    private val remoteFetcher: RemoteArtFetcher = HttpRemoteArtFetcher(),
) {
    /**
     * Returns the app-private directory where cached WebP cover art files live.
     */
    fun artDirectory(): File = File(context.filesDir, "art")

    /**
     * Resolves, downscales, and caches cover art for [request], upgrading an existing cached file
     * if it is below [UPGRADE_THRESHOLD_EDGE_PX] and a sharper source is available.
     * Returns the saved file path, or `null` when unavailable or offline.
     */
    suspend fun cacheArtIfNeeded(request: CoverArtRequest): String? = withContext(Dispatchers.IO) {
        if (request.trackKey.isBlank()) return@withContext null

        val targetFile = targetFileFor(request.trackKey)
        val existingCache = statsDao.getArtCache(request.trackKey)
        val existingFile = existingCache?.let { File(it.filePath) }
            ?.takeIf { it.exists() && it.length() > 0L }
            ?: targetFile.takeIf { it.exists() && it.length() > 0L }

        val existingMinEdge = existingFile?.let { readImageMinEdgePx(it) } ?: 0
        if (existingFile != null && existingMinEdge >= UPGRADE_THRESHOLD_EDGE_PX) {
            val existingPath = existingFile.absolutePath
            if (existingCache == null || existingCache.filePath != existingPath) {
                statsDao.upsertArtCache(
                    ArtCacheEntity(
                        cacheKey = request.trackKey,
                        filePath = existingPath,
                        updatedAtEpochMs = System.currentTimeMillis(),
                    ),
                )
            }
            linkOrUpgradeAlbumKey(request.albumKey, existingPath, existingMinEdge)
            return@withContext existingPath
        }

        val resolved = resolveBitmap(request)
        if (resolved == null) {
            if (existingFile != null) {
                val existingPath = existingFile.absolutePath
                linkOrUpgradeAlbumKey(request.albumKey, existingPath, existingMinEdge)
                return@withContext existingPath
            }
            return@withContext null
        }

        val newMinEdge = minOf(resolved.bitmap.width, resolved.bitmap.height)
        if (existingFile != null && newMinEdge <= existingMinEdge) {
            if (resolved.ownedByRepository && !resolved.bitmap.isRecycled) {
                resolved.bitmap.recycle()
            }
            val existingPath = existingFile.absolutePath
            linkOrUpgradeAlbumKey(request.albumKey, existingPath, existingMinEdge)
            return@withContext existingPath
        }

        val savedPath = try {
            writeDownscaledWebpAtomically(resolved.bitmap, targetFile)
        } finally {
            if (resolved.ownedByRepository && !resolved.bitmap.isRecycled) {
                resolved.bitmap.recycle()
            }
        } ?: return@withContext existingFile?.absolutePath

        val savedMinEdge = readImageMinEdgePx(File(savedPath)).takeIf { it > 0 } ?: newMinEdge
        val now = System.currentTimeMillis()
        statsDao.upsertArtCache(
            ArtCacheEntity(
                cacheKey = request.trackKey,
                filePath = savedPath,
                updatedAtEpochMs = now,
            ),
        )
        linkOrUpgradeAlbumKey(request.albumKey, savedPath, savedMinEdge)
        savedPath
    }

    private suspend fun linkOrUpgradeAlbumKey(albumKey: String?, filePath: String, candidateMinEdge: Int) {
        val normalizedAlbumKey = albumKey?.takeIf { it.isNotBlank() } ?: return
        val existingAlbum = statsDao.getArtCache(normalizedAlbumKey)
        val existingAlbumFile = existingAlbum?.let { File(it.filePath) }
            ?.takeIf { it.exists() && it.length() > 0L }
        val existingAlbumMinEdge = existingAlbumFile?.let { readImageMinEdgePx(it) } ?: 0

        // Avoid polluting album artwork with tiny icons unless no album artwork exists at all,
        // and always upgrade album artwork when a sharper image arrives.
        val shouldUpsert = when {
            existingAlbumFile == null -> candidateMinEdge >= MIN_HIGH_RES_EDGE_PX || candidateMinEdge > 0
            else -> candidateMinEdge > existingAlbumMinEdge && candidateMinEdge >= MIN_HIGH_RES_EDGE_PX
        }
        if (shouldUpsert) {
            statsDao.upsertArtCache(
                ArtCacheEntity(
                    cacheKey = normalizedAlbumKey,
                    filePath = filePath,
                    updatedAtEpochMs = System.currentTimeMillis(),
                ),
            )
        }
    }

    private suspend fun resolveBitmap(request: CoverArtRequest): ResolvedBitmap? {
        var bestFallback: ResolvedBitmap? = null
        fun considerFallback(candidate: ResolvedBitmap?) {
            if (candidate == null) return
            val current = bestFallback
            if (current == null) {
                bestFallback = candidate
                return
            }
            val candidateMin = minOf(candidate.bitmap.width, candidate.bitmap.height)
            val currentMin = minOf(current.bitmap.width, current.bitmap.height)
            if (candidateMin > currentMin) {
                if (current.ownedByRepository && !current.bitmap.isRecycled) {
                    current.bitmap.recycle()
                }
                bestFallback = candidate
            } else if (candidate.ownedByRepository && !candidate.bitmap.isRecycled) {
                candidate.bitmap.recycle()
            }
        }

        fun returnHighResOrFallback(candidate: ResolvedBitmap?): ResolvedBitmap? {
            if (candidate == null) return null
            if (minOf(candidate.bitmap.width, candidate.bitmap.height) >= MIN_HIGH_RES_EDGE_PX) {
                bestFallback?.let { fb ->
                    if (fb.ownedByRepository && !fb.bitmap.isRecycled) fb.bitmap.recycle()
                }
                return candidate
            }
            considerFallback(candidate)
            return null
        }

        // Tier 1 (high-res only): Inline album/track metadata bitmap >= 256px.
        validBitmapOrNull(request.inlineBitmap)?.let { inline ->
            returnHighResOrFallback(ResolvedBitmap(inline, ownedByRepository = false))?.let { return it }
        }

        // Tier 2: content:// URI or local MediaStore embedded art (when storage permission is granted).
        val uriString = request.artUri?.trim().orEmpty()
        if (uriString.isNotEmpty() && uriSchemeEquals(uriString, "content")) {
            decodeContentUriBitmap(Uri.parse(uriString))?.let { contentBitmap ->
                returnHighResOrFallback(ResolvedBitmap(contentBitmap, ownedByRepository = true))?.let { return it }
            }
        }
        if (hasAudioStoragePermission()) {
            queryMediaStoreAlbumArt(request.title, request.artist)?.let { mediaStoreBitmap ->
                returnHighResOrFallback(ResolvedBitmap(mediaStoreBitmap, ownedByRepository = true))?.let { return it }
            }
        }

        // Tier 3: HTTPS remote art URI via RemoteArtFetcher.
        if (uriString.isNotEmpty() && uriSchemeEquals(uriString, "https")) {
            val remoteBitmap = try {
                remoteFetcher.fetchBitmap(uriString)
            } catch (_: IOException) {
                null
            } catch (_: SecurityException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            } catch (_: OutOfMemoryError) {
                null
            }
            validBitmapOrNull(remoteBitmap)?.let { fetched ->
                returnHighResOrFallback(ResolvedBitmap(fetched, ownedByRepository = false))?.let { return it }
            }
        }

        // Tier 4 (low-res fallback): Notification large icon or any < 256px bitmap collected above.
        validBitmapOrNull(request.notificationLargeIcon)?.let { notifIcon ->
            considerFallback(ResolvedBitmap(notifIcon, ownedByRepository = false))
        }

        return bestFallback
    }

    private fun validBitmapOrNull(bitmap: Bitmap?): Bitmap? =
        bitmap?.takeIf { !it.isRecycled && it.width > 0 && it.height > 0 }

    private fun decodeContentUriBitmap(uri: Uri): Bitmap? = try {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            val bytes = readStreamBounded(stream, MAX_IMAGE_BYTES) ?: return null
            decodeSampledBitmapFromBytes(bytes, MAX_ART_EDGE_PX)
        }
    } catch (_: SecurityException) {
        null
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: OutOfMemoryError) {
        null
    }

    private fun hasAudioStoragePermission(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }

    private fun queryMediaStoreAlbumArt(title: String, artist: String): Bitmap? {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return null
        val cleanArtist = artist.trim()

        // Try exact title + artist first, then fall back to title-only if player artist formatting differs.
        if (cleanArtist.isNotEmpty()) {
            queryMediaStoreBySelection(
                selection = "${MediaStore.Audio.Media.TITLE} = ? COLLATE NOCASE AND ${MediaStore.Audio.Media.ARTIST} = ? COLLATE NOCASE",
                selectionArgs = arrayOf(cleanTitle, cleanArtist),
            )?.let { return it }
        }
        return queryMediaStoreBySelection(
            selection = "${MediaStore.Audio.Media.TITLE} = ? COLLATE NOCASE",
            selectionArgs = arrayOf(cleanTitle),
        )
    }

    private fun queryMediaStoreBySelection(selection: String, selectionArgs: Array<String>): Bitmap? {
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.ALBUM_ID,
        )
        return try {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                null,
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(MediaStore.Audio.Media._ID)
                val albumIdIdx = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID)
                var bestFallback: Bitmap? = null

                while (cursor.moveToNext()) {
                    val audioId = if (idIdx >= 0) cursor.getLong(idIdx) else -1L
                    val albumId = if (albumIdIdx >= 0) cursor.getLong(albumIdIdx) else -1L
                    val audioUri = if (audioId > 0L) {
                        ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, audioId)
                    } else {
                        null
                    }

                    // Prefer full embedded cover art straight from the audio file (MP3/FLAC).
                    if (audioUri != null) {
                        decodeEmbeddedPicture(audioUri)?.let { embedded ->
                            if (minOf(embedded.width, embedded.height) >= MIN_HIGH_RES_EDGE_PX) {
                                if (bestFallback != null && !bestFallback.isRecycled) bestFallback.recycle()
                                return@use embedded
                            }
                            bestFallback = pickSharperBitmap(bestFallback, embedded)
                        }
                    }

                    // Next try Android 10+ loadThumbnail at full MAX_ART_EDGE_PX.
                    if (audioUri != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        runCatching {
                            context.contentResolver.loadThumbnail(
                                audioUri,
                                Size(MAX_ART_EDGE_PX, MAX_ART_EDGE_PX),
                                null,
                            )
                        }.getOrNull()?.let { thumb ->
                            if (minOf(thumb.width, thumb.height) >= MIN_HIGH_RES_EDGE_PX) {
                                if (bestFallback != null && !bestFallback.isRecycled) bestFallback.recycle()
                                return@use thumb
                            }
                            bestFallback = pickSharperBitmap(bestFallback, thumb)
                        }
                    }

                    // Final MediaStore fallback: legacy albumart URI.
                    if (albumId > 0L) {
                        val albumArtUri = ContentUris.withAppendedId(ALBUM_ART_BASE_URI, albumId)
                        decodeContentUriBitmap(albumArtUri)?.let { legacy ->
                            if (minOf(legacy.width, legacy.height) >= MIN_HIGH_RES_EDGE_PX) {
                                if (bestFallback != null && !bestFallback.isRecycled) bestFallback.recycle()
                                return@use legacy
                            }
                            bestFallback = pickSharperBitmap(bestFallback, legacy)
                        }
                    }
                }
                bestFallback
            }
        } catch (_: SecurityException) {
            null
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    private fun decodeEmbeddedPicture(audioUri: Uri): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, audioUri)
            val bytes = retriever.embeddedPicture ?: return null
            if (bytes.size > MAX_IMAGE_BYTES) return null
            decodeSampledBitmapFromBytes(bytes, MAX_ART_EDGE_PX)
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: RuntimeException) {
            null
        } catch (_: OutOfMemoryError) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun pickSharperBitmap(current: Bitmap?, candidate: Bitmap): Bitmap {
        if (current == null || current.isRecycled) return candidate
        val currentMin = minOf(current.width, current.height)
        val candidateMin = minOf(candidate.width, candidate.height)
        return if (candidateMin > currentMin) {
            current.recycle()
            candidate
        } else {
            candidate.recycle()
            current
        }
    }

    private fun readImageMinEdgePx(file: File): Int {
        if (!file.exists() || file.length() == 0L) return 0
        return try {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, opts)
            if (opts.outWidth > 0 && opts.outHeight > 0) minOf(opts.outWidth, opts.outHeight) else 0
        } catch (_: Throwable) {
            0
        }
    }

    private fun writeDownscaledWebpAtomically(source: Bitmap, targetFile: File): String? {
        val dir = artDirectory()
        if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) {
            return null
        }

        val tempFile = File(dir, "${targetFile.name}.${System.nanoTime()}.tmp")
        var softwareSource: Bitmap? = null
        var scaled: Bitmap? = null
        return try {
            softwareSource = ensureSoftwareBitmap(source) ?: return null
            scaled = downscaleIfNeeded(softwareSource, MAX_ART_EDGE_PX)
            val compressed = FileOutputStream(tempFile).use { output ->
                scaled.compress(webpCompressFormat(), WEBP_QUALITY, output)
            }
            if (!compressed || !tempFile.exists() || tempFile.length() == 0L) {
                return null
            }
            if (!moveAtomically(tempFile, targetFile)) {
                return null
            }
            targetFile.absolutePath
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalStateException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: OutOfMemoryError) {
            null
        } finally {
            if (scaled != null && scaled !== softwareSource && !scaled.isRecycled) {
                scaled.recycle()
            }
            if (softwareSource != null && softwareSource !== source && !softwareSource.isRecycled) {
                softwareSource.recycle()
            }
            if (tempFile.exists()) {
                tempFile.delete()
            }
        }
    }

    private fun ensureSoftwareBitmap(source: Bitmap): Bitmap? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && source.config == Bitmap.Config.HARDWARE) {
            source.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            source
        }

    private fun downscaleIfNeeded(source: Bitmap, maxEdgePx: Int): Bitmap {
        val width = source.width
        val height = source.height
        val maxEdge = maxOf(width, height)
        if (maxEdge <= maxEdgePx) return source

        val scale = maxEdgePx.toFloat() / maxEdge.toFloat()
        val targetWidth = (width * scale).roundToInt().coerceIn(1, maxEdgePx)
        val targetHeight = (height * scale).roundToInt().coerceIn(1, maxEdgePx)
        return Bitmap.createScaledBitmap(source, targetWidth, targetHeight, true)
    }

    private fun moveAtomically(tempFile: File, targetFile: File): Boolean {
        if (tempFile.renameTo(targetFile)) {
            return true
        }
        return runCatching {
            Files.move(
                tempFile.toPath(),
                targetFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
            true
        }.getOrElse {
            if (targetFile.exists()) {
                targetFile.delete()
            }
            tempFile.renameTo(targetFile)
        }
    }

    private fun webpCompressFormat(): Bitmap.CompressFormat =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }

    private fun targetFileFor(trackKey: String): File =
        File(artDirectory(), "${sha256Hex(trackKey)}.webp")

    private fun uriSchemeEquals(uriString: String, expectedScheme: String): Boolean =
        runCatching { Uri.parse(uriString).scheme.equals(expectedScheme, ignoreCase = true) }
            .getOrDefault(false)

    private data class ResolvedBitmap(
        val bitmap: Bitmap,
        val ownedByRepository: Boolean,
    )

    companion object {
        private val ALBUM_ART_BASE_URI: Uri = Uri.parse("content://media/external/audio/albumart")
    }
}

private fun readStreamBounded(stream: InputStream, maxBytes: Int): ByteArray? {
    val buffer = ByteArray(STREAM_BUFFER_SIZE)
    val output = ByteArrayOutputStream()
    var totalRead = 0
    while (true) {
        val read = stream.read(buffer)
        if (read == -1) break
        totalRead += read
        if (totalRead > maxBytes) {
            return null
        }
        output.write(buffer, 0, read)
    }
    return output.toByteArray()
}

private fun decodeSampledBitmapFromBytes(bytes: ByteArray, maxEdgePx: Int): Bitmap? {
    if (bytes.isEmpty()) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    var sampleSize = 1
    val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
    while (maxDim / (sampleSize * 2) >= maxEdgePx) {
        sampleSize *= 2
    }

    val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions)
}

private fun sha256Hex(input: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
    return digest.joinToString(separator = "") { byte -> "%02x".format(byte) }
}
