package com.zuraruldev.mikusongstracker.ui.home

import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.zuraruldev.mikusongstracker.MainActivity
import com.zuraruldev.mikusongstracker.MikuSongsApp
import com.zuraruldev.mikusongstracker.data.db.MikuDatabase
import com.zuraruldev.mikusongstracker.data.db.PeriodSummary
import com.zuraruldev.mikusongstracker.data.db.PlayEventEntity
import com.zuraruldev.mikusongstracker.data.db.StatsDao
import com.zuraruldev.mikusongstracker.data.prefs.AppPreferences
import com.zuraruldev.mikusongstracker.data.prefs.UserPrefs
import com.zuraruldev.mikusongstracker.domain.TrackNormalizer
import com.zuraruldev.mikusongstracker.tracking.NowPlayingPreview
import com.zuraruldev.mikusongstracker.tracking.TrackingHealth
import com.zuraruldev.mikusongstracker.ui.Routes
import com.zuraruldev.mikusongstracker.ui.components.TimePeriod
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HomeViewModelTest {
    private lateinit var context: Application
    private lateinit var db: MikuDatabase
    private lateinit var dao: StatsDao
    private lateinit var appPreferences: AppPreferences
    private val viewModelStores = mutableListOf<ViewModelStore>()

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
        viewModelStores.forEach { it.clear() }
        viewModelStores.clear()
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun selectingPastYearLocksPeriodToYear() = runBlocking {
        dao.insertPlay(
            playEvent(
                year = 2025,
                month = 8,
                dayOfMonth = 31,
                title = "World is Mine",
                artist = "ryo",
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
                listenedDurationMs = 180_000L,
            ),
        )

        val viewModel = createViewModel(
            todayProvider = { LocalDate.of(2026, 6, 15) },
        )

        val initial = awaitState(viewModel) { it.availableYears.containsAll(listOf(2026, 2025)) }
        assertEquals(2026, initial.selectedYear)
        assertEquals(2026, initial.currentYear)

        viewModel.selectPeriod(TimePeriod.TODAY)
        awaitState(viewModel) { it.selectedPeriod == TimePeriod.TODAY }

        viewModel.selectYear(2025)
        val pastYearState = awaitState(viewModel) {
            it.selectedYear == 2025 &&
                it.selectedPeriod == TimePeriod.YEAR &&
                it.summary.totalSongs == 1
        }
        assertEquals(240_000L, pastYearState.summary.totalDurationMs)
        assertEquals("World is Mine", pastYearState.summary.topSongTitle)

        // Past years only expose full-year stats; Today/Month switches must be ignored.
        viewModel.selectPeriod(TimePeriod.TODAY)
        viewModel.selectPeriod(TimePeriod.MONTH)
        val afterIgnoredSwitch = awaitState(viewModel) { it.selectedYear == 2025 }
        assertEquals(TimePeriod.YEAR, afterIgnoredSwitch.selectedPeriod)
        assertEquals(1, afterIgnoredSwitch.summary.totalSongs)
        assertEquals(240_000L, afterIgnoredSwitch.summary.totalDurationMs)
    }

    @Test
    fun selectingCurrentYearAllowsSwitchingTodayMonthYear() = runBlocking {
        // Today: 2026-06-15 -> 1 play (180s)
        dao.insertPlay(
            playEvent(
                year = 2026,
                month = 6,
                dayOfMonth = 15,
                title = "Mesmerizer",
                artist = "32ki",
                sourcePackage = "com.spotify.music",
                sourceAppName = "Spotify",
                listenedDurationMs = 180_000L,
            ),
        )
        // Earlier this month: 2026-06-04 -> 2 plays (200s each)
        repeat(2) { idx ->
            dao.insertPlay(
                playEvent(
                    year = 2026,
                    month = 6,
                    dayOfMonth = 4,
                    title = "Machine Love",
                    artist = "Jamie Paige",
                    sourcePackage = "com.heytap.music",
                    sourceAppName = "Music Player",
                    listenedDurationMs = 200_000L,
                    playedAtEpochMs = epochMs(2026, 6, 4, 10 + idx),
                ),
            )
        }
        // Earlier this year: 2026-02-12 -> 3 plays (220s each)
        repeat(3) { idx ->
            dao.insertPlay(
                playEvent(
                    year = 2026,
                    month = 2,
                    dayOfMonth = 12,
                    title = "Monitoring",
                    artist = "DECO*27",
                    sourcePackage = "com.heytap.music",
                    sourceAppName = "Music Player",
                    listenedDurationMs = 220_000L,
                    playedAtEpochMs = epochMs(2026, 2, 12, 14 + idx),
                ),
            )
        }

        val viewModel = createViewModel(
            todayProvider = { LocalDate.of(2026, 6, 15) },
        )

        viewModel.selectPeriod(TimePeriod.TODAY)
        val todayState = awaitState(viewModel) {
            it.selectedPeriod == TimePeriod.TODAY && it.summary.totalSongs == 1
        }
        assertEquals(180_000L, todayState.summary.totalDurationMs)
        assertEquals("Mesmerizer", todayState.summary.topSongTitle)
        assertTrue(todayState.topArtistsPreview.contains("32ki"))
        assertTrue(todayState.appBreakdownPreview.contains("Spotify"))

        viewModel.selectPeriod(TimePeriod.MONTH)
        val monthState = awaitState(viewModel) {
            it.selectedPeriod == TimePeriod.MONTH && it.summary.totalSongs == 3
        }
        assertEquals(580_000L, monthState.summary.totalDurationMs)
        assertEquals("Machine Love", monthState.summary.topSongTitle)

        viewModel.selectPeriod(TimePeriod.YEAR)
        val yearState = awaitState(viewModel) {
            it.selectedPeriod == TimePeriod.YEAR && it.summary.totalSongs == 6
        }
        assertEquals(1_240_000L, yearState.summary.totalDurationMs)
        assertEquals("Monitoring", yearState.summary.topSongTitle)
    }

    @Test
    fun wrappedCardShowsCountdownBeforeDec15AndUnlockedAfter() = runBlocking {
        var fakeToday = LocalDate.of(2026, 12, 10)
        val viewModel = createViewModel(
            todayProvider = { fakeToday },
        )

        val beforeDec15 = awaitState(viewModel) { it.currentYear == 2026 && !it.isWrappedUnlocked }
        assertFalse(beforeDec15.isWrappedUnlocked)
        assertEquals(5, beforeDec15.daysUntilWrapped)

        fakeToday = LocalDate.of(2026, 12, 14)
        viewModel.refreshPermissionStatus()
        val dec14 = awaitState(viewModel) { it.daysUntilWrapped == 1 }
        assertFalse(dec14.isWrappedUnlocked)
        assertEquals(1, dec14.daysUntilWrapped)

        fakeToday = LocalDate.of(2026, 12, 15)
        viewModel.refreshPermissionStatus()
        val dec15 = awaitState(viewModel) { it.isWrappedUnlocked }
        assertTrue(dec15.isWrappedUnlocked)
        assertEquals(0, dec15.daysUntilWrapped)

        fakeToday = LocalDate.of(2026, 12, 20)
        viewModel.refreshPermissionStatus()
        val dec20 = awaitState(viewModel) { it.isWrappedUnlocked && it.daysUntilWrapped == 0 }
        assertTrue(dec20.isWrappedUnlocked)
        assertEquals(0, dec20.daysUntilWrapped)
    }

    @Test
    fun permissionRefreshAndTrackingRegistryUpdateHealthAndSetupVisibility() = runBlocking {
        var hasAccess = false
        var batteryUnrestricted = false
        val serviceBound = MutableStateFlow(false)
        val nowPlaying = MutableStateFlow<NowPlayingPreview?>(null)

        val viewModel = createViewModel(
            todayProvider = { LocalDate.of(2026, 6, 15) },
            hasNotificationAccessProvider = { hasAccess },
            isIgnoringBatteryOptimizationsProvider = { batteryUnrestricted },
            isServiceBoundFlow = serviceBound,
            nowPlayingFlow = nowPlaying,
        )

        val initial = awaitState(viewModel) { it.needsSetup }
        assertTrue(initial.needsSetup)
        assertFalse(initial.batteryUnrestricted)
        assertEquals(TrackingHealth.PERMISSION_MISSING, initial.trackingHealth)

        hasAccess = true
        batteryUnrestricted = true
        serviceBound.value = true
        nowPlaying.value = NowPlayingPreview("Tell Your World", "kz", "Spotify")
        viewModel.refreshPermissionStatus()

        val active = awaitState(viewModel) {
            !it.needsSetup &&
                it.batteryUnrestricted &&
                it.trackingHealth == TrackingHealth.TRACKING &&
                it.nowPlaying?.title == "Tell Your World"
        }
        assertFalse(active.needsSetup)
        assertTrue(active.batteryUnrestricted)
        assertEquals(TrackingHealth.TRACKING, active.trackingHealth)
        assertEquals("Tell Your World", active.nowPlaying?.title)
    }

    @Test
    fun earlyPreviewUnlocksWrappedAndAppContainerExposesSingletons() = runBlocking {
        val viewModel = createViewModel(
            todayProvider = { LocalDate.of(2026, 12, 10) },
        )

        val locked = awaitState(viewModel) { !it.isWrappedUnlocked && it.daysUntilWrapped == 5 }
        assertFalse(locked.isWrappedUnlocked)

        appPreferences.setPreviewWrappedEarly(true)
        val previewUnlocked = awaitState(viewModel) { it.isWrappedUnlocked }
        assertTrue(previewUnlocked.isWrappedUnlocked)

        val app = context as MikuSongsApp
        assertNotNull(app.container)
        assertSame(app.container.database, app.container.database)
        assertSame(app.container.statsDao, app.container.statsDao)
        assertSame(app.container.appPreferences, app.container.appPreferences)
        assertSame(app.container.coverArtRepository, app.container.coverArtRepository)
        assertSame(app.container.backupManager, app.container.backupManager)
        assertSame(app.container.wrappedRepository, app.container.wrappedRepository)
    }

    @Test
    fun resolveTargetRouteAcceptsValidRoutesAndRejectsUnknownStrings() {
        for (route in listOf(Routes.HOME, Routes.WRAPPED, Routes.YEARS, Routes.SETTINGS)) {
            val intent = Intent().putExtra(MainActivity.EXTRA_TARGET_ROUTE, route)
            assertEquals(route, MainActivity.resolveTargetRoute(intent, hasNotificationAccess = false))
        }

        // Reject unknown, blank, or parameterized drill-down routes from external intents.
        for (invalid in listOf("", "   ", "evil_route", "top_songs/2026/YEAR", "wrapped_player/2026")) {
            val intent = Intent().putExtra(MainActivity.EXTRA_TARGET_ROUTE, invalid)
            assertNull(MainActivity.resolveTargetRoute(intent, hasNotificationAccess = true))
        }

        // ACTION_OPEN_TRACKING_SETUP routes to Settings when access exists, Home otherwise.
        val setupIntent = Intent(MainActivity.ACTION_OPEN_TRACKING_SETUP)
        assertEquals(Routes.HOME, MainActivity.resolveTargetRoute(setupIntent, hasNotificationAccess = false))
        assertEquals(Routes.SETTINGS, MainActivity.resolveTargetRoute(setupIntent, hasNotificationAccess = true))
        assertNull(MainActivity.resolveTargetRoute(Intent(Intent.ACTION_MAIN), hasNotificationAccess = true))
        assertNull(MainActivity.resolveTargetRoute(null, hasNotificationAccess = true))
    }

    @Test
    fun mainActivitySkipsIntentReplayOnRestoreAndIgnoresMalformedRouteExtra() {
        // Malformed external route extra launches cleanly without crashing.
        val malformedIntent = Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_TARGET_ROUTE, "malformed://does_not_exist")
        val malformedController = Robolectric.buildActivity(MainActivity::class.java, malformedIntent)
            .setup()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertNull(malformedController.get().pendingTabRoute)
        malformedController.pause().stop().destroy()

        // Valid route extra resolves on initial create (savedInstanceState == null)
        // and does NOT replay on configuration change restore (savedInstanceState != null).
        val validIntent = Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_TARGET_ROUTE, Routes.SETTINGS)
        val controller = Robolectric.buildActivity(MainActivity::class.java, validIntent).create()
        assertEquals(Routes.SETTINGS, controller.get().pendingTabRoute)
        controller.start().postCreate(null).resume().visible()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertNull(controller.get().pendingTabRoute)

        val savedState = Bundle()
        controller.saveInstanceState(savedState).pause().stop().destroy()

        val restoredController = Robolectric.buildActivity(MainActivity::class.java, validIntent)
            .create(savedState)
        assertNull(restoredController.get().pendingTabRoute)
        restoredController.start().postCreate(savedState).resume().visible().pause().stop().destroy()
    }

    @Test
    fun formatTopSongMenuSubtitleUsesTopSongPlaysWithSingularPluralAndFallback() {
        val singlePlay = PeriodSummary(
            totalSongs = 15,
            totalDurationMs = 1_800_000L,
            topSongTitle = "Mesmerizer",
            topSongArtist = "32ki",
            topSongPlays = 1,
        )
        assertEquals(
            "#1: Mesmerizer • 1 play",
            formatTopSongMenuSubtitle(singlePlay, TimePeriod.MONTH, 2026),
        )

        val multiPlay = singlePlay.copy(topSongPlays = 4)
        assertEquals(
            "#1: Mesmerizer • 4 plays",
            formatTopSongMenuSubtitle(multiPlay, TimePeriod.YEAR, 2026),
        )

        val emptySummary = PeriodSummary()
        assertEquals(
            "Most played tracks (today)",
            formatTopSongMenuSubtitle(emptySummary, TimePeriod.TODAY, 2026),
        )
        assertEquals(
            "Most played tracks (this month)",
            formatTopSongMenuSubtitle(emptySummary, TimePeriod.MONTH, 2026),
        )
        assertEquals(
            "Most played tracks (in 2026)",
            formatTopSongMenuSubtitle(emptySummary, TimePeriod.YEAR, 2026),
        )
    }

    private fun createViewModel(
        todayProvider: () -> LocalDate,
        hasNotificationAccessProvider: () -> Boolean = { true },
        isIgnoringBatteryOptimizationsProvider: () -> Boolean = { true },
        isServiceBoundFlow: MutableStateFlow<Boolean> = MutableStateFlow(true),
        nowPlayingFlow: MutableStateFlow<NowPlayingPreview?> = MutableStateFlow(null),
    ): HomeViewModel {
        val store = ViewModelStore()
        viewModelStores += store
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = HomeViewModel(
                statsDao = dao,
                appPreferences = appPreferences,
                todayProvider = todayProvider,
                hasNotificationAccessProvider = hasNotificationAccessProvider,
                isIgnoringBatteryOptimizationsProvider = isIgnoringBatteryOptimizationsProvider,
                isServiceBoundFlow = isServiceBoundFlow,
                nowPlayingFlow = nowPlayingFlow,
            ) as T
        }
        return ViewModelProvider(store, factory)[HomeViewModel::class.java]
    }

    private suspend fun awaitState(
        viewModel: HomeViewModel,
        predicate: (HomeUiState) -> Boolean,
    ): HomeUiState = withTimeout(5_000L) {
        viewModel.uiState.first(predicate)
    }

    private fun playEvent(
        year: Int,
        month: Int,
        dayOfMonth: Int,
        title: String,
        artist: String,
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
        album = null,
        trackKey = TrackNormalizer.trackKey(title, artist),
        artistKey = TrackNormalizer.artistKey(artist),
        albumKey = null,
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
