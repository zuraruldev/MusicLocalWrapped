package com.zuraruldev.mikusongstracker.data.db

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.zuraruldev.mikusongstracker.data.KnownMusicApps
import com.zuraruldev.mikusongstracker.data.prefs.AppPreferences
import com.zuraruldev.mikusongstracker.data.prefs.UserPrefs
import com.zuraruldev.mikusongstracker.domain.TrackNormalizer
import kotlinx.coroutines.flow.first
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
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StatsDaoTest {
    private lateinit var context: Context
    private lateinit var db: MikuDatabase
    private lateinit var dao: StatsDao

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, MikuDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.statsDao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun todayMonthYearFilteringAndCombinedVsPerApp() = runTest {
        // 2026-12-08 (Today): Music Player & Spotify
        dao.insertPlay(
            playEvent(
                year = 2026,
                month = 12,
                dayOfMonth = 8,
                title = "Mesmerizer",
                artist = "32ki",
                sourcePackage = "com.heytap.music",
                sourceAppName = "Music Player",
                listenedDurationMs = 180_000L,
            ),
        )
        dao.insertPlay(
            playEvent(
                year = 2026,
                month = 12,
                dayOfMonth = 8,
                title = "mesmerizer",
                artist = "  32ki ",
                sourcePackage = "com.spotify.music",
                sourceAppName = "Spotify",
                listenedDurationMs = 120_000L,
            ),
        )
        dao.insertPlay(
            playEvent(
                year = 2026,
                month = 12,
                dayOfMonth = 8,
                title = "Riptide",
                artist = "Vance Joy",
                sourcePackage = "com.spotify.music",
                sourceAppName = "Spotify",
                listenedDurationMs = 200_000L,
            ),
        )

        // 2026-12-02 (Month): YT Music
        repeat(2) { idx ->
            dao.insertPlay(
                playEvent(
                    year = 2026,
                    month = 12,
                    dayOfMonth = 2,
                    title = "Riptide",
                    artist = "Vance Joy",
                    sourcePackage = "com.google.android.apps.youtube.music",
                    sourceAppName = "YT Music",
                    listenedDurationMs = 190_000L,
                    playedAtEpochMs = epochMs(2026, 12, 2, 10 + idx),
                ),
            )
        }

        // 2026-06-15 (Year): Music Player
        repeat(4) { idx ->
            dao.insertPlay(
                playEvent(
                    year = 2026,
                    month = 6,
                    dayOfMonth = 15,
                    title = "Machine Love",
                    artist = "Jamie Paige",
                    sourcePackage = "com.heytap.music",
                    sourceAppName = "Music Player",
                    listenedDurationMs = 240_000L,
                    playedAtEpochMs = epochMs(2026, 6, 15, 14 + idx),
                ),
            )
        }

        // Today combined
        val todaySummary = dao.observeSummary(2026, 12, 8, null).first()
        assertEquals(3, todaySummary.totalSongs)
        assertEquals(500_000L, todaySummary.totalDurationMs)
        assertTrue(todaySummary.topSongTitle.equals("Mesmerizer", ignoreCase = true))
        assertEquals(2, todaySummary.topSongPlays)

        val todayTopSongs = dao.observeTopSongs(2026, 12, 8, null).first()
        assertEquals(2, todayTopSongs.size)
        assertEquals(TrackNormalizer.trackKey("Mesmerizer", "32ki"), todayTopSongs[0].trackKey)
        assertEquals(2, todayTopSongs[0].playCount)
        assertEquals(300_000L, todayTopSongs[0].totalDurationMs)

        // Today per-app (Spotify)
        val todaySpotifySummary = dao.observeSummary(2026, 12, 8, "com.spotify.music").first()
        assertEquals(2, todaySpotifySummary.totalSongs)
        assertEquals(320_000L, todaySpotifySummary.totalDurationMs)
        assertEquals("Riptide", todaySpotifySummary.topSongTitle)
        assertEquals(1, todaySpotifySummary.topSongPlays)

        // Month combined
        val monthSummary = dao.observeSummary(2026, 12, null, null).first()
        assertEquals(5, monthSummary.totalSongs)
        assertEquals(880_000L, monthSummary.totalDurationMs)
        assertEquals("Riptide", monthSummary.topSongTitle)
        assertEquals(3, monthSummary.topSongPlays)

        // Month per-app (YT Music)
        val monthYtMusicSongs = dao.observeTopSongs(2026, 12, null, "com.google.android.apps.youtube.music").first()
        assertEquals(1, monthYtMusicSongs.size)
        assertEquals(2, monthYtMusicSongs[0].playCount)
        assertEquals(380_000L, monthYtMusicSongs[0].totalDurationMs)

        // Year combined
        val yearSummary = dao.observeSummary(2026, null, null, null).first()
        assertEquals(9, yearSummary.totalSongs)
        assertEquals(1_840_000L, yearSummary.totalDurationMs)
        assertEquals("Machine Love", yearSummary.topSongTitle)
        assertEquals(4, yearSummary.topSongPlays)

        // Year per-app (Music Player)
        val yearLocalSummary = dao.observeSummary(2026, null, null, "com.heytap.music").first()
        assertEquals(5, yearLocalSummary.totalSongs)
        assertEquals(1_140_000L, yearLocalSummary.totalDurationMs)
        assertEquals("Machine Love", yearLocalSummary.topSongTitle)
        assertEquals(4, yearLocalSummary.topSongPlays)

        // App breakdown for year
        val breakdown = dao.observeAppBreakdown(2026, null, null).first()
        assertEquals(3, breakdown.size)
        assertEquals("com.heytap.music", breakdown[0].sourcePackage)
        assertEquals(5, breakdown[0].playCount)
        assertEquals(1_140_000L, breakdown[0].totalDurationMs)
        assertEquals("com.google.android.apps.youtube.music", breakdown[1].sourcePackage)
        assertEquals(2, breakdown[1].playCount)
        assertEquals(380_000L, breakdown[1].totalDurationMs)
        assertEquals("com.spotify.music", breakdown[2].sourcePackage)
        assertEquals(2, breakdown[2].playCount)
        assertEquals(320_000L, breakdown[2].totalDurationMs)
    }

    @Test
    fun topSongsRanksUpTo100WithDurationTieBreaker() = runTest {
        repeat(3) { idx ->
            dao.insertPlay(
                playEvent(
                    year = 2026,
                    month = 12,
                    dayOfMonth = 1,
                    title = "Top Track",
                    artist = "Miku",
                    listenedDurationMs = 100_000L,
                    playedAtEpochMs = epochMs(2026, 12, 1, idx + 1),
                ),
            )
        }
        for (i in 1..104) {
            val padded = i.toString().padStart(3, '0')
            dao.insertPlay(
                playEvent(
                    year = 2026,
                    month = 12,
                    dayOfMonth = 2,
                    title = "Song $padded",
                    artist = "Artist $padded",
                    listenedDurationMs = 100_000L + i * 1_000L,
                    playedAtEpochMs = epochMs(2026, 12, 2, 1) + i,
                ),
            )
        }

        val topSongs = dao.observeTopSongs(2026, null, null, null).first()
        assertEquals(100, topSongs.size)
        assertEquals("Top Track", topSongs[0].title)
        assertEquals(3, topSongs[0].playCount)
        assertEquals("Song 104", topSongs[1].title)
        assertEquals(204_000L, topSongs[1].totalDurationMs)
        assertEquals("Song 006", topSongs[99].title)
        assertEquals(106_000L, topSongs[99].totalDurationMs)
    }

    @Test
    fun topAlbumsExcludesBlankAlbums() = runTest {
        repeat(4) { idx ->
            dao.insertPlay(
                playEvent(
                    year = 2026,
                    month = 12,
                    dayOfMonth = 8,
                    title = "No Album $idx",
                    artist = "Indie",
                    album = null,
                ),
            )
        }
        repeat(3) { idx ->
            dao.insertPlay(
                playEvent(
                    year = 2026,
                    month = 12,
                    dayOfMonth = 8,
                    title = "Blank Album $idx",
                    artist = "Indie",
                    album = "   ",
                ),
            )
        }
        repeat(3) { idx ->
            dao.insertPlay(
                playEvent(
                    year = 2026,
                    month = 12,
                    dayOfMonth = 8,
                    title = "Unknown Label $idx",
                    artist = "Indie",
                    album = "Unknown Album",
                ),
            )
        }
        repeat(2) { idx ->
            dao.insertPlay(
                playEvent(
                    year = 2026,
                    month = 12,
                    dayOfMonth = 8,
                    title = "Machine Love",
                    artist = "Jamie Paige",
                    album = "Constant Companions",
                    playedAtEpochMs = epochMs(2026, 12, 8, 10 + idx),
                ),
            )
        }

        val albums = dao.observeTopAlbums(2026, null, null, null).first()
        assertEquals(1, albums.size)
        assertEquals("constant companions|jamie paige", albums[0].albumKey)
        assertEquals("Constant Companions", albums[0].album)
        assertEquals("Jamie Paige", albums[0].artist)
        assertEquals(2, albums[0].playCount)
    }

    @Test
    fun newYearRolloverIsolatesCurrentYearWhileKeepingArchive() = runTest {
        repeat(2) { idx ->
            dao.insertPlay(
                playEvent(
                    year = 2026,
                    month = 12,
                    dayOfMonth = 31,
                    title = "Old Anthem",
                    artist = "Artist 2026",
                    listenedDurationMs = 200_000L,
                    playedAtEpochMs = epochMs(2026, 12, 31, 20 + idx),
                ),
            )
        }
        dao.insertPlay(
            playEvent(
                year = 2026,
                month = 5,
                dayOfMonth = 10,
                title = "Midyear B-Side",
                artist = "Artist 2026",
                listenedDurationMs = 100_000L,
            ),
        )
        dao.insertPlay(
            playEvent(
                year = 2027,
                month = 1,
                dayOfMonth = 1,
                title = "New Year Song",
                artist = "Artist 2027",
                listenedDurationMs = 150_000L,
            ),
        )

        val summary2027 = dao.observeSummary(2027, null, null, null).first()
        assertEquals(1, summary2027.totalSongs)
        assertEquals(150_000L, summary2027.totalDurationMs)
        assertEquals("New Year Song", summary2027.topSongTitle)

        val summary2026 = dao.observeSummary(2026, null, null, null).first()
        assertEquals(3, summary2026.totalSongs)
        assertEquals(500_000L, summary2026.totalDurationMs)
        assertEquals("Old Anthem", summary2026.topSongTitle)

        val years = dao.observeAvailableYears().first()
        assertEquals(listOf(2027, 2026), years.map { it.year })
        assertEquals(1, years[0].totalSongs)
        assertEquals(150_000L, years[0].totalDurationMs)
        assertEquals("New Year Song", years[0].topSongTitle)
        assertEquals("Artist 2027", years[0].topSongArtist)

        assertEquals(3, years[1].totalSongs)
        assertEquals(500_000L, years[1].totalDurationMs)
        assertEquals("Old Anthem", years[1].topSongTitle)
        assertEquals("Artist 2026", years[1].topSongArtist)
    }

    @Test
    fun deletePlaysAndClearAppRemoveOnlyTargetedRows() = runTest {
        dao.upsertTrackedApp(
            TrackedAppEntity(
                packageName = "com.spotify.music",
                displayName = "Spotify",
                enabled = true,
                isKnownMusicApp = true,
                lastSeenEpochMs = 1_000L,
            ),
        )
        dao.insertPlay(
            playEvent(
                year = 2026,
                month = 12,
                dayOfMonth = 8,
                title = "Track A",
                artist = "Artist X",
                album = "Album X",
                sourcePackage = "com.spotify.music",
                sourceAppName = "Spotify",
            ),
        )
        dao.insertPlay(
            playEvent(
                year = 2026,
                month = 12,
                dayOfMonth = 8,
                title = "Track B",
                artist = "Artist Y",
                album = "Album Y",
                sourcePackage = "com.spotify.music",
                sourceAppName = "Spotify",
            ),
        )
        dao.insertPlay(
            playEvent(
                year = 2026,
                month = 12,
                dayOfMonth = 8,
                title = "Track C",
                artist = "Artist Z",
                album = "Album Z",
                sourcePackage = "com.heytap.music",
                sourceAppName = "Music Player",
            ),
        )

        // Disabling future tracking must preserve existing historical plays.
        dao.upsertTrackedApp(
            TrackedAppEntity(
                packageName = "com.spotify.music",
                displayName = "Spotify",
                enabled = false,
                isKnownMusicApp = true,
                lastSeenEpochMs = 2_000L,
            ),
        )
        assertEquals(3, dao.observeSummary(2026, null, null, null).first().totalSongs)
        assertEquals(false, dao.getTrackedApp("com.spotify.music")?.enabled)
        assertEquals(1, dao.observeTrackedApps().first().size)
        assertEquals(1, dao.getAllTrackedApps().size)

        // Delete single track leaves remaining Spotify & local plays intact.
        dao.deletePlaysByTrackKey(TrackNormalizer.trackKey("Track A", "Artist X"))
        val afterTrackDelete = dao.observeTopSongs(2026, null, null, null).first()
        assertEquals(2, afterTrackDelete.size)
        assertTrue(afterTrackDelete.none { it.title == "Track A" })

        // Clear Spotify package leaves Music Player plays intact.
        dao.deletePlaysByPackage("com.spotify.music")
        val afterPackageDelete = dao.observeTopSongs(2026, null, null, null).first()
        assertEquals(1, afterPackageDelete.size)
        assertEquals("Track C", afterPackageDelete[0].title)
    }

    @Test
    fun topArtistResolvesTopSongArtPath() = runTest {
        val songAKey = TrackNormalizer.trackKey("Song A", "Jamie Paige")
        val songBKey = TrackNormalizer.trackKey("Song B", "Jamie Paige")

        dao.upsertArtCache(ArtCacheEntity(cacheKey = songAKey, filePath = "/data/art/artA.webp", updatedAtEpochMs = 100L))
        dao.upsertArtCache(ArtCacheEntity(cacheKey = songBKey, filePath = "/data/art/artB.webp", updatedAtEpochMs = 200L))

        repeat(5) { idx ->
            dao.insertPlay(
                playEvent(
                    year = 2026,
                    month = 12,
                    dayOfMonth = 8,
                    title = "Song A",
                    artist = "Jamie Paige",
                    playedAtEpochMs = epochMs(2026, 12, 8, 10 + idx),
                ),
            )
        }
        dao.insertPlay(
            playEvent(
                year = 2026,
                month = 12,
                dayOfMonth = 8,
                title = "Song B",
                artist = "Jamie Paige",
                playedAtEpochMs = epochMs(2026, 12, 8, 20),
            ),
        )

        val artists = dao.observeTopArtists(2026, null, null, null).first()
        assertEquals(1, artists.size)
        assertEquals("Jamie Paige", artists[0].artist)
        assertEquals(6, artists[0].playCount)
        assertEquals("/data/art/artA.webp", artists[0].artFilePath)
    }

    @Test
    fun emptyPeriodReturnsZeroedNonNullSummary() = runTest {
        val summary = dao.observeSummary(2026, 12, 8, null).first()
        assertEquals(0, summary.totalSongs)
        assertEquals(0L, summary.totalDurationMs)
        assertNull(summary.topSongTitle)
        assertNull(summary.topSongArtist)
        assertEquals(0, summary.topSongPlays)
    }

    @Test
    fun knownMusicAppsMatchesPlayersAndExcludesNonMusicApps() {
        val expectedMusicApps = listOf(
            "com.spotify.music" to "Spotify",
            "com.google.android.apps.youtube.music" to "YT Music",
            "com.maxmpz.audioplayer" to "Poweramp",
            "in.krosbits.musicolet" to "Musicolet",
            "com.piyush.music" to "Oto Music",
            "com.aimp.player" to "AIMP",
            "org.videolan.vlc" to "VLC",
            "com.rhmsoft.pulsar" to "Pulsar",
            "code.name.monkey.retromusic" to "Retro Music",
            "com.musicplayer.blackplayerfree" to "BlackPlayer",
            "com.apple.android.music" to "Apple Music",
            "com.soundcloud.android" to "SoundCloud",
            "deezer.android.app" to "Deezer",
            "com.aspiro.tidal" to "TIDAL",
            "com.sec.android.app.music" to "Samsung Music",
            "com.heytap.music" to "Music",
            "com.coloros.music" to "Music",
            "media.music.mp3player.musicplayer" to "Music Player",
            "com.unknown.playstore.player" to "Offline Music Player",
        )
        for ((pkg, label) in expectedMusicApps) {
            assertTrue("Expected music app: $pkg ($label)", KnownMusicApps.isLikelyMusicApp(pkg, label))
        }

        val excludedNonMusicApps = listOf(
            "com.google.android.youtube" to "YouTube",
            "com.zhiliaoapp.musically" to "TikTok",
            "com.ss.android.ugc.trill" to "TikTok",
            "com.instagram.android" to "Instagram",
            "com.android.chrome" to "Chrome",
            "org.mozilla.firefox" to "Firefox",
            "com.heytap.browser" to "Browser",
            "com.sec.android.app.sbrowser" to "Samsung Internet",
        )
        for ((pkg, label) in excludedNonMusicApps) {
            assertFalse("Expected non-music app excluded: $pkg ($label)", KnownMusicApps.isLikelyMusicApp(pkg, label))
        }
    }

    @Test
    fun appPreferencesPersistsFieldsAndNullableMaxDuration() = runTest {
        val prefsStore = AppPreferences(context)
        val initial = prefsStore.prefsFlow.first()
        assertEquals(UserPrefs(), initial)

        prefsStore.setTrackingPaused(true)
        prefsStore.setMaxDurationMinutes(null)
        prefsStore.setDisconnectWarningEnabled(false)
        prefsStore.setPersistentNotificationEnabled(true)
        prefsStore.setPreviewWrappedEarly(true)
        prefsStore.setGreetingName("Zura")
        prefsStore.setSupportUrl("https://ko-fi.com/zuraruldev")

        val updated = prefsStore.prefsFlow.first()
        assertTrue(updated.trackingPaused)
        assertNull(updated.maxDurationMinutes)
        assertFalse(updated.disconnectWarningEnabled)
        assertTrue(updated.persistentNotificationEnabled)
        assertTrue(updated.previewWrappedEarly)
        assertEquals("Zura", updated.greetingName)
        assertEquals("https://ko-fi.com/zuraruldev", updated.supportUrl)

        val restored = UserPrefs(
            trackingPaused = false,
            maxDurationMinutes = 30,
            disconnectWarningEnabled = true,
            persistentNotificationEnabled = false,
            previewWrappedEarly = false,
            greetingName = "master",
            supportUrl = "https://github.com/zuraruldev/MusicLocalWrapped",
        )
        prefsStore.setAll(restored)
        assertEquals(restored, prefsStore.prefsFlow.first())
    }

    @Test
    fun ignoredEntriesArtCacheAndDeduplicationQueriesWork() = runTest {
        val playTs = epochMs(2026, 12, 8, 9)
        val playId = dao.insertPlay(
            playEvent(
                year = 2026,
                month = 12,
                dayOfMonth = 8,
                title = "Lagtrain",
                artist = "inabakumori",
                album = "Anticyclone",
                playedAtEpochMs = playTs,
                listenedDurationMs = 30_000L,
            ),
        )
        dao.updatePlayDuration(playId, 240_000L)
        assertEquals(240_000L, dao.getAllPlays().single().listenedDurationMs)

        val trackKey = TrackNormalizer.trackKey("Lagtrain", "inabakumori")
        assertTrue(dao.existsPlay(playTs, trackKey, "com.heytap.music"))
        assertFalse(dao.existsPlay(playTs + 1L, trackKey, "com.heytap.music"))

        assertEquals(1, dao.getUniqueSongCount(2026))
        assertEquals(1, dao.getUniqueArtistCount(2026))

        // Upserting same (type, normalizedKey) twice updates without unique-constraint crash.
        dao.upsertIgnoredEntry(
            IgnoredEntryEntity(
                type = "TRACK",
                normalizedKey = trackKey,
                displayLabel = "Lagtrain - inabakumori",
                createdAtEpochMs = 100L,
            ),
        )
        dao.upsertIgnoredEntry(
            IgnoredEntryEntity(
                type = "TRACK",
                normalizedKey = trackKey,
                displayLabel = "Lagtrain (edited)",
                createdAtEpochMs = 200L,
            ),
        )
        val ignored = dao.getAllIgnoredEntries()
        assertEquals(1, ignored.size)
        assertEquals("Lagtrain (edited)", ignored[0].displayLabel)

        dao.deleteIgnoredEntry(ignored[0].id)
        assertTrue(dao.observeIgnoredEntries().first().isEmpty())

        dao.upsertArtCache(ArtCacheEntity(trackKey, "/art/lagtrain.webp", 500L))
        assertNotNull(dao.getArtCache(trackKey))
        assertEquals(1, dao.getAllArtCache().size)

        dao.deletePlaysByArtistKey(TrackNormalizer.artistKey("inabakumori"))
        assertTrue(dao.getAllPlays().isEmpty())

        dao.insertPlay(
            playEvent(
                year = 2026,
                month = 12,
                dayOfMonth = 8,
                title = "Track Album Delete",
                artist = "Artist A",
                album = "Album A",
            ),
        )
        dao.deletePlaysByAlbumKey(requireNotNull(TrackNormalizer.albumKey("Album A", "Artist A")))
        assertTrue(dao.getAllPlays().isEmpty())
    }

    private fun playEvent(
        year: Int,
        month: Int,
        dayOfMonth: Int,
        title: String,
        artist: String,
        album: String? = null,
        sourcePackage: String = "com.heytap.music",
        sourceAppName: String = "Music Player",
        listenedDurationMs: Long = 180_000L,
        trackDurationMs: Long = 180_000L,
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
        trackDurationMs = trackDurationMs,
    )

    private fun epochMs(year: Int, month: Int, dayOfMonth: Int, hour: Int): Long =
        LocalDateTime.of(year, month, dayOfMonth, hour, 0)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
}
