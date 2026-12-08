package com.zuraruldev.mikusongstracker.ui.years

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.LockClock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zuraruldev.mikusongstracker.ui.components.CardGroupPosition
import com.zuraruldev.mikusongstracker.ui.components.MikuCard
import com.zuraruldev.mikusongstracker.ui.components.ScallopedBadge
import com.zuraruldev.mikusongstracker.ui.home.formatListeningHours
import com.zuraruldev.mikusongstracker.ui.theme.MikuColors

/**
 * Years archive tab listing every tracked calendar year (newest first) with quick actions
 * to browse that year's stats on Home or open its annual Wrapped experience.
 */
@Composable
fun YearsScreen(
    viewModel: YearsViewModel,
    onBrowseYear: (Int) -> Unit,
    onOpenWrapped: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshAvailability()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    YearsScreenContent(
        uiState = uiState,
        onBrowseYear = onBrowseYear,
        onOpenWrapped = onOpenWrapped,
        onRetry = viewModel::retry,
        modifier = modifier,
    )
}

@Composable
internal fun YearsScreenContent(
    uiState: YearsUiState,
    onBrowseYear: (Int) -> Unit,
    onOpenWrapped: (Int) -> Unit,
    onRetry: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MikuColors.Background),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = "Years",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MikuColors.OnSurface,
            )
            Text(
                text = "Automatic yearly archives & listening history",
                style = MaterialTheme.typography.bodyMedium,
                color = MikuColors.OnSurfaceVariant,
            )
        }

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
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    MikuCard(
                        borderColor = MikuColors.Warning.copy(alpha = 0.65f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "Unable to load yearly archives",
                                style = MaterialTheme.typography.titleMedium,
                                color = MikuColors.OnSurface,
                            )
                            Text(
                                text = uiState.errorMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MikuColors.OnSurfaceVariant,
                            )
                            Button(
                                onClick = onRetry,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MikuColors.Primary,
                                    contentColor = MikuColors.OnPrimary,
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                            ) {
                                Text(
                                    text = "Retry",
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }

            uiState.years.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    EmptyYearsArchiveCard(currentYear = uiState.currentYear)
                }
            }

            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    itemsIndexed(
                        items = uiState.years,
                        key = { _, item -> "year:${item.year}" },
                    ) { index, item ->
                        val position = when {
                            uiState.years.size == 1 -> CardGroupPosition.SINGLE
                            index == 0 -> CardGroupPosition.TOP
                            index == uiState.years.lastIndex -> CardGroupPosition.BOTTOM
                            else -> CardGroupPosition.MIDDLE
                        }
                        YearArchiveCard(
                            item = item,
                            currentYear = uiState.currentYear,
                            groupPosition = position,
                            onBrowseYear = { onBrowseYear(item.year) },
                            onOpenWrapped = { onOpenWrapped(item.year) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun YearArchiveCard(
    item: YearArchiveItem,
    currentYear: Int,
    groupPosition: CardGroupPosition,
    onBrowseYear: () -> Unit,
    onOpenWrapped: () -> Unit,
) {
    val songWord = if (item.totalSongs == 1) "song" else "songs"
    val statusLabel = when {
        item.isCurrentYear -> "Current Year"
        item.year < currentYear -> "Archived"
        else -> "Upcoming"
    }

    MikuCard(
        borderColor = if (item.isCurrentYear) MikuColors.BrandTeal else null,
        groupPosition = groupPosition,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ScallopedBadge(
                    containerColor = if (item.isCurrentYear) MikuColors.BrandTeal else MikuColors.PrimaryContainer,
                    contentColor = if (item.isCurrentYear) MikuColors.OnPrimary else MikuColors.OnPrimaryContainer,
                    size = 46.dp,
                ) {
                    Text(
                        text = item.year.toString().takeLast(2),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = item.year.toString(),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MikuColors.OnSurface,
                        )
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (item.isCurrentYear) {
                                MikuColors.PrimaryContainer
                            } else {
                                MikuColors.ChipSurface
                            },
                        ) {
                            Text(
                                text = statusLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (item.isCurrentYear) {
                                    MikuColors.OnPrimaryContainer
                                } else {
                                    MikuColors.OnSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }

                    Text(
                        text = "${formatListeningHours(item.totalDurationMs)} • ${item.totalSongs} $songWord",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MikuColors.OnSurfaceVariant,
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MikuColors.ChipSurface,
                border = BorderStroke(1.dp, MikuColors.Outline.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "#1 Song",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MikuColors.Primary,
                    )
                    if (!item.topSongTitle.isNullOrBlank()) {
                        val artistSuffix = item.topSongArtist?.let { " • $it" }.orEmpty()
                        Text(
                            text = "${item.topSongTitle}$artistSuffix",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MikuColors.OnSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else {
                        Text(
                            text = "Not available yet",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MikuColors.OnSurfaceVariant,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onBrowseYear,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MikuColors.Primary,
                        contentColor = MikuColors.OnPrimary,
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 44.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BarChart,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Browse Stats",
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                val wrappedLabel = when {
                    item.isWrappedUnlocked -> "Open Wrapped"
                    item.isCurrentYear && item.daysUntilWrappedUnlock > 0 -> {
                        "Unlocks in ${item.daysUntilWrappedUnlock}d"
                    }
                    else -> "Locked"
                }

                OutlinedButton(
                    onClick = onOpenWrapped,
                    enabled = item.isWrappedUnlocked,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(
                        1.dp,
                        if (item.isWrappedUnlocked) {
                            MikuColors.BrandTeal
                        } else {
                            MikuColors.SecondaryContainer.copy(alpha = 0.6f)
                        },
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 44.dp),
                ) {
                    Icon(
                        imageVector = if (item.isWrappedUnlocked) {
                            Icons.Rounded.AutoStories
                        } else {
                            Icons.Rounded.LockClock
                        },
                        contentDescription = null,
                        tint = if (item.isWrappedUnlocked) {
                            MikuColors.Primary
                        } else {
                            MikuColors.Outline
                        },
                        modifier = Modifier.size(17.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = wrappedLabel,
                        color = if (item.isWrappedUnlocked) {
                            MikuColors.Primary
                        } else {
                            MikuColors.Outline
                        },
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (!item.isWrappedUnlocked && item.isCurrentYear) {
                val dayWord = if (item.daysUntilWrappedUnlock == 1) "day" else "days"
                val countdownNote = if (item.daysUntilWrappedUnlock > 0) {
                    "Wrapped unlocks Dec 15 • ${item.daysUntilWrappedUnlock} $dayWord left (or enable Preview in Settings)"
                } else {
                    "Wrapped unlocks Dec 15"
                }
                Text(
                    text = countdownNote,
                    style = MaterialTheme.typography.labelMedium,
                    color = MikuColors.OnSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun EmptyYearsArchiveCard(currentYear: Int) {
    MikuCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ScallopedBadge(
                containerColor = MikuColors.PrimaryContainer,
                contentColor = MikuColors.OnPrimaryContainer,
                size = 44.dp,
            ) {
                Icon(
                    imageVector = Icons.Rounded.CalendarMonth,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "No archived years yet",
                    style = MaterialTheme.typography.titleMedium,
                    color = MikuColors.OnSurface,
                )
                Text(
                    text = "Plays are saved automatically by calendar year. When January 1 arrives, $currentYear stays archived here so you can browse past stats and replay Wrapped anytime.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MikuColors.OnSurfaceVariant,
                )
            }
        }
    }
}
