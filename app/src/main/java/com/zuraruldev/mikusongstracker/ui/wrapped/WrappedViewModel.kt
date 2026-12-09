package com.zuraruldev.mikusongstracker.ui.wrapped

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.zuraruldev.mikusongstracker.data.db.StatsDao
import com.zuraruldev.mikusongstracker.data.db.YearOverviewRow
import com.zuraruldev.mikusongstracker.data.prefs.AppPreferences
import com.zuraruldev.mikusongstracker.data.wrapped.WrappedData
import com.zuraruldev.mikusongstracker.data.wrapped.WrappedRepository
import com.zuraruldev.mikusongstracker.di.AppContainer
import com.zuraruldev.mikusongstracker.domain.WrappedUnlockPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

/**
 * One-shot poster export events emitted by [WrappedViewModel].
 */
sealed interface WrappedUiEvent {
    data class PosterSaved(val uri: Uri, val year: Int) : WrappedUiEvent
    data class PosterShareReady(val uri: Uri, val year: Int) : WrappedUiEvent
    data class ExportFailed(val message: String) : WrappedUiEvent
}

/**
 * Reactive UI state backing the Wrapped tab, 5-slide story player, and scrollable poster exporter.
 */
data class WrappedUiState(
    val currentYear: Int,
    val activeYear: Int,
    val isCurrentYearUnlocked: Boolean,
    val daysUntilCurrentUnlock: Int,
    val isActiveYearUnlocked: Boolean,
    val daysUntilActiveUnlock: Int,
    val isPreviewEarly: Boolean,
    val hasResolvedLockState: Boolean = false,
    val currentYearOverview: YearOverviewRow? = null,
    val pastYears: List<YearOverviewRow> = emptyList(),
    val activeWrappedData: WrappedData? = null,
    val isLoadingWrapped: Boolean = true,
    val wrappedError: String? = null,
    val tabError: String? = null,
    val isExportingPoster: Boolean = false,
)

private data class ActiveWrappedPayload(
    val year: Int? = null,
    val data: WrappedData? = null,
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
)

/**
 * Coordinates annual Wrapped unlock checks, past-year archive shortcuts, full-year [WrappedData]
 * loading, and off-main-thread 1080×1920 poster PNG export/share.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WrappedViewModel(
    private val wrappedRepository: WrappedRepository,
    statsDao: StatsDao,
    appPreferences: AppPreferences,
    initialYear: Int? = null,
    private val todayProvider: () -> LocalDate = { LocalDate.now(ZoneId.systemDefault()) },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val renderDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    private val initialToday = todayProvider()
    private val initialActiveYear = initialYear ?: initialToday.year

    private val todayFlow = MutableStateFlow(initialToday)
    private val activeYearFlow = MutableStateFlow(initialActiveYear)
    private val retryTriggerFlow = MutableStateFlow(0)
    private val wrappedPayloadFlow = MutableStateFlow(ActiveWrappedPayload(isLoading = true))
    private val isExportingFlow = MutableStateFlow(false)

    private val eventChannel = Channel<WrappedUiEvent>(Channel.BUFFERED)
    val events: Flow<WrappedUiEvent> = eventChannel.receiveAsFlow()

    private val availableYearsResultFlow: Flow<Result<List<YearOverviewRow>>> =
        retryTriggerFlow.flatMapLatest {
            statsDao.observeAvailableYears()
                .map<List<YearOverviewRow>, Result<List<YearOverviewRow>>> { Result.success(it) }
                .catch { throwable ->
                    if (throwable is CancellationException) throw throwable
                    emit(Result.failure(throwable))
                }
        }

    init {
        viewModelScope.launch {
            combine(
                activeYearFlow,
                todayFlow,
                appPreferences.prefsFlow,
                availableYearsResultFlow,
                retryTriggerFlow,
            ) { targetYear, today, prefs, _, _ ->
                targetYear to WrappedUnlockPolicy.isUnlocked(
                    targetYear = targetYear,
                    today = today,
                    previewEarly = prefs.previewWrappedEarly,
                )
            }.collectLatest { (targetYear, unlocked) ->
                if (!unlocked) {
                    wrappedPayloadFlow.value = ActiveWrappedPayload(
                        year = targetYear,
                        data = null,
                        isLoading = false,
                        errorMessage = null,
                    )
                } else {
                    val existingSameYear = wrappedPayloadFlow.value.data?.takeIf { it.year == targetYear }
                    wrappedPayloadFlow.value = ActiveWrappedPayload(
                        year = targetYear,
                        data = existingSameYear,
                        isLoading = existingSameYear == null,
                        errorMessage = null,
                    )
                    var loadError: String? = null
                    val loaded = try {
                        withContext(ioDispatcher) {
                            wrappedRepository.loadWrapped(targetYear)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        loadError = e.message ?: "Unable to load $targetYear Wrapped"
                        existingSameYear
                    }
                    wrappedPayloadFlow.value = ActiveWrappedPayload(
                        year = targetYear,
                        data = loaded,
                        isLoading = false,
                        errorMessage = loadError,
                    )
                }
            }
        }
    }

    val uiState: StateFlow<WrappedUiState> = combine(
        combine(activeYearFlow, todayFlow, appPreferences.prefsFlow) { activeYear, today, prefs ->
            Triple(activeYear, today, prefs)
        },
        availableYearsResultFlow,
        wrappedPayloadFlow,
        isExportingFlow,
    ) { (activeYear, today, prefs), yearRowsResult, payload, isExporting ->
        val yearRows = yearRowsResult.getOrDefault(emptyList())
        val tabError = yearRowsResult.exceptionOrNull()?.let {
            it.message ?: "Unable to load Wrapped archive"
        }
        val currentYear = today.year
        val isCurrentUnlocked = WrappedUnlockPolicy.isUnlocked(
            targetYear = currentYear,
            today = today,
            previewEarly = prefs.previewWrappedEarly,
        )
        val daysUntilCurrent = WrappedUnlockPolicy.daysUntilUnlock(
            targetYear = currentYear,
            today = today,
        )
        val isActiveUnlocked = WrappedUnlockPolicy.isUnlocked(
            targetYear = activeYear,
            today = today,
            previewEarly = prefs.previewWrappedEarly,
        )
        val daysUntilActive = WrappedUnlockPolicy.daysUntilUnlock(
            targetYear = activeYear,
            today = today,
        )
        val currentOverview = yearRows.firstOrNull { it.year == currentYear }
        val pastYears = yearRows
            .filter { it.year < currentYear }
            .sortedByDescending { it.year }

        WrappedUiState(
            currentYear = currentYear,
            activeYear = activeYear,
            isCurrentYearUnlocked = isCurrentUnlocked,
            daysUntilCurrentUnlock = daysUntilCurrent,
            isActiveYearUnlocked = isActiveUnlocked,
            daysUntilActiveUnlock = daysUntilActive,
            isPreviewEarly = prefs.previewWrappedEarly,
            hasResolvedLockState = true,
            currentYearOverview = currentOverview,
            pastYears = pastYears,
            activeWrappedData = payload.data?.takeIf { it.year == activeYear && isActiveUnlocked },
            isLoadingWrapped = payload.isLoading || payload.year != activeYear,
            wrappedError = payload.errorMessage?.takeIf { payload.year == activeYear && isActiveUnlocked },
            tabError = tabError,
            isExportingPoster = isExporting,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = WrappedUiState(
            currentYear = initialToday.year,
            activeYear = initialActiveYear,
            isCurrentYearUnlocked = WrappedUnlockPolicy.isUnlocked(
                targetYear = initialToday.year,
                today = initialToday,
                previewEarly = false,
            ),
            daysUntilCurrentUnlock = WrappedUnlockPolicy.daysUntilUnlock(
                targetYear = initialToday.year,
                today = initialToday,
            ),
            isActiveYearUnlocked = WrappedUnlockPolicy.isUnlocked(
                targetYear = initialActiveYear,
                today = initialToday,
                previewEarly = false,
            ),
            daysUntilActiveUnlock = WrappedUnlockPolicy.daysUntilUnlock(
                targetYear = initialActiveYear,
                today = initialToday,
            ),
            isPreviewEarly = false,
        ),
    )

    fun selectYear(year: Int) {
        activeYearFlow.value = year
    }

    fun refreshAvailability() {
        todayFlow.value = todayProvider()
    }

    fun retryLoad() {
        retryTriggerFlow.value += 1
    }

    fun savePoster(context: Context) {
        exportPoster(context = context, forShare = false)
    }

    fun sharePoster(context: Context) {
        exportPoster(context = context, forShare = true)
    }

    private fun exportPoster(context: Context, forShare: Boolean) {
        if (isExportingFlow.value) return
        val data = uiState.value.activeWrappedData
        if (data == null) {
            eventChannel.trySend(WrappedUiEvent.ExportFailed("Wrapped data is not ready yet"))
            return
        }

        isExportingFlow.value = true
        val appContext = context.applicationContext ?: context

        viewModelScope.launch {
            var bannerBitmap: Bitmap? = null
            var posterBitmap: Bitmap? = null
            try {
                bannerBitmap = withContext(ioDispatcher) {
                    PosterRenderer.decodeSampledMikuBanner(appContext)
                }
                posterBitmap = withContext(renderDispatcher) {
                    PosterRenderer.renderPosterBitmap(data, bannerBitmap)
                }
                val uri = if (forShare) {
                    PosterRenderer.createSharePosterUri(
                        context = appContext,
                        bitmap = posterBitmap,
                        year = data.year,
                        ioDispatcher = ioDispatcher,
                    )
                } else {
                    PosterRenderer.savePosterToGallery(
                        context = appContext,
                        bitmap = posterBitmap,
                        year = data.year,
                        ioDispatcher = ioDispatcher,
                    )
                }
                posterBitmap.recycle()
                posterBitmap = null
                bannerBitmap?.recycle()
                bannerBitmap = null
                isExportingFlow.value = false
                val event = if (forShare) {
                    WrappedUiEvent.PosterShareReady(uri, data.year)
                } else {
                    WrappedUiEvent.PosterSaved(uri, data.year)
                }
                eventChannel.send(event)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                isExportingFlow.value = false
                eventChannel.send(
                    WrappedUiEvent.ExportFailed(
                        e.message ?: "Unable to export Wrapped poster",
                    ),
                )
            } finally {
                posterBitmap?.recycle()
                bannerBitmap?.recycle()
                isExportingFlow.value = false
            }
        }
    }

    companion object {
        fun factory(
            container: AppContainer,
            year: Int? = null,
            todayProvider: () -> LocalDate = { LocalDate.now(ZoneId.systemDefault()) },
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass.isAssignableFrom(WrappedViewModel::class.java)) {
                    "Unknown ViewModel class: ${modelClass.name}"
                }
                return WrappedViewModel(
                    wrappedRepository = container.wrappedRepository,
                    statsDao = container.statsDao,
                    appPreferences = container.appPreferences,
                    initialYear = year,
                    todayProvider = todayProvider,
                ) as T
            }
        }
    }
}
