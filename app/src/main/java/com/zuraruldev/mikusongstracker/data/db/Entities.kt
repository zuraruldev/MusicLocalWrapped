package com.zuraruldev.mikusongstracker.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Qualified music playback event persisted in local Room SQLite storage.
 */
@Entity(
    tableName = "play_events",
    indices = [
        Index(value = ["year", "month", "dayOfMonth"]),
        Index(value = ["year", "sourcePackage"]),
        Index(value = ["trackKey"]),
        Index(value = ["artistKey"]),
        Index(value = ["albumKey"]),
        Index(value = ["playedAtEpochMs", "trackKey", "sourcePackage"]),
    ],
)
data class PlayEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playedAtEpochMs: Long,
    val year: Int,
    val month: Int,
    val dayOfMonth: Int,
    val title: String,
    val artist: String,
    val album: String?,
    val trackKey: String,
    val artistKey: String,
    val albumKey: String?,
    val sourcePackage: String,
    val sourceAppName: String,
    val listenedDurationMs: Long,
    val trackDurationMs: Long,
)

/**
 * User-hidden track or artist excluded from future tracking until un-ignored.
 */
@Entity(
    tableName = "ignored_entries",
    indices = [
        Index(value = ["type", "normalizedKey"], unique = true),
    ],
)
data class IgnoredEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: String,
    val normalizedKey: String,
    val displayLabel: String,
    val createdAtEpochMs: Long,
) {
    companion object {
        const val TYPE_TRACK = "TRACK"
        const val TYPE_ARTIST = "ARTIST"
    }
}

/**
 * Per-package tracking toggle and display metadata discovered from active media sessions or apps.
 */
@Entity(tableName = "tracked_apps")
data class TrackedAppEntity(
    @PrimaryKey val packageName: String,
    val displayName: String,
    val enabled: Boolean,
    val isKnownMusicApp: Boolean,
    val lastSeenEpochMs: Long,
)

/**
 * Cached cover-art thumbnail path keyed by normalized track or album key.
 */
@Entity(tableName = "art_cache")
data class ArtCacheEntity(
    @PrimaryKey val cacheKey: String,
    val filePath: String,
    val updatedAtEpochMs: Long,
)
