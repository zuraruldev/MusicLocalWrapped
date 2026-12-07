package com.zuraruldev.mikusongstracker.data.wrapped

import com.zuraruldev.mikusongstracker.data.db.AppBreakdownRow
import com.zuraruldev.mikusongstracker.data.db.RankedAlbum
import com.zuraruldev.mikusongstracker.data.db.RankedArtist
import com.zuraruldev.mikusongstracker.data.db.RankedSong
import com.zuraruldev.mikusongstracker.data.db.StatsDao
import kotlinx.coroutines.flow.first

private const val TOP_SONGS_LIMIT = 5

/**
 * Full-year listening summary and top rankings rendered by Wrapped story slides and poster export.
 */
data class WrappedData(
    val year: Int,
    val totalDurationMs: Long,
    val totalSongs: Int,
    val uniqueSongs: Int,
    val uniqueArtists: Int,
    val topSong: RankedSong?,
    val topFiveSongs: List<RankedSong>,
    val topArtist: RankedArtist?,
    val topAlbum: RankedAlbum?,
    val appBreakdown: List<AppBreakdownRow>,
) {
    val hasEnoughData: Boolean
        get() = totalSongs > 0
}

/**
 * Loads full-year Wrapped aggregations directly from [StatsDao].
 */
class WrappedRepository(
    private val statsDao: StatsDao,
) {
    suspend fun loadWrapped(year: Int): WrappedData {
        val summary = statsDao.observeSummary(
            year = year,
            month = null,
            dayOfMonth = null,
            sourcePackage = null,
        ).first()
        val topFiveSongs = statsDao.observeTopSongs(
            year = year,
            month = null,
            dayOfMonth = null,
            sourcePackage = null,
            limit = TOP_SONGS_LIMIT,
        ).first()
        val topArtist = statsDao.observeTopArtists(
            year = year,
            month = null,
            dayOfMonth = null,
            sourcePackage = null,
            limit = 1,
        ).first().firstOrNull()
        val topAlbum = statsDao.observeTopAlbums(
            year = year,
            month = null,
            dayOfMonth = null,
            sourcePackage = null,
            limit = 1,
        ).first().firstOrNull()
        val appBreakdown = statsDao.observeAppBreakdown(
            year = year,
            month = null,
            dayOfMonth = null,
        ).first()
        val uniqueSongs = statsDao.getUniqueSongCount(year)
        val uniqueArtists = statsDao.getUniqueArtistCount(year)

        return WrappedData(
            year = year,
            totalDurationMs = summary.totalDurationMs,
            totalSongs = summary.totalSongs,
            uniqueSongs = uniqueSongs,
            uniqueArtists = uniqueArtists,
            topSong = topFiveSongs.firstOrNull(),
            topFiveSongs = topFiveSongs,
            topArtist = topArtist,
            topAlbum = topAlbum,
            appBreakdown = appBreakdown,
        )
    }
}
