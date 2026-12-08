package com.zuraruldev.mikusongstracker.data.backup

import com.zuraruldev.mikusongstracker.data.db.IgnoredEntryEntity
import com.zuraruldev.mikusongstracker.data.db.PlayEventEntity
import com.zuraruldev.mikusongstracker.data.db.TrackedAppEntity
import com.zuraruldev.mikusongstracker.data.prefs.UserPrefs
import kotlinx.serialization.Serializable

/**
 * Summary counts returned after exporting a portable `.zip` backup.
 */
data class BackupResult(
    val playsExported: Int,
    val artFilesExported: Int,
)

/**
 * Summary counts returned after importing and deduplicating a portable `.zip` backup.
 */
data class RestoreResult(
    val playsImported: Int,
    val playsSkippedAsDuplicate: Int,
    val artFilesRestored: Int,
)

/**
 * Root JSON manifest stored as `history.json` inside a MikuSongsTracker backup archive.
 */
@Serializable
data class BackupManifest(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val exportedAtEpochMs: Long,
    val prefs: BackupPrefs = BackupPrefs(),
    val trackedApps: List<BackupTrackedApp> = emptyList(),
    val ignoredEntries: List<BackupIgnoredEntry> = emptyList(),
    val artCache: List<BackupArtCacheEntry> = emptyList(),
    val plays: List<BackupPlayEvent> = emptyList(),
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

/**
 * Serializable mirror of [UserPrefs] preserved across device migrations.
 */
@Serializable
data class BackupPrefs(
    val trackingPaused: Boolean = false,
    val maxDurationMinutes: Int? = 20,
    val disconnectWarningEnabled: Boolean = true,
    val persistentNotificationEnabled: Boolean = false,
    val previewWrappedEarly: Boolean = false,
    val bannerParticlesEnabled: Boolean = true,
    val greetingName: String = "master",
    val supportUrl: String = "https://github.com/zuraruldev/MusicLocalWrapped",
) {
    fun toUserPrefs(): UserPrefs = UserPrefs(
        trackingPaused = trackingPaused,
        maxDurationMinutes = maxDurationMinutes,
        disconnectWarningEnabled = disconnectWarningEnabled,
        persistentNotificationEnabled = persistentNotificationEnabled,
        previewWrappedEarly = previewWrappedEarly,
        bannerParticlesEnabled = bannerParticlesEnabled,
        greetingName = greetingName,
        supportUrl = supportUrl,
    )
}

/**
 * Serializable mirror of [TrackedAppEntity].
 */
@Serializable
data class BackupTrackedApp(
    val packageName: String,
    val displayName: String,
    val enabled: Boolean,
    val isKnownMusicApp: Boolean,
    val lastSeenEpochMs: Long,
) {
    fun toEntity(): TrackedAppEntity = TrackedAppEntity(
        packageName = packageName,
        displayName = displayName,
        enabled = enabled,
        isKnownMusicApp = isKnownMusicApp,
        lastSeenEpochMs = lastSeenEpochMs,
    )
}

/**
 * Serializable mirror of [IgnoredEntryEntity] excluding local SQLite row IDs.
 */
@Serializable
data class BackupIgnoredEntry(
    val type: String,
    val normalizedKey: String,
    val displayLabel: String,
    val createdAtEpochMs: Long,
) {
    fun toEntity(): IgnoredEntryEntity = IgnoredEntryEntity(
        type = type,
        normalizedKey = normalizedKey,
        displayLabel = displayLabel,
        createdAtEpochMs = createdAtEpochMs,
    )
}

/**
 * Portable cover-art cache mapping storing only the relative filename inside `art/`.
 */
@Serializable
data class BackupArtCacheEntry(
    val cacheKey: String,
    val fileName: String,
    val updatedAtEpochMs: Long,
)

/**
 * Serializable mirror of [PlayEventEntity] excluding local SQLite row IDs.
 */
@Serializable
data class BackupPlayEvent(
    val playedAtEpochMs: Long,
    val year: Int,
    val month: Int,
    val dayOfMonth: Int,
    val title: String,
    val artist: String,
    val album: String? = null,
    val trackKey: String,
    val artistKey: String,
    val albumKey: String? = null,
    val sourcePackage: String,
    val sourceAppName: String,
    val listenedDurationMs: Long,
    val trackDurationMs: Long,
) {
    fun toEntity(): PlayEventEntity = PlayEventEntity(
        playedAtEpochMs = playedAtEpochMs,
        year = year,
        month = month,
        dayOfMonth = dayOfMonth,
        title = title,
        artist = artist,
        album = album,
        trackKey = trackKey,
        artistKey = artistKey,
        albumKey = albumKey,
        sourcePackage = sourcePackage,
        sourceAppName = sourceAppName,
        listenedDurationMs = listenedDurationMs,
        trackDurationMs = trackDurationMs,
    )
}

internal fun UserPrefs.toBackupModel(): BackupPrefs = BackupPrefs(
    trackingPaused = trackingPaused,
    maxDurationMinutes = maxDurationMinutes,
    disconnectWarningEnabled = disconnectWarningEnabled,
    persistentNotificationEnabled = persistentNotificationEnabled,
    previewWrappedEarly = previewWrappedEarly,
    bannerParticlesEnabled = bannerParticlesEnabled,
    greetingName = greetingName,
    supportUrl = supportUrl,
)

internal fun TrackedAppEntity.toBackupModel(): BackupTrackedApp = BackupTrackedApp(
    packageName = packageName,
    displayName = displayName,
    enabled = enabled,
    isKnownMusicApp = isKnownMusicApp,
    lastSeenEpochMs = lastSeenEpochMs,
)

internal fun IgnoredEntryEntity.toBackupModel(): BackupIgnoredEntry = BackupIgnoredEntry(
    type = type,
    normalizedKey = normalizedKey,
    displayLabel = displayLabel,
    createdAtEpochMs = createdAtEpochMs,
)

internal fun PlayEventEntity.toBackupModel(): BackupPlayEvent = BackupPlayEvent(
    playedAtEpochMs = playedAtEpochMs,
    year = year,
    month = month,
    dayOfMonth = dayOfMonth,
    title = title,
    artist = artist,
    album = album,
    trackKey = trackKey,
    artistKey = artistKey,
    albumKey = albumKey,
    sourcePackage = sourcePackage,
    sourceAppName = sourceAppName,
    listenedDurationMs = listenedDurationMs,
    trackDurationMs = trackDurationMs,
)
