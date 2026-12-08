package com.zuraruldev.mikusongstracker.ui.years

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.zuraruldev.mikusongstracker.data.db.StatsDao
import com.zuraruldev.mikusongstracker.data.db.YearOverviewRow
import com.zuraruldev.mikusongstracker.data.prefs.AppPreferences
import com.zuraruldev.mikusongstracker.di.AppContainer
import com.zuraruldev.mikusongstracker.domain.WrappedUnlockPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.time.ZoneId

/**
 * Per-year summary item rendered on the Years archive screen.
 */
data class YearArchiveItem(
    val year: Int,
    val isCurrentYear: Boolean,
    val totalSongs: Int,
    val totalDurationMs: Long,
    val topSongTitle: String?,
    val topSongArtist: String?,
    val isWrappedUnlocked: Boolean,
    val daysUntilWrappedUnlock: Int,
)

/**
 * Reactive UI state for the Years archive tab, ordered newest first.
 */
data class YearsUiState(
    val currentYear: Int,
    val years: List<YearArchiveItem> = emptyList(),
    val isLoaded: Boolean = false,
    val errorMessage: String? = null,
)

/**
 * Coordinates the Years archive list, computing per-year Wrapped unlock states from
 * [WrappedUnlockPolicy] and current user preferences.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class YearsViewModel(
    statsDao: StatsDao,
    appPreferences: AppPreferences,
    private val todayProvider: () -> LocalDate = { LocalDate.now(ZoneId.systemDefault()) },
) : ViewModel() {

    private val initialToday = todayProvider()
    private val todayFlow = MutableStateFlow(initialToday)
    private val retryTrigger = MutableStateFlow(0)

    private val availableYearsResultFlow: Flow<Result<List<YearOverviewRow>>> =
        retryTrigger.flatMapLatest {
            statsDao.observeAvailableYears()
                .map<List<YearOverviewRow>, Result<List<YearOverviewRow>>> { Result.success(it) }
                .catch { throwable ->
                    if (throwable is CancellationException) throw throwable
                    emit(Result.failure(throwable))
                }
        }

    val uiState: StateFlow<YearsUiState> = combine(
        availableYearsResultFlow,
        appPreferences.prefsFlow,
        todayFlow,
    ) { yearRowsResult, prefs, today ->
        val error = yearRowsResult.exceptionOrNull()?.let {
            it.message ?: "Unable to load yearly archives"
        }
        val yearRows = yearRowsResult.getOrDefault(emptyList())
        val items = yearRows
            .sortedByDescending { it.year }
            .map { row ->
                val cleanTitle = row.topSongTitle?.trim()?.takeIf { it.isNotEmpty() }
                val cleanArtist = row.topSongArtist?.trim()?.takeIf {
                    it.isNotEmpty() && !it.equals("<unknown>", ignoreCase = true)
                }
                val unlocked = WrappedUnlockPolicy.isUnlocked(
                    targetYear = row.year,
                    today = today,
                    previewEarly = prefs.previewWrappedEarly,
                )
                val daysUntil = WrappedUnlockPolicy.daysUntilUnlock(
                    targetYear = row.year,
                    today = today,
                )
                YearArchiveItem(
                    year = row.year,
                    isCurrentYear = row.year == today.year,
                    totalSongs = row.totalSongs,
                    totalDurationMs = row.totalDurationMs,
                    topSongTitle = cleanTitle,
                    topSongArtist = cleanArtist,
                    isWrappedUnlocked = unlocked,
                    daysUntilWrappedUnlock = daysUntil,
                )
            }
        YearsUiState(
            currentYear = today.year,
            years = items,
            isLoaded = true,
            errorMessage = error,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = YearsUiState(
            currentYear = initialToday.year,
            years = emptyList(),
            isLoaded = false,
        ),
    )

    fun refreshAvailability() {
        todayFlow.value = todayProvider()
    }

    fun retry() {
        retryTrigger.value += 1
    }

    companion object {
        fun factory(
            container: AppContainer,
            todayProvider: () -> LocalDate = { LocalDate.now(ZoneId.systemDefault()) },
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass.isAssignableFrom(YearsViewModel::class.java)) {
                    "Unknown ViewModel class: ${modelClass.name}"
                }
                return YearsViewModel(
                    statsDao = container.statsDao,
                    appPreferences = container.appPreferences,
                    todayProvider = todayProvider,
                ) as T
            }
        }
    }
}
