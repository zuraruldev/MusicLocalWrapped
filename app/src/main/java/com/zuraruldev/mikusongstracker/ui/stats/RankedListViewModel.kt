package com.zuraruldev.mikusongstracker.ui.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.zuraruldev.mikusongstracker.data.db.AppBreakdownRow
import com.zuraruldev.mikusongstracker.data.db.IgnoredEntryEntity
import com.zuraruldev.mikusongstracker.data.db.RankedAlbum
import com.zuraruldev.mikusongstracker.data.db.RankedArtist
import com.zuraruldev.mikusongstracker.data.db.RankedSong
import com.zuraruldev.mikusongstracker.data.db.StatsDao
import com.zuraruldev.mikusongstracker.di.AppContainer
import com.zuraruldev.mikusongstracker.ui.components.TimePeriod
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/**
 * Active ranking category displayed in [RankedListScreen].
 */
enum class RankingMode {
    SONGS,
    ARTISTS,
    ALBUMS,
}

/**
 * Reactive UI state backing Top 100 ranked lists and By Music App breakdowns.
 */
data class RankedListUiState(
    val year: Int,
    val currentYear: Int,
    val period: TimePeriod,
    val selectedAppPackage: String?,
    val availableApps: List<AppBreakdownRow> = emptyList(),
    val mode: RankingMode,
    val songs: List<RankedSong> = emptyList(),
    val artists: List<RankedArtist> = emptyList(),
    val albums: List<RankedAlbum> = emptyList(),
    val appBreakdown: List<AppBreakdownRow> = emptyList(),
    val isLoaded: Boolean = false,
    val errorMessage: String? = null,
) {
    val lockedToYear: Boolean
        get() = year != currentYear
}

private data class FilterState(
    val year: Int,
    val period: TimePeriod,
    val selectedAppPackage: String?,
)

private data class QueryKey(
    val year: Int,
    val currentYear: Int,
    val period: TimePeriod,
    val month: Int?,
    val dayOfMonth: Int?,
    val selectedAppPackage: String?,
)

private data class RankedQuerySnapshot(
    val key: QueryKey,
    val songs: List<RankedSong>,
    val artists: List<RankedArtist>,
    val albums: List<RankedAlbum>,
    val appBreakdown: List<AppBreakdownRow>,
)

/**
 * Coordinates Top 100 song/artist/album rankings, per-app listening breakdowns,
 * app filter chips, and play delete/hide cleanup actions.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RankedListViewModel(
    private val statsDao: StatsDao,
    initialYear: Int,
    initialPeriod: TimePeriod,
    initialMode: RankingMode = RankingMode.SONGS,
    initialAppPackage: String? = null,
    private val todayProvider: () -> LocalDate = { LocalDate.now(ZoneId.systemDefault()) },
    private val clockMs: () -> Long = System::currentTimeMillis,
) : ViewModel() {

    private val initialToday = todayProvider()
    private val initialEffectivePeriod = resolvePeriod(
        year = initialYear,
        currentYear = initialToday.year,
        requested = initialPeriod,
    )
    private val initialCleanAppPackage = initialAppPackage?.takeIf { it.isNotBlank() }

    private val filterState = MutableStateFlow(
        FilterState(
            year = initialYear,
            period = initialEffectivePeriod,
            selectedAppPackage = initialCleanAppPackage,
        ),
    )

    private val modeState = MutableStateFlow(initialMode)
    private val retryTrigger = MutableStateFlow(0)

    private val queryKeyFlow: Flow<QueryKey> = filterState
        .map { filter ->
            val today = todayProvider()
            val effectivePeriod = resolvePeriod(
                year = filter.year,
                currentYear = today.year,
                requested = filter.period,
            )
            QueryKey(
                year = filter.year,
                currentYear = today.year,
                period = effectivePeriod,
                month = when (effectivePeriod) {
                    TimePeriod.TODAY, TimePeriod.MONTH -> today.monthValue
                    TimePeriod.YEAR -> null
                },
                dayOfMonth = when (effectivePeriod) {
                    TimePeriod.TODAY -> today.dayOfMonth
                    TimePeriod.MONTH, TimePeriod.YEAR -> null
                },
                selectedAppPackage = filter.selectedAppPackage,
            )
        }
        .distinctUntilChanged()

    private val rankedDataFlow: Flow<Pair<QueryKey, Result<RankedQuerySnapshot>>> =
        combine(queryKeyFlow, retryTrigger) { key, retryCount -> key to retryCount }
            .flatMapLatest { (key, _) ->
                combine(
                    statsDao.observeTopSongs(
                        year = key.year,
                        month = key.month,
                        dayOfMonth = key.dayOfMonth,
                        sourcePackage = key.selectedAppPackage,
                        limit = TOP_LIMIT,
                    ),
                    statsDao.observeTopArtists(
                        year = key.year,
                        month = key.month,
                        dayOfMonth = key.dayOfMonth,
                        sourcePackage = key.selectedAppPackage,
                        limit = TOP_LIMIT,
                    ),
                    statsDao.observeTopAlbums(
                        year = key.year,
                        month = key.month,
                        dayOfMonth = key.dayOfMonth,
                        sourcePackage = key.selectedAppPackage,
                        limit = TOP_LIMIT,
                    ),
                    statsDao.observeAppBreakdown(
                        year = key.year,
                        month = key.month,
                        dayOfMonth = key.dayOfMonth,
                    ),
                ) { songs, artists, albums, breakdown ->
                    key to Result.success(
                        RankedQuerySnapshot(
                            key = key,
                            songs = songs,
                            artists = artists,
                            albums = albums,
                            appBreakdown = breakdown,
                        ),
                    )
                }.catch { throwable ->
                    if (throwable is CancellationException) throw throwable
                    emit(key to Result.failure(throwable))
                }
            }

    val uiState: StateFlow<RankedListUiState> = combine(
        rankedDataFlow,
        modeState,
    ) { (key, result), mode ->
        val snapshot = result.getOrNull()
        val error = result.exceptionOrNull()?.let {
            it.message ?: "Unable to load listening stats"
        }
        RankedListUiState(
            year = key.year,
            currentYear = key.currentYear,
            period = key.period,
            selectedAppPackage = key.selectedAppPackage,
            availableApps = snapshot?.appBreakdown.orEmpty(),
            mode = mode,
            songs = snapshot?.songs.orEmpty(),
            artists = snapshot?.artists.orEmpty(),
            albums = snapshot?.albums.orEmpty(),
            appBreakdown = snapshot?.appBreakdown.orEmpty(),
            isLoaded = true,
            errorMessage = error,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = RankedListUiState(
            year = initialYear,
            currentYear = initialToday.year,
            period = initialEffectivePeriod,
            selectedAppPackage = initialCleanAppPackage,
            mode = initialMode,
        ),
    )

    fun retry() {
        retryTrigger.value += 1
    }

    fun selectMode(mode: RankingMode) {
        modeState.value = mode
    }

    fun selectPeriod(period: TimePeriod) {
        val currentYear = todayProvider().year
        filterState.update { current ->
            current.copy(
                period = resolvePeriod(
                    year = current.year,
                    currentYear = currentYear,
                    requested = period,
                ),
            )
        }
    }

    fun selectApp(packageName: String?) {
        val normalized = packageName?.takeIf { it.isNotBlank() }
        filterState.update { current ->
            current.copy(selectedAppPackage = normalized)
        }
    }

    fun deleteTrackPlays(trackKey: String) {
        viewModelScope.launch {
            statsDao.deletePlaysByTrackKey(trackKey)
        }
    }

    fun hideAndIgnoreTrack(trackKey: String, displayLabel: String) {
        viewModelScope.launch {
            statsDao.upsertIgnoredEntry(
                IgnoredEntryEntity(
                    type = IgnoredEntryEntity.TYPE_TRACK,
                    normalizedKey = trackKey,
                    displayLabel = displayLabel.ifBlank { trackKey },
                    createdAtEpochMs = clockMs(),
                ),
            )
            statsDao.deletePlaysByTrackKey(trackKey)
        }
    }

    fun deleteArtistPlays(artistKey: String) {
        viewModelScope.launch {
            statsDao.deletePlaysByArtistKey(artistKey)
        }
    }

    fun hideAndIgnoreArtist(artistKey: String, displayLabel: String) {
        viewModelScope.launch {
            statsDao.upsertIgnoredEntry(
                IgnoredEntryEntity(
                    type = IgnoredEntryEntity.TYPE_ARTIST,
                    normalizedKey = artistKey,
                    displayLabel = displayLabel.ifBlank { artistKey },
                    createdAtEpochMs = clockMs(),
                ),
            )
            statsDao.deletePlaysByArtistKey(artistKey)
        }
    }

    fun deleteAlbumPlays(albumKey: String) {
        viewModelScope.launch {
            statsDao.deletePlaysByAlbumKey(albumKey)
        }
    }

    private fun resolvePeriod(
        year: Int,
        currentYear: Int,
        requested: TimePeriod,
    ): TimePeriod = if (year != currentYear) TimePeriod.YEAR else requested

    companion object {
        private const val TOP_LIMIT = 100

        fun factory(
            container: AppContainer,
            year: Int,
            period: TimePeriod,
            mode: RankingMode,
            appPackage: String? = null,
            todayProvider: () -> LocalDate = { LocalDate.now(ZoneId.systemDefault()) },
            clockMs: () -> Long = System::currentTimeMillis,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass.isAssignableFrom(RankedListViewModel::class.java)) {
                    "Unknown ViewModel class: ${modelClass.name}"
                }
                return RankedListViewModel(
                    statsDao = container.statsDao,
                    initialYear = year,
                    initialPeriod = period,
                    initialMode = mode,
                    initialAppPackage = appPackage,
                    todayProvider = todayProvider,
                    clockMs = clockMs,
                ) as T
            }
        }
    }
}
