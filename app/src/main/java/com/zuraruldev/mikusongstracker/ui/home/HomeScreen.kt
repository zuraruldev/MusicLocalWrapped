package com.zuraruldev.mikusongstracker.ui.home

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.SyncProblem
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zuraruldev.mikusongstracker.data.db.PeriodSummary
import com.zuraruldev.mikusongstracker.tracking.OemGuidance
import com.zuraruldev.mikusongstracker.tracking.OemSetupHelper
import com.zuraruldev.mikusongstracker.tracking.TrackingHealth
import com.zuraruldev.mikusongstracker.ui.components.CardGroupPosition
import com.zuraruldev.mikusongstracker.ui.components.MikuBannerCard
import com.zuraruldev.mikusongstracker.ui.components.MikuCard
import com.zuraruldev.mikusongstracker.ui.components.MikuChevronBadge
import com.zuraruldev.mikusongstracker.ui.components.MikuSectionHeader
import com.zuraruldev.mikusongstracker.ui.components.PeriodSegmentedPill
import com.zuraruldev.mikusongstracker.ui.components.ScallopedBadge
import com.zuraruldev.mikusongstracker.ui.components.TimePeriod
import com.zuraruldev.mikusongstracker.ui.theme.MikuBannerTaglines
import com.zuraruldev.mikusongstracker.ui.theme.MikuColors
import com.zuraruldev.mikusongstracker.ui.theme.mikuBannerTagline
import java.util.Locale
import kotlin.random.Random

private const val MS_PER_MINUTE = 60_000L
private const val MS_PER_HOUR = 3_600_000L
private const val MIN_HOURS_THRESHOLD_MS = 360_000L

/**
 * Formats listening duration into human-friendly hours (e.g. `26.4 hrs`) or minutes for short sessions.
 */
internal fun formatListeningHours(totalDurationMs: Long): String {
    if (totalDurationMs <= 0L) return "0.0 hrs"
    if (totalDurationMs < MS_PER_MINUTE) return "< 1 min"
    if (totalDurationMs < MIN_HOURS_THRESHOLD_MS) {
        val minutes = (totalDurationMs / MS_PER_MINUTE).coerceAtLeast(1L)
        return "$minutes min"
    }
    val hours = totalDurationMs.toDouble() / MS_PER_HOUR.toDouble()
    return String.format(Locale.US, "%.1f hrs", hours)
}

/**
 * Formats the Home "Top Songs" hub menu subtitle using the #1 track's own play count
 * rather than the total period play count.
 */
internal fun formatTopSongMenuSubtitle(
    summary: PeriodSummary,
    period: TimePeriod = TimePeriod.MONTH,
    selectedYear: Int = 0,
): String {
    val topTitle = summary.topSongTitle
    return if (topTitle != null) {
        val playWord = if (summary.topSongPlays == 1) "play" else "plays"
        "#1: $topTitle • ${summary.topSongPlays} $playWord"
    } else {
        "Most played tracks (${periodLabel(period, selectedYear)})"
    }
}

/**
 * Option B Card Hub Home screen wired to [HomeViewModel] with ON_RESUME permission refresh
 * and runtime permission launchers.
 */
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onOpenTopSongs: (Int, TimePeriod) -> Unit,
    onOpenTopArtistsAlbums: (Int, TimePeriod) -> Unit,
    onOpenByApp: (Int, TimePeriod) -> Unit,
    onOpenWrapped: (Int, Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasNotificationPostPermission by remember(context) {
        mutableStateOf(hasPostNotificationsPermission(context))
    }
    var hasAudioStoragePermission by remember(context) {
        mutableStateOf(hasAudioArtPermission(context))
    }
    val bannerTagline = remember { mikuBannerTagline(Random.nextInt(MikuBannerTaglines.size)) }

    val refreshPermissionsAndClock = {
        viewModel.refreshPermissionStatus(context)
        hasNotificationPostPermission = hasPostNotificationsPermission(context)
        hasAudioStoragePermission = hasAudioArtPermission(context)
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshPermissionsAndClock()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val postNotificationsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasNotificationPostPermission = granted || hasPostNotificationsPermission(context)
        viewModel.refreshPermissionStatus(context)
    }

    val audioStorageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasAudioStoragePermission = granted || hasAudioArtPermission(context)
        viewModel.refreshPermissionStatus(context)
    }

    var showOemModal by remember { mutableStateOf(false) }
    val oemGuidance = remember { OemSetupHelper.guidanceForManufacturer(Build.MANUFACTURER) }

    HomeScreenContent(
        uiState = uiState,
        bannerTagline = bannerTagline,
        hasPostNotificationsPermission = hasNotificationPostPermission,
        hasAudioStoragePermission = hasAudioStoragePermission,
        onSelectPeriod = viewModel::selectPeriod,
        onSelectYear = viewModel::selectYear,
        onRetry = viewModel::retry,
        onTrackingAlertClick = {
            when (uiState.trackingHealth) {
                TrackingHealth.PERMISSION_MISSING -> {
                    launchSettingsIntent(context, OemSetupHelper.notificationAccessIntent())
                }
                TrackingHealth.DISCONNECTED -> {
                    showOemModal = true
                }
                TrackingHealth.TRACKING,
                TrackingHealth.PAUSED,
                -> onOpenSettings()
            }
        },
        onOpenNotificationAccess = {
            launchSettingsIntent(context, OemSetupHelper.notificationAccessIntent())
        },
        onOpenBatteryOptimization = {
            launchSettingsIntent(context, OemSetupHelper.batteryOptimizationIntent(context))
        },
        onShowOemModal = { showOemModal = true },
        onRequestPostNotifications = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                postNotificationsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        },
        onRequestAudioStorage = {
            audioStorageLauncher.launch(audioArtPermissionName())
        },
        onOpenTopSongs = { onOpenTopSongs(uiState.selectedYear, uiState.selectedPeriod) },
        onOpenTopArtistsAlbums = {
            onOpenTopArtistsAlbums(uiState.selectedYear, uiState.selectedPeriod)
        },
        onOpenByApp = { onOpenByApp(uiState.selectedYear, uiState.selectedPeriod) },
        onOpenWrapped = { onOpenWrapped(uiState.selectedYear, uiState.isWrappedUnlocked) },
        modifier = modifier,
    )

    if (showOemModal) {
        OemGuidanceDialog(
            guidance = oemGuidance,
            showNotificationAccessAction = uiState.trackingHealth != TrackingHealth.TRACKING,
            onDismiss = { showOemModal = false },
            onOpenBatterySettings = {
                showOemModal = false
                launchSettingsIntent(context, OemSetupHelper.batteryOptimizationIntent(context))
            },
            onOpenNotificationAccess = {
                showOemModal = false
                launchSettingsIntent(context, OemSetupHelper.notificationAccessIntent())
            },
        )
    }
}

@Composable
internal fun HomeScreenContent(
    uiState: HomeUiState,
    bannerTagline: String,
    hasPostNotificationsPermission: Boolean,
    hasAudioStoragePermission: Boolean,
    onSelectPeriod: (TimePeriod) -> Unit,
    onSelectYear: (Int) -> Unit,
    onRetry: () -> Unit,
    onTrackingAlertClick: () -> Unit,
    onOpenNotificationAccess: () -> Unit,
    onOpenBatteryOptimization: () -> Unit,
    onShowOemModal: () -> Unit,
    onRequestPostNotifications: () -> Unit,
    onRequestAudioStorage: () -> Unit,
    onOpenTopSongs: () -> Unit,
    onOpenTopArtistsAlbums: () -> Unit,
    onOpenByApp: () -> Unit,
    onOpenWrapped: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MikuColors.Background),
    ) {
        HomeTopBar(
            selectedYear = uiState.selectedYear,
            currentYear = uiState.currentYear,
            availableYears = uiState.availableYears,
            trackingHealth = uiState.trackingHealth,
            onTrackingAlertClick = onTrackingAlertClick,
            onSelectYear = onSelectYear,
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (uiState.needsSetup) {
                item(key = "setup_card") {
                    GuidedSetupCard(
                        batteryUnrestricted = uiState.batteryUnrestricted,
                        hasPostNotificationsPermission = hasPostNotificationsPermission,
                        hasAudioStoragePermission = hasAudioStoragePermission,
                        onOpenNotificationAccess = onOpenNotificationAccess,
                        onOpenBatteryOptimization = onOpenBatteryOptimization,
                        onShowOemModal = onShowOemModal,
                        onRequestPostNotifications = onRequestPostNotifications,
                        onRequestAudioStorage = onRequestAudioStorage,
                    )
                }
            }

            item(key = "banner_card") {
                MikuBannerCard(
                    greetingName = uiState.greetingName,
                    subtitle = bannerTagline,
                    particlesEnabled = uiState.bannerParticlesEnabled,
                )
            }

            item(key = "hero_summary") {
                HeroSummaryCard(
                    uiState = uiState,
                    onSelectPeriod = onSelectPeriod,
                    onRetry = onRetry,
                )
            }

            item(key = "explore_header") {
                Spacer(modifier = Modifier.height(2.dp))
                MikuSectionHeader(
                    icon = Icons.Rounded.Equalizer,
                    title = "Explore Stats",
                )
            }

            item(key = "explore_menu_group") {
                val topSongsSubtitle = formatTopSongMenuSubtitle(
                    summary = uiState.summary,
                    period = uiState.selectedPeriod,
                    selectedYear = uiState.selectedYear,
                )
                val wrappedSubtitle = when {
                    uiState.isWrappedUnlocked -> "Your ${uiState.selectedYear} recap is ready to play"
                    uiState.daysUntilWrapped > 0 -> {
                        val dayWord = if (uiState.daysUntilWrapped == 1) "day" else "days"
                        "Unlocks Dec 15 • ${uiState.daysUntilWrapped} $dayWord left"
                    }
                    else -> "Unlocks Dec 15"
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    HubMenuRowCard(
                        icon = Icons.Rounded.MusicNote,
                        badgeContainerColor = MikuColors.Primary,
                        badgeContentColor = MikuColors.OnPrimary,
                        title = "Top Songs",
                        subtitle = topSongsSubtitle,
                        groupPosition = CardGroupPosition.TOP,
                        onClick = onOpenTopSongs,
                    )
                    HubMenuRowCard(
                        icon = Icons.Rounded.Album,
                        badgeContainerColor = MikuColors.SecondaryContainer,
                        badgeContentColor = MikuColors.OnPrimaryContainer,
                        title = "Top Artists & Albums",
                        subtitle = uiState.topArtistsPreview,
                        groupPosition = CardGroupPosition.MIDDLE,
                        onClick = onOpenTopArtistsAlbums,
                    )
                    HubMenuRowCard(
                        icon = Icons.Rounded.Apps,
                        badgeContainerColor = MikuColors.PrimaryContainer,
                        badgeContentColor = MikuColors.OnPrimaryContainer,
                        title = "By Music App",
                        subtitle = uiState.appBreakdownPreview,
                        groupPosition = CardGroupPosition.MIDDLE,
                        onClick = onOpenByApp,
                    )
                    HubMenuRowCard(
                        icon = Icons.Rounded.AutoStories,
                        badgeContainerColor = MikuColors.BrandTeal,
                        badgeContentColor = MikuColors.OnPrimary,
                        title = "${uiState.selectedYear} Wrapped",
                        subtitle = wrappedSubtitle,
                        borderColor = MikuColors.BrandTeal,
                        groupPosition = CardGroupPosition.BOTTOM,
                        onClick = onOpenWrapped,
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeTopBar(
    selectedYear: Int,
    currentYear: Int,
    availableYears: List<Int>,
    trackingHealth: TrackingHealth,
    onTrackingAlertClick: () -> Unit,
    onSelectYear: (Int) -> Unit,
) {
    var yearMenuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = buildAnnotatedString {
                withStyle(SpanStyle(color = MikuColors.Primary)) {
                    append("Miku")
                }
                withStyle(SpanStyle(color = MikuColors.OnSurface)) {
                    append("SongsTracker")
                }
            },
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )

        if (trackingHealth == TrackingHealth.PERMISSION_MISSING ||
            trackingHealth == TrackingHealth.DISCONNECTED
        ) {
            TrackingAlertIconButton(
                health = trackingHealth,
                onClick = onTrackingAlertClick,
            )
        }

        Box {
            Surface(
                onClick = { yearMenuExpanded = true },
                shape = RoundedCornerShape(22.dp),
                color = MikuColors.Card,
                border = BorderStroke(1.dp, MikuColors.SecondaryContainer),
                modifier = Modifier.defaultMinSize(minHeight = 44.dp),
            ) {
                Row(
                    modifier = Modifier.padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = selectedYear.toString(),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MikuColors.OnSurface,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Icon(
                        imageVector = Icons.Rounded.ArrowDropDown,
                        contentDescription = "Select year",
                        tint = MikuColors.Primary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            DropdownMenu(
                expanded = yearMenuExpanded,
                onDismissRequest = { yearMenuExpanded = false },
                containerColor = MikuColors.CardElevated,
            ) {
                availableYears.forEach { year ->
                    val isSelected = year == selectedYear
                    DropdownMenuItem(
                        text = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = year.toString(),
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) MikuColors.Primary else MikuColors.OnSurface,
                                )
                                if (year != currentYear) {
                                    Text(
                                        text = "Archive",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MikuColors.OnSurfaceVariant,
                                    )
                                }
                            }
                        },
                        trailingIcon = {
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = MikuColors.Primary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        },
                        onClick = {
                            yearMenuExpanded = false
                            onSelectYear(year)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun TrackingAlertIconButton(
    health: TrackingHealth,
    onClick: () -> Unit,
) {
    val isDisconnected = health == TrackingHealth.DISCONNECTED
    val tint = if (isDisconnected) MikuColors.AccentCoral else MikuColors.Warning
    val icon = if (isDisconnected) Icons.Rounded.SyncProblem else Icons.Rounded.WarningAmber
    val description = if (isDisconnected) {
        "Music tracking disconnected. Open reconnect steps."
    } else {
        "Notification access required. Open setup."
    }

    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = MikuColors.Card,
        border = BorderStroke(1.dp, tint.copy(alpha = 0.55f)),
        modifier = Modifier.size(44.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = description,
                tint = tint,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun GuidedSetupCard(
    batteryUnrestricted: Boolean,
    hasPostNotificationsPermission: Boolean,
    hasAudioStoragePermission: Boolean,
    onOpenNotificationAccess: () -> Unit,
    onOpenBatteryOptimization: () -> Unit,
    onShowOemModal: () -> Unit,
    onRequestPostNotifications: () -> Unit,
    onRequestAudioStorage: () -> Unit,
) {
    MikuCard(
        borderColor = MikuColors.Warning.copy(alpha = 0.7f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ScallopedBadge(
                    containerColor = MikuColors.Warning,
                    contentColor = MikuColors.OnPrimary,
                    size = 42.dp,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.NotificationsActive,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Finish Setup to Track Music",
                        style = MaterialTheme.typography.titleMedium,
                        color = MikuColors.OnSurface,
                    )
                    Text(
                        text = "Allow Notification Access so MikuSongsTracker can count plays offline across your music apps.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MikuColors.OnSurfaceVariant,
                    )
                }
            }

            Button(
                onClick = onOpenNotificationAccess,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MikuColors.Primary,
                    contentColor = MikuColors.OnPrimary,
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Grant Notification Access",
                    fontWeight = FontWeight.SemiBold,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onOpenBatteryOptimization,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(
                        1.dp,
                        if (batteryUnrestricted) MikuColors.AccentMint else MikuColors.SecondaryContainer,
                    ),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = if (batteryUnrestricted) {
                            Icons.Rounded.Check
                        } else {
                            Icons.Rounded.BatteryChargingFull
                        },
                        contentDescription = null,
                        tint = if (batteryUnrestricted) MikuColors.AccentMint else MikuColors.Primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (batteryUnrestricted) "Battery OK" else "Battery Opt.",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = if (batteryUnrestricted) MikuColors.AccentMint else MikuColors.OnSurface,
                    )
                }

                OutlinedButton(
                    onClick = onShowOemModal,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MikuColors.SecondaryContainer),
                ) {
                    Text(
                        text = "OEM Tips",
                        color = MikuColors.Primary,
                        maxLines = 1,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    PermissionStatusChip(
                        label = if (hasPostNotificationsPermission) "Alerts Allowed" else "Allow Alerts",
                        granted = hasPostNotificationsPermission,
                        onClick = onRequestPostNotifications,
                        modifier = Modifier.weight(1f),
                    )
                }
                PermissionStatusChip(
                    label = if (hasAudioStoragePermission) "Local Art OK" else "Local Album Art",
                    granted = hasAudioStoragePermission,
                    onClick = onRequestAudioStorage,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun PermissionStatusChip(
    label: String,
    granted: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = { if (!granted) onClick() },
        enabled = !granted,
        shape = RoundedCornerShape(12.dp),
        color = if (granted) MikuColors.PrimaryContainer.copy(alpha = 0.55f) else MikuColors.ChipSurface,
        border = BorderStroke(
            1.dp,
            if (granted) MikuColors.AccentMint.copy(alpha = 0.5f) else MikuColors.SecondaryContainer,
        ),
        modifier = modifier.defaultMinSize(minHeight = 44.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (granted) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = MikuColors.AccentMint,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (granted) MikuColors.AccentMint else MikuColors.OnSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun HeroSummaryCard(
    uiState: HomeUiState,
    onSelectPeriod: (TimePeriod) -> Unit,
    onRetry: () -> Unit,
) {
    val lockedToYear = uiState.selectedYear != uiState.currentYear
    val summary = uiState.summary

    MikuCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            PeriodSegmentedPill(
                selected = uiState.selectedPeriod,
                lockedToYear = lockedToYear,
                onSelect = onSelectPeriod,
                modifier = Modifier.fillMaxWidth(),
            )

            if (lockedToYear) {
                Text(
                    text = "Archive mode • Showing full ${uiState.selectedYear} stats",
                    style = MaterialTheme.typography.labelMedium,
                    color = MikuColors.OnSurfaceVariant,
                )
            }

            when {
                uiState.errorMessage != null -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = uiState.errorMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MikuColors.Error,
                        )
                        Button(
                            onClick = onRetry,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MikuColors.Primary,
                                contentColor = MikuColors.OnPrimary,
                            ),
                        ) {
                            Text("Retry")
                        }
                    }
                }

                !uiState.isLoaded -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(
                            color = MikuColors.Primary,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = "Loading listening stats...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MikuColors.OnSurfaceVariant,
                        )
                    }
                }

                else -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = formatListeningHours(summary.totalDurationMs),
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                color = MikuColors.OnSurface,
                            )
                            Text(
                                text = "Listened ${periodLabel(uiState.selectedPeriod, uiState.selectedYear)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MikuColors.OnSurfaceVariant,
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MikuColors.PrimaryContainer,
                        ) {
                            val songWord = if (summary.totalSongs == 1) "song" else "songs"
                            Text(
                                text = "${summary.totalSongs} $songWord",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MikuColors.OnPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MikuColors.ChipSurface,
                        border = BorderStroke(1.dp, MikuColors.Outline.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "#1 right now",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MikuColors.Primary,
                            )
                            if (summary.topSongTitle != null) {
                                val artistText = summary.topSongArtist ?: "Unknown Artist"
                                val playWord = if (summary.topSongPlays == 1) "play" else "plays"
                                Text(
                                    text = "${summary.topSongTitle} • $artistText",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MikuColors.OnSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${summary.topSongPlays} $playWord",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MikuColors.OnSurfaceVariant,
                                )
                            } else {
                                Text(
                                    text = "Play a song in your music app to start counting",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MikuColors.OnSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            val nowPlaying = uiState.nowPlaying
            if (nowPlaying != null) {
                HorizontalDivider(color = MikuColors.SecondaryContainer.copy(alpha = 0.5f))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = MikuColors.AccentMint,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Now playing: ${nowPlaying.title} • ${nowPlaying.artist} (${nowPlaying.appName})",
                        style = MaterialTheme.typography.labelMedium,
                        color = MikuColors.AccentMint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun HubMenuRowCard(
    icon: ImageVector,
    badgeContainerColor: Color,
    badgeContentColor: Color,
    title: String,
    subtitle: String,
    groupPosition: CardGroupPosition = CardGroupPosition.SINGLE,
    onClick: () -> Unit,
    borderColor: Color? = null,
) {
    MikuCard(
        borderColor = borderColor,
        groupPosition = groupPosition,
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ScallopedBadge(
                containerColor = badgeContainerColor,
                contentColor = badgeContentColor,
                size = 42.dp,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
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

            MikuChevronBadge(
                tint = if (borderColor != null) MikuColors.BrandTeal else MikuColors.OnSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun OemGuidanceDialog(
    guidance: OemGuidance,
    showNotificationAccessAction: Boolean,
    onDismiss: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onOpenNotificationAccess: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MikuColors.CardElevated,
        titleContentColor = MikuColors.OnSurface,
        textContentColor = MikuColors.OnSurfaceVariant,
        title = {
            Text(
                text = "Keep Tracking Alive (${guidance.manufacturerTitle})",
                style = MaterialTheme.typography.titleMedium,
                color = MikuColors.OnSurface,
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                guidance.steps.forEachIndexed { index, step ->
                    Text(
                        text = "${index + 1}. $step",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MikuColors.OnSurfaceVariant,
                    )
                }
                if (showNotificationAccessAction) {
                    TextButton(
                        onClick = onOpenNotificationAccess,
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text(
                            text = "Notification Access settings",
                            style = MaterialTheme.typography.labelLarge,
                            color = MikuColors.Primary,
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onOpenBatterySettings,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MikuColors.Primary,
                    contentColor = MikuColors.OnPrimary,
                ),
            ) {
                Text("Battery Settings")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = MikuColors.OnSurfaceVariant)
            }
        },
    )
}

private fun periodLabel(period: TimePeriod, selectedYear: Int): String = when (period) {
    TimePeriod.TODAY -> "today"
    TimePeriod.MONTH -> "this month"
    TimePeriod.YEAR -> "in $selectedYear"
}

internal fun hasPostNotificationsPermission(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
    return ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.POST_NOTIFICATIONS,
    ) == PackageManager.PERMISSION_GRANTED
}

internal fun audioArtPermissionName(): String =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

internal fun hasAudioArtPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(
        context,
        audioArtPermissionName(),
    ) == PackageManager.PERMISSION_GRANTED

internal fun launchSettingsIntent(context: Context, intent: Intent): Boolean {
    if (context !is Activity) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    return runCatching {
        context.startActivity(intent)
    }.isSuccess
}
