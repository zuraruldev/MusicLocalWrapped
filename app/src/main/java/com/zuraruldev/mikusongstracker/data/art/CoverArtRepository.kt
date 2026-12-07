package com.zuraruldev.mikusongstracker.data.art

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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

private const val MAX_ART_EDGE_PX = 480
private const val WEBP_QUALITY = 80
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
 * 4-tier offline-safe cover art caching pipeline storing <=480px WebP thumbnails in `filesDir/art/`.
 *
 * Tiers:
 * 1. Inline media metadata bitmap or notification large icon
 * 2. `content://` URI via `ContentResolver` or `MediaStore.Audio.Media` album-id lookup (when permitted)
 * 3. `https://` URI via [RemoteArtFetcher]
 * 4. `null` (caller renders bundled Miku art fallback)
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
     * Resolves, downscales, and caches cover art for [request] if not already cached on disk.
     * Returns the saved file path, or `null` when unavailable or offline.
     */
    suspend fun cacheArtIfNeeded(request: CoverArtRequest): String? = withContext(Dispatchers.IO) {
        if (request.trackKey.isBlank()) return@withContext null

        val existingCache = statsDao.getArtCache(request.trackKey)
        if (existingCache != null) {
            val cachedFile = File(existingCache.filePath)
            if (cachedFile.exists() && cachedFile.length() > 0L) {
                linkAlbumKeyIfNeeded(request.albumKey, existingCache.filePath)
                return@withContext existingCache.filePath
            }
        }

        val targetFile = targetFileFor(request.trackKey)
        if (targetFile.exists() && targetFile.length() > 0L) {
            val existingPath = targetFile.absolutePath
            statsDao.upsertArtCache(
                ArtCacheEntity(
                    cacheKey = request.trackKey,
                    filePath = existingPath,
                    updatedAtEpochMs = System.currentTimeMillis(),
                ),
            )
            linkAlbumKeyIfNeeded(request.albumKey, existingPath)
            return@withContext existingPath
        }

        val resolved = resolveBitmap(request) ?: return@withContext null
        val savedPath = try {
            writeDownscaledWebpAtomically(resolved.bitmap, targetFile)
        } finally {
            if (resolved.ownedByRepository && !resolved.bitmap.isRecycled) {
                resolved.bitmap.recycle()
            }
        } ?: return@withContext null

        val now = System.currentTimeMillis()
        statsDao.upsertArtCache(
            ArtCacheEntity(
                cacheKey = request.trackKey,
                filePath = savedPath,
                updatedAtEpochMs = now,
            ),
        )
        val normalizedAlbumKey = request.albumKey?.takeIf { it.isNotBlank() }
        if (normalizedAlbumKey != null) {
            statsDao.upsertArtCache(
                ArtCacheEntity(
                    cacheKey = normalizedAlbumKey,
                    filePath = savedPath,
                    updatedAtEpochMs = now,
                ),
            )
        }
        savedPath
    }

    private suspend fun linkAlbumKeyIfNeeded(albumKey: String?, filePath: String) {
        val normalizedAlbumKey = albumKey?.takeIf { it.isNotBlank() } ?: return
        val existingAlbum = statsDao.getArtCache(normalizedAlbumKey)
        val hasValidFile = existingAlbum != null &&
            File(existingAlbum.filePath).let { it.exists() && it.length() > 0L }
        if (!hasValidFile) {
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
        // Tier 1: Inline metadata bitmap or notification large icon.
        val tier1 = validBitmapOrNull(request.inlineBitmap) ?: validBitmapOrNull(request.notificationLargeIcon)
        if (tier1 != null) {
            return ResolvedBitmap(bitmap = tier1, ownedByRepository = false)
        }

        // Tier 2: content:// URI or MediaStore album art lookup (when storage permission is granted).
        val uriString = request.artUri?.trim().orEmpty()
        if (uriString.isNotEmpty() && uriSchemeEquals(uriString, "content")) {
            val contentBitmap = decodeContentUriBitmap(Uri.parse(uriString))
            if (contentBitmap != null) {
                return ResolvedBitmap(bitmap = contentBitmap, ownedByRepository = true)
            }
        }
        if (hasAudioStoragePermission()) {
            val mediaStoreBitmap = queryMediaStoreAlbumArt(request.title, request.artist)
            if (mediaStoreBitmap != null) {
                return ResolvedBitmap(bitmap = mediaStoreBitmap, ownedByRepository = true)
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
            if (validBitmapOrNull(remoteBitmap) != null) {
                return ResolvedBitmap(bitmap = requireNotNull(remoteBitmap), ownedByRepository = false)
            }
        }

        // Tier 4: Fallback to bundled Miku art handled by UI layer.
        return null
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
        if (title.isBlank()) return null

        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.ALBUM_ID,
        )
        val hasArtist = artist.isNotBlank()
        val selection = if (hasArtist) {
            "${MediaStore.Audio.Media.TITLE} = ? COLLATE NOCASE AND ${MediaStore.Audio.Media.ARTIST} = ? COLLATE NOCASE"
        } else {
            "${MediaStore.Audio.Media.TITLE} = ? COLLATE NOCASE"
        }
        val selectionArgs = if (hasArtist) arrayOf(title.trim(), artist.trim()) else arrayOf(title.trim())

        return try {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                null,
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val idIdx = cursor.getColumnIndex(MediaStore.Audio.Media._ID)
                val albumIdIdx = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID)
                val audioId = if (idIdx >= 0) cursor.getLong(idIdx) else -1L
                val albumId = if (albumIdIdx >= 0) cursor.getLong(albumIdIdx) else -1L

                if (albumId > 0L) {
                    val albumArtUri = ContentUris.withAppendedId(ALBUM_ART_BASE_URI, albumId)
                    decodeContentUriBitmap(albumArtUri)?.let { return@use it }
                }
                if (audioId > 0L && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val audioUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, audioId)
                    context.contentResolver.loadThumbnail(
                        audioUri,
                        Size(MAX_ART_EDGE_PX, MAX_ART_EDGE_PX),
                        null,
                    )
                } else {
                    null
                }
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
