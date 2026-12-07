package com.zuraruldev.mikusongstracker.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * Aggregated listening totals and #1 track for a selected time period and optional app filter.
 */
data class PeriodSummary(
    val totalSongs: Int = 0,
    val totalDurationMs: Long = 0L,
    val topSongTitle: String? = null,
    val topSongArtist: String? = null,
    val topSongPlays: Int = 0,
)

/**
 * Ranked song entry joined with cached cover art.
 */
data class RankedSong(
    val trackKey: String,
    val title: String,
    val artist: String,
    val album: String?,
    val playCount: Int,
    val totalDurationMs: Long,
    val artFilePath: String?,
)

/**
 * Ranked artist entry joined with the cached cover art of that artist's most-played song.
 */
data class RankedArtist(
    val artistKey: String,
    val artist: String,
    val playCount: Int,
    val totalDurationMs: Long,
    val artFilePath: String?,
)

/**
 * Ranked album entry excluding blank/unknown albums, joined with cached album cover art.
 */
data class RankedAlbum(
    val albumKey: String,
    val album: String,
    val artist: String,
    val playCount: Int,
    val totalDurationMs: Long,
    val artFilePath: String?,
)

/**
 * Per-app listening totals for a selected period.
 */
data class AppBreakdownRow(
    val sourcePackage: String,
    val sourceAppName: String,
    val playCount: Int,
    val totalDurationMs: Long,
)

/**
 * Per-year summary row for the Years archive and switcher, ordered newest first.
 */
data class YearOverviewRow(
    val year: Int,
    val totalSongs: Int,
    val totalDurationMs: Long,
    val topSongTitle: String?,
    val topSongArtist: String?,
)

/**
 * Room DAO covering play recording, Today/Month/Year + per-app aggregations,
 * Top 100 rankings, tracked apps, ignore lists, cover art cache, and backup export/restore.
 */
@Dao
interface StatsDao {
    @Insert
    suspend fun insertPlay(entity: PlayEventEntity): Long

    @Query("UPDATE play_events SET listenedDurationMs = :listenedDurationMs WHERE id = :playId")
    suspend fun updatePlayDuration(playId: Long, listenedDurationMs: Long)

    @Query(
        """
        WITH filtered AS (
            SELECT trackKey, title, artist, listenedDurationMs, playedAtEpochMs
            FROM play_events
            WHERE year = :year
              AND (:month IS NULL OR month = :month)
              AND (:dayOfMonth IS NULL OR dayOfMonth = :dayOfMonth)
              AND (:sourcePackage IS NULL OR sourcePackage = :sourcePackage)
        ),
        top_song AS (
            SELECT
                title,
                artist,
                COUNT(*) AS playCount
            FROM filtered
            GROUP BY trackKey
            ORDER BY playCount DESC, SUM(listenedDurationMs) DESC, MAX(playedAtEpochMs) DESC, trackKey ASC
            LIMIT 1
        )
        SELECT
            COUNT(*) AS totalSongs,
            COALESCE(SUM(filtered.listenedDurationMs), 0) AS totalDurationMs,
            (SELECT title FROM top_song) AS topSongTitle,
            (SELECT artist FROM top_song) AS topSongArtist,
            COALESCE((SELECT playCount FROM top_song), 0) AS topSongPlays
        FROM filtered
        """,
    )
    fun observeSummary(
        year: Int,
        month: Int?,
        dayOfMonth: Int?,
        sourcePackage: String?,
    ): Flow<PeriodSummary>

    @Query(
        """
        SELECT
            agg.trackKey AS trackKey,
            agg.title AS title,
            agg.artist AS artist,
            agg.album AS album,
            agg.playCount AS playCount,
            agg.totalDurationMs AS totalDurationMs,
            COALESCE(ta.filePath, aa.filePath) AS artFilePath
        FROM (
            SELECT
                trackKey,
                title,
                artist,
                MAX(album) AS album,
                MAX(albumKey) AS albumKey,
                COUNT(*) AS playCount,
                COALESCE(SUM(listenedDurationMs), 0) AS totalDurationMs,
                MAX(playedAtEpochMs) AS lastPlayedAt
            FROM play_events
            WHERE year = :year
              AND (:month IS NULL OR month = :month)
              AND (:dayOfMonth IS NULL OR dayOfMonth = :dayOfMonth)
              AND (:sourcePackage IS NULL OR sourcePackage = :sourcePackage)
            GROUP BY trackKey
        ) AS agg
        LEFT JOIN art_cache AS ta ON ta.cacheKey = agg.trackKey
        LEFT JOIN art_cache AS aa ON aa.cacheKey = agg.albumKey
        ORDER BY agg.playCount DESC, agg.totalDurationMs DESC, agg.lastPlayedAt DESC, agg.trackKey ASC
        LIMIT :limit
        """,
    )
    fun observeTopSongs(
        year: Int,
        month: Int?,
        dayOfMonth: Int?,
        sourcePackage: String?,
        limit: Int = 100,
    ): Flow<List<RankedSong>>

    @Query(
        """
        SELECT
            agg.artistKey AS artistKey,
            agg.artist AS artist,
            agg.playCount AS playCount,
            agg.totalDurationMs AS totalDurationMs,
            (
                SELECT COALESCE(MAX(ta.filePath), MAX(aa.filePath))
                FROM play_events s
                LEFT JOIN art_cache ta ON ta.cacheKey = s.trackKey
                LEFT JOIN art_cache aa ON aa.cacheKey = s.albumKey
                WHERE s.artistKey = agg.artistKey
                  AND s.year = :year
                  AND (:month IS NULL OR s.month = :month)
                  AND (:dayOfMonth IS NULL OR s.dayOfMonth = :dayOfMonth)
                  AND (:sourcePackage IS NULL OR s.sourcePackage = :sourcePackage)
                GROUP BY s.trackKey
                ORDER BY
                    CASE WHEN COALESCE(MAX(ta.filePath), MAX(aa.filePath)) IS NOT NULL THEN 0 ELSE 1 END ASC,
                    COUNT(*) DESC,
                    SUM(s.listenedDurationMs) DESC,
                    MAX(s.playedAtEpochMs) DESC,
                    s.trackKey ASC
                LIMIT 1
            ) AS artFilePath
        FROM (
            SELECT
                artistKey,
                artist,
                COUNT(*) AS playCount,
                COALESCE(SUM(listenedDurationMs), 0) AS totalDurationMs,
                MAX(playedAtEpochMs) AS lastPlayedAt
            FROM play_events
            WHERE year = :year
              AND (:month IS NULL OR month = :month)
              AND (:dayOfMonth IS NULL OR dayOfMonth = :dayOfMonth)
              AND (:sourcePackage IS NULL OR sourcePackage = :sourcePackage)
            GROUP BY artistKey
        ) AS agg
        ORDER BY agg.playCount DESC, agg.totalDurationMs DESC, agg.lastPlayedAt DESC, agg.artistKey ASC
        LIMIT :limit
        """,
    )
    fun observeTopArtists(
        year: Int,
        month: Int?,
        dayOfMonth: Int?,
        sourcePackage: String?,
        limit: Int = 100,
    ): Flow<List<RankedArtist>>

    @Query(
        """
        SELECT
            agg.albumKey AS albumKey,
            agg.album AS album,
            agg.artist AS artist,
            agg.playCount AS playCount,
            agg.totalDurationMs AS totalDurationMs,
            COALESCE(
                aa.filePath,
                (
                    SELECT MAX(ta.filePath)
                    FROM play_events s
                    INNER JOIN art_cache ta ON ta.cacheKey = s.trackKey
                    WHERE s.albumKey = agg.albumKey
                      AND s.year = :year
                      AND (:month IS NULL OR s.month = :month)
                      AND (:dayOfMonth IS NULL OR s.dayOfMonth = :dayOfMonth)
                      AND (:sourcePackage IS NULL OR s.sourcePackage = :sourcePackage)
                )
            ) AS artFilePath
        FROM (
            SELECT
                albumKey,
                COALESCE(MAX(album), albumKey) AS album,
                artist,
                COUNT(*) AS playCount,
                COALESCE(SUM(listenedDurationMs), 0) AS totalDurationMs,
                MAX(playedAtEpochMs) AS lastPlayedAt
            FROM play_events
            WHERE year = :year
              AND (:month IS NULL OR month = :month)
              AND (:dayOfMonth IS NULL OR dayOfMonth = :dayOfMonth)
              AND (:sourcePackage IS NULL OR sourcePackage = :sourcePackage)
              AND albumKey IS NOT NULL
              AND TRIM(albumKey) != ''
            GROUP BY albumKey
        ) AS agg
        LEFT JOIN art_cache AS aa ON aa.cacheKey = agg.albumKey
        ORDER BY agg.playCount DESC, agg.totalDurationMs DESC, agg.lastPlayedAt DESC, agg.albumKey ASC
        LIMIT :limit
        """,
    )
    fun observeTopAlbums(
        year: Int,
        month: Int?,
        dayOfMonth: Int?,
        sourcePackage: String?,
        limit: Int = 100,
    ): Flow<List<RankedAlbum>>

    @Query(
        """
        SELECT
            sourcePackage,
            sourceAppName,
            COUNT(*) AS playCount,
            COALESCE(SUM(listenedDurationMs), 0) AS totalDurationMs
        FROM play_events
        WHERE year = :year
          AND (:month IS NULL OR month = :month)
          AND (:dayOfMonth IS NULL OR dayOfMonth = :dayOfMonth)
        GROUP BY sourcePackage
        ORDER BY playCount DESC, totalDurationMs DESC, sourcePackage ASC
        """,
    )
    fun observeAppBreakdown(
        year: Int,
        month: Int?,
        dayOfMonth: Int?,
    ): Flow<List<AppBreakdownRow>>

    @Query(
        """
        SELECT
            sourcePackage,
            MAX(sourceAppName) AS sourceAppName,
            COUNT(*) AS playCount,
            COALESCE(SUM(listenedDurationMs), 0) AS totalDurationMs
        FROM play_events
        GROUP BY sourcePackage
        ORDER BY playCount DESC, totalDurationMs DESC, sourcePackage ASC
        """,
    )
    fun observeAllTimeAppBreakdown(): Flow<List<AppBreakdownRow>>

    @Query(
        """
        SELECT
            y.year AS year,
            COUNT(*) AS totalSongs,
            COALESCE(SUM(y.listenedDurationMs), 0) AS totalDurationMs,
            (
                SELECT p.title
                FROM play_events p
                WHERE p.year = y.year
                GROUP BY p.trackKey
                ORDER BY COUNT(*) DESC, SUM(p.listenedDurationMs) DESC, MAX(p.playedAtEpochMs) DESC, p.trackKey ASC
                LIMIT 1
            ) AS topSongTitle,
            (
                SELECT p.artist
                FROM play_events p
                WHERE p.year = y.year
                GROUP BY p.trackKey
                ORDER BY COUNT(*) DESC, SUM(p.listenedDurationMs) DESC, MAX(p.playedAtEpochMs) DESC, p.trackKey ASC
                LIMIT 1
            ) AS topSongArtist
        FROM play_events y
        GROUP BY y.year
        ORDER BY y.year DESC
        """,
    )
    fun observeAvailableYears(): Flow<List<YearOverviewRow>>

    @Query("DELETE FROM play_events WHERE trackKey = :trackKey")
    suspend fun deletePlaysByTrackKey(trackKey: String)

    @Query("DELETE FROM play_events WHERE artistKey = :artistKey")
    suspend fun deletePlaysByArtistKey(artistKey: String)

    @Query("DELETE FROM play_events WHERE albumKey = :albumKey")
    suspend fun deletePlaysByAlbumKey(albumKey: String)

    @Query("DELETE FROM play_events WHERE sourcePackage = :packageName")
    suspend fun deletePlaysByPackage(packageName: String)

    @Query("SELECT COUNT(DISTINCT trackKey) FROM play_events WHERE year = :year")
    suspend fun getUniqueSongCount(year: Int): Int

    @Query("SELECT COUNT(DISTINCT artistKey) FROM play_events WHERE year = :year")
    suspend fun getUniqueArtistCount(year: Int): Int

    @Query("SELECT * FROM tracked_apps ORDER BY isKnownMusicApp DESC, displayName COLLATE NOCASE ASC")
    fun observeTrackedApps(): Flow<List<TrackedAppEntity>>

    @Query("SELECT * FROM tracked_apps WHERE packageName = :packageName LIMIT 1")
    suspend fun getTrackedApp(packageName: String): TrackedAppEntity?

    @Upsert
    suspend fun upsertTrackedApp(entity: TrackedAppEntity)

    @Query("SELECT * FROM tracked_apps ORDER BY packageName ASC")
    suspend fun getAllTrackedApps(): List<TrackedAppEntity>

    @Query("SELECT * FROM ignored_entries ORDER BY createdAtEpochMs DESC, id DESC")
    fun observeIgnoredEntries(): Flow<List<IgnoredEntryEntity>>

    // Replace handles collisions on the secondary unique index (type, normalizedKey) when id == 0.
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertIgnoredEntry(entity: IgnoredEntryEntity)

    @Query("DELETE FROM ignored_entries WHERE id = :id")
    suspend fun deleteIgnoredEntry(id: Long)

    @Query("SELECT * FROM ignored_entries ORDER BY id ASC")
    suspend fun getAllIgnoredEntries(): List<IgnoredEntryEntity>

    @Query("SELECT * FROM art_cache WHERE cacheKey = :cacheKey LIMIT 1")
    suspend fun getArtCache(cacheKey: String): ArtCacheEntity?

    @Upsert
    suspend fun upsertArtCache(entity: ArtCacheEntity)

    @Query("SELECT * FROM art_cache ORDER BY cacheKey ASC")
    suspend fun getAllArtCache(): List<ArtCacheEntity>

    @Query("SELECT * FROM play_events ORDER BY playedAtEpochMs ASC, id ASC")
    suspend fun getAllPlays(): List<PlayEventEntity>

    @Query(
        """
        SELECT EXISTS(
            SELECT 1
            FROM play_events
            WHERE playedAtEpochMs = :playedAtEpochMs
              AND trackKey = :trackKey
              AND sourcePackage = :sourcePackage
        )
        """,
    )
    suspend fun existsPlay(
        playedAtEpochMs: Long,
        trackKey: String,
        sourcePackage: String,
    ): Boolean
}
