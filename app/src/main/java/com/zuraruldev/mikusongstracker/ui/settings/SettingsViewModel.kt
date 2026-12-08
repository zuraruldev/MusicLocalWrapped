package com.zuraruldev.mikusongstracker.ui.settings

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.zuraruldev.mikusongstracker.data.KnownMusicApps
import com.zuraruldev.mikusongstracker.data.backup.BackupManager
import com.zuraruldev.mikusongstracker.data.db.AppBreakdownRow
import com.zuraruldev.mikusongstracker.data.db.IgnoredEntryEntity
import com.zuraruldev.mikusongstracker.data.db.StatsDao
import com.zuraruldev.mikusongstracker.data.db.TrackedAppEntity
import com.zuraruldev.mikusongstracker.data.prefs.AppPreferences
import com.zuraruldev.mikusongstracker.data.prefs.UserPrefs
import com.zuraruldev.mikusongstracker.di.AppContainer
import com.zuraruldev.mikusongstracker.tracking.OemSetupHelper
import com.zuraruldev.mikusongstracker.tracking.TrackingHealth
import com.zuraruldev.mikusongstracker.tracking.TrackingStatusRegistry
import com.zuraruldev.mikusongstracker.tracking.TrackingWatchdogWorker
import com.zuraruldev.mikusongstracker.ui.home.hasAudioArtPermission
import com.zuraruldev.mikusongstracker.ui.home.hasPostNotificationsPermission
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId

/**
 * Lightweight descriptor for an installed launcher activity returned by [PackageManager].
 */
data class InstalledAppInfo(
    val packageName: String,
    val displayName: String,
)

/**
 * Unified row for the Tracked Apps picker merging launcher apps, [TrackedAppEntity],
 * and per-package historical listening totals.
 */
data class TrackedAppItem(
    val packageName: String,
    val displayName: String,
    val enabled: Boolean,
    val isKnownMusicApp: Boolean,
    val hasBeenSeen: Boolean,
    val isInstalled: Boolean,
    val playCount: Int,
    val totalDurationMs: Long,
) {
    val isPinned: Boolean
        get() = isKnownMusicApp || hasBeenSeen || playCount > 0 || enabled
}

/**
 * Snapshot of Android runtime/system permissions surfaced on the Settings screen.
 */
data class SettingsPermissionState(
    val hasNotificationAccess: Boolean = false,
    val batteryUnrestricted: Boolean = false,
    val hasPostNotificationsPermission: Boolean = true,
    val hasAudioStoragePermission: Boolean = false,
)

/**
 * Progress state for active SAF `.zip` backup export or restore operations.
 */
data class BackupProgressState(
    val isRunning: Boolean = false,
    val isImport: Boolean = false,
    val progress: Float = 0f,
)

/**
 * One-shot snackbar notifications emitted by [SettingsViewModel].
 */
sealed interface SettingsUiEvent {
    data class ShowMessage(val message: String) : SettingsUiEvent
}

/**
 * Reactive UI state backing the Settings tab, Tracked Apps picker, Ignore list sheet,
 * and SAF Backup & Restore controls.
 */
data class SettingsUiState(
    val prefs: UserPrefs = UserPrefs(),
    val currentYear: Int = LocalDate.now(ZoneId.systemDefault()).year,
    val trackingHealth: TrackingHealth = TrackingHealth.PERMISSION_MISSING,
    val permissions: SettingsPermissionState = SettingsPermissionState(),
    val trackedApps: List<TrackedAppItem> = emptyList(),
    val ignoredEntries: List<IgnoredEntryEntity> = emptyList(),
    val isLoadingInstalledApps: Boolean = false,
    val installedAppsError: String? = null,
    val backupState: BackupProgressState = BackupProgressState(),
)

/**
 * Coordinates MikuSongsTracker settings, reliability toggles, Tracked Apps discovery/filtering,
 * Ignored Entries management, and streaming `.zip` backup export/import.
 */
class SettingsViewModel(
    private val statsDao: StatsDao,
    private val appPreferences: AppPreferences,
    private val backupManager: BackupManager,
    private val todayProvider: () -> LocalDate = { LocalDate.now(ZoneId.systemDefault()) },
    private val permissionStateProvider: () -> SettingsPermissionState = { SettingsPermissionState() },
    private val installedAppsProvider: suspend () -> List<InstalledAppInfo> = { emptyList() },
    private val onCancelDisconnectWarning: () -> Unit = {},
    private val selfPackageName: String = "",
    isServiceBoundFlow: StateFlow<Boolean> = TrackingStatusRegistry.isServiceBound,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val initialToday = todayProvider()
    private val initialPermissions = permissionStateProvider()

    private val permissionsFlow = MutableStateFlow(initialPermissions)
    private val todayFlow = MutableStateFlow(initialToday)
    private val installedAppsFlow = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    private val isLoadingAppsFlow = MutableStateFlow(false)
    private val installedAppsErrorFlow = MutableStateFlow<String?>(null)
    private val backupStateFlow = MutableStateFlow(BackupProgressState())

    private val eventChannel = Channel<SettingsUiEvent>(Channel.BUFFERED)
    val events: Flow<SettingsUiEvent> = eventChannel.receiveAsFlow()

    init {
        refreshInstalledApps()
    }

    private val databaseFlows = combine(
        statsDao.observeTrackedApps(),
        statsDao.observeAllTimeAppBreakdown(),
        statsDao.observeIgnoredEntries(),
    ) { trackedEntities, breakdownRows, ignoredEntries ->
        Triple(trackedEntities, breakdownRows, ignoredEntries)
    }

    private val appDiscoveryFlow = combine(
        installedAppsFlow,
        isLoadingAppsFlow,
        installedAppsErrorFlow,
    ) { installedApps, isLoadingApps, installedAppsError ->
        Triple(installedApps, isLoadingApps, installedAppsError)
    }

    private val localControlFlows = combine(
        permissionsFlow,
        todayFlow,
        appDiscoveryFlow,
        backupStateFlow,
    ) { permissions, today, (installedApps, isLoadingApps, installedAppsError), backupState ->
        LocalControlSnapshot(
            permissions = permissions,
            today = today,
            installedApps = installedApps,
            isLoadingApps = isLoadingApps,
            installedAppsError = installedAppsError,
            backupState = backupState,
        )
    }

    val uiState: StateFlow<SettingsUiState> = combine(
        appPreferences.prefsFlow,
        databaseFlows,
        localControlFlows,
        isServiceBoundFlow,
    ) { prefs, (trackedEntities, breakdownRows, ignoredEntries), controls, isServiceBound ->
        val mergedApps = mergeTrackedApps(
            trackedEntities = trackedEntities,
            installedApps = controls.installedApps,
            breakdownRows = breakdownRows,
            selfPackageName = selfPackageName,
        )
        val health = TrackingStatusRegistry.computeHealth(
            hasNotificationAccess = controls.permissions.hasNotificationAccess,
            isBound = isServiceBound,
            isPaused = prefs.trackingPaused,
        )
        SettingsUiState(
            prefs = prefs,
            currentYear = controls.today.year,
            trackingHealth = health,
            permissions = controls.permissions,
            trackedApps = mergedApps,
            ignoredEntries = ignoredEntries,
            isLoadingInstalledApps = controls.isLoadingApps,
            installedAppsError = controls.installedAppsError,
            backupState = controls.backupState,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = SettingsUiState(
            currentYear = initialToday.year,
            trackingHealth = TrackingStatusRegistry.computeHealth(
                hasNotificationAccess = initialPermissions.hasNotificationAccess,
                isBound = isServiceBoundFlow.value,
                isPaused = false,
            ),
            permissions = initialPermissions,
        ),
    )

    fun refreshPermissionStatus(state: SettingsPermissionState = permissionStateProvider()) {
        permissionsFlow.value = state
        todayFlow.value = todayProvider()
    }

    fun refreshPermissionStatus(context: Context) {
        val appContext = context.applicationContext ?: context
        refreshPermissionStatus(readPermissionState(appContext))
    }

    fun refreshInstalledApps() {
        if (isLoadingAppsFlow.value) return
        isLoadingAppsFlow.value = true
        installedAppsErrorFlow.value = null
        viewModelScope.launch {
            try {
                val loaded = withContext(ioDispatcher) {
                    installedAppsProvider()
                }
                installedAppsFlow.value = loaded
                installedAppsErrorFlow.value = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                installedAppsErrorFlow.value = e.message ?: "Unable to read installed apps"
            } finally {
                isLoadingAppsFlow.value = false
            }
        }
    }

    fun setTrackingPaused(paused: Boolean) {
        viewModelScope.launch {
            appPreferences.setTrackingPaused(paused)
        }
    }

    fun setDisconnectWarningEnabled(enabled: Boolean) {
        viewModelScope.launch {
            appPreferences.setDisconnectWarningEnabled(enabled)
            if (!enabled) {
                onCancelDisconnectWarning()
            }
        }
    }

    fun setPersistentNotificationEnabled(enabled: Boolean) {
        viewModelScope.launch {
            appPreferences.setPersistentNotificationEnabled(enabled)
        }
    }

    fun setMaxDurationMinutes(minutes: Int?) {
        viewModelScope.launch {
            appPreferences.setMaxDurationMinutes(minutes)
        }
    }

    fun setPreviewWrappedEarly(enabled: Boolean) {
        viewModelScope.launch {
            appPreferences.setPreviewWrappedEarly(enabled)
        }
    }

    fun setGreetingName(name: String) {
        viewModelScope.launch {
            appPreferences.setGreetingName(name)
        }
    }

    fun setBannerParticlesEnabled(enabled: Boolean) {
        viewModelScope.launch {
            appPreferences.setBannerParticlesEnabled(enabled)
        }
    }

    fun setAppEnabled(packageName: String, enabled: Boolean) {
        viewModelScope.launch {
            val existing = statsDao.getTrackedApp(packageName)
            if (existing != null) {
                statsDao.upsertTrackedApp(existing.copy(enabled = enabled))
            } else {
                val installed = installedAppsFlow.value.firstOrNull { it.packageName == packageName }
                val uiItem = uiState.value.trackedApps.firstOrNull { it.packageName == packageName }
                val displayName = installed?.displayName?.takeIf { it.isNotBlank() }
                    ?: uiItem?.displayName?.takeIf { it.isNotBlank() }
                    ?: packageName
                val isKnown = KnownMusicApps.isLikelyMusicApp(packageName, displayName)
                statsDao.upsertTrackedApp(
                    TrackedAppEntity(
                        packageName = packageName,
                        displayName = displayName,
                        enabled = enabled,
                        isKnownMusicApp = isKnown,
                        lastSeenEpochMs = 0L,
                    ),
                )
            }
        }
    }

    fun clearAppHistory(packageName: String) {
        viewModelScope.launch {
            val label = uiState.value.trackedApps
                .firstOrNull { it.packageName == packageName }
                ?.displayName
                ?: packageName
            statsDao.deletePlaysByPackage(packageName)
            eventChannel.send(SettingsUiEvent.ShowMessage("Cleared history for $label"))
        }
    }

    fun removeIgnoredEntry(id: Long) {
        viewModelScope.launch {
            statsDao.deleteIgnoredEntry(id)
        }
    }

    fun exportBackup(context: Context, uri: Uri) {
        runBackupOperation(
            context = context,
            isImport = false,
            errorPrefix = "Backup failed",
        ) { appContext ->
            val outputStream = appContext.contentResolver.openOutputStream(uri)
                ?: throw IOException("Unable to open destination backup file")
            val result = outputStream.use { stream ->
                backupManager.exportZip(stream) { progress ->
                    backupStateFlow.update { current ->
                        current.copy(progress = progress.coerceIn(0f, 1f))
                    }
                }
            }
            "Exported ${result.playsExported} plays & ${result.artFilesExported} covers"
        }
    }

    fun importBackup(context: Context, uri: Uri) {
        runBackupOperation(
            context = context,
            isImport = true,
            errorPrefix = "Restore failed",
        ) { appContext ->
            val inputStream = appContext.contentResolver.openInputStream(uri)
                ?: throw IOException("Unable to open selected backup file")
            val result = inputStream.use { stream ->
                backupManager.importZip(stream) { progress ->
                    backupStateFlow.update { current ->
                        current.copy(progress = progress.coerceIn(0f, 1f))
                    }
                }
            }
            "Restored ${result.playsImported} plays (${result.playsSkippedAsDuplicate} skipped)"
        }
    }

    private fun runBackupOperation(
        context: Context,
        isImport: Boolean,
        errorPrefix: String,
        operation: suspend (Context) -> String,
    ) {
        if (backupStateFlow.value.isRunning) return
        val appContext = context.applicationContext ?: context
        backupStateFlow.value = BackupProgressState(isRunning = true, isImport = isImport, progress = 0f)

        viewModelScope.launch {
            try {
                val summary = withContext(ioDispatcher) {
                    operation(appContext)
                }
                backupStateFlow.value = BackupProgressState()
                eventChannel.send(SettingsUiEvent.ShowMessage(summary))
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalArgumentException) {
                backupStateFlow.value = BackupProgressState()
                eventChannel.send(
                    SettingsUiEvent.ShowMessage("$errorPrefix: ${e.message ?: "Invalid backup archive"}"),
                )
            } catch (e: IOException) {
                backupStateFlow.value = BackupProgressState()
                eventChannel.send(
                    SettingsUiEvent.ShowMessage("$errorPrefix: ${e.message ?: "Could not access backup file"}"),
                )
            } catch (e: Exception) {
                backupStateFlow.value = BackupProgressState()
                eventChannel.send(
                    SettingsUiEvent.ShowMessage("$errorPrefix: ${e.message ?: "Unexpected error"}"),
                )
            } finally {
                backupStateFlow.value = BackupProgressState()
            }
        }
    }

    fun showMessage(message: String) {
        eventChannel.trySend(SettingsUiEvent.ShowMessage(message))
    }

    private data class LocalControlSnapshot(
        val permissions: SettingsPermissionState,
        val today: LocalDate,
        val installedApps: List<InstalledAppInfo>,
        val isLoadingApps: Boolean,
        val installedAppsError: String?,
        val backupState: BackupProgressState,
    )

    companion object {
        internal fun mergeTrackedApps(
            trackedEntities: List<TrackedAppEntity>,
            installedApps: List<InstalledAppInfo>,
            breakdownRows: List<AppBreakdownRow>,
            selfPackageName: String = "",
        ): List<TrackedAppItem> {
            val trackedByPkg = trackedEntities.associateBy { it.packageName }
            val installedByPkg = installedApps.associateBy { it.packageName }
            val breakdownByPkg = breakdownRows.associateBy { it.sourcePackage }
            val allPackages = (trackedByPkg.keys + installedByPkg.keys + breakdownByPkg.keys)
                .filter { it.isNotBlank() && it != selfPackageName }

            return allPackages.map { pkg ->
                val tracked = trackedByPkg[pkg]
                val installed = installedByPkg[pkg]
                val breakdown = breakdownByPkg[pkg]

                val displayName = listOfNotNull(
                    installed?.displayName?.takeIf { it.isNotBlank() },
                    tracked?.displayName?.takeIf { it.isNotBlank() && it != pkg },
                    breakdown?.sourceAppName?.takeIf { it.isNotBlank() && it != pkg },
                    tracked?.displayName?.takeIf { it.isNotBlank() },
                    breakdown?.sourceAppName?.takeIf { it.isNotBlank() },
                ).firstOrNull() ?: pkg

                val isKnown = tracked?.isKnownMusicApp
                    ?: KnownMusicApps.isLikelyMusicApp(pkg, displayName)
                val enabled = tracked?.enabled ?: isKnown

                TrackedAppItem(
                    packageName = pkg,
                    displayName = displayName,
                    enabled = enabled,
                    isKnownMusicApp = isKnown,
                    hasBeenSeen = (tracked?.lastSeenEpochMs ?: 0L) > 0L,
                    isInstalled = installed != null,
                    playCount = breakdown?.playCount ?: 0,
                    totalDurationMs = breakdown?.totalDurationMs ?: 0L,
                )
            }.sortedWith(
                compareByDescending<TrackedAppItem> { it.isPinned }
                    .thenByDescending { it.isKnownMusicApp }
                    .thenByDescending { it.playCount > 0 }
                    .thenByDescending { it.enabled }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.displayName }
                    .thenBy { it.packageName },
            )
        }

        internal fun queryInstalledLauncherApps(context: Context): List<InstalledAppInfo> {
            val pm = context.packageManager
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.queryIntentActivities(intent, 0)
                }
            }.getOrDefault(emptyList())

            val selfPkg = context.packageName
            val byPackage = LinkedHashMap<String, InstalledAppInfo>()
            for (info in resolved) {
                val pkg = info.activityInfo?.packageName?.trim().orEmpty()
                if (pkg.isEmpty() || pkg == selfPkg) continue
                val label = runCatching { info.loadLabel(pm)?.toString()?.trim() }
                    .getOrNull()
                    ?.takeIf { it.isNotEmpty() }
                    ?: pkg
                val existing = byPackage[pkg]
                if (existing == null || (existing.displayName == pkg && label != pkg)) {
                    byPackage[pkg] = InstalledAppInfo(packageName = pkg, displayName = label)
                }
            }
            return byPackage.values.sortedWith(
                compareBy(String.CASE_INSENSITIVE_ORDER) { it.displayName },
            )
        }

        internal fun readPermissionState(context: Context): SettingsPermissionState =
            SettingsPermissionState(
                hasNotificationAccess = OemSetupHelper.hasNotificationAccess(context),
                batteryUnrestricted = OemSetupHelper.isIgnoringBatteryOptimizations(context),
                hasPostNotificationsPermission = hasPostNotificationsPermission(context),
                hasAudioStoragePermission = hasAudioArtPermission(context),
            )

        fun factory(
            container: AppContainer,
            context: Context,
            todayProvider: () -> LocalDate = { LocalDate.now(ZoneId.systemDefault()) },
        ): ViewModelProvider.Factory {
            val appContext = context.applicationContext ?: context
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(SettingsViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return SettingsViewModel(
                        statsDao = container.statsDao,
                        appPreferences = container.appPreferences,
                        backupManager = container.backupManager,
                        todayProvider = todayProvider,
                        permissionStateProvider = { readPermissionState(appContext) },
                        installedAppsProvider = { queryInstalledLauncherApps(appContext) },
                        onCancelDisconnectWarning = {
                            TrackingWatchdogWorker.cancelDisconnectWarning(appContext)
                        },
                        selfPackageName = appContext.packageName,
                    ) as T
                }
            }
        }
    }
}
