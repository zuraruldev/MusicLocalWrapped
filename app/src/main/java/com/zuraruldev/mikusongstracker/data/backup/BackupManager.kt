package com.zuraruldev.mikusongstracker.data.backup

import com.zuraruldev.mikusongstracker.data.db.ArtCacheEntity
import com.zuraruldev.mikusongstracker.data.db.StatsDao
import com.zuraruldev.mikusongstracker.data.prefs.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.ZipEntry
import java.util.zip.ZipError
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Streaming `.zip` backup and deduplicated restore engine for listening history,
 * preferences, tracked apps, ignore lists, and cached WebP cover art thumbnails.
 */
class BackupManager(
    private val statsDao: StatsDao,
    private val appPreferences: AppPreferences,
    private val artDir: File,
    private val runInTransaction: suspend (suspend () -> Unit) -> Unit = { it() },
) {
    private val json = Json {
        ignoreUnknownKeys = true
    }

    /**
     * Streams `history.json` and all cached files under `art/` into [outputStream]
     * using a fixed 8 KB copy buffer.
     */
    @OptIn(ExperimentalSerializationApi::class)
    suspend fun exportZip(
        outputStream: OutputStream,
        onProgress: (Float) -> Unit = {},
    ): BackupResult = withContext(Dispatchers.IO) {
        onProgress(0.05f)

        val prefs = appPreferences.currentPrefs().toBackupModel()
        val trackedApps = statsDao.getAllTrackedApps().map { it.toBackupModel() }
        val ignoredEntries = statsDao.getAllIgnoredEntries().map { it.toBackupModel() }
        val canonicalArtDir = artDir.canonicalFile
        val artCache = statsDao.getAllArtCache().mapNotNull { entity ->
            val fileName = File(entity.filePath).name
            if (isSafeArtFileName(fileName, canonicalArtDir)) {
                BackupArtCacheEntry(
                    cacheKey = entity.cacheKey,
                    fileName = fileName,
                    updatedAtEpochMs = entity.updatedAtEpochMs,
                )
            } else {
                null
            }
        }
        val plays = statsDao.getAllPlays().map { it.toBackupModel() }

        val manifest = BackupManifest(
            schemaVersion = BackupManifest.CURRENT_SCHEMA_VERSION,
            exportedAtEpochMs = System.currentTimeMillis(),
            prefs = prefs,
            trackedApps = trackedApps,
            ignoredEntries = ignoredEntries,
            artCache = artCache,
            plays = plays,
        )

        val artFiles = if (artDir.isDirectory) {
            artDir.listFiles()
                ?.filter { it.isFile && !it.name.endsWith(".tmp") }
                ?.sortedBy { it.name }
                .orEmpty()
        } else {
            emptyList()
        }

        val buffer = ByteArray(STREAM_BUFFER_SIZE)
        ZipOutputStream(BufferedOutputStream(outputStream, STREAM_BUFFER_SIZE)).use { zipOut ->
            zipOut.putNextEntry(ZipEntry(MANIFEST_ENTRY_NAME))
            json.encodeToStream(manifest, zipOut)
            zipOut.closeEntry()

            onProgress(if (artFiles.isEmpty()) 0.95f else 0.3f)

            artFiles.forEachIndexed { index, file ->
                zipOut.putNextEntry(ZipEntry("$ART_ENTRY_PREFIX${file.name}"))
                FileInputStream(file).use { input ->
                    copyStreamUnbounded(input, zipOut, buffer)
                }
                zipOut.closeEntry()
                onProgress(0.3f + 0.65f * ((index + 1).toFloat() / artFiles.size))
            }

            zipOut.finish()
        }

        onProgress(1f)
        BackupResult(
            playsExported = plays.size,
            artFilesExported = artFiles.size,
        )
    }

    /**
     * Stages and validates every zip entry and manifest from [inputStream] before modifying
     * [artDir], database rows, or [appPreferences].
     */
    @OptIn(ExperimentalSerializationApi::class)
    suspend fun importZip(
        inputStream: InputStream,
        onProgress: (Float) -> Unit = {},
    ): RestoreResult = withContext(Dispatchers.IO) {
        onProgress(0.05f)

        val canonicalArtDir = artDir.canonicalFile
        val resolvedArtDir = artDir.absoluteFile
        val stagingParent = resolvedArtDir.parentFile ?: resolvedArtDir
        if (!stagingParent.isDirectory && !stagingParent.mkdirs() && !stagingParent.isDirectory) {
            throw IOException("Unable to create staging parent directory: $stagingParent")
        }

        val stagingRoot = File(stagingParent, ".miku-restore-${System.nanoTime()}")
        val stagingArtDir = File(stagingRoot, "art")
        val stagedManifestFile = File(stagingRoot, MANIFEST_ENTRY_NAME)

        try {
            val stagedArtNames = stageAndValidateZipEntries(
                inputStream = inputStream,
                stagingRoot = stagingRoot,
                stagingArtDir = stagingArtDir,
                stagedManifestFile = stagedManifestFile,
                canonicalArtDir = canonicalArtDir,
            )

            if (!stagedManifestFile.exists()) {
                throw IllegalArgumentException("Backup archive is missing $MANIFEST_ENTRY_NAME")
            }

            val manifest = try {
                FileInputStream(stagedManifestFile).buffered(STREAM_BUFFER_SIZE).use { manifestStream ->
                    json.decodeFromStream<BackupManifest>(manifestStream)
                }
            } catch (e: SerializationException) {
                throw IllegalArgumentException("Invalid $MANIFEST_ENTRY_NAME manifest", e)
            }

            if (manifest.schemaVersion !in 1..BackupManifest.CURRENT_SCHEMA_VERSION) {
                throw IllegalArgumentException("Unsupported backup schemaVersion: ${manifest.schemaVersion}")
            }

            manifest.artCache.forEach { entry ->
                requireSafeArtFileName(entry.fileName, canonicalArtDir)
            }

            onProgress(0.5f)

            if (stagedArtNames.isNotEmpty()) {
                if (!artDir.isDirectory && !artDir.mkdirs() && !artDir.isDirectory) {
                    throw IOException("Unable to create cover art directory: $artDir")
                }
                val buffer = ByteArray(STREAM_BUFFER_SIZE)
                stagedArtNames.forEach { safeName ->
                    val sourceFile = File(stagingArtDir, safeName)
                    val targetFile = File(artDir, safeName)
                    moveOrCopyAtomically(sourceFile, targetFile, buffer)
                }
            }

            onProgress(0.65f)

            var playsImported = 0
            var playsSkippedAsDuplicate = 0
            runInTransaction {
                manifest.trackedApps.forEach { app ->
                    statsDao.upsertTrackedApp(app.toEntity())
                }
                manifest.ignoredEntries.forEach { ignored ->
                    statsDao.upsertIgnoredEntry(ignored.toEntity())
                }
                manifest.artCache.forEach { art ->
                    val targetFile = File(artDir, art.fileName)
                    if (targetFile.exists()) {
                        statsDao.upsertArtCache(
                            ArtCacheEntity(
                                cacheKey = art.cacheKey,
                                filePath = targetFile.absolutePath,
                                updatedAtEpochMs = art.updatedAtEpochMs,
                            ),
                        )
                    }
                }
                val totalPlays = manifest.plays.size
                manifest.plays.forEachIndexed { index, play ->
                    val alreadyExists = statsDao.existsPlay(
                        playedAtEpochMs = play.playedAtEpochMs,
                        trackKey = play.trackKey,
                        sourcePackage = play.sourcePackage,
                    )
                    if (alreadyExists) {
                        playsSkippedAsDuplicate++
                    } else {
                        statsDao.insertPlay(play.toEntity())
                        playsImported++
                    }
                    if (totalPlays > 0 && (index + 1) % 100 == 0) {
                        onProgress(0.65f + 0.30f * ((index + 1).toFloat() / totalPlays))
                    }
                }
            }

            appPreferences.setAll(manifest.prefs.toUserPrefs())
            onProgress(1f)

            RestoreResult(
                playsImported = playsImported,
                playsSkippedAsDuplicate = playsSkippedAsDuplicate,
                artFilesRestored = stagedArtNames.size,
            )
        } finally {
            stagingRoot.deleteRecursively()
        }
    }

    private fun stageAndValidateZipEntries(
        inputStream: InputStream,
        stagingRoot: File,
        stagingArtDir: File,
        stagedManifestFile: File,
        canonicalArtDir: File,
    ): Set<String> {
        val buffer = ByteArray(STREAM_BUFFER_SIZE)
        val seenArtNames = LinkedHashSet<String>()
        var foundManifest = false
        var entryCount = 0
        var totalBytesRead = 0L

        try {
            ZipInputStream(BufferedInputStream(inputStream, STREAM_BUFFER_SIZE)).use { zipIn ->
                while (true) {
                    val entry = zipIn.nextEntry ?: break
                    entryCount++
                    if (entryCount > MAX_ZIP_ENTRIES) {
                        throw IllegalArgumentException("Backup archive exceeds maximum entry count")
                    }

                    val name = entry.name
                    validateRawEntryName(name)

                    if (entry.isDirectory) {
                        if (name != ART_ENTRY_PREFIX) {
                            throw IllegalArgumentException("Unexpected directory entry in backup: $name")
                        }
                        zipIn.closeEntry()
                        continue
                    }

                    when {
                        name == MANIFEST_ENTRY_NAME -> {
                            if (foundManifest) {
                                throw IllegalArgumentException("Duplicate $MANIFEST_ENTRY_NAME entry in backup")
                            }
                            foundManifest = true
                            ensureDirectory(stagingRoot)
                            val written = FileOutputStream(stagedManifestFile).use { output ->
                                copyStreamBounded(
                                    input = zipIn,
                                    output = output,
                                    buffer = buffer,
                                    maxEntryBytes = MAX_MANIFEST_BYTES,
                                    remainingTotalBytes = MAX_TOTAL_UNCOMPRESSED_BYTES - totalBytesRead,
                                )
                            }
                            totalBytesRead += written
                        }

                        name.startsWith(ART_ENTRY_PREFIX) -> {
                            val safeName = requireSafeArtFileName(
                                fileName = name.removePrefix(ART_ENTRY_PREFIX),
                                canonicalArtDir = canonicalArtDir,
                            )
                            if (!seenArtNames.add(safeName)) {
                                throw IllegalArgumentException("Duplicate art entry in backup: $name")
                            }
                            ensureDirectory(stagingArtDir)
                            val stagedArtFile = File(stagingArtDir, safeName)
                            val written = FileOutputStream(stagedArtFile).use { output ->
                                copyStreamBounded(
                                    input = zipIn,
                                    output = output,
                                    buffer = buffer,
                                    maxEntryBytes = MAX_ART_FILE_BYTES,
                                    remainingTotalBytes = MAX_TOTAL_UNCOMPRESSED_BYTES - totalBytesRead,
                                )
                            }
                            totalBytesRead += written
                        }

                        else -> {
                            throw IllegalArgumentException("Unexpected zip entry in backup: $name")
                        }
                    }

                    zipIn.closeEntry()
                }
            }
        } catch (e: ZipException) {
            throw IllegalArgumentException("Corrupt backup zip archive", e)
        } catch (e: EOFException) {
            throw IllegalArgumentException("Truncated backup zip archive", e)
        } catch (e: ZipError) {
            throw IllegalArgumentException("Corrupt backup zip archive", e)
        }

        return seenArtNames
    }

    private fun validateRawEntryName(name: String) {
        if (name.isBlank() ||
            name.startsWith('/') ||
            name.startsWith('\\') ||
            name.contains('\\') ||
            name.contains("..") ||
            name.indexOf('\u0000') >= 0
        ) {
            throw IllegalArgumentException("Unsafe zip entry path: $name")
        }
    }

    private fun requireSafeArtFileName(fileName: String, canonicalArtDir: File): String {
        if (!isSafeArtFileName(fileName, canonicalArtDir)) {
            throw IllegalArgumentException("Invalid cover art file name: $fileName")
        }
        return fileName
    }

    private fun isSafeArtFileName(fileName: String, canonicalArtDir: File): Boolean {
        if (fileName.isBlank() ||
            fileName == "." ||
            fileName == ".." ||
            fileName.contains('/') ||
            fileName.contains('\\') ||
            fileName.contains("..") ||
            fileName.indexOf('\u0000') >= 0
        ) {
            return false
        }
        val resolved = File(canonicalArtDir, fileName).canonicalFile
        return resolved.parentFile == canonicalArtDir
    }

    private fun copyStreamUnbounded(input: InputStream, output: OutputStream, buffer: ByteArray) {
        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            output.write(buffer, 0, read)
        }
    }

    private fun copyStreamBounded(
        input: InputStream,
        output: OutputStream,
        buffer: ByteArray,
        maxEntryBytes: Long,
        remainingTotalBytes: Long,
    ): Long {
        var entryBytes = 0L
        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            entryBytes += read
            if (entryBytes > maxEntryBytes || entryBytes > remainingTotalBytes) {
                throw IllegalArgumentException("Backup archive exceeds uncompressed size limit")
            }
            output.write(buffer, 0, read)
        }
        return entryBytes
    }

    private fun moveOrCopyAtomically(sourceFile: File, targetFile: File, buffer: ByteArray) {
        if (sourceFile.renameTo(targetFile)) {
            return
        }
        val moved = runCatching {
            Files.move(
                sourceFile.toPath(),
                targetFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
            )
            true
        }.getOrDefault(false)
        if (moved) return

        val tempTarget = File(targetFile.parentFile, "${targetFile.name}.${System.nanoTime()}.tmp")
        try {
            FileInputStream(sourceFile).use { input ->
                FileOutputStream(tempTarget).use { output ->
                    copyStreamUnbounded(input, output, buffer)
                }
            }
            if (!tempTarget.renameTo(targetFile)) {
                if (targetFile.exists()) {
                    targetFile.delete()
                }
                if (!tempTarget.renameTo(targetFile)) {
                    throw IOException("Failed to place restored art file: $targetFile")
                }
            }
        } finally {
            if (tempTarget.exists()) {
                tempTarget.delete()
            }
        }
    }

    private fun ensureDirectory(dir: File) {
        if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) {
            throw IOException("Unable to create directory: $dir")
        }
    }

    private companion object {
        const val MANIFEST_ENTRY_NAME = "history.json"
        const val ART_ENTRY_PREFIX = "art/"
        const val STREAM_BUFFER_SIZE = 8 * 1024
        const val MAX_MANIFEST_BYTES = 32L * 1024L * 1024L
        const val MAX_ART_FILE_BYTES = 4L * 1024L * 1024L
        const val MAX_TOTAL_UNCOMPRESSED_BYTES = 256L * 1024L * 1024L
        const val MAX_ZIP_ENTRIES = 50_000
    }
}
