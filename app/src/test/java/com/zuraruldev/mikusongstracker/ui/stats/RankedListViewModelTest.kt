package com.zuraruldev.mikusongstracker.ui.stats

import android.app.Application
import android.os.Looper
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.zuraruldev.mikusongstracker.data.db.IgnoredEntryEntity
import com.zuraruldev.mikusongstracker.data.db.MikuDatabase
import com.zuraruldev.mikusongstracker.data.db.PlayEventEntity
import com.zuraruldev.mikusongstracker.data.db.StatsDao
import com.zuraruldev.mikusongstracker.domain.TrackNormalizer
import com.zuraruldev.mikusongstracker.ui.components.TimePeriod
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RankedListViewModelTest {
    private lateinit var context: Application
    private lateinit var db: MikuDatabase
    private lateinit var dao: StatsDao
    private val viewModelStores = mutableListOf<ViewModelStore>()
    private val createdViewModels = mutableListOf<ViewModel>()

    @Before
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, MikuDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.statsDao()
    }

    @After
    fun tearDown() {
        val scopeJobs = createdViewModels.mapNotNull { it.viewModelScope.coroutineContext[Job] }
        createdViewModels.clear()
        viewModelStores.forEach { it.clear() }
        viewModelStores.clear()
        runBlocking {
            scopeJobs.forEach { it.join() }
        }
        if (::db.isInitialized) {
            db.close()
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        Dispatchers.resetMain()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun appFilterChipNarrowsTopSongsToSingleApp() = runBlocking {
        // Spotify: 2 plays of Mesmerizer, 1 play of Riptide
        repeat(2) { idx ->
            dao.insertPlay(
                playEvent(
                    year = 2026,
                    month = 6,
                    dayOfMonth = 15,
                    title = "Mesmerizer",
                    artist = "32ki",
                    album = "Vocaloid Hits",
                    sourcePackage = "com.spotify.music",
                    sourceAppName = "Spotify",
                    listenedDurationMs = 180_000L,
                    playedAtEpochMs = epochMs(2026, 6, 15, 10 + idx),
                ),
            )
        }
        dao.insertPlay(
            playEvent(
                year = 2026,
                month = 6,
                dayOfMonth = 15,
                title = "Riptide",
                artist = "Vance Joy",
                album = "Dream Your Life Away",
                sourcePackage = "com.spotify.music",
                sourceAppName = "Spotify",
                listenedDurationMs = 200_000L,
                playedAtEpochMs = epochMs(2026, 6, 15, 13),
            ),
        )
        // Music Player: 3 plays of World is Mine, 1 play of Mesmerizer
        repeat(3) { idx ->
            dao.insertPlay(
                playEvent(
                    year = 2026,
                    month = 6,
                    dayOfMonth = 15,
                    title = "World is Mine",
                    artist = "ryo",
                    album = "supercell",
                    sourcePackage = "com.heytap.music",
                    sourceAppName = "Music Player",
                    listenedDurationMs = 240_000L,
                    playedAtEpochMs = epochMs(2026, 6, 15, 14 + idx),
                ),
            )
        }
        dao.insertPlay(
            playEvent(
                year = 2026,
                month = 6,
                dayOfMonth = 15,
                title = "Mesmerizer",
                artist = "32ki",
                album = "Vocaloid Hits",
                sourcePackage = "com.heytap.music",
                sourceAppName = "Music Player",
                listenedDurationMs = 180_000L,
                playedAtEpochMs = epochMs(2026, 6, 15, 18),
            ),
        )

        val viewModel = createViewModel(
            initialYear = 2026,
            initialPeriod = TimePeriod.MONTH,
            initialMode = RankingMode.SONGS,
            todayProvider = { LocalDate.of(2026, 6, 15) },
        )

        val combined = awaitState(viewModel) { it.songs.size == 3 && it.availableApps.size == 2 }
        assertNull(combined.selectedAppPackage)
        assertEquals(listOf("World is Mine", "Mesmerizer", "Riptide"), combined.songs.map { it.title })
        assertEquals(3, combined.songs.first().playCount)

        viewModel.selectApp("com.spotify.music")
        val spotifyOnly = awaitState(viewModel) {
            it.selectedAppPackage == "com.spotify.music" && it.songs.size == 2
        }
        assertEquals(listOf("Mesmerizer", "Riptide"), spotifyOnly.songs.map { it.title })
        assertEquals(2, spotifyOnly.songs.first().playCount)

        viewModel.selectApp(null)
        val restored = awaitState(viewModel) {
            it.selectedAppPackage == null && it.songs.size == 3
        }
        assertEquals(listOf("World is Mine", "Mesmerizer", "Riptide"), restored.songs.map { it.title })
        assertEquals(3, restored.songs.first().playCount)
    }

    @Test
    fun hideAndIgnoreTrackDeletesExistingPlaysAndInsertsIgnoreEntry() = runBlocking {
        val trackKey = TrackNormalizer.trackKey("Tell Your World", "kz")
        repeat(2) { idx ->
            dao.insertPlay(
                playEvent(
                    year = 2026,
                    month = 6,
                    dayOfMonth = 15,
                    title = "Tell Your World",
                    artist = "kz",
                    sourcePackage = "com.spotify.music",
                    sourceAppName = "Spotify",
                    playedAtEpochMs = epochMs(2026, 6, 15, 9 + idx),
                ),
            )
        }
        dao.insertPlay(
            playEvent(
                year = 2026,
                month = 6,
                dayOfMonth = 15,
                title = "Melt",
                artist = "ryo",
                sourcePackage = "com.spotify.music",
                sourceAppName = "Spotify",
                playedAtEpochMs = epochMs(2026, 6, 15, 12),
            ),
        )

        val viewModel = createViewModel(
            initialYear = 2026,
            initialPeriod = TimePeriod.YEAR,
            initialMode = RankingMode.SONGS,
            todayProvider = { LocalDate.of(2026, 6, 15) },
            clockMs = { 1_750_000_000_000L },
        )

        val initial = awaitState(viewModel) { it.songs.size == 2 }
        assertTrue(initial.songs.any { it.trackKey == trackKey })

        viewModel.hideAndIgnoreTrack(trackKey = trackKey, displayLabel = "Tell Your World — kz")

        val updated = awaitState(viewModel) { it.songs.size == 1 && it.songs.none { s -> s.trackKey == trackKey } }
        assertEquals("Melt", updated.songs.single().title)
        assertTrue(dao.getAllPlays().none { it.trackKey == trackKey })

        val ignoredEntries = dao.getAllIgnoredEntries()
        assertEquals(1, ignoredEntries.size)
        val ignored = ignoredEntries.single()
        assertEquals(IgnoredEntryEntity.TYPE_TRACK, ignored.type)
        assertEquals(trackKey, ignored.normalizedKey)
        assertEquals("Tell Your World — kz", ignored.displayLabel)
        assertEquals(1_750_000_000_000L, ignored.createdAtEpochMs)
    }

    @Test
    fun deleteTrackPlaysRemovesHistoryWithoutIgnoringFuturePlays() = runBlocking {
        val trackKey = TrackNormalizer.trackKey("Senbonzakura", "Kurousa-P")
        dao.insertPlay(
            playEvent(
                year = 2026,
                month = 6,
                dayOfMonth = 15,
                title = "Senbonzakura",
                artist = "Kurousa-P",
                playedAtEpochMs = epochMs(2026, 6, 15, 10),
            ),
        )
        dao.insertPlay(
            playEvent(
                year = 2026,
                month = 6,
                dayOfMonth = 15,
                title = "Ghost Rule",
                artist = "DECO*27",
                playedAtEpochMs = epochMs(2026, 6, 15, 11),
            ),
        )

        val viewModel = createViewModel(
            initialYear = 2026,
            initialPeriod = TimePeriod.YEAR,
            initialMode = RankingMode.SONGS,
            todayProvider = { LocalDate.of(2026, 6, 15) },
        )

        awaitState(viewModel) { it.songs.size == 2 }

        viewModel.deleteTrackPlays(trackKey)

        val afterDelete = awaitState(viewModel) { it.songs.size == 1 }
        assertEquals("Ghost Rule", afterDelete.songs.single().title)
        assertTrue(dao.getAllPlays().none { it.trackKey == trackKey })
        assertTrue(dao.getAllIgnoredEntries().isEmpty())
    }

    @Test
    fun artistAndAlbumActionsAndPastYearPeriodLockWorkAsExpected() = runBlocking {
        dao.insertPlay(
            playEvent(
                year = 2025,
                month = 5,
                dayOfMonth = 10,
                title = "Odds & Ends",
                artist = "ryo",
                album = "Supercell Best",
                playedAtEpochMs = epochMs(2025, 5, 10, 10),
            ),
        )
        dao.insertPlay(
            playEvent(
                year = 2025,
                month = 8,
                dayOfMonth = 20,
                title = "Hibana",
                artist = "DECO*27",
                album = "GHOST",
                playedAtEpochMs = epochMs(2025, 8, 20, 10),
            ),
        )

        val viewModel = createViewModel(
            initialYear = 2025,
            initialPeriod = TimePeriod.MONTH,
            initialMode = RankingMode.ARTISTS,
            todayProvider = { LocalDate.of(2026, 6, 15) },
            clockMs = { 1_750_000_123_000L },
        )

        val initial = awaitState(viewModel) { it.artists.size == 2 && it.albums.size == 2 }
        assertEquals(TimePeriod.YEAR, initial.period)
        assertEquals(RankingMode.ARTISTS, initial.mode)

        viewModel.selectPeriod(TimePeriod.TODAY)
        val stillYear = awaitState(viewModel) { it.year == 2025 }
        assertEquals(TimePeriod.YEAR, stillYear.period)

        viewModel.selectMode(RankingMode.ALBUMS)
        awaitState(viewModel) { it.mode == RankingMode.ALBUMS }
        val ryoAlbumKey = TrackNormalizer.albumKey("Supercell Best", "ryo")!!
        viewModel.deleteAlbumPlays(ryoAlbumKey)
        val afterAlbumDelete = awaitState(viewModel) { it.albums.size == 1 }
        assertEquals("GHOST", afterAlbumDelete.albums.single().album)

        val decoArtistKey = TrackNormalizer.artistKey("DECO*27")
        viewModel.hideAndIgnoreArtist(decoArtistKey, "DECO*27")
        val afterArtistHide = awaitState(viewModel) {
            it.songs.isEmpty() &&
                it.artists.isEmpty() &&
                it.albums.isEmpty() &&
                it.appBreakdown.isEmpty()
        }
        assertTrue(dao.getAllPlays().isEmpty())
        val ignored = dao.getAllIgnoredEntries().single()
        assertEquals(IgnoredEntryEntity.TYPE_ARTIST, ignored.type)
        assertEquals(decoArtistKey, ignored.normalizedKey)
    }

    private fun createViewModel(
        initialYear: Int,
        initialPeriod: TimePeriod,
        initialMode: RankingMode = RankingMode.SONGS,
        initialAppPackage: String? = null,
        todayProvider: () -> LocalDate = { LocalDate.of(2026, 6, 15) },
        clockMs: () -> Long = { 1_750_000_000_000L },
    ): RankedListViewModel {
        val store = ViewModelStore()
        viewModelStores += store
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = RankedListViewModel(
                statsDao = dao,
                initialYear = initialYear,
                initialPeriod = initialPeriod,
                initialMode = initialMode,
                initialAppPackage = initialAppPackage,
                todayProvider = todayProvider,
                clockMs = clockMs,
            ) as T
        }
        return ViewModelProvider(store, factory)[RankedListViewModel::class.java].also {
            createdViewModels += it
        }
    }

    private suspend fun awaitState(
        viewModel: RankedListViewModel,
        predicate: (RankedListUiState) -> Boolean,
    ): RankedListUiState = withTimeout(5_000L) {
        viewModel.uiState.first(predicate)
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
