package com.zuraruldev.mikusongstracker.ui.wrapped

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.zuraruldev.mikusongstracker.R
import com.zuraruldev.mikusongstracker.data.wrapped.WrappedData
import com.zuraruldev.mikusongstracker.ui.components.MikuCard
import com.zuraruldev.mikusongstracker.ui.components.ScallopedBadge
import com.zuraruldev.mikusongstracker.ui.components.isReducedMotionEnabled
import com.zuraruldev.mikusongstracker.ui.home.formatListeningHours
import com.zuraruldev.mikusongstracker.ui.stats.appSegmentColor
import com.zuraruldev.mikusongstracker.ui.stats.formatSharePercent
import com.zuraruldev.mikusongstracker.ui.theme.MikuColors
import kotlinx.coroutines.launch
import java.io.File

private const val STORY_SLIDE_COUNT = 5
private const val HERO_ART_DECODE_PX = 1024
private const val LIST_ART_DECODE_PX = 256

/**
 * Full-screen 5-slide interactive Wrapped story player featuring segmented top progress bars,
 * left/right tap & swipe navigation, close (`✕`), `"Skip to Poster"`, and real cached cover art.
 * Advancing past Slide 5 transitions into [WrappedPosterScreen].
 */
@Composable
fun WrappedStoryScreen(
    uiState: WrappedUiState,
    onClose: () -> Unit,
    onOpenPoster: () -> Unit,
    onRetry: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val reducedMotion = remember(context) { isReducedMotionEnabled(context) }
    val data = uiState.activeWrappedData
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { STORY_SLIDE_COUNT + 1 })
    val coroutineScope = rememberCoroutineScope()
    val currentOpenPoster by rememberUpdatedState(onOpenPoster)

    fun navigateToSlide(targetPage: Int) {
        coroutineScope.launch {
            if (reducedMotion) {
                pagerState.scrollToPage(targetPage)
            } else {
                pagerState.animateScrollToPage(targetPage)
            }
        }
    }

    // Swiping past Slide 5 lands on the trailing sentinel page and transitions to the Poster.
    LaunchedEffect(pagerState.currentPage, data) {
        if (data != null && pagerState.currentPage >= STORY_SLIDE_COUNT) {
            currentOpenPoster()
        }
    }

    val activeSlideIndex = pagerState.currentPage.coerceIn(0, STORY_SLIDE_COUNT - 1)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MikuColors.Background),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            StoryTopChrome(
                year = uiState.activeYear,
                currentSlide = activeSlideIndex,
                totalSlides = STORY_SLIDE_COUNT,
                showSkipToPoster = data != null,
                onSkipToPoster = onOpenPoster,
                onClose = onClose,
            )

            when {
                data == null && uiState.isLoadingWrapped -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = MikuColors.Primary)
                    }
                }

                data == null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        MikuCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = "Unable to load ${uiState.activeYear} Wrapped",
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
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .pointerInput(pagerState, reducedMotion) {
                                detectTapGestures { offset ->
                                    if (offset.x < size.width * 0.35f) {
                                        if (pagerState.currentPage > 0) {
                                            navigateToSlide(pagerState.currentPage - 1)
                                        }
                                    } else {
                                        if (pagerState.currentPage < STORY_SLIDE_COUNT - 1) {
                                            navigateToSlide(pagerState.currentPage + 1)
                                        } else {
                                            currentOpenPoster()
                                        }
                                    }
                                }
                            },
                    ) {
                        HorizontalPager(
                            state = pagerState,
                            modifier = Modifier.fillMaxSize(),
                        ) { page ->
                            when (page) {
                                0 -> SlideYearInMusic(data = data)
                                1 -> SlideTopSong(data = data)
                                2 -> SlideTopFiveSongs(data = data)
                                3 -> SlideTopArtistAndAlbum(data = data)
                                4 -> SlideWhereYouListened(
                                    data = data,
                                    onOpenPoster = onOpenPoster,
                                )
                                else -> Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(MikuColors.Background),
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = {
                                if (activeSlideIndex > 0) {
                                    navigateToSlide(activeSlideIndex - 1)
                                }
                            },
                            enabled = activeSlideIndex > 0,
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ChevronLeft,
                                contentDescription = "Previous slide",
                                tint = if (activeSlideIndex > 0) {
                                    MikuColors.OnSurface
                                } else {
                                    MikuColors.Outline.copy(alpha = 0.4f)
                                },
                            )
                        }

                        Text(
                            text = if (activeSlideIndex < STORY_SLIDE_COUNT - 1) {
                                "Tap right or swipe to continue"
                            } else {
                                "Swipe or tap to reveal your poster"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MikuColors.OnSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f),
                        )

                        IconButton(
                            onClick = {
                                if (activeSlideIndex < STORY_SLIDE_COUNT - 1) {
                                    navigateToSlide(activeSlideIndex + 1)
                                } else {
                                    currentOpenPoster()
                                }
                            },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = if (activeSlideIndex < STORY_SLIDE_COUNT - 1) {
                                    "Next slide"
                                } else {
                                    "Open Wrapped Poster"
                                },
                                tint = MikuColors.Primary,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StoryTopChrome(
    year: Int,
    currentSlide: Int,
    totalSlides: Int,
    showSkipToPoster: Boolean,
    onSkipToPoster: () -> Unit,
    onClose: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .semantics {
                    contentDescription = "Slide ${currentSlide + 1} of $totalSlides"
                },
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (index in 0 until totalSlides) {
                val active = index <= currentSlide
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(4.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(
                            if (active) MikuColors.Primary else MikuColors.SecondaryContainer.copy(alpha = 0.55f),
                        ),
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "$year Wrapped • ${currentSlide + 1}/$totalSlides",
                style = MaterialTheme.typography.titleSmall,
                color = MikuColors.OnPrimaryContainer,
                modifier = Modifier.weight(1f),
            )
            if (showSkipToPoster) {
                TextButton(onClick = onSkipToPoster) {
                    Text(
                        text = "Skip to Poster",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MikuColors.Primary,
                    )
                }
            }
            IconButton(onClick = onClose) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Close Wrapped",
                    tint = MikuColors.OnSurface,
                )
            }
        }
    }
}

@Composable
private fun SlideYearInMusic(data: WrappedData) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ScallopedBadge(
                containerColor = MikuColors.BrandTeal,
                contentColor = MikuColors.OnPrimary,
                size = 44.dp,
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoStories,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                )
            }
            Text(
                text = "Your Year in Music",
                style = MaterialTheme.typography.headlineMedium,
                color = MikuColors.OnSurface,
            )
        }

        MikuCard(
            borderColor = MikuColors.BrandTeal,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "Total Listening Time",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MikuColors.Primary,
                )
                Text(
                    text = formatListeningHours(data.totalDurationMs),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MikuColors.OnSurface,
                )
                Text(
                    text = if (data.hasEnoughData) {
                        "Every minute counted across ${data.year}"
                    } else {
                        "No plays recorded for ${data.year} yet"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MikuColors.OnSurfaceVariant,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StoryStatTile(
                label = "Total Songs",
                value = data.totalSongs.toString(),
                modifier = Modifier.weight(1f),
            )
            StoryStatTile(
                label = "Unique Songs",
                value = data.uniqueSongs.toString(),
                modifier = Modifier.weight(1f),
            )
        }

        StoryStatTile(
            label = "Unique Artists",
            value = data.uniqueArtists.toString(),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun StoryStatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    MikuCard(modifier = modifier) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MikuColors.Primary,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MikuColors.OnSurface,
            )
        }
    }
}

@Composable
private fun SlideTopSong(data: WrappedData) {
    val topSong = data.topSong
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = "Your #1 Song",
            style = MaterialTheme.typography.headlineMedium,
            color = MikuColors.OnSurface,
            modifier = Modifier.fillMaxWidth(),
        )

        if (topSong == null) {
            MikuCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    WrappedCoverArtImage(
                        artFilePath = null,
                        contentDescription = "Miku fallback cover",
                        decodePx = HERO_ART_DECODE_PX,
                        modifier = Modifier
                            .size(180.dp)
                            .clip(RoundedCornerShape(24.dp)),
                    )
                    Text(
                        text = "No #1 song yet for ${data.year}",
                        style = MaterialTheme.typography.titleMedium,
                        color = MikuColors.OnSurface,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            return
        }

        Box(contentAlignment = Alignment.TopEnd) {
            Surface(
                shape = RoundedCornerShape(26.dp),
                color = MikuColors.CardElevated,
                border = BorderStroke(2.dp, MikuColors.BrandTeal),
                modifier = Modifier.size(220.dp),
            ) {
                WrappedCoverArtImage(
                    artFilePath = topSong.artFilePath,
                    contentDescription = topSong.title,
                    decodePx = HERO_ART_DECODE_PX,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            ScallopedBadge(
                containerColor = MikuColors.Primary,
                contentColor = MikuColors.OnPrimary,
                size = 48.dp,
                modifier = Modifier.padding(10.dp),
            ) {
                Text(
                    text = "#1",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        MikuCard(
            borderColor = MikuColors.SecondaryContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = topSong.title.ifBlank { "Untitled Track" },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MikuColors.OnSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = topSong.artist.ifBlank { "Unknown Artist" },
                    style = MaterialTheme.typography.titleMedium,
                    color = MikuColors.Primary,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!topSong.album.isNullOrBlank()) {
                    Text(
                        text = topSong.album,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MikuColors.OnSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MikuColors.PrimaryContainer,
                ) {
                    val playWord = if (topSong.playCount == 1) "play" else "plays"
                    Text(
                        text = "${topSong.playCount} $playWord • ${formatListeningHours(topSong.totalDurationMs)}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MikuColors.OnPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SlideTopFiveSongs(data: WrappedData) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Your Top 5 Songs",
            style = MaterialTheme.typography.headlineMedium,
            color = MikuColors.OnSurface,
        )

        val songs = data.topFiveSongs.take(5)
        if (songs.isEmpty()) {
            MikuCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = MikuColors.Primary,
                    )
                    Text(
                        text = "No ranked songs recorded for ${data.year} yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MikuColors.OnSurfaceVariant,
                    )
                }
            }
            return
        }

        songs.forEachIndexed { index, song ->
            val rank = index + 1
            MikuCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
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
                            size = 36.dp,
                        ) {
                            Text(
                                text = "#$rank",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    } else {
                        Surface(
                            modifier = Modifier.size(36.dp),
                            shape = CircleShape,
                            color = MikuColors.ChipSurface,
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "#$rank",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MikuColors.OnSurfaceVariant,
                                )
                            }
                        }
                    }

                    WrappedCoverArtImage(
                        artFilePath = song.artFilePath,
                        contentDescription = song.title,
                        decodePx = LIST_ART_DECODE_PX,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(12.dp)),
                    )

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = song.title.ifBlank { "Untitled Track" },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MikuColors.OnSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${song.artist.ifBlank { "Unknown Artist" }} • ${formatListeningHours(song.totalDurationMs)}",
                            style = MaterialTheme.typography.bodyMedium,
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
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SlideTopArtistAndAlbum(data: WrappedData) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = "Your Top Artist & Album",
            style = MaterialTheme.typography.headlineMedium,
            color = MikuColors.OnSurface,
        )

        // #1 Artist card
        MikuCard(
            borderColor = MikuColors.Primary.copy(alpha = 0.55f),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                WrappedCoverArtImage(
                    artFilePath = data.topArtist?.artFilePath,
                    contentDescription = data.topArtist?.artist ?: "Top Artist",
                    decodePx = HERO_ART_DECODE_PX,
                    modifier = Modifier
                        .size(84.dp)
                        .clip(RoundedCornerShape(18.dp)),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Person,
                            contentDescription = null,
                            tint = MikuColors.Primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "#1 Artist",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MikuColors.Primary,
                        )
                    }
                    val artist = data.topArtist
                    if (artist != null) {
                        val playWord = if (artist.playCount == 1) "play" else "plays"
                        Text(
                            text = artist.artist.ifBlank { "Unknown Artist" },
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MikuColors.OnSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${artist.playCount} $playWord • ${formatListeningHours(artist.totalDurationMs)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MikuColors.OnSurfaceVariant,
                        )
                    } else {
                        Text(
                            text = "No artist recorded yet",
                            style = MaterialTheme.typography.titleMedium,
                            color = MikuColors.OnSurfaceVariant,
                        )
                    }
                }
            }
        }

        // #1 Album card (graceful Miku fallback when topAlbum == null)
        MikuCard(
            borderColor = MikuColors.SecondaryContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                WrappedCoverArtImage(
                    artFilePath = data.topAlbum?.artFilePath,
                    contentDescription = data.topAlbum?.album ?: "Miku placeholder",
                    decodePx = HERO_ART_DECODE_PX,
                    modifier = Modifier
                        .size(84.dp)
                        .clip(RoundedCornerShape(18.dp)),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Album,
                            contentDescription = null,
                            tint = MikuColors.BrandTeal,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "#1 Album",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MikuColors.BrandTeal,
                        )
                    }
                    val album = data.topAlbum
                    if (album != null) {
                        val playWord = if (album.playCount == 1) "play" else "plays"
                        Text(
                            text = album.album.ifBlank { "Untitled Album" },
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MikuColors.OnSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = album.artist.ifBlank { "Unknown Artist" },
                            style = MaterialTheme.typography.labelLarge,
                            color = MikuColors.Primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${album.playCount} $playWord • ${formatListeningHours(album.totalDurationMs)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MikuColors.OnSurfaceVariant,
                        )
                    } else {
                        Text(
                            text = "Singles & Standalone Tracks",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MikuColors.OnSurface,
                        )
                        Text(
                            text = "No tagged album plays recorded in ${data.year}.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MikuColors.OnSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SlideWhereYouListened(
    data: WrappedData,
    onOpenPoster: () -> Unit,
) {
    val apps = data.appBreakdown
    val totalPlays = apps.sumOf { it.playCount }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = "Where You Listened",
            style = MaterialTheme.typography.headlineMedium,
            color = MikuColors.OnSurface,
        )

        if (apps.isEmpty() || totalPlays <= 0) {
            MikuCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "No music app breakdown recorded for ${data.year} yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MikuColors.OnSurfaceVariant,
                    modifier = Modifier.padding(20.dp),
                )
            }
        } else {
            MikuCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(16.dp)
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

                    apps.forEachIndexed { index, row ->
                        val accentColor = appSegmentColor(index)
                        val shareLabel = formatSharePercent(row.playCount, totalPlays)
                        val songWord = if (row.playCount == 1) "song" else "songs"

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(accentColor),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = row.sourceAppName.ifBlank { row.sourcePackage },
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MikuColors.OnSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${formatListeningHours(row.totalDurationMs)} • ${row.playCount} $songWord",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MikuColors.OnSurfaceVariant,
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
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Button(
            onClick = onOpenPoster,
            colors = ButtonDefaults.buttonColors(
                containerColor = MikuColors.Primary,
                contentColor = MikuColors.OnPrimary,
            ),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = "View Wrapped Poster",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(vertical = 4.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun WrappedCoverArtImage(
    artFilePath: String?,
    contentDescription: String,
    decodePx: Int,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val imageRequest = remember(artFilePath, decodePx, context) {
        ImageRequest.Builder(context)
            .data(artFilePath?.takeIf { it.isNotBlank() }?.let(::File))
            .size(decodePx)
            .crossfade(false)
            .placeholder(R.drawable.uwu_banner_profile)
            .error(R.drawable.uwu_banner_profile)
            .fallback(R.drawable.uwu_banner_profile)
            .build()
    }
    AsyncImage(
        model = imageRequest,
        contentDescription = contentDescription,
        contentScale = ContentScale.Crop,
        modifier = modifier.background(MikuColors.ChipSurface),
    )
}
