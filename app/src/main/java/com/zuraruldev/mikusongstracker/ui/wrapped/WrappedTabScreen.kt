package com.zuraruldev.mikusongstracker.ui.wrapped

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.LockClock
import androidx.compose.material.icons.rounded.PlayArrow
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zuraruldev.mikusongstracker.R
import com.zuraruldev.mikusongstracker.data.db.YearOverviewRow
import com.zuraruldev.mikusongstracker.ui.components.CardGroupPosition
import com.zuraruldev.mikusongstracker.ui.components.Cookie9Avatar
import com.zuraruldev.mikusongstracker.ui.components.MikuCard
import com.zuraruldev.mikusongstracker.ui.components.MikuSectionHeader
import com.zuraruldev.mikusongstracker.ui.components.ScallopedBadge
import com.zuraruldev.mikusongstracker.ui.home.formatListeningHours
import com.zuraruldev.mikusongstracker.ui.theme.MikuColors

/**
 * Top-level Wrapped tab showing either the mid-December countdown card or the unlocked
 * current-year Wrapped launcher, plus shortcuts to all archived past years.
 */
@Composable
fun WrappedTabScreen(
    viewModel: WrappedViewModel,
    onOpenWrapped: (year: Int, startOnPoster: Boolean) -> Unit,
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

    WrappedTabScreenContent(
        uiState = uiState,
        onOpenWrapped = onOpenWrapped,
        onRetry = viewModel::retryLoad,
        modifier = modifier,
    )
}

@Composable
internal fun WrappedTabScreenContent(
    uiState: WrappedUiState,
    onOpenWrapped: (year: Int, startOnPoster: Boolean) -> Unit,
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
                text = "Wrapped",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MikuColors.OnSurface,
            )
            Text(
                text = "Mid-December listening story & poster archive",
                style = MaterialTheme.typography.bodyMedium,
                color = MikuColors.OnSurfaceVariant,
            )
        }

        when {
            !uiState.hasResolvedLockState -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = MikuColors.Primary)
                }
            }

            uiState.tabError != null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    MikuCard(
                        borderColor = MikuColors.Warning.copy(alpha = 0.65f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "Unable to load Wrapped archive",
                                style = MaterialTheme.typography.titleMedium,
                                color = MikuColors.OnSurface,
                            )
                            Text(
                                text = uiState.tabError,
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

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item(key = "current_year_wrapped") {
                    if (uiState.isCurrentYearUnlocked) {
                        CurrentYearUnlockedCard(
                            year = uiState.currentYear,
                            isPreviewEarly = uiState.isPreviewEarly,
                            overview = uiState.currentYearOverview,
                            onPlayStory = { onOpenWrapped(uiState.currentYear, false) },
                            onViewPoster = { onOpenWrapped(uiState.currentYear, true) },
                        )
                    } else {
                        CurrentYearCountdownCard(
                            year = uiState.currentYear,
                            daysUntilUnlock = uiState.daysUntilCurrentUnlock,
                            overview = uiState.currentYearOverview,
                        )
                    }
                }

                item(key = "past_years_header") {
                    Spacer(modifier = Modifier.height(2.dp))
                    MikuSectionHeader(
                        icon = Icons.Rounded.History,
                        title = "Past Years' Wrapped",
                    )
                }

                if (uiState.pastYears.isEmpty()) {
                    item(key = "past_years_empty") {
                        MikuCard(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.padding(18.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                ScallopedBadge(
                                    containerColor = MikuColors.PrimaryContainer,
                                    contentColor = MikuColors.OnPrimaryContainer,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.LibraryMusic,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(
                                        text = "No archived years yet",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MikuColors.OnSurface,
                                    )
                                    Text(
                                        text = "When January 1 arrives, ${uiState.currentYear} stays archived here so you can replay its Wrapped anytime.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MikuColors.OnSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                } else {
                    item(key = "past_years_group") {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            uiState.pastYears.forEachIndexed { index, row ->
                                val position = when {
                                    uiState.pastYears.size == 1 -> CardGroupPosition.SINGLE
                                    index == 0 -> CardGroupPosition.TOP
                                    index == uiState.pastYears.lastIndex -> CardGroupPosition.BOTTOM
                                    else -> CardGroupPosition.MIDDLE
                                }
                                PastYearWrappedCard(
                                    overview = row,
                                    groupPosition = position,
                                    onPlayStory = { onOpenWrapped(row.year, false) },
                                    onViewPoster = { onOpenWrapped(row.year, true) },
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
private fun CurrentYearCountdownCard(
    year: Int,
    daysUntilUnlock: Int,
    overview: YearOverviewRow?,
) {
    val dayWord = if (daysUntilUnlock == 1) "day" else "days"
    val countdownLabel = if (daysUntilUnlock > 0) {
        "Opens Dec 15 · $daysUntilUnlock $dayWord left"
    } else {
        "Opens Dec 15"
    }

    val textShadow = remember {
        Shadow(
            color = Color(0xCC000000),
            offset = Offset(0f, 1.5f),
            blurRadius = 6f,
        )
    }

    MikuCard(
        borderColor = MikuColors.SecondaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 12.dp)
                .height(144.dp)
                .clip(RoundedCornerShape(19.dp)),
        ) {
            Image(
                painter = painterResource(id = R.drawable.uwu_banner_home),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            // Flat uniform MikuRay tint (zero black fade-in gradient).
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MikuColors.Card.copy(alpha = 0.30f)),
            )
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Cookie9Avatar(
                    drawableRes = R.drawable.uwu_banner_profile,
                    size = 54.dp,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "$year Wrapped",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold,
                            shadow = textShadow,
                        ),
                        color = Color.White,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LockClock,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = countdownLabel,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.SemiBold,
                                shadow = textShadow,
                            ),
                            color = Color.White.copy(alpha = 0.95f),
                        )
                    }
                }
            }
        }

        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (overview != null && overview.totalSongs > 0) {
                val songWord = if (overview.totalSongs == 1) "song" else "songs"
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MikuColors.ChipSurface,
                    border = BorderStroke(1.dp, MikuColors.Outline.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "So far in $year: ${formatListeningHours(overview.totalDurationMs)} • ${overview.totalSongs} $songWord tracked",
                        style = MaterialTheme.typography.labelLarge,
                        color = MikuColors.OnPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    )
                }
            }
            Text(
                text = "Your full-year story slides and Miku poster unlock on December 15. Want a sneak peek now? Enable Preview Current Year Wrapped in Settings.",
                style = MaterialTheme.typography.bodyMedium,
                color = MikuColors.OnSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CurrentYearUnlockedCard(
    year: Int,
    isPreviewEarly: Boolean,
    overview: YearOverviewRow?,
    onPlayStory: () -> Unit,
    onViewPoster: () -> Unit,
) {
    val textShadow = remember {
        Shadow(
            color = Color(0xCC000000),
            offset = Offset(0f, 1.5f),
            blurRadius = 6f,
        )
    }

    MikuCard(
        borderColor = MikuColors.BrandTeal,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 12.dp)
                .height(144.dp)
                .clip(RoundedCornerShape(19.dp)),
        ) {
            Image(
                painter = painterResource(id = R.drawable.uwu_banner_home),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            // Flat uniform MikuRay tint (zero black fade-in gradient).
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MikuColors.Card.copy(alpha = 0.30f)),
            )
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ScallopedBadge(
                    containerColor = MikuColors.BrandTeal,
                    contentColor = MikuColors.OnPrimary,
                    size = 48.dp,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoStories,
                        contentDescription = null,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "$year Wrapped",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold,
                            shadow = textShadow,
                        ),
                        color = Color.White,
                    )
                    Text(
                        text = if (isPreviewEarly) {
                            "Early preview unlocked"
                        } else {
                            "Your year in music is ready!"
                        },
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                            shadow = textShadow,
                        ),
                        color = Color.White.copy(alpha = 0.95f),
                    )
                }
            }
        }

        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (overview != null && overview.totalSongs > 0) {
                val songWord = if (overview.totalSongs == 1) "song" else "songs"
                val topLine = overview.topSongTitle?.let { " • #1: $it" }.orEmpty()
                Text(
                    text = "${formatListeningHours(overview.totalDurationMs)} • ${overview.totalSongs} $songWord$topLine",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MikuColors.OnSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                Text(
                    text = "No plays recorded for $year yet. Listen to music to populate your story slides and poster.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MikuColors.OnSurfaceVariant,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onPlayStory,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MikuColors.Primary,
                        contentColor = MikuColors.OnPrimary,
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 44.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Play $year Wrapped",
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                OutlinedButton(
                    onClick = onViewPoster,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MikuColors.BrandTeal),
                    modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Image,
                        contentDescription = null,
                        tint = MikuColors.Primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "View Poster",
                        color = MikuColors.Primary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun PastYearWrappedCard(
    overview: YearOverviewRow,
    groupPosition: CardGroupPosition,
    onPlayStory: () -> Unit,
    onViewPoster: () -> Unit,
) {
    val songWord = if (overview.totalSongs == 1) "song" else "songs"

    MikuCard(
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
                    containerColor = MikuColors.PrimaryContainer,
                    contentColor = MikuColors.OnPrimaryContainer,
                    size = 44.dp,
                ) {
                    Text(
                        text = overview.year.toString().takeLast(2),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "${overview.year} Wrapped",
                        style = MaterialTheme.typography.titleMedium,
                        color = MikuColors.OnSurface,
                    )
                    Text(
                        text = "${formatListeningHours(overview.totalDurationMs)} • ${overview.totalSongs} $songWord",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MikuColors.OnSurfaceVariant,
                    )
                    if (!overview.topSongTitle.isNullOrBlank()) {
                        val artistSuffix = overview.topSongArtist?.let { " • $it" }.orEmpty()
                        Text(
                            text = "#1: ${overview.topSongTitle}$artistSuffix",
                            style = MaterialTheme.typography.labelMedium,
                            color = MikuColors.Primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onPlayStory,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MikuColors.PrimaryContainer,
                        contentColor = MikuColors.OnPrimaryContainer,
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 44.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Play Slides",
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }

                OutlinedButton(
                    onClick = onViewPoster,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MikuColors.SecondaryContainer),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 44.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Image,
                        contentDescription = null,
                        tint = MikuColors.Primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "View Poster",
                        color = MikuColors.OnSurface,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
