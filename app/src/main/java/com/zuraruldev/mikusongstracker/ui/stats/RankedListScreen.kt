package com.zuraruldev.mikusongstracker.ui.stats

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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.zuraruldev.mikusongstracker.R
import com.zuraruldev.mikusongstracker.data.db.AppBreakdownRow
import com.zuraruldev.mikusongstracker.data.db.RankedAlbum
import com.zuraruldev.mikusongstracker.data.db.RankedArtist
import com.zuraruldev.mikusongstracker.data.db.RankedSong
import com.zuraruldev.mikusongstracker.ui.components.MikuCard
import com.zuraruldev.mikusongstracker.ui.components.PeriodSegmentedPill
import com.zuraruldev.mikusongstracker.ui.components.ScallopedBadge
import com.zuraruldev.mikusongstracker.ui.components.TimePeriod
import com.zuraruldev.mikusongstracker.ui.home.formatListeningHours
import com.zuraruldev.mikusongstracker.ui.theme.MikuColors
import java.io.File

private const val COVER_ART_DECODE_PX = 256

private sealed interface PendingCleanupAction {
    val title: String
    val message: String
    val confirmLabel: String
    val isDestructiveHide: Boolean

    data class DeleteTrack(val song: RankedSong) : PendingCleanupAction {
        override val title: String = "Delete plays?"
        override val message: String =
            "Remove all recorded plays for \"${song.title}\" by ${song.artist}? Future plays will still be tracked."
        override val confirmLabel: String = "Delete plays"
        override val isDestructiveHide: Boolean = false
    }

    data class HideTrack(val song: RankedSong) : PendingCleanupAction {
        override val title: String = "Hide & ignore song?"
        override val message: String =
            "Delete all recorded plays for \"${song.title}\" and ignore future plays until un-ignored in Settings?"
        override val confirmLabel: String = "Hide & ignore"
        override val isDestructiveHide: Boolean = true
    }

    data class DeleteArtist(val artist: RankedArtist) : PendingCleanupAction {
        override val title: String = "Delete artist plays?"
        override val message: String =
            "Remove all recorded plays for ${artist.artist}? Future plays will still be tracked."
        override val confirmLabel: String = "Delete plays"
        override val isDestructiveHide: Boolean = false
    }

    data class HideArtist(val artist: RankedArtist) : PendingCleanupAction {
        override val title: String = "Hide & ignore artist?"
        override val message: String =
            "Delete all recorded plays for ${artist.artist} and ignore future plays from this artist until un-ignored in Settings?"
        override val confirmLabel: String = "Hide & ignore"
        override val isDestructiveHide: Boolean = true
    }

    data class DeleteAlbum(val album: RankedAlbum) : PendingCleanupAction {
        override val title: String = "Delete album plays?"
        override val message: String =
            "Remove all recorded plays from \"${album.album}\" by ${album.artist}? Future plays will still be tracked."
        override val confirmLabel: String = "Delete plays"
        override val isDestructiveHide: Boolean = false
    }
}

/**
 * Top 100 ranked drill-down screen for Songs or Artists/Albums with period/app filters
 * and play cleanup controls.
 */
@Composable
fun RankedListScreen(
    viewModel: RankedListViewModel,
    allowArtistsAlbumsSwitch: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    RankedListScreenContent(
        uiState = uiState,
        allowArtistsAlbumsSwitch = allowArtistsAlbumsSwitch,
        onBack = onBack,
        onSelectPeriod = viewModel::selectPeriod,
        onSelectMode = viewModel::selectMode,
        onSelectApp = viewModel::selectApp,
        onDeleteTrackPlays = viewModel::deleteTrackPlays,
        onHideAndIgnoreTrack = viewModel::hideAndIgnoreTrack,
        onDeleteArtistPlays = viewModel::deleteArtistPlays,
        onHideAndIgnoreArtist = viewModel::hideAndIgnoreArtist,
        onDeleteAlbumPlays = viewModel::deleteAlbumPlays,
        onRetry = viewModel::retry,
        modifier = modifier,
    )
}

@Composable
internal fun RankedListScreenContent(
    uiState: RankedListUiState,
    allowArtistsAlbumsSwitch: Boolean,
    onBack: () -> Unit,
    onSelectPeriod: (TimePeriod) -> Unit,
    onSelectMode: (RankingMode) -> Unit,
    onSelectApp: (String?) -> Unit,
    onDeleteTrackPlays: (String) -> Unit,
    onHideAndIgnoreTrack: (String, String) -> Unit,
    onDeleteArtistPlays: (String) -> Unit,
    onHideAndIgnoreArtist: (String, String) -> Unit,
    onDeleteAlbumPlays: (String) -> Unit,
    onRetry: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var pendingAction by remember { mutableStateOf<PendingCleanupAction?>(null) }

    val screenTitle = if (allowArtistsAlbumsSwitch) {
        "Top Artists & Albums"
    } else {
        "Top Songs"
    }
    val selectedAppLabel = remember(uiState.selectedAppPackage, uiState.availableApps) {
        uiState.selectedAppPackage?.let { pkg ->
            uiState.availableApps.firstOrNull { it.sourcePackage == pkg }?.sourceAppName ?: pkg
        }
    }
    val subtitle = buildString {
        append("Top 100 • ${statsScopeLabel(uiState.year, uiState.period)}")
        if (!selectedAppLabel.isNullOrBlank()) {
            append(" • $selectedAppLabel")
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MikuColors.Background),
    ) {
        StatsDrillDownHeader(
            title = screenTitle,
            subtitle = subtitle,
            onBack = onBack,
        )

        PeriodScopeControls(
            year = uiState.year,
            selectedPeriod = uiState.period,
            lockedToYear = uiState.lockedToYear,
            onSelectPeriod = onSelectPeriod,
            modifier = Modifier.padding(horizontal = 16.dp),
        )

        if (allowArtistsAlbumsSwitch) {
            Spacer(modifier = Modifier.height(10.dp))
            ArtistsAlbumsTogglePill(
                mode = uiState.mode,
                onSelectMode = onSelectMode,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        AppFilterChipRow(
            availableApps = uiState.availableApps,
            selectedAppPackage = uiState.selectedAppPackage,
            onSelectApp = onSelectApp,
        )

        Spacer(modifier = Modifier.height(8.dp))

        val isEmpty = when (uiState.mode) {
            RankingMode.SONGS -> uiState.songs.isEmpty()
            RankingMode.ARTISTS -> uiState.artists.isEmpty()
            RankingMode.ALBUMS -> uiState.albums.isEmpty()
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
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    StatsErrorStateCard(
                        title = "Unable to load rankings",
                        message = uiState.errorMessage,
                        onRetry = onRetry,
                    )
                }
            }

            isEmpty -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    EmptyRankingStateCard(
                        mode = uiState.mode,
                        hasAppFilter = uiState.selectedAppPackage != null,
                        onClearAppFilter = { onSelectApp(null) },
                    )
                }
            }

            else -> {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when (uiState.mode) {
                    RankingMode.SONGS -> {
                        itemsIndexed(
                            items = uiState.songs,
                            key = { _, song -> "song:${song.trackKey}" },
                        ) { index, song ->
                            val subtitleText = buildString {
                                append(song.artist)
                                if (!song.album.isNullOrBlank()) {
                                    append(" • ${song.album}")
                                }
                                append(" • ${formatListeningHours(song.totalDurationMs)}")
                            }
                            RankedEntryCard(
                                rank = index + 1,
                                title = song.title,
                                subtitle = subtitleText,
                                playCount = song.playCount,
                                artFilePath = song.artFilePath,
                                canHideAndIgnore = true,
                                onDeletePlays = {
                                    pendingAction = PendingCleanupAction.DeleteTrack(song)
                                },
                                onHideAndIgnore = {
                                    pendingAction = PendingCleanupAction.HideTrack(song)
                                },
                            )
                        }
                    }

                    RankingMode.ARTISTS -> {
                        itemsIndexed(
                            items = uiState.artists,
                            key = { _, artist -> "artist:${artist.artistKey}" },
                        ) { index, artist ->
                            RankedEntryCard(
                                rank = index + 1,
                                title = artist.artist,
                                subtitle = formatListeningHours(artist.totalDurationMs),
                                playCount = artist.playCount,
                                artFilePath = artist.artFilePath,
                                canHideAndIgnore = true,
                                onDeletePlays = {
                                    pendingAction = PendingCleanupAction.DeleteArtist(artist)
                                },
                                onHideAndIgnore = {
                                    pendingAction = PendingCleanupAction.HideArtist(artist)
                                },
                            )
                        }
                    }

                    RankingMode.ALBUMS -> {
                        itemsIndexed(
                            items = uiState.albums,
                            key = { _, album -> "album:${album.albumKey}" },
                        ) { index, album ->
                            RankedEntryCard(
                                rank = index + 1,
                                title = album.album,
                                subtitle = "${album.artist} • ${formatListeningHours(album.totalDurationMs)}",
                                playCount = album.playCount,
                                artFilePath = album.artFilePath,
                                canHideAndIgnore = false,
                                onDeletePlays = {
                                    pendingAction = PendingCleanupAction.DeleteAlbum(album)
                                },
                            )
                        }
                    }
                }
            }
            }
        }
    }

    pendingAction?.let { action ->
        CleanupConfirmationDialog(
            action = action,
            onDismiss = { pendingAction = null },
            onConfirm = {
                when (action) {
                    is PendingCleanupAction.DeleteTrack -> {
                        onDeleteTrackPlays(action.song.trackKey)
                    }
                    is PendingCleanupAction.HideTrack -> {
                        val label = "${action.song.title} • ${action.song.artist}"
                        onHideAndIgnoreTrack(action.song.trackKey, label)
                    }
                    is PendingCleanupAction.DeleteArtist -> {
                        onDeleteArtistPlays(action.artist.artistKey)
                    }
                    is PendingCleanupAction.HideArtist -> {
                        onHideAndIgnoreArtist(action.artist.artistKey, action.artist.artist)
                    }
                    is PendingCleanupAction.DeleteAlbum -> {
                        onDeleteAlbumPlays(action.album.albumKey)
                    }
                }
                pendingAction = null
            },
        )
    }
}

@Composable
internal fun StatsDrillDownHeader(
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 16.dp, top = 10.dp, bottom = 8.dp),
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
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MikuColors.OnSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = MikuColors.Primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun PeriodScopeControls(
    year: Int,
    selectedPeriod: TimePeriod,
    lockedToYear: Boolean,
    onSelectPeriod: (TimePeriod) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        PeriodSegmentedPill(
            selected = selectedPeriod,
            lockedToYear = lockedToYear,
            onSelect = onSelectPeriod,
            modifier = Modifier.fillMaxWidth(),
        )
        if (lockedToYear) {
            Text(
                text = "Archive mode • Showing full $year stats",
                style = MaterialTheme.typography.labelMedium,
                color = MikuColors.OnSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

internal fun statsScopeLabel(year: Int, period: TimePeriod): String = when (period) {
    TimePeriod.TODAY -> "Today ($year)"
    TimePeriod.MONTH -> "This Month ($year)"
    TimePeriod.YEAR -> "$year"
}

@Composable
private fun ArtistsAlbumsTogglePill(
    mode: RankingMode,
    onSelectMode: (RankingMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val options = listOf(
        RankingMode.ARTISTS to "Artists",
        RankingMode.ALBUMS to "Albums",
    )
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(28.dp),
        color = MikuColors.ChipSurface,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            options.forEach { (targetMode, label) ->
                val isSelected = mode == targetMode
                Surface(
                    onClick = { onSelectMode(targetMode) },
                    shape = RoundedCornerShape(22.dp),
                    color = if (isSelected) MikuColors.Primary else Color.Transparent,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 44.dp)
                        .semantics {
                            role = Role.Tab
                            this.selected = isSelected
                        },
                ) {
                    Box(
                        modifier = Modifier.padding(vertical = 10.dp, horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) MikuColors.OnPrimary else MikuColors.OnSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppFilterChipRow(
    availableApps: List<AppBreakdownRow>,
    selectedAppPackage: String?,
    onSelectApp: (String?) -> Unit,
) {
    val missingSelectedApp = selectedAppPackage?.takeIf { pkg ->
        availableApps.none { it.sourcePackage == pkg }
    }

    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "app_chip:all") {
            AppFilterChip(
                label = "All Apps",
                selected = selectedAppPackage == null,
                onClick = { onSelectApp(null) },
            )
        }

        if (missingSelectedApp != null) {
            item(key = "app_chip:fallback:$missingSelectedApp") {
                AppFilterChip(
                    label = missingSelectedApp,
                    selected = true,
                    onClick = { onSelectApp(null) },
                )
            }
        }

        items(
            items = availableApps,
            key = { app -> "app_chip:${app.sourcePackage}" },
        ) { app ->
            val isSelected = selectedAppPackage == app.sourcePackage
            AppFilterChip(
                label = "${app.sourceAppName} (${app.playCount})",
                selected = isSelected,
                onClick = {
                    if (isSelected) onSelectApp(null) else onSelectApp(app.sourcePackage)
                },
            )
        }
    }
}

@Composable
private fun AppFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = if (selected) MikuColors.PrimaryContainer else MikuColors.ChipSurface,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) MikuColors.Primary else MikuColors.SecondaryContainer,
        ),
        modifier = Modifier.defaultMinSize(minHeight = 44.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) MikuColors.OnPrimaryContainer else MikuColors.OnSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun RankedEntryCard(
    rank: Int,
    title: String,
    subtitle: String,
    playCount: Int,
    artFilePath: String?,
    canHideAndIgnore: Boolean,
    onDeletePlays: () -> Unit,
    onHideAndIgnore: (() -> Unit)? = null,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    MikuCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            RankBadge(rank = rank)

            RankedCoverArt(
                artFilePath = artFilePath,
                contentDescription = title,
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MikuColors.OnSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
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
                    text = "${playCount}×",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MikuColors.OnPrimaryContainer,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }

            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "Options for $title",
                        tint = MikuColors.OnSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }

                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    containerColor = MikuColors.CardElevated,
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "Delete plays",
                                color = MikuColors.OnSurface,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                tint = MikuColors.Warning,
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onDeletePlays()
                        },
                    )
                    if (canHideAndIgnore && onHideAndIgnore != null) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "Hide & ignore future plays",
                                    color = MikuColors.AccentCoral,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.VisibilityOff,
                                    contentDescription = null,
                                    tint = MikuColors.AccentCoral,
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onHideAndIgnore()
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RankBadge(rank: Int) {
    if (rank in 1..3) {
        val (containerColor, contentColor) = when (rank) {
            1 -> MikuColors.Primary to MikuColors.OnPrimary
            2 -> MikuColors.BrandTeal to MikuColors.OnPrimary
            else -> MikuColors.SecondaryContainer to MikuColors.OnPrimaryContainer
        }
        ScallopedBadge(
            containerColor = containerColor,
            contentColor = contentColor,
            size = 38.dp,
        ) {
            Text(
                text = "#$rank",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
    } else {
        Surface(
            modifier = Modifier.size(38.dp),
            shape = CircleShape,
            color = MikuColors.ChipSurface,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = "#$rank",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MikuColors.OnSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun RankedCoverArt(
    artFilePath: String?,
    contentDescription: String,
) {
    val context = LocalContext.current
    val imageRequest = remember(artFilePath, context) {
        ImageRequest.Builder(context)
            .data(artFilePath?.takeIf { it.isNotBlank() }?.let(::File))
            .size(COVER_ART_DECODE_PX)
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
        modifier = Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MikuColors.ChipSurface),
    )
}

@Composable
internal fun StatsErrorStateCard(
    title: String,
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    MikuCard(
        borderColor = MikuColors.Warning.copy(alpha = 0.65f),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MikuColors.OnSurface,
            )
            Text(
                text = message,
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

@Composable
private fun EmptyRankingStateCard(
    mode: RankingMode,
    hasAppFilter: Boolean,
    onClearAppFilter: () -> Unit,
) {
    val itemNoun = when (mode) {
        RankingMode.SONGS -> "songs"
        RankingMode.ARTISTS -> "artists"
        RankingMode.ALBUMS -> "albums"
    }
    MikuCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ScallopedBadge(
                    containerColor = MikuColors.PrimaryContainer,
                    contentColor = MikuColors.OnPrimaryContainer,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "No ranked $itemNoun yet",
                        style = MaterialTheme.typography.titleMedium,
                        color = MikuColors.OnSurface,
                    )
                    Text(
                        text = if (hasAppFilter) {
                            "No plays match this app filter for the selected period."
                        } else {
                            "Play music in your tracked players to build your Top 100."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MikuColors.OnSurfaceVariant,
                    )
                }
            }
            if (hasAppFilter) {
                TextButton(onClick = onClearAppFilter) {
                    Text(
                        text = "Show All Apps",
                        color = MikuColors.Primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun CleanupConfirmationDialog(
    action: PendingCleanupAction,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val confirmContainer = if (action.isDestructiveHide) {
        MikuColors.AccentCoral
    } else {
        MikuColors.Warning
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MikuColors.CardElevated,
        titleContentColor = MikuColors.OnSurface,
        textContentColor = MikuColors.OnSurfaceVariant,
        title = {
            Text(
                text = action.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MikuColors.OnSurface,
            )
        },
        text = {
            Text(
                text = action.message,
                style = MaterialTheme.typography.bodyMedium,
                color = MikuColors.OnSurfaceVariant,
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = confirmContainer,
                    contentColor = MikuColors.OnPrimary,
                ),
            ) {
                Text(
                    text = action.confirmLabel,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = MikuColors.OnSurfaceVariant)
            }
        },
    )
}
