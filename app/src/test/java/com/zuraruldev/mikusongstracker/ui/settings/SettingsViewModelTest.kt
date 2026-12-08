package com.zuraruldev.mikusongstracker.ui.settings

import android.app.Application
import android.net.Uri
import android.os.Looper
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.zuraruldev.mikusongstracker.data.backup.BackupManager
import com.zuraruldev.mikusongstracker.data.db.IgnoredEntryEntity
import com.zuraruldev.mikusongstracker.data.db.MikuDatabase
import com.zuraruldev.mikusongstracker.data.db.PlayEventEntity
import com.zuraruldev.mikusongstracker.data.db.StatsDao
import com.zuraruldev.mikusongstracker.data.db.TrackedAppEntity
import com.zuraruldev.mikusongstracker.data.prefs.AppPreferences
import com.zuraruldev.mikusongstracker.data.prefs.UserPrefs
import com.zuraruldev.mikusongstracker.domain.TrackNormalizer
import com.zuraruldev.mikusongstracker.tracking.TrackingHealth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SettingsViewModelTest {
    private lateinit var context: Application
    private lateinit var db: MikuDatabase
    private lateinit var dao: StatsDao
    private lateinit var appPreferences: AppPreferences
    private lateinit var tempDir: File
    private lateinit var backupManager: BackupManager
    private val viewModelStores = mutableListOf<ViewModelStore>()
    private val createdViewModels = mutableListOf<ViewModel>()
    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, MikuDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.statsDao()
        appPreferences = AppPreferences(context)
        tempDir = Files.createTempDirectory("settings-vm-test").toFile()
        backupManager = BackupManager(
            statsDao = dao,
            appPreferences = appPreferences,
            artDir = File(tempDir, "art"),
            runInTransaction = { block -> db.withTransaction { block() } },
        )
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
        tempDir.deleteRecursively()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        Dispatchers.resetMain()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun togglingAppOffPreservesHistoricalPlays() = runBlocking {
        dao.upsertTrackedApp(
            TrackedAppEntity(
                packageName = "com.spotify.music",
                displayName = "Spotify",
                enabled = true,
                isKnownMusicApp = true,
                lastSeenEpochMs = 1_000L,
            ),
        )
        repeat(2) { idx ->
            dao.insertPlay(
                playEvent(
                    year = 2026,
                    month = 6,
                    dayOfMonth = 15,
                    title = "Mesmerizer",
                    artist = "32ki",
                    sourcePackage = "com.spotify.music",
                    sourceAppName = "Spotify",
                    playedAtEpochMs = epochMs(2026, 6, 15, 10 + idx),
                ),
            )
        }

        val viewModel = createViewModel()
        val initial = awaitState(viewModel) { state ->
            state.trackedApps.any { it.packageName == "com.spotify.music" && it.enabled && it.playCount == 2 }
        }
        assertEquals(2, initial.trackedApps.first { it.packageName == "com.spotify.music" }.playCount)

        viewModel.setAppEnabled("com.spotify.music", false)

        val updated = awaitState(viewModel) { state ->
            state.trackedApps.any { it.packageName == "com.spotify.music" && !it.enabled }
        }
        val spotifyItem = updated.trackedApps.first { it.packageName == "com.spotify.music" }
        assertFalse(spotifyItem.enabled)
        assertEquals(2, spotifyItem.playCount)
        assertEquals(2, dao.getAllPlays().count { it.sourcePackage == "com.spotify.music" })
        assertFalse(dao.getTrackedApp("com.spotify.music")!!.enabled)
    }

    @Test
    fun clearAppHistoryDeletesOnlyThatPackagesPlays() = runBlocking {
        dao.upsertTrackedApp(
            TrackedAppEntity(
                packageName = "com.spotify.music",
                displayName = "Spotify",
                enabled = true,
                isKnownMusicApp = true,
                lastSeenEpochMs = 1_000L,
            ),
        )
        dao.upsertTrackedApp(
            TrackedAppEntity(
                packageName = "com.heytap.music",
                displayName = "Music Player",
                enabled = true,
                isKnownMusicApp = true,
                lastSeenEpochMs = 2_000L,
            ),
        )
        dao.insertPlay(
            playEvent(
                year = 2026,
                month = 6,
                dayOfMonth = 15,
                title = "Mesmerizer",
                artist = "32ki",
                sourcePackage = "com.spotify.music",
                sourceAppName = "Spotify",
                playedAtEpochMs = epochMs(2026, 6, 15, 11),
            ),
        )
        dao.insertPlay(
            playEvent(
                year = 2026,
                month = 6,
                dayOfMonth = 15,
                title = "World is Mine",
                artist = "ryo",
                sourcePackage = "com.heytap.music",
                sourceAppName = "Music Player",
                playedAtEpochMs = epochMs(2026, 6, 15, 12),
            ),
        )

        val viewModel = createViewModel()
        awaitState(viewModel) { state ->
            state.trackedApps.any { it.packageName == "com.spotify.music" && it.playCount == 1 } &&
                state.trackedApps.any { it.packageName == "com.heytap.music" && it.playCount == 1 }
        }

        viewModel.clearAppHistory("com.spotify.music")

        val afterClear = awaitState(viewModel) { state ->
            state.trackedApps.any { it.packageName == "com.spotify.music" && it.playCount == 0 }
        }
        val remainingPlays = dao.getAllPlays()
        assertEquals(1, remainingPlays.size)
        assertEquals("com.heytap.music", remainingPlays.single().sourcePackage)
        assertEquals(1, afterClear.trackedApps.first { it.packageName == "com.heytap.music" }.playCount)
        assertTrue(dao.getTrackedApp("com.spotify.music")!!.enabled)
    }

    @Test
    fun updatingMaxDurationAndUnignoringPersistsToStore() = runBlocking {
        dao.upsertIgnoredEntry(
            IgnoredEntryEntity(
                type = IgnoredEntryEntity.TYPE_TRACK,
                normalizedKey = TrackNormalizer.trackKey("Long Podcast", "Host"),
                displayLabel = "Long Podcast — Host",
                createdAtEpochMs = 5_000L,
            ),
        )

        val viewModel = createViewModel()
        val initial = awaitState(viewModel) { it.ignoredEntries.size == 1 }
        assertEquals(20, initial.prefs.maxDurationMinutes)
        val entryId = initial.ignoredEntries.single().id

        viewModel.setMaxDurationMinutes(null)
        viewModel.removeIgnoredEntry(entryId)

        val updated = awaitState(viewModel) { state ->
            state.prefs.maxDurationMinutes == null && state.ignoredEntries.isEmpty()
        }
        assertNull(updated.prefs.maxDurationMinutes)
        assertNull(appPreferences.currentPrefs().maxDurationMinutes)
        assertTrue(dao.getAllIgnoredEntries().isEmpty())
    }

    @Test
    fun knownAndSeenMusicAppsPinAboveOtherInstalledApps() = runBlocking {
        dao.upsertTrackedApp(
            TrackedAppEntity(
                packageName = "com.example.seenplayer",
                displayName = "Zebra Seen App",
                enabled = false,
                isKnownMusicApp = false,
                lastSeenEpochMs = 3_000L,
            ),
        )

        val installedApps = listOf(
            InstalledAppInfo("com.android.chrome", "Chrome"),
            InstalledAppInfo("com.example.notes", "Alpha Notes"),
            InstalledAppInfo("in.krosbits.musicolet", "Musicolet"),
            InstalledAppInfo("com.example.seenplayer", "Zebra Seen App"),
        )

        val viewModel = createViewModel(installedApps = installedApps)
        val state = awaitState(viewModel) { it.trackedApps.size == 4 && !it.isLoadingInstalledApps }

        // Known music apps & seen apps must appear before generic installed launcher apps.
        val pkgs = state.trackedApps.map { it.packageName }
        assertEquals(
            listOf(
                "in.krosbits.musicolet",
                "com.example.seenplayer",
                "com.example.notes",
                "com.android.chrome",
            ),
            pkgs,
        )
        assertTrue(state.trackedApps.first { it.packageName == "in.krosbits.musicolet" }.enabled)
        assertFalse(state.trackedApps.first { it.packageName == "com.android.chrome" }.enabled)

        // Observed app with lastSeenEpochMs > 0L is marked hasBeenSeen.
        val seenItem = state.trackedApps.first { it.packageName == "com.example.seenplayer" }
        assertTrue(seenItem.hasBeenSeen)
        assertTrue(seenItem.isPinned)

        // Unseen generic app starts unpinned and not seen.
        val initialNotes = state.trackedApps.first { it.packageName == "com.example.notes" }
        assertFalse(initialNotes.hasBeenSeen)
        assertFalse(initialNotes.isPinned)

        // Enabling an unseen generic app pins it while enabled without marking hasBeenSeen.
        viewModel.setAppEnabled("com.example.notes", true)
        val afterEnable = awaitState(viewModel) { s ->
            s.trackedApps.first { it.packageName == "com.example.notes" }.enabled
        }
        val enabledNotes = afterEnable.trackedApps.first { it.packageName == "com.example.notes" }
        assertTrue(enabledNotes.enabled)
        assertTrue(enabledNotes.isPinned)
        assertFalse(enabledNotes.hasBeenSeen)
        assertEquals(0L, dao.getTrackedApp("com.example.notes")!!.lastSeenEpochMs)
        assertTrue(dao.getTrackedApp("com.example.notes")!!.enabled)

        // Turning the unseen app back off keeps hasBeenSeen == false and unpins it.
        viewModel.setAppEnabled("com.example.notes", false)
        val afterDisable = awaitState(viewModel) { s ->
            !s.trackedApps.first { it.packageName == "com.example.notes" }.enabled
        }
        val disabledNotes = afterDisable.trackedApps.first { it.packageName == "com.example.notes" }
        assertFalse(disabledNotes.enabled)
        assertFalse(disabledNotes.hasBeenSeen)
        assertFalse(disabledNotes.isPinned)
        assertFalse(dao.getTrackedApp("com.example.notes")!!.enabled)
    }

    @Test
    fun clearHistoryOverflowAndDialogMessageRespectPlayCountAndAvoidDuplicateRecorded() {
        val seenZeroPlays = TrackedAppItem(
            packageName = "com.spotify.music",
            displayName = "Spotify",
            enabled = true,
            isKnownMusicApp = true,
            hasBeenSeen = true,
            isInstalled = true,
            playCount = 0,
            totalDurationMs = 0L,
        )
        assertFalse(shouldShowClearHistoryOverflow(seenZeroPlays))

        val singlePlayApp = seenZeroPlays.copy(playCount = 1, totalDurationMs = 180_000L)
        assertTrue(shouldShowClearHistoryOverflow(singlePlayApp))
        assertEquals(
            "Permanently delete all 1 recorded play from Spotify? Your tracking toggle and other apps' plays will stay untouched.",
            formatClearAppHistoryMessage(singlePlayApp),
        )

        val multiPlayApp = seenZeroPlays.copy(playCount = 5, totalDurationMs = 900_000L)
        assertTrue(shouldShowClearHistoryOverflow(multiPlayApp))
        assertEquals(
            "Permanently delete all 5 recorded plays from Spotify? Your tracking toggle and other apps' plays will stay untouched.",
            formatClearAppHistoryMessage(multiPlayApp),
        )
        assertEquals(
            "Permanently delete any recorded plays from Spotify? Your tracking toggle and other apps' plays will stay untouched.",
            formatClearAppHistoryMessage(seenZeroPlays),
        )
    }

    @Test
    fun disablingDisconnectWarningInvokesCancelHookAndTracksHealth() = runBlocking {
        val cancelCalls = AtomicInteger(0)
        val serviceBound = MutableStateFlow(true)
        var permState = SettingsPermissionState(
            hasNotificationAccess = true,
            batteryUnrestricted = true,
            hasPostNotificationsPermission = true,
            hasAudioStoragePermission = false,
        )

        val viewModel = createViewModel(
            permissionStateProvider = { permState },
            onCancelDisconnectWarning = { cancelCalls.incrementAndGet() },
            isServiceBoundFlow = serviceBound,
        )

        val initial = awaitState(viewModel) { it.trackingHealth == TrackingHealth.TRACKING }
        assertTrue(initial.prefs.disconnectWarningEnabled)
        assertFalse(initial.prefs.persistentNotificationEnabled)
        assertFalse(initial.prefs.trackingPaused)

        viewModel.setDisconnectWarningEnabled(false)
        awaitState(viewModel) { !it.prefs.disconnectWarningEnabled }
        assertEquals(1, cancelCalls.get())

        viewModel.setTrackingPaused(true)
        val paused = awaitState(viewModel) { it.prefs.trackingPaused }
        assertEquals(TrackingHealth.PAUSED, paused.trackingHealth)

        permState = permState.copy(hasNotificationAccess = false)
        viewModel.refreshPermissionStatus()
        val missingPerm = awaitState(viewModel) { !it.permissions.hasNotificationAccess }
        assertEquals(TrackingHealth.PERMISSION_MISSING, missingPerm.trackingHealth)
    }

    @Test
    fun backupExportAndImportStreamRoundTripAndReportErrors() = runBlocking {
        dao.insertPlay(
            playEvent(
                year = 2026,
                month = 7,
                dayOfMonth = 1,
                title = "Tell Your World",
                artist = "kz",
                sourcePackage = "com.spotify.music",
                sourceAppName = "Spotify",
                playedAtEpochMs = epochMs(2026, 7, 1, 15),
            ),
        )

        val viewModel = createViewModel()
        val backupFile = File(tempDir, "roundtrip.zip")
        val backupUri = Uri.fromFile(backupFile)

        viewModel.exportBackup(context, backupUri)
        val exportEvent = withTimeout(5_000L) { viewModel.events.first() }
        assertTrue(exportEvent is SettingsUiEvent.ShowMessage)
        assertEquals(
            "Exported 1 plays & 0 covers",
            (exportEvent as SettingsUiEvent.ShowMessage).message,
        )
        assertTrue(backupFile.length() > 0L)

        // Import same file: 1 duplicate skipped; then delete play and re-import: 1 restored.
        viewModel.importBackup(context, backupUri)
        val duplicateEvent = withTimeout(5_000L) { viewModel.events.first() }
        assertEquals(
            "Restored 0 plays (1 skipped)",
            (duplicateEvent as SettingsUiEvent.ShowMessage).message,
        )

        dao.deletePlaysByPackage("com.spotify.music")
        assertEquals(0, dao.getAllPlays().size)

        viewModel.importBackup(context, backupUri)
        val restoredEvent = withTimeout(5_000L) { viewModel.events.first() }
        assertEquals(
            "Restored 1 plays (0 skipped)",
            (restoredEvent as SettingsUiEvent.ShowMessage).message,
        )
        assertEquals(1, dao.getAllPlays().size)

        // Corrupt archive shows clean message without crashing.
        val corruptFile = File(tempDir, "bad.zip").apply { writeText("not a zip") }
        viewModel.importBackup(context, Uri.fromFile(corruptFile))
        val errorEvent = withTimeout(5_000L) { viewModel.events.first() }
        assertTrue((errorEvent as SettingsUiEvent.ShowMessage).message.startsWith("Restore failed:"))
        val idleAfterError = awaitState(viewModel) { !it.backupState.isRunning }
        assertFalse(idleAfterError.backupState.isRunning)
    }

    private fun createViewModel(
        installedApps: List<InstalledAppInfo> = emptyList(),
        permissionStateProvider: () -> SettingsPermissionState = {
            SettingsPermissionState(
                hasNotificationAccess = true,
                batteryUnrestricted = true,
                hasPostNotificationsPermission = true,
                hasAudioStoragePermission = false,
            )
        },
        onCancelDisconnectWarning: () -> Unit = {},
        isServiceBoundFlow: MutableStateFlow<Boolean> = MutableStateFlow(true),
    ): SettingsViewModel {
        val store = ViewModelStore()
        viewModelStores += store
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = SettingsViewModel(
                statsDao = dao,
                appPreferences = appPreferences,
                backupManager = backupManager,
                todayProvider = { LocalDate.of(2026, 12, 7) },
                permissionStateProvider = permissionStateProvider,
                installedAppsProvider = { installedApps },
                onCancelDisconnectWarning = onCancelDisconnectWarning,
                isServiceBoundFlow = isServiceBoundFlow,
                ioDispatcher = testDispatcher,
            ) as T
        }
        return ViewModelProvider(store, factory)[SettingsViewModel::class.java].also {
            createdViewModels += it
        }
    }

    private suspend fun awaitState(
        viewModel: SettingsViewModel,
        predicate: (SettingsUiState) -> Boolean,
    ): SettingsUiState = withTimeout(5_000L) {
        viewModel.uiState.first(predicate)
    }

    private fun playEvent(
        year: Int,
        month: Int,
        dayOfMonth: Int,
        title: String,
        artist: String,
        sourcePackage: String,
        sourceAppName: String,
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
