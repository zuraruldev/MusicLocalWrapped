package com.zuraruldev.mikusongstracker.ui.home

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.zuraruldev.mikusongstracker.data.db.AppBreakdownRow
import com.zuraruldev.mikusongstracker.data.db.PeriodSummary
import com.zuraruldev.mikusongstracker.data.db.RankedArtist
import com.zuraruldev.mikusongstracker.data.db.StatsDao
import com.zuraruldev.mikusongstracker.data.prefs.AppPreferences
import com.zuraruldev.mikusongstracker.data.prefs.UserPrefs
import com.zuraruldev.mikusongstracker.di.AppContainer
import com.zuraruldev.mikusongstracker.domain.WrappedUnlockPolicy
import com.zuraruldev.mikusongstracker.tracking.NowPlayingPreview
import com.zuraruldev.mikusongstracker.tracking.OemSetupHelper
import com.zuraruldev.mikusongstracker.tracking.TrackingHealth
import com.zuraruldev.mikusongstracker.tracking.TrackingStatusRegistry
import com.zuraruldev.mikusongstracker.ui.components.TimePeriod
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import java.time.LocalDate
import java.time.ZoneId

/**
 * UI state backing the Option B Card Hub Home screen.
 */
data class HomeUiState(
    val selectedYear: Int,
    val currentYear: Int,
    val availableYears: List<Int>,
    val selectedPeriod: TimePeriod,
    val summary: PeriodSummary,
    val topArtistsPreview: String,
    val appBreakdownPreview: String,
    val trackingHealth: TrackingHealth,
    val nowPlaying: NowPlayingPreview?,
    val greetingName: String,
    val bannerParticlesEnabled: Boolean = true,
    val isWrappedUnlocked: Boolean,
    val daysUntilWrapped: Int,
    val needsSetup: Boolean,
    val batteryUnrestricted: Boolean,
    val isLoaded: Boolean = false,
    val errorMessage: String? = null,
)

private data class SelectionState(
    val selectedYear: Int,
    val selectedPeriod: TimePeriod,
)

private data class PermissionAndDateState(
    val hasNotificationAccess: Boolean,
    val batteryUnrestricted: Boolean,
    val today: LocalDate,
)

private data class QueryKey(
    val year: Int,
    val period: TimePeriod,
    val month: Int?,
    val dayOfMonth: Int?,
)

private data class PeriodStats(
    val queryKey: QueryKey,
    val summary: PeriodSummary,
    val topArtistsPreview: String,
    val appBreakdownPreview: String,
)

/**
 * Coordinates Home hub listening summaries, year/period switching, live tracking health,
 * setup status, and annual Wrapped unlock state.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    private val statsDao: StatsDao,
    appPreferences: AppPreferences,
    private val todayProvider: () -> LocalDate = { LocalDate.now(ZoneId.systemDefault()) },
    private val hasNotificationAccessProvider: () -> Boolean = { false },
    private val isIgnoringBatteryOptimizationsProvider: () -> Boolean = { false },
    isServiceBoundFlow: StateFlow<Boolean> = TrackingStatusRegistry.isServiceBound,
    nowPlayingFlow: StateFlow<NowPlayingPreview?> = TrackingStatusRegistry.nowPlaying,
) : ViewModel() {

    private val initialToday = todayProvider()
    private val initialPermission = PermissionAndDateState(
        hasNotificationAccess = hasNotificationAccessProvider(),
        batteryUnrestricted = isIgnoringBatteryOptimizationsProvider(),
        today = initialToday,
    )

    private val selectionFlow = MutableStateFlow(
        SelectionState(
            selectedYear = initialToday.year,
            selectedPeriod = TimePeriod.MONTH,
        ),
    )

    private val permissionAndDateFlow = MutableStateFlow(initialPermission)
    private val retryTrigger = MutableStateFlow(0)

    private val periodStatsFlow: Flow<Result<PeriodStats>> = combine(
        selectionFlow,
        permissionAndDateFlow,
        retryTrigger,
    ) { selection, permAndDate, retryEpoch ->
            val today = permAndDate.today
            val effectivePeriod = if (selection.selectedYear != today.year) {
                TimePeriod.YEAR
            } else {
                selection.selectedPeriod
            }
            QueryKey(
                year = selection.selectedYear,
                period = effectivePeriod,
                month = when (effectivePeriod) {
                    TimePeriod.TODAY, TimePeriod.MONTH -> today.monthValue
                    TimePeriod.YEAR -> null
                },
                dayOfMonth = when (effectivePeriod) {
                    TimePeriod.TODAY -> today.dayOfMonth
                    TimePeriod.MONTH, TimePeriod.YEAR -> null
                },
            ) to retryEpoch
        }
        .distinctUntilChanged()
        .flatMapLatest { (key, _) ->
            combine(
                statsDao.observeSummary(
                    year = key.year,
                    month = key.month,
                    dayOfMonth = key.dayOfMonth,
                    sourcePackage = null,
                ),
                statsDao.observeTopArtists(
                    year = key.year,
                    month = key.month,
                    dayOfMonth = key.dayOfMonth,
                    sourcePackage = null,
                    limit = TOP_ARTISTS_PREVIEW_LIMIT,
                ),
                statsDao.observeAppBreakdown(
                    year = key.year,
                    month = key.month,
                    dayOfMonth = key.dayOfMonth,
                ),
            ) { summary, topArtists, appBreakdown ->
                Result.success(
                    PeriodStats(
                        queryKey = key,
                        summary = summary,
                        topArtistsPreview = formatTopArtistsPreview(topArtists),
                        appBreakdownPreview = formatAppBreakdownPreview(appBreakdown),
                    ),
                )
            }.catch { error ->
                emit(Result.failure(error))
            }
        }

    private val trackingFlow = combine(isServiceBoundFlow, nowPlayingFlow) { isBound, nowPlaying ->
        isBound to nowPlaying
    }

    val uiState: StateFlow<HomeUiState> = combine(
        periodStatsFlow,
        statsDao.observeAvailableYears().catch { emit(emptyList()) },
        appPreferences.prefsFlow,
        permissionAndDateFlow,
        trackingFlow,
    ) { periodStatsResult, yearRows, prefs, permAndDate, (isBound, nowPlaying) ->
        val today = permAndDate.today
        val selection = selectionFlow.value
        val periodStats = periodStatsResult.getOrNull()
        val selectedYear = periodStats?.queryKey?.year ?: selection.selectedYear
        val selectedPeriod = periodStats?.queryKey?.period ?: if (selectedYear != today.year) {
            TimePeriod.YEAR
        } else {
            selection.selectedPeriod
        }
        val availableYears = (yearRows.map { it.year } + today.year + selectedYear)
            .distinct()
            .sortedDescending()
        val isWrappedUnlocked = WrappedUnlockPolicy.isUnlocked(
            targetYear = selectedYear,
            today = today,
            previewEarly = prefs.previewWrappedEarly,
        )
        val daysUntilWrapped = WrappedUnlockPolicy.daysUntilUnlock(
            targetYear = selectedYear,
            today = today,
        )
        val trackingHealth = TrackingStatusRegistry.computeHealth(
            hasNotificationAccess = permAndDate.hasNotificationAccess,
            isBound = isBound,
            isPaused = prefs.trackingPaused,
        )

        HomeUiState(
            selectedYear = selectedYear,
            currentYear = today.year,
            availableYears = availableYears,
            selectedPeriod = selectedPeriod,
            summary = periodStats?.summary ?: PeriodSummary(),
            topArtistsPreview = periodStats?.topArtistsPreview ?: NO_ARTISTS_PREVIEW,
            appBreakdownPreview = periodStats?.appBreakdownPreview ?: NO_APPS_PREVIEW,
            trackingHealth = trackingHealth,
            nowPlaying = nowPlaying,
            greetingName = prefs.greetingName,
            bannerParticlesEnabled = prefs.bannerParticlesEnabled,
            isWrappedUnlocked = isWrappedUnlocked,
            daysUntilWrapped = daysUntilWrapped,
            needsSetup = !permAndDate.hasNotificationAccess,
            batteryUnrestricted = permAndDate.batteryUnrestricted,
            isLoaded = true,
            errorMessage = periodStatsResult.exceptionOrNull()?.let {
                "Could not load listening stats. Tap retry to reload."
            },
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = HomeUiState(
            selectedYear = initialToday.year,
            currentYear = initialToday.year,
            availableYears = listOf(initialToday.year),
            selectedPeriod = TimePeriod.MONTH,
            summary = PeriodSummary(),
            topArtistsPreview = NO_ARTISTS_PREVIEW,
            appBreakdownPreview = NO_APPS_PREVIEW,
            trackingHealth = TrackingStatusRegistry.computeHealth(
                hasNotificationAccess = initialPermission.hasNotificationAccess,
                isBound = isServiceBoundFlow.value,
                isPaused = false,
            ),
            nowPlaying = nowPlayingFlow.value,
            greetingName = UserPrefs().greetingName,
            bannerParticlesEnabled = UserPrefs().bannerParticlesEnabled,
            isWrappedUnlocked = WrappedUnlockPolicy.isUnlocked(
                targetYear = initialToday.year,
                today = initialToday,
                previewEarly = false,
            ),
            daysUntilWrapped = WrappedUnlockPolicy.daysUntilUnlock(
                targetYear = initialToday.year,
                today = initialToday,
            ),
            needsSetup = !initialPermission.hasNotificationAccess,
            batteryUnrestricted = initialPermission.batteryUnrestricted,
            isLoaded = false,
            errorMessage = null,
        ),
    )

    fun retry() {
        retryTrigger.update { it + 1 }
    }

    fun selectPeriod(period: TimePeriod) {
        val currentYear = todayProvider().year
        selectionFlow.update { current ->
            if (current.selectedYear != currentYear) {
                // Past years only store/expose full-year summaries; ignore Today/Month switches.
                current.copy(selectedPeriod = TimePeriod.YEAR)
            } else {
                current.copy(selectedPeriod = period)
            }
        }
    }

    fun selectYear(year: Int) {
        val currentYear = todayProvider().year
        selectionFlow.update { current ->
            if (year != currentYear) {
                SelectionState(selectedYear = year, selectedPeriod = TimePeriod.YEAR)
            } else {
                SelectionState(selectedYear = year, selectedPeriod = current.selectedPeriod)
            }
        }
    }

    fun refreshPermissionStatus(
        hasNotificationAccess: Boolean = hasNotificationAccessProvider(),
        batteryUnrestricted: Boolean = isIgnoringBatteryOptimizationsProvider(),
    ) {
        permissionAndDateFlow.value = PermissionAndDateState(
            hasNotificationAccess = hasNotificationAccess,
            batteryUnrestricted = batteryUnrestricted,
            today = todayProvider(),
        )
    }

    fun refreshPermissionStatus(context: Context) {
        refreshPermissionStatus(
            hasNotificationAccess = OemSetupHelper.hasNotificationAccess(context),
            batteryUnrestricted = OemSetupHelper.isIgnoringBatteryOptimizations(context),
        )
    }

    private fun formatTopArtistsPreview(artists: List<RankedArtist>): String {
        if (artists.isEmpty()) return NO_ARTISTS_PREVIEW
        return artists.take(TOP_ARTISTS_PREVIEW_LIMIT).joinToString(" • ") { it.artist }
    }

    private fun formatAppBreakdownPreview(apps: List<AppBreakdownRow>): String {
        if (apps.isEmpty()) return NO_APPS_PREVIEW
        return apps.take(APP_PREVIEW_LIMIT).joinToString(" • ") { "${it.sourceAppName} (${it.playCount})" }
    }

    companion object {
        private const val TOP_ARTISTS_PREVIEW_LIMIT = 3
        private const val APP_PREVIEW_LIMIT = 3
        private const val NO_ARTISTS_PREVIEW = "No artists recorded yet"
        private const val NO_APPS_PREVIEW = "No music apps tracked yet"

        fun factory(
            container: AppContainer,
            context: Context,
            todayProvider: () -> LocalDate = { LocalDate.now(ZoneId.systemDefault()) },
        ): ViewModelProvider.Factory {
            val appContext = context.applicationContext ?: context
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(HomeViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return HomeViewModel(
                        statsDao = container.statsDao,
                        appPreferences = container.appPreferences,
                        todayProvider = todayProvider,
                        hasNotificationAccessProvider = { OemSetupHelper.hasNotificationAccess(appContext) },
                        isIgnoringBatteryOptimizationsProvider = {
                            OemSetupHelper.isIgnoringBatteryOptimizations(appContext)
                        },
                    ) as T
                }
            }
        }
    }
}
