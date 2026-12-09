package com.zuraruldev.mikusongstracker.ui.wrapped

import android.app.Application
import android.os.Looper
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.zuraruldev.mikusongstracker.data.db.MikuDatabase
import com.zuraruldev.mikusongstracker.data.db.PlayEventEntity
import com.zuraruldev.mikusongstracker.data.db.StatsDao
import com.zuraruldev.mikusongstracker.data.prefs.AppPreferences
import com.zuraruldev.mikusongstracker.data.prefs.UserPrefs
import com.zuraruldev.mikusongstracker.data.wrapped.WrappedRepository
import com.zuraruldev.mikusongstracker.domain.TrackNormalizer
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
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
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WrappedViewModelTest {
    private lateinit var context: Application
    private lateinit var db: MikuDatabase
    private lateinit var dao: StatsDao
    private lateinit var appPreferences: AppPreferences
    private lateinit var wrappedRepository: WrappedRepository
    private val viewModelStores = mutableListOf<ViewModelStore>()
    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setup() {
        clearFileProviderPathCache()
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, MikuDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.statsDao()
        appPreferences = AppPreferences(context)
        wrappedRepository = WrappedRepository(dao)
        runBlocking {
            appPreferences.setAll(UserPrefs())
        }
    }

    @After
    fun tearDown() {
        viewModelStores.forEach { it.clear() }
        viewModelStores.clear()
        db.close()
        Dispatchers.resetMain()
        clearFileProviderPathCache()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    private fun clearFileProviderPathCache() {
        val cacheField = FileProvider::class.java.getDeclaredField("sCache").apply {
            isAccessible = true
        }
        (cacheField.get(null) as? MutableMap<*, *>)?.clear()
    }

    @Test
    fun lockedBeforeDec15ShowsCountdownAndArchivesPastYears() = runBlocking {
        dao.insertPlay(
            playEvent(
                year = 2025,
                month = 9,
                dayOfMonth = 12,
                title = "World is Mine",
                artist = "ryo",
                album = "supercell",
                listenedDurationMs = 240_000L,
            ),
        )
        dao.insertPlay(
            playEvent(
                year = 2026,
                month = 6,
                dayOfMonth = 15,
                title = "Mesmerizer",
                artist = "32ki",
                album = "Mesmerizer Single",
                listenedDurationMs = 180_000L,
            ),
        )

        val viewModel = createViewModel(
            todayProvider = { LocalDate.of(2026, 12, 10) },
        )

        val lockedCurrent = awaitState(viewModel) { state ->
            state.currentYear == 2026 && state.pastYears.any { it.year == 2025 }
        }
        assertFalse(lockedCurrent.isCurrentYearUnlocked)
        assertEquals(5, lockedCurrent.daysUntilCurrentUnlock)
        assertFalse(lockedCurrent.isActiveYearUnlocked)
        assertNull(lockedCurrent.activeWrappedData)
        assertEquals(listOf(2025), lockedCurrent.pastYears.map { it.year })
        assertEquals(2026, lockedCurrent.currentYearOverview?.year)

        viewModel.selectYear(2025)
        val pastLoaded = awaitState(viewModel) { state ->
            state.activeYear == 2025 &&
                state.isActiveYearUnlocked &&
                state.activeWrappedData?.year == 2025
        }
        assertEquals(1, pastLoaded.activeWrappedData?.totalSongs)
        assertEquals("World is Mine", pastLoaded.activeWrappedData?.topSong?.title)
        assertEquals("supercell", pastLoaded.activeWrappedData?.topAlbum?.album)
    }

    @Test
    fun earlyPreviewUnlocksCurrentYearAndLoadsWrappedData() = runBlocking {
        dao.insertPlay(
            playEvent(
                year = 2026,
                month = 11,
                dayOfMonth = 3,
                title = "Machine Love",
                artist = "Jamie Paige",
                album = null,
                sourcePackage = "com.spotify.music",
                sourceAppName = "Spotify",
                listenedDurationMs = 210_000L,
            ),
        )

        val viewModel = createViewModel(
            initialYear = 2026,
            todayProvider = { LocalDate.of(2026, 12, 10) },
        )

        val locked = awaitState(viewModel) { !it.isCurrentYearUnlocked && it.currentYearOverview != null }
        assertFalse(locked.isActiveYearUnlocked)
        assertNull(locked.activeWrappedData)

        appPreferences.setPreviewWrappedEarly(true)
        val unlocked = awaitState(viewModel) { state ->
            state.isCurrentYearUnlocked &&
                state.isActiveYearUnlocked &&
                state.activeWrappedData != null &&
                !state.isLoadingWrapped
        }
        val data = unlocked.activeWrappedData
        assertNotNull(data)
        assertEquals(2026, data?.year)
        assertEquals(1, data?.totalSongs)
        assertEquals("Machine Love", data?.topSong?.title)
        assertNull(data?.topAlbum)
        assertEquals(1, data?.appBreakdown?.size)
    }

    @Test
    fun savePosterAndSharePosterEmitEventsAndResetExportingFlag() = runBlocking {
        dao.insertPlay(
            playEvent(
                year = 2025,
                month = 4,
                dayOfMonth = 20,
                title = "Tell Your World",
                artist = "kz",
                album = "Re:Dial",
                listenedDurationMs = 260_000L,
            ),
        )

        val viewModel = createViewModel(
            initialYear = 2025,
            todayProvider = { LocalDate.of(2026, 12, 10) },
        )

        awaitState(viewModel) { it.activeWrappedData?.year == 2025 && !it.isLoadingWrapped }

        viewModel.savePoster(context)
        val savedEvent = withTimeout(5_000L) { viewModel.events.first() }
        assertTrue("Expected PosterSaved event but got $savedEvent", savedEvent is WrappedUiEvent.PosterSaved)
        assertEquals(2025, (savedEvent as WrappedUiEvent.PosterSaved).year)
        val afterSave = awaitState(viewModel) { !it.isExportingPoster }
        assertFalse(afterSave.isExportingPoster)

        viewModel.sharePoster(context)
        val shareEvent = withTimeout(5_000L) { viewModel.events.first() }
        assertTrue("Expected PosterShareReady event but got $shareEvent", shareEvent is WrappedUiEvent.PosterShareReady)
        val ready = shareEvent as WrappedUiEvent.PosterShareReady
        assertEquals(2025, ready.year)
        assertEquals("${context.packageName}.fileprovider", ready.uri.authority)
        val afterShare = awaitState(viewModel) { !it.isExportingPoster }
        assertFalse(afterShare.isExportingPoster)
    }

    @Test
    fun backgroundPlayRefreshUpdatesWrappedDataWithoutFlashingLoading() = runBlocking {
        dao.insertPlay(
            playEvent(
                year = 2025,
                month = 3,
                dayOfMonth = 9,
                title = "Mesmerizer",
                artist = "32ki",
                album = "Mesmerizer Single",
                listenedDurationMs = 180_000L,
            ),
        )

        val ioScheduler = TestCoroutineScheduler()
        val pauseableIoDispatcher = StandardTestDispatcher(ioScheduler)
        val viewModel = createViewModel(
            initialYear = 2025,
            todayProvider = { LocalDate.of(2026, 12, 10) },
            ioDispatcher = pauseableIoDispatcher,
        )

        val initial = withTimeout(5_000L) {
            while (
                viewModel.uiState.value.isLoadingWrapped ||
                viewModel.uiState.value.activeWrappedData?.totalSongs != 1
            ) {
                ioScheduler.advanceUntilIdle()
                yield()
            }
            viewModel.uiState.value
        }
        assertEquals("Mesmerizer", initial.activeWrappedData?.topSong?.title)

        val observedAfterInitialLoad = mutableListOf<WrappedUiState>()
        val recorderJob = launch(testDispatcher) {
            viewModel.uiState.collect { state ->
                observedAfterInitialLoad += state
            }
        }
        try {
            // Simulate a background play arriving while Story/Poster for 2025 is already open.
            dao.insertPlay(
                playEvent(
                    year = 2025,
                    month = 3,
                    dayOfMonth = 10,
                    title = "Machine Love",
                    artist = "Jamie Paige",
                    album = "Constant Companions",
                    listenedDurationMs = 200_000L,
                ),
            )
            // Let Room emit the updated year row while the reload on pauseableIoDispatcher is still pending.
            withTimeout(5_000L) {
                while (viewModel.uiState.value.pastYears.firstOrNull { it.year == 2025 }?.totalSongs != 2) {
                    yield()
                }
            }

            assertFalse(
                "isLoadingWrapped must stay false while background reload is in flight",
                viewModel.uiState.value.isLoadingWrapped,
            )
            assertNotNull(viewModel.uiState.value.activeWrappedData)
            assertEquals(1, viewModel.uiState.value.activeWrappedData?.totalSongs)

            val refreshed = withTimeout(5_000L) {
                while (viewModel.uiState.value.activeWrappedData?.totalSongs != 2) {
                    ioScheduler.advanceUntilIdle()
                    yield()
                }
                viewModel.uiState.value
            }
            assertFalse(refreshed.isLoadingWrapped)
            assertTrue(
                "Expected no isLoadingWrapped == true emission during silent background refresh",
                observedAfterInitialLoad.none { it.isLoadingWrapped },
            )
        } finally {
            recorderJob.cancel()
        }
    }

    private fun createViewModel(
        initialYear: Int? = null,
        todayProvider: () -> LocalDate,
        ioDispatcher: CoroutineDispatcher = testDispatcher,
    ): WrappedViewModel {
        val store = ViewModelStore()
        viewModelStores += store
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = WrappedViewModel(
                wrappedRepository = wrappedRepository,
                statsDao = dao,
                appPreferences = appPreferences,
                initialYear = initialYear,
                todayProvider = todayProvider,
                ioDispatcher = ioDispatcher,
                renderDispatcher = testDispatcher,
            ) as T
        }
        return ViewModelProvider(store, factory)[WrappedViewModel::class.java]
    }

    private suspend fun awaitState(
        viewModel: WrappedViewModel,
        predicate: (WrappedUiState) -> Boolean,
    ): WrappedUiState = withTimeout(5_000L) {
        viewModel.uiState.first(predicate)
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
        playedAtEpochMs: Long = LocalDateTime.of(year, month, dayOfMonth, 12, 0)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli(),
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
}
