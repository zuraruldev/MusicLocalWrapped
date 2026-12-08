package com.zuraruldev.mikusongstracker.ui.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zuraruldev.mikusongstracker.data.db.AppBreakdownRow
import com.zuraruldev.mikusongstracker.ui.components.CardGroupPosition
import com.zuraruldev.mikusongstracker.ui.components.MikuCard
import com.zuraruldev.mikusongstracker.ui.components.MikuChevronBadge
import com.zuraruldev.mikusongstracker.ui.components.ScallopedBadge
import com.zuraruldev.mikusongstracker.ui.components.TimePeriod
import com.zuraruldev.mikusongstracker.ui.home.formatListeningHours
import com.zuraruldev.mikusongstracker.ui.theme.MikuColors
import kotlin.math.roundToInt

private val APP_PALETTE = listOf(
    MikuColors.Primary,
    MikuColors.AccentCoral,
    MikuColors.AccentMint,
    MikuColors.Warning,
    MikuColors.BrandTeal,
    Color(0xFFADCAE6),
)

/**
 * Per-music-player breakdown screen displaying combined listening totals, a proportional
 * multi-color app split bar, and tappable per-app cards that drill into Top Songs.
 */
@Composable
fun AppBreakdownScreen(
    viewModel: RankedListViewModel,
    onBack: () -> Unit,
    onOpenAppSongs: (year: Int, period: TimePeriod, appPackage: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    AppBreakdownScreenContent(
        uiState = uiState,
        onBack = onBack,
        onSelectPeriod = viewModel::selectPeriod,
        onOpenAppSongs = onOpenAppSongs,
        onRetry = viewModel::retry,
        modifier = modifier,
    )
}

@Composable
internal fun AppBreakdownScreenContent(
    uiState: RankedListUiState,
    onBack: () -> Unit,
    onSelectPeriod: (TimePeriod) -> Unit,
    onOpenAppSongs: (year: Int, period: TimePeriod, appPackage: String) -> Unit,
    onRetry: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val apps = uiState.appBreakdown
    val totalPlays = apps.sumOf { it.playCount }
    val totalDurationMs = apps.sumOf { it.totalDurationMs }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MikuColors.Background),
    ) {
        StatsDrillDownHeader(
            title = "By Music App",
            subtitle = statsScopeLabel(uiState.year, uiState.period),
            onBack = onBack,
        )

        PeriodScopeControls(
            year = uiState.year,
            selectedPeriod = uiState.period,
            lockedToYear = uiState.lockedToYear,
            onSelectPeriod = onSelectPeriod,
            modifier = Modifier.padding(horizontal = 16.dp),
        )

        Spacer(modifier = Modifier.height(12.dp))

        when {
            !uiState.isLoaded -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = MikuColors.Primary)
                }
            }

            uiState.errorMessage != null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                ) {
                    StatsErrorStateCard(
                        title = "Unable to load music app breakdown",
                        message = uiState.errorMessage,
                        onRetry = onRetry,
                    )
                }
            }

            apps.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                ) {
                    EmptyAppBreakdownCard()
                }
            }

            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item(key = "app_breakdown_summary") {
                        CombinedAppSummaryCard(
                            apps = apps,
                            totalPlays = totalPlays,
                            totalDurationMs = totalDurationMs,
                        )
                    }

                    item(key = "app_breakdown_group") {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            apps.forEachIndexed { index, row ->
                                val position = when {
                                    apps.size == 1 -> CardGroupPosition.SINGLE
                                    index == 0 -> CardGroupPosition.TOP
                                    index == apps.lastIndex -> CardGroupPosition.BOTTOM
                                    else -> CardGroupPosition.MIDDLE
                                }
                                AppBreakdownCard(
                                    row = row,
                                    totalPlays = totalPlays,
                                    accentColor = appSegmentColor(index),
                                    groupPosition = position,
                                    onClick = {
                                        onOpenAppSongs(uiState.year, uiState.period, row.sourcePackage)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CombinedAppSummaryCard(
    apps: List<AppBreakdownRow>,
    totalPlays: Int,
    totalDurationMs: Long,
) {
    val songWord = if (totalPlays == 1) "song" else "songs"
    val appWord = if (apps.size == 1) "app" else "apps"

    MikuCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = formatListeningHours(totalDurationMs),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = MikuColors.OnSurface,
                    )
                    Text(
                        text = "Across ${apps.size} music $appWord",
                        style = MaterialTheme.typography.labelMedium,
                        color = MikuColors.OnSurfaceVariant,
                    )
                }

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MikuColors.PrimaryContainer,
                ) {
                    Text(
                        text = "$totalPlays $songWord",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MikuColors.OnPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }

            // Proportional multi-color split bar matching the per-app cards below.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(14.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(MikuColors.ChipSurface),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                apps.forEachIndexed { index, row ->
                    val weight = row.playCount.coerceAtLeast(1).toFloat()
                    Box(
                        modifier = Modifier
                            .weight(weight)
                            .fillMaxHeight()
                            .background(appSegmentColor(index)),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                apps.take(3).forEachIndexed { index, row ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.weight(1f, fill = false),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(appSegmentColor(index)),
                        )
                        Text(
                            text = "${row.sourceAppName} ${formatSharePercent(row.playCount, totalPlays)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MikuColors.OnSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppBreakdownCard(
    row: AppBreakdownRow,
    totalPlays: Int,
    accentColor: Color,
    groupPosition: CardGroupPosition,
    onClick: () -> Unit,
) {
    val songWord = if (row.playCount == 1) "song" else "songs"
    val shareLabel = formatSharePercent(row.playCount, totalPlays)

    MikuCard(
        onClick = onClick,
        groupPosition = groupPosition,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ScallopedBadge(
                containerColor = accentColor,
                contentColor = MikuColors.OnPrimary,
                size = 42.dp,
            ) {
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = row.sourceAppName,
                    style = MaterialTheme.typography.titleMedium,
                    color = MikuColors.OnSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${formatListeningHours(row.totalDurationMs)} • ${row.playCount} $songWord",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MikuColors.OnSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Surface(
                shape = RoundedCornerShape(999.dp),
                color = accentColor.copy(alpha = 0.18f),
            ) {
                Text(
                    text = shareLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = accentColor,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }

            Spacer(modifier = Modifier.width(2.dp))

            MikuChevronBadge()
        }
    }
}

@Composable
private fun EmptyAppBreakdownCard() {
    MikuCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ScallopedBadge(
                containerColor = MikuColors.PrimaryContainer,
                contentColor = MikuColors.OnPrimaryContainer,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Apps,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "No music app activity yet",
                    style = MaterialTheme.typography.titleMedium,
                    color = MikuColors.OnSurface,
                )
                Text(
                    text = "Once plays are recorded in this period, your listening split by player will appear here.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MikuColors.OnSurfaceVariant,
                )
            }
        }
    }
}

internal fun appSegmentColor(index: Int): Color = APP_PALETTE[index % APP_PALETTE.size]

internal fun formatSharePercent(playCount: Int, totalPlays: Int): String {
    if (totalPlays <= 0 || playCount <= 0) return "0%"
    val percent = (playCount * 100.0) / totalPlays.toDouble()
    return if (percent < 1.0) "< 1%" else "${percent.roundToInt()}%"
}
