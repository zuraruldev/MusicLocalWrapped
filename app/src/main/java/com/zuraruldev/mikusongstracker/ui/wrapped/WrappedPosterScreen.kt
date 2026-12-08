package com.zuraruldev.mikusongstracker.ui.wrapped

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zuraruldev.mikusongstracker.R
import com.zuraruldev.mikusongstracker.data.wrapped.WrappedData
import com.zuraruldev.mikusongstracker.ui.components.MikuCard
import com.zuraruldev.mikusongstracker.ui.components.ScallopedBadge
import com.zuraruldev.mikusongstracker.ui.home.formatListeningHours
import com.zuraruldev.mikusongstracker.ui.stats.appSegmentColor
import com.zuraruldev.mikusongstracker.ui.stats.formatSharePercent
import com.zuraruldev.mikusongstracker.ui.theme.MikuColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

internal suspend fun CoroutineScope.collectWrappedPosterEvents(
    events: Flow<WrappedUiEvent>,
    snackbarHostState: SnackbarHostState,
    launchShareChooser: (WrappedUiEvent.PosterShareReady) -> Boolean,
) {
    fun showSnackbarAsync(message: String) {
        launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message)
        }
    }

    events.collect { event ->
        when (event) {
            is WrappedUiEvent.PosterSaved -> {
                showSnackbarAsync(
                    "Saved ${event.year} Wrapped poster to Pictures/MikuSongsTracker",
                )
            }

            is WrappedUiEvent.PosterShareReady -> {
                val launched = launchShareChooser(event)
                if (!launched) {
                    showSnackbarAsync("No app available to share images")
                }
            }

            is WrappedUiEvent.ExportFailed -> {
                showSnackbarAsync(event.message)
            }
        }
    }
}

/**
 * Scrollable Miku-themed summary poster using [R.drawable.uwu_banner_theme] and backed by
 * [PosterRenderer] for 1080×1920 PNG gallery export and Android share sheet dispatch.
 */
@Composable
fun WrappedPosterScreen(
    uiState: WrappedUiState,
    events: Flow<WrappedUiEvent>,
    onBack: () -> Unit,
    onSavePoster: (Context) -> Unit,
    onSharePoster: (Context) -> Unit,
    modifier: Modifier = Modifier,
    onReplayStory: (() -> Unit)? = null,
    onRetry: () -> Unit = {},
) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(events, context) {
        collectWrappedPosterEvents(
            events = events,
            snackbarHostState = snackbarHostState,
            launchShareChooser = { event ->
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "image/png"
                    putExtra(Intent.EXTRA_STREAM, event.uri)
                    clipData = ClipData.newUri(
                        context.contentResolver,
                        "Wrapped Poster ${event.year}",
                        event.uri,
                    )
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val chooser = Intent.createChooser(
                    shareIntent,
                    "Share ${event.year} Wrapped Poster",
                ).apply {
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    if (context !is Activity) {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                }
                runCatching { context.startActivity(chooser) }.isSuccess
            },
        )
    }

    val data = uiState.activeWrappedData

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MikuColors.Background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 12.dp, top = 8.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = MikuColors.OnSurface,
                    )
                }
                Text(
                    text = "${uiState.activeYear} Wrapped",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MikuColors.OnSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (onReplayStory != null) {
                    TextButton(onClick = onReplayStory) {
                        Icon(
                            imageVector = Icons.Rounded.Replay,
                            contentDescription = null,
                            tint = MikuColors.Primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Slides",
                            color = MikuColors.Primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        },
        bottomBar = {
            if (data != null) {
                PosterActionBar(
                    isExporting = uiState.isExportingPoster,
                    onSavePoster = { onSavePoster(context) },
                    onSharePoster = { onSharePoster(context) },
                )
            }
        },
    ) { innerPadding ->
        when {
            data == null && uiState.isLoadingWrapped -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = MikuColors.Primary)
                }
            }

            data == null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    MikuCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "Unable to load ${uiState.activeYear} Wrapped poster",
                                style = MaterialTheme.typography.titleMedium,
                                color = MikuColors.OnSurface,
                            )
                            Text(
                                text = uiState.wrappedError
                                    ?: "Please try again or go back to reopen this year.",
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

            else -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    PosterHeroHeader(year = data.year)
                    PosterTotalsRow(data = data)
                    PosterTopFiveSongsCard(data = data)
                    PosterTopArtistAndAlbumRow(data = data)
                    PosterAppBreakdownCard(data = data)

                    Text(
                        text = "MikuSongsTracker • Offline Music Stats",
                        style = MaterialTheme.typography.labelMedium,
                        color = MikuColors.Outline,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun PosterHeroHeader(year: Int) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(216.dp),
        shape = RoundedCornerShape(24.dp),
        color = MikuColors.Card,
        border = BorderStroke(1.5.dp, MikuColors.BrandTeal),
    ) {
        // Side-by-side split keeps Miku's artwork crisp and vibrant with zero dark fade scrim.
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier
                    .weight(0.52f)
                    .padding(start = 10.dp, end = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MikuColors.PrimaryContainer,
                ) {
                    Text(
                        text = "MikuSongsTracker",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MikuColors.OnPrimaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
                Text(
                    text = "$year",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MikuColors.Primary,
                )
                Text(
                    text = "Wrapped",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MikuColors.OnSurface,
                )
                Text(
                    text = "Your Year in Music",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MikuColors.OnSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Image(
                painter = painterResource(id = R.drawable.uwu_banner_theme),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier
                    .weight(0.48f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(18.dp)),
            )
        }
    }
}

@Composable
private fun PosterTotalsRow(data: WrappedData) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MikuCard(modifier = Modifier.weight(1f)) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "Listening Time",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MikuColors.Primary,
                )
                Text(
                    text = formatListeningHours(data.totalDurationMs),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MikuColors.OnSurface,
                )
                Text(
                    text = "across ${data.year}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MikuColors.OnSurfaceVariant,
                )
            }
        }

        MikuCard(modifier = Modifier.weight(1f)) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "Songs Played",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MikuColors.Primary,
                )
                Text(
                    text = data.totalSongs.toString(),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MikuColors.OnSurface,
                )
                Text(
                    text = "${data.uniqueSongs} unique • ${data.uniqueArtists} artists",
                    style = MaterialTheme.typography.labelMedium,
                    color = MikuColors.OnSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun PosterTopFiveSongsCard(data: WrappedData) {
    MikuCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Top 5 Songs",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MikuColors.Primary,
                )
                Text(
                    text = "Most Played",
                    style = MaterialTheme.typography.labelMedium,
                    color = MikuColors.OnSurfaceVariant,
                )
            }

            HorizontalDivider(color = MikuColors.SecondaryContainer.copy(alpha = 0.6f))

            val songs = data.topFiveSongs.take(5)
            if (songs.isEmpty()) {
                Text(
                    text = "No ranked songs recorded for ${data.year} yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MikuColors.OnSurfaceVariant,
                )
            } else {
                songs.forEachIndexed { index, song ->
                    val rank = index + 1
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (rank <= 3) {
                            val (bg, fg) = when (rank) {
                                1 -> MikuColors.Primary to MikuColors.OnPrimary
                                2 -> MikuColors.BrandTeal to MikuColors.OnPrimary
                                else -> MikuColors.SecondaryContainer to MikuColors.OnPrimaryContainer
                            }
                            ScallopedBadge(
                                containerColor = bg,
                                contentColor = fg,
                                size = 34.dp,
                            ) {
                                Text(
                                    text = "#$rank",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        } else {
                            Surface(
                                modifier = Modifier.size(34.dp),
                                shape = CircleShape,
                                color = MikuColors.ChipSurface,
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = "#$rank",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MikuColors.OnSurfaceVariant,
                                    )
                                }
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = song.title.ifBlank { "Untitled Track" },
                                style = MaterialTheme.typography.titleSmall,
                                color = MikuColors.OnSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${song.artist.ifBlank { "Unknown Artist" }} • ${formatListeningHours(song.totalDurationMs)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MikuColors.OnSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MikuColors.PrimaryContainer,
                        ) {
                            Text(
                                text = "${song.playCount}×",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MikuColors.OnPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PosterTopArtistAndAlbumRow(data: WrappedData) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MikuCard(modifier = Modifier.weight(1f)) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "#1 Artist",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MikuColors.Primary,
                )
                val topArtist = data.topArtist
                if (topArtist != null) {
                    val playWord = if (topArtist.playCount == 1) "play" else "plays"
                    Text(
                        text = topArtist.artist.ifBlank { "Unknown Artist" },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MikuColors.OnSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${topArtist.playCount} $playWord • ${formatListeningHours(topArtist.totalDurationMs)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MikuColors.OnSurfaceVariant,
                    )
                } else {
                    Text(
                        text = "No artist data",
                        style = MaterialTheme.typography.titleSmall,
                        color = MikuColors.OnSurfaceVariant,
                    )
                }
            }
        }

        MikuCard(modifier = Modifier.weight(1f)) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "#1 Album",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MikuColors.BrandTeal,
                )
                val topAlbum = data.topAlbum
                if (topAlbum != null) {
                    val playWord = if (topAlbum.playCount == 1) "play" else "plays"
                    Text(
                        text = topAlbum.album.ifBlank { "Untitled Album" },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MikuColors.OnSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${topAlbum.artist.ifBlank { "Unknown Artist" }} • ${topAlbum.playCount} $playWord",
                        style = MaterialTheme.typography.labelMedium,
                        color = MikuColors.OnSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    Text(
                        text = "Singles & Tracks",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MikuColors.OnSurfaceVariant,
                    )
                    Text(
                        text = "No tagged album plays",
                        style = MaterialTheme.typography.labelMedium,
                        color = MikuColors.Outline,
                    )
                }
            }
        }
    }
}

@Composable
private fun PosterAppBreakdownCard(data: WrappedData) {
    val apps = data.appBreakdown
    val totalPlays = apps.sumOf { it.playCount }

    MikuCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Where You Listened",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MikuColors.Primary,
            )

            if (apps.isEmpty() || totalPlays <= 0) {
                Text(
                    text = "No music app breakdown recorded yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MikuColors.OnSurfaceVariant,
                )
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(14.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(MikuColors.ChipSurface),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    apps.take(5).forEachIndexed { index, row ->
                        val weight = row.playCount.coerceAtLeast(1).toFloat()
                        Box(
                            modifier = Modifier
                                .weight(weight)
                                .fillMaxHeight()
                                .background(appSegmentColor(index)),
                        )
                    }
                }

                apps.take(4).forEachIndexed { index, row ->
                    val accent = appSegmentColor(index)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(accent),
                        )
                        Text(
                            text = row.sourceAppName.ifBlank { row.sourcePackage },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MikuColors.OnSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "${formatSharePercent(row.playCount, totalPlays)} • ${formatListeningHours(row.totalDurationMs)}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MikuColors.OnSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PosterActionBar(
    isExporting: Boolean,
    onSavePoster: () -> Unit,
    onSharePoster: () -> Unit,
) {
    Surface(
        color = MikuColors.Card,
        tonalElevation = 0.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(
                thickness = 0.5.dp,
                color = MikuColors.SecondaryContainer.copy(alpha = 0.65f),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onSavePoster,
                    enabled = !isExporting,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MikuColors.Primary),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 44.dp),
                ) {
                    if (isExporting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MikuColors.Primary,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            tint = MikuColors.Primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Save Poster",
                        color = MikuColors.Primary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Button(
                    onClick = onSharePoster,
                    enabled = !isExporting,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MikuColors.Primary,
                        contentColor = MikuColors.OnPrimary,
                    ),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 44.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Share Poster",
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * Fallback locked state card displayed if someone routes to the Wrapped player
 * before December 15 without early preview enabled.
 */
@Composable
internal fun WrappedLockedPlayerCard(
    year: Int,
    daysUntilUnlock: Int,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dayWord = if (daysUntilUnlock == 1) "day" else "days"
    val countdown = if (daysUntilUnlock > 0) {
        "Opens Dec 15 · $daysUntilUnlock $dayWord left"
    } else {
        "Opens Dec 15"
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MikuColors.Background)
            .padding(16.dp),
    ) {
        IconButton(onClick = onBack) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Back",
                tint = MikuColors.OnSurface,
            )
        }
        Spacer(modifier = Modifier.height(24.dp))
        MikuCard(
            borderColor = MikuColors.SecondaryContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ScallopedBadge(
                    containerColor = MikuColors.PrimaryContainer,
                    contentColor = MikuColors.OnPrimaryContainer,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoStories,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Text(
                    text = "$year Wrapped is Locked",
                    style = MaterialTheme.typography.titleLarge,
                    color = MikuColors.OnSurface,
                )
                Text(
                    text = countdown,
                    style = MaterialTheme.typography.labelLarge,
                    color = MikuColors.Primary,
                )
                Text(
                    text = "Check back on December 15 or enable Preview Current Year Wrapped in Settings.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MikuColors.OnSurfaceVariant,
                )
            }
        }
    }
}
