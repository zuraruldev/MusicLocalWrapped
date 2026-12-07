package com.zuraruldev.mikusongstracker.domain

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.zuraruldev.mikusongstracker.data.db.ArtCacheEntity
import com.zuraruldev.mikusongstracker.data.db.MikuDatabase
import com.zuraruldev.mikusongstracker.data.db.PlayEventEntity
import com.zuraruldev.mikusongstracker.data.db.StatsDao
import com.zuraruldev.mikusongstracker.data.wrapped.WrappedRepository
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WrappedCalculatorTest {
    private lateinit var db: MikuDatabase
    private lateinit var dao: StatsDao
    private lateinit var repository: WrappedRepository

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, MikuDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.statsDao()
        repository = WrappedRepository(dao)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun currentYearLockedOnDec14AndUnlockedOnDec15() {
        assertFalse(WrappedUnlockPolicy.isUnlocked(2026, LocalDate.of(2026, 12, 14), previewEarly = false))
        assertEquals(1, WrappedUnlockPolicy.daysUntilUnlock(2026, LocalDate.of(2026, 12, 14)))
        assertTrue(WrappedUnlockPolicy.isUnlocked(2026, LocalDate.of(2026, 12, 15), previewEarly = false))
        assertEquals(0, WrappedUnlockPolicy.daysUntilUnlock(2026, LocalDate.of(2026, 12, 15)))
    }

    @Test
    fun pastYearsAreAlwaysUnlocked() {
        assertTrue(WrappedUnlockPolicy.isUnlocked(2025, LocalDate.of(2026, 1, 2), previewEarly = false))
        assertEquals(0, WrappedUnlockPolicy.daysUntilUnlock(2025, LocalDate.of(2026, 1, 2)))
    }

    @Test
    fun previewFlagUnlocksCurrentYearEarly() {
        assertTrue(WrappedUnlockPolicy.isUnlocked(2026, LocalDate.of(2026, 12, 8), previewEarly = true))
    }

    @Test
    fun futureYearsRemainLockedEvenWithPreview() {
        assertFalse(WrappedUnlockPolicy.isUnlocked(2027, LocalDate.of(2026, 12, 20), previewEarly = false))
        assertFalse(WrappedUnlockPolicy.isUnlocked(2027, LocalDate.of(2026, 12, 20), previewEarly = true))
        assertEquals(365, WrappedUnlockPolicy.daysUntilUnlock(2027, LocalDate.of(2026, 12, 15)))
    }

    @Test
    fun loadWrappedAggregatesFullYearTotalsRankingsAndAppBreakdown() = runTest {
        val topTrackKey = TrackNormalizer.trackKey("Mesmerizer", "32ki")
        dao.upsertArtCache(ArtCacheEntity(topTrackKey, "/art/mesmerizer.webp", 100L))

        // 2025 play should be isolated from 2026 Wrapped
        dao.insertPlay(
            playEvent(
                year = 2025,
                month = 12,
                dayOfMonth = 31,
                title = "Last Year Song",
                artist = "Old Artist",
                album = "Old Album",
                listenedDurationMs = 300_000L,
            ),
        )

        // #1 Song (3 plays across 2 apps)
        repeat(2) { idx ->
            dao.insertPlay(
                playEvent(
                    year = 2026,
                    month = 3,
                    dayOfMonth = 9,
                    title = "Mesmerizer",
                    artist = "32ki",
                    album = "Mesmerizer Single",
                    sourcePackage = "com.spotify.music",
                    sourceAppName = "Spotify",
                    listenedDurationMs = 180_000L,
                    playedAtEpochMs = epochMs(2026, 3, 9, 10 + idx),
                ),
            )
        }
        dao.insertPlay(
            playEvent(
                year = 2026,
                month = 4,
                dayOfMonth = 1,
                title = "mesmerizer",
                artist = "32ki",
                album = "Mesmerizer Single",
                sourcePackage = "com.heytap.music",
                sourceAppName = "Music Player",
                listenedDurationMs = 180_000L,
                playedAtEpochMs = epochMs(2026, 4, 1, 12),
            ),
        )

        // #2 Song (2 plays, same artist to make 32ki top artist)
        repeat(2) { idx ->
            dao.insertPlay(
                playEvent(
                    year = 2026,
                    month = 5,
                    dayOfMonth = 2,
                    title = "Obsolete",
                    artist = "32ki",
                    album = null,
                    sourcePackage = "com.spotify.music",
                    sourceAppName = "Spotify",
                    listenedDurationMs = 160_000L,
                    playedAtEpochMs = epochMs(2026, 5, 2, 14 + idx),
                ),
            )
        }

        // 4 more distinct songs (6 unique songs total in 2026, topFiveSongs capped at 5)
        for (i in 1..4) {
            dao.insertPlay(
                playEvent(
                    year = 2026,
                    month = 6,
                    dayOfMonth = i,
                    title = "Track $i",
                    artist = "Artist $i",
                    album = "Album $i",
                    sourcePackage = "com.heytap.music",
                    sourceAppName = "Music Player",
                    listenedDurationMs = 100_000L + i * 10_000L,
                    playedAtEpochMs = epochMs(2026, 6, i, 18),
                ),
            )
        }

        val wrapped = repository.loadWrapped(2026)

        assertEquals(2026, wrapped.year)
        assertTrue(wrapped.hasEnoughData)
        assertEquals(9, wrapped.totalSongs)
        assertEquals(1_360_000L, wrapped.totalDurationMs)
        assertEquals(6, wrapped.uniqueSongs)
        assertEquals(5, wrapped.uniqueArtists)

        assertEquals(5, wrapped.topFiveSongs.size)
        assertNotNull(wrapped.topSong)
        assertEquals(topTrackKey, wrapped.topSong?.trackKey)
        assertEquals(3, wrapped.topSong?.playCount)
        assertEquals("/art/mesmerizer.webp", wrapped.topSong?.artFilePath)
        assertEquals(wrapped.topFiveSongs.first(), wrapped.topSong)
        assertEquals("Obsolete", wrapped.topFiveSongs[1].title)

        assertNotNull(wrapped.topArtist)
        assertEquals("32ki", wrapped.topArtist?.artist)
        assertEquals(5, wrapped.topArtist?.playCount)
        assertEquals("/art/mesmerizer.webp", wrapped.topArtist?.artFilePath)

        assertNotNull(wrapped.topAlbum)
        assertEquals("Mesmerizer Single", wrapped.topAlbum?.album)
        assertEquals(3, wrapped.topAlbum?.playCount)

        assertEquals(2, wrapped.appBreakdown.size)
        assertEquals("com.heytap.music", wrapped.appBreakdown[0].sourcePackage)
        assertEquals(5, wrapped.appBreakdown[0].playCount)
        assertEquals("com.spotify.music", wrapped.appBreakdown[1].sourcePackage)
        assertEquals(4, wrapped.appBreakdown[1].playCount)
    }

    @Test
    fun loadWrappedReturnsEmptySummaryForYearWithoutPlays() = runTest {
        val wrapped = repository.loadWrapped(2024)

        assertEquals(2024, wrapped.year)
        assertFalse(wrapped.hasEnoughData)
        assertEquals(0L, wrapped.totalDurationMs)
        assertEquals(0, wrapped.totalSongs)
        assertEquals(0, wrapped.uniqueSongs)
        assertEquals(0, wrapped.uniqueArtists)
        assertNull(wrapped.topSong)
        assertTrue(wrapped.topFiveSongs.isEmpty())
        assertNull(wrapped.topArtist)
        assertNull(wrapped.topAlbum)
        assertTrue(wrapped.appBreakdown.isEmpty())
    }

    private fun playEvent(
        year: Int,
        month: Int,
        dayOfMonth: Int,
        title: String,
        artist: String,
        album: String?,
        sourcePackage: String = "com.heytap.music",
        sourceAppName: String = "Music Player",
        listenedDurationMs: Long = 180_000L,
        playedAtEpochMs: Long = epochMs(year, month, dayOfMonth, 12),
    ): PlayEventEntity = PlayEventEntity(
        playedAtEpochMs = playedAtEpochMs,
        year = year,
        month = month,
        dayOfMonth = dayOfMonth,
        title = title,
        artist = artist,
        album = album,
        trackKey = TrackNormalizer.trackKey(title, artist),
        artistKey = TrackNormalizer.artistKey(artist),
        albumKey = TrackNormalizer.albumKey(album, artist),
        sourcePackage = sourcePackage,
        sourceAppName = sourceAppName,
        listenedDurationMs = listenedDurationMs,
        trackDurationMs = listenedDurationMs,
    )

    private fun epochMs(year: Int, month: Int, dayOfMonth: Int, hour: Int): Long =
        LocalDateTime.of(year, month, dayOfMonth, hour, 0)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
}
