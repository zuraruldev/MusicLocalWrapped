package com.zuraruldev.mikusongstracker.ui.years

import android.app.Application
import android.os.Looper
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.zuraruldev.mikusongstracker.data.db.MikuDatabase
import com.zuraruldev.mikusongstracker.data.db.PlayEventEntity
import com.zuraruldev.mikusongstracker.data.db.StatsDao
import com.zuraruldev.mikusongstracker.data.prefs.AppPreferences
import com.zuraruldev.mikusongstracker.data.prefs.UserPrefs
import com.zuraruldev.mikusongstracker.domain.TrackNormalizer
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
import org.junit.Assert.assertFalse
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
class YearsViewModelTest {
    private lateinit var context: Application
    private lateinit var db: MikuDatabase
    private lateinit var dao: StatsDao
    private lateinit var appPreferences: AppPreferences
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
        appPreferences = AppPreferences(context)
        runBlocking {
            appPreferences.setAll(UserPrefs())
        }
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
    fun emptyDatabaseShowsLoadedEmptyYearsList() = runBlocking {
        val viewModel = createViewModel(todayProvider = { LocalDate.of(2026, 6, 15) })
        val state = awaitState(viewModel) { it.isLoaded }
        assertEquals(2026, state.currentYear)
        assertTrue(state.years.isEmpty())
    }

    @Test
    fun yearsListOrderedNewestFirstWithUnlockRulesAndPreviewToggle() = runBlocking {
        dao.insertPlay(
            playEvent(
                year = 2024,
                month = 5,
                dayOfMonth = 10,
                title = "Tell Your World",
                artist = "kz",
                listenedDurationMs = 240_000L,
            ),
        )
        dao.insertPlay(
            playEvent(
                year = 2025,
                month = 9,
                dayOfMonth = 1,
                title = "World is Mine",
                artist = "ryo",
                listenedDurationMs = 200_000L,
            ),
        )
        dao.insertPlay(
            playEvent(
                year = 2026,
                month = 6,
                dayOfMonth = 15,
                title = "Mesmerizer",
                artist = "<unknown>",
                listenedDurationMs = 180_000L,
            ),
        )

        var fakeToday = LocalDate.of(2026, 12, 10)
        val viewModel = createViewModel(todayProvider = { fakeToday })

        val state = awaitState(viewModel) { it.isLoaded && it.years.size == 3 }
        assertEquals(listOf(2026, 2025, 2024), state.years.map { it.year })

        val y2026 = state.years[0]
        assertTrue(y2026.isCurrentYear)
        assertFalse(y2026.isWrappedUnlocked)
        assertEquals(5, y2026.daysUntilWrappedUnlock)
        assertEquals("Mesmerizer", y2026.topSongTitle)
        assertNull(y2026.topSongArtist)

        val y2025 = state.years[1]
        assertFalse(y2025.isCurrentYear)
        assertTrue(y2025.isWrappedUnlocked)
        assertEquals(0, y2025.daysUntilWrappedUnlock)
        assertEquals("World is Mine", y2025.topSongTitle)
        assertEquals("ryo", y2025.topSongArtist)

        val y2024 = state.years[2]
        assertTrue(y2024.isWrappedUnlocked)
        assertEquals("Tell Your World", y2024.topSongTitle)

        // Enabling preview unlocks current year.
        appPreferences.setPreviewWrappedEarly(true)
        val previewState = awaitState(viewModel) { it.years.first().isWrappedUnlocked }
        assertTrue(previewState.years.first { it.year == 2026 }.isWrappedUnlocked)

        // Turning preview off before Dec 15 locks again, then Dec 15 unlocks naturally.
        appPreferences.setPreviewWrappedEarly(false)
        awaitState(viewModel) { !it.years.first { y -> y.year == 2026 }.isWrappedUnlocked }

        fakeToday = LocalDate.of(2026, 12, 15)
        viewModel.refreshAvailability()
        val dec15State = awaitState(viewModel) { it.years.first { y -> y.year == 2026 }.isWrappedUnlocked }
        assertEquals(0, dec15State.years.first { it.year == 2026 }.daysUntilWrappedUnlock)
    }

    private fun createViewModel(todayProvider: () -> LocalDate): YearsViewModel {
        val store = ViewModelStore()
        viewModelStores += store
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = YearsViewModel(
                statsDao = dao,
                appPreferences = appPreferences,
                todayProvider = todayProvider,
            ) as T
        }
        return ViewModelProvider(store, factory)[YearsViewModel::class.java].also {
            createdViewModels += it
        }
    }

    private suspend fun awaitState(
        viewModel: YearsViewModel,
        predicate: (YearsUiState) -> Boolean,
    ): YearsUiState = withTimeout(5_000L) {
        viewModel.uiState.first(predicate)
    }

    private fun playEvent(
        year: Int,
        month: Int,
        dayOfMonth: Int,
        title: String,
        artist: String,
        listenedDurationMs: Long,
    ): PlayEventEntity = PlayEventEntity(
        playedAtEpochMs = LocalDateTime.of(year, month, dayOfMonth, 12, 0)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli(),
        year = year,
        month = month,
        dayOfMonth = dayOfMonth,
        title = title,
        artist = artist,
        album = null,
        trackKey = TrackNormalizer.trackKey(title, artist),
        artistKey = TrackNormalizer.artistKey(artist),
        albumKey = null,
        sourcePackage = "com.spotify.music",
        sourceAppName = "Spotify",
        listenedDurationMs = listenedDurationMs,
        trackDurationMs = listenedDurationMs,
    )
}
