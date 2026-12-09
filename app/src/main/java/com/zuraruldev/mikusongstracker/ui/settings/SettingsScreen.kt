package com.zuraruldev.mikusongstracker.ui.settings

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FilterAlt
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zuraruldev.mikusongstracker.BuildConfig
import com.zuraruldev.mikusongstracker.data.db.IgnoredEntryEntity
import com.zuraruldev.mikusongstracker.tracking.OemSetupHelper
import com.zuraruldev.mikusongstracker.tracking.TrackingHealth
import com.zuraruldev.mikusongstracker.ui.components.CardGroupPosition
import com.zuraruldev.mikusongstracker.ui.components.MikuCard
import com.zuraruldev.mikusongstracker.ui.components.MikuChevronBadge
import com.zuraruldev.mikusongstracker.ui.components.MikuSectionHeader
import com.zuraruldev.mikusongstracker.ui.components.ScallopedBadge
import com.zuraruldev.mikusongstracker.ui.home.OemGuidanceDialog
import com.zuraruldev.mikusongstracker.ui.home.audioArtPermissionName
import com.zuraruldev.mikusongstracker.ui.home.formatListeningHours
import com.zuraruldev.mikusongstracker.ui.home.launchSettingsIntent
import com.zuraruldev.mikusongstracker.ui.theme.MikuColors
import java.time.LocalDate

private val MAX_DURATION_OPTIONS: List<Pair<Int?, String>> = listOf(
    null to "Off",
    15 to "15 min",
    20 to "20 min",
    30 to "30 min",
)

private val BACKUP_OPEN_MIME_TYPES = arrayOf(
    "application/zip",
    "application/octet-stream",
)

/**
 * MikuRay-styled Settings screen covering tracking reliability, Tracked Apps picker,
 * duration/ignore filters, SAF `.zip` backups, Wrapped preview, support link, and credits.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(viewModel, context) {
        viewModel.events.collect { event ->
            when (event) {
                is SettingsUiEvent.ShowMessage -> {
                    snackbarHostState.showSnackbar(event.message)
                }
            }
        }
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissionStatus(context)
                viewModel.refreshInstalledApps()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val postNotificationsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        viewModel.refreshPermissionStatus(context)
    }

    val audioStorageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        viewModel.refreshPermissionStatus(context)
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        if (uri != null) {
            viewModel.exportBackup(context, uri)
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.importBackup(context, uri)
        }
    }

    var showOemDialog by remember { mutableStateOf(false) }
    var showTrackedAppsSheet by remember { mutableStateOf(false) }
    var showIgnoredEntriesSheet by remember { mutableStateOf(false) }
    var showGreetingDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var pendingClearApp by remember { mutableStateOf<TrackedAppItem?>(null) }
    val oemGuidance = remember { OemSetupHelper.guidanceForManufacturer(Build.MANUFACTURER) }

    val requestPostNotifications = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            postNotificationsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val requestNotificationsIfNeeded = {
        if (!uiState.permissions.hasPostNotificationsPermission) {
            requestPostNotifications()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MikuColors.Background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        SettingsScreenContent(
            uiState = uiState,
            modifier = Modifier.padding(innerPadding),
            onSetTrackingPaused = viewModel::setTrackingPaused,
            onOpenNotificationAccess = {
                launchSettingsIntent(context, OemSetupHelper.notificationAccessIntent())
            },
            onOpenBatteryOptimization = {
                launchSettingsIntent(context, OemSetupHelper.batteryOptimizationIntent(context))
            },
            onShowOemGuidance = { showOemDialog = true },
            onToggleDisconnectWarning = { enabled ->
                viewModel.setDisconnectWarningEnabled(enabled)
                if (enabled) {
                    requestNotificationsIfNeeded()
                }
            },
            onTogglePersistentNotification = { enabled ->
                viewModel.setPersistentNotificationEnabled(enabled)
                if (enabled) {
                    requestNotificationsIfNeeded()
                }
            },
            onRequestPostNotifications = requestPostNotifications,
            onRequestAudioStorage = {
                audioStorageLauncher.launch(audioArtPermissionName())
            },
            onOpenAppSettings = {
                val appDetailsIntent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", context.packageName, null),
                )
                launchSettingsIntent(context, appDetailsIntent)
            },
            onOpenTrackedApps = {
                viewModel.refreshInstalledApps()
                showTrackedAppsSheet = true
            },
            onSelectMaxDuration = viewModel::setMaxDurationMinutes,
            onOpenIgnoredEntries = { showIgnoredEntriesSheet = true },
            onExportBackup = {
                val suggestedName = "mikusongstracker-backup-${LocalDate.now()}.zip"
                runCatching { exportBackupLauncher.launch(suggestedName) }.onFailure {
                    viewModel.showMessage("No file picker available to save backup")
                }
            },
            onImportBackup = {
                runCatching { importBackupLauncher.launch(BACKUP_OPEN_MIME_TYPES) }.onFailure {
                    viewModel.showMessage("No file picker available to open backup")
                }
            },
            onTogglePreviewWrapped = viewModel::setPreviewWrappedEarly,
            onToggleBannerParticles = viewModel::setBannerParticlesEnabled,
            onEditGreetingName = { showGreetingDialog = true },
            onOpenSupportUrl = {
                val url = uiState.prefs.supportUrl
                val parsed = runCatching { Uri.parse(url) }.getOrNull()
                val isHttp = parsed?.scheme?.lowercase() in setOf("http", "https")
                val opened = if (isHttp && parsed != null) {
                    launchSettingsIntent(context, Intent(Intent.ACTION_VIEW, parsed))
                } else {
                    false
                }
                if (!opened) {
                    viewModel.showMessage("Unable to open support link in a browser")
                }
            },
            onOpenAbout = { showAboutDialog = true },
        )
    }

    if (showOemDialog) {
        OemGuidanceDialog(
            guidance = oemGuidance,
            showNotificationAccessAction = !uiState.permissions.hasNotificationAccess ||
                uiState.trackingHealth != TrackingHealth.TRACKING,
            onDismiss = { showOemDialog = false },
            onOpenBatterySettings = {
                showOemDialog = false
                launchSettingsIntent(context, OemSetupHelper.batteryOptimizationIntent(context))
            },
            onOpenNotificationAccess = {
                showOemDialog = false
                launchSettingsIntent(context, OemSetupHelper.notificationAccessIntent())
            },
        )
    }

    if (showTrackedAppsSheet) {
        TrackedAppsBottomSheet(
            apps = uiState.trackedApps,
            isLoading = uiState.isLoadingInstalledApps,
            errorMessage = uiState.installedAppsError,
            onRetry = viewModel::refreshInstalledApps,
            onDismiss = { showTrackedAppsSheet = false },
            onToggleApp = viewModel::setAppEnabled,
            onRequestClearHistory = { app -> pendingClearApp = app },
        )
    }

    pendingClearApp?.let { targetApp ->
        ClearAppHistoryDialog(
            app = targetApp,
            onDismiss = { pendingClearApp = null },
            onConfirm = {
                pendingClearApp = null
                viewModel.clearAppHistory(targetApp.packageName)
            },
        )
    }

    if (showIgnoredEntriesSheet) {
        IgnoredEntriesBottomSheet(
            entries = uiState.ignoredEntries,
            onDismiss = { showIgnoredEntriesSheet = false },
            onRestoreEntry = viewModel::removeIgnoredEntry,
        )
    }

    if (showGreetingDialog) {
        EditGreetingDialog(
            currentName = uiState.prefs.greetingName,
            onDismiss = { showGreetingDialog = false },
            onSave = { updatedName ->
                showGreetingDialog = false
                viewModel.setGreetingName(updatedName)
            },
        )
    }

    if (showAboutDialog) {
        AboutAndCreditsDialog(
            onDismiss = { showAboutDialog = false },
        )
    }
}

@Composable
internal fun SettingsScreenContent(
    uiState: SettingsUiState,
    onSetTrackingPaused: (Boolean) -> Unit,
    onOpenNotificationAccess: () -> Unit,
    onOpenBatteryOptimization: () -> Unit,
    onShowOemGuidance: () -> Unit,
    onToggleDisconnectWarning: (Boolean) -> Unit,
    onTogglePersistentNotification: (Boolean) -> Unit,
    onRequestPostNotifications: () -> Unit,
    onRequestAudioStorage: () -> Unit,
    onOpenAppSettings: () -> Unit = {},
    onOpenTrackedApps: () -> Unit,
    onSelectMaxDuration: (Int?) -> Unit,
    onOpenIgnoredEntries: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onTogglePreviewWrapped: (Boolean) -> Unit,
    onToggleBannerParticles: (Boolean) -> Unit = {},
    onEditGreetingName: () -> Unit,
    onOpenSupportUrl: () -> Unit,
    onOpenAbout: () -> Unit,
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
                text = "Settings",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MikuColors.OnSurface,
            )
            Text(
                text = "Tracking reliability, app filters, backups & extras",
                style = MaterialTheme.typography.bodyMedium,
                color = MikuColors.OnSurfaceVariant,
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "header_tracking") {
                MikuSectionHeader(
                    icon = Icons.Rounded.Tune,
                    title = "Tracking & Reliability",
                )
            }

            item(key = "card_tracking") {
                TrackingReliabilityCard(
                    uiState = uiState,
                    onSetTrackingPaused = onSetTrackingPaused,
                    onOpenNotificationAccess = onOpenNotificationAccess,
                    onOpenBatteryOptimization = onOpenBatteryOptimization,
                    onShowOemGuidance = onShowOemGuidance,
                    onToggleDisconnectWarning = onToggleDisconnectWarning,
                    onTogglePersistentNotification = onTogglePersistentNotification,
                    onRequestPostNotifications = onRequestPostNotifications,
                    onRequestAudioStorage = onRequestAudioStorage,
                    onOpenAppSettings = onOpenAppSettings,
                )
            }

            item(key = "header_tracked_apps") {
                Spacer(modifier = Modifier.height(2.dp))
                MikuSectionHeader(
                    icon = Icons.Rounded.Apps,
                    title = "Tracked Apps",
                )
            }

            item(key = "card_tracked_apps") {
                TrackedAppsSummaryCard(
                    apps = uiState.trackedApps,
                    onOpenTrackedApps = onOpenTrackedApps,
                )
            }

            item(key = "header_filters") {
                Spacer(modifier = Modifier.height(2.dp))
                MikuSectionHeader(
                    icon = Icons.Rounded.FilterAlt,
                    title = "Filters & Ignore List",
                )
            }

            item(key = "card_filters") {
                FiltersAndIgnoreCard(
                    selectedMaxDurationMinutes = uiState.prefs.maxDurationMinutes,
                    ignoredCount = uiState.ignoredEntries.size,
                    onSelectMaxDuration = onSelectMaxDuration,
                    onOpenIgnoredEntries = onOpenIgnoredEntries,
                )
            }

            item(key = "header_backup") {
                Spacer(modifier = Modifier.height(2.dp))
                MikuSectionHeader(
                    icon = Icons.Rounded.Backup,
                    title = "Backup & Restore",
                )
            }

            item(key = "card_backup") {
                BackupAndRestoreCard(
                    backupState = uiState.backupState,
                    onExportBackup = onExportBackup,
                    onImportBackup = onImportBackup,
                )
            }

            item(key = "header_extras") {
                Spacer(modifier = Modifier.height(2.dp))
                MikuSectionHeader(
                    icon = Icons.Rounded.Favorite,
                    title = "Extras & Support",
                )
            }

            item(key = "card_extras") {
                ExtrasAndSupportCard(
                    uiState = uiState,
                    onTogglePreviewWrapped = onTogglePreviewWrapped,
                    onToggleBannerParticles = onToggleBannerParticles,
                    onEditGreetingName = onEditGreetingName,
                    onOpenSupportUrl = onOpenSupportUrl,
                    onOpenAbout = onOpenAbout,
                )
            }
        }
    }
}

@Composable
private fun TrackingReliabilityCard(
    uiState: SettingsUiState,
    onSetTrackingPaused: (Boolean) -> Unit,
    onOpenNotificationAccess: () -> Unit,
    onOpenBatteryOptimization: () -> Unit,
    onShowOemGuidance: () -> Unit,
    onToggleDisconnectWarning: (Boolean) -> Unit,
    onTogglePersistentNotification: (Boolean) -> Unit,
    onRequestPostNotifications: () -> Unit,
    onRequestAudioStorage: () -> Unit,
    onOpenAppSettings: () -> Unit,
) {
    val permissions = uiState.permissions
    val prefs = uiState.prefs

    val (healthLabel, healthColor) = when (uiState.trackingHealth) {
        TrackingHealth.TRACKING -> "Active" to MikuColors.AccentMint
        TrackingHealth.PAUSED -> "Paused" to MikuColors.Outline
        TrackingHealth.PERMISSION_MISSING -> "Setup Needed" to MikuColors.Warning
        TrackingHealth.DISCONNECTED -> "Disconnected" to MikuColors.AccentCoral
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        MikuCard(
            groupPosition = CardGroupPosition.TOP,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                SettingsToggleRow(
                    title = "Pause Tracking",
                    subtitle = if (prefs.trackingPaused) {
                        "Paused: new plays won't be recorded"
                    } else {
                        "Status: $healthLabel • counting plays automatically"
                    },
                    checked = prefs.trackingPaused,
                    onCheckedChange = onSetTrackingPaused,
                    badgeLabel = healthLabel,
                    badgeColor = healthColor,
                )
            }
        }

        MikuCard(
            groupPosition = CardGroupPosition.MIDDLE,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                SettingsActionRow(
                    icon = Icons.Rounded.NotificationsActive,
                    title = "Notification Access",
                    subtitle = if (permissions.hasNotificationAccess) {
                        "Granted • reading active music sessions locally"
                    } else {
                        "Required: allow listener access to count plays"
                    },
                    statusText = if (permissions.hasNotificationAccess) "Granted" else "Grant",
                    statusColor = if (permissions.hasNotificationAccess) MikuColors.AccentMint else MikuColors.Warning,
                    onClick = onOpenNotificationAccess,
                )
            }
        }

        MikuCard(
            groupPosition = CardGroupPosition.MIDDLE,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SettingsActionRow(
                    icon = Icons.Rounded.BatteryChargingFull,
                    title = "Battery Optimization",
                    subtitle = if (permissions.batteryUnrestricted) {
                        "Unrestricted • background listener protected"
                    } else {
                        "Optimized: Android may stop tracking in background"
                    },
                    statusText = if (permissions.batteryUnrestricted) "Unrestricted" else "Configure",
                    statusColor = if (permissions.batteryUnrestricted) MikuColors.AccentMint else MikuColors.Warning,
                    onClick = onOpenBatteryOptimization,
                )

                OutlinedButton(
                    onClick = onShowOemGuidance,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MikuColors.SecondaryContainer),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 44.dp),
                ) {
                    Text(
                        text = "OEM Background Setup Guide",
                        color = MikuColors.Primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        MikuCard(
            groupPosition = CardGroupPosition.MIDDLE,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                SettingsToggleRow(
                    title = "Disconnect Warning",
                    subtitle = "Notify if Android kills background tracking while permission is granted",
                    checked = prefs.disconnectWarningEnabled,
                    onCheckedChange = onToggleDisconnectWarning,
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    prefs.disconnectWarningEnabled &&
                    !permissions.hasPostNotificationsPermission
                ) {
                    MissingPostNotificationNotice(onGrantClick = onRequestPostNotifications)
                }
            }
        }

        MikuCard(
            groupPosition = CardGroupPosition.MIDDLE,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                SettingsToggleRow(
                    title = "Quiet Persistent Status Notification",
                    subtitle = "Opt-in silent keep-alive notification for aggressive OEM battery savers",
                    checked = prefs.persistentNotificationEnabled,
                    onCheckedChange = onTogglePersistentNotification,
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    prefs.persistentNotificationEnabled &&
                    !permissions.hasPostNotificationsPermission
                ) {
                    MissingPostNotificationNotice(onGrantClick = onRequestPostNotifications)
                }
            }
        }

        MikuCard(
            groupPosition = CardGroupPosition.BOTTOM,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                SettingsActionRow(
                    icon = Icons.Rounded.Album,
                    title = "Local Album Art Permission",
                    subtitle = if (permissions.hasAudioStoragePermission) {
                        "Granted • tap to manage in app settings"
                    } else {
                        "Optional: read embedded covers from offline MP3/FLAC files"
                    },
                    statusText = if (permissions.hasAudioStoragePermission) "Granted" else "Allow",
                    statusColor = if (permissions.hasAudioStoragePermission) {
                        MikuColors.AccentMint
                    } else {
                        MikuColors.Primary
                    },
                    onClick = {
                        if (permissions.hasAudioStoragePermission) {
                            onOpenAppSettings()
                        } else {
                            onRequestAudioStorage()
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun MissingPostNotificationNotice(onGrantClick: () -> Unit) {
    Spacer(modifier = Modifier.height(6.dp))
    Surface(
        onClick = onGrantClick,
        shape = RoundedCornerShape(12.dp),
        color = MikuColors.Warning.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, MikuColors.Warning.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 44.dp),
    ) {
        Box(
            contentAlignment = Alignment.CenterStart,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Text(
                text = "Allow Notifications permission so Android can show this alert (tap to grant)",
                style = MaterialTheme.typography.labelMedium,
                color = MikuColors.Warning,
            )
        }
    }
}

@Composable
private fun TrackedAppsSummaryCard(
    apps: List<TrackedAppItem>,
    onOpenTrackedApps: () -> Unit,
) {
    val enabledMusicApps = apps.filter { it.enabled }
    val previewNames = enabledMusicApps.take(3).joinToString(" • ") { it.displayName }
    val summaryText = if (enabledMusicApps.isNotEmpty()) {
        "${enabledMusicApps.size} enabled: $previewNames"
    } else {
        "Choose which music players count toward your stats"
    }

    MikuCard(
        onClick = onOpenTrackedApps,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ScallopedBadge(
                containerColor = MikuColors.PrimaryContainer,
                contentColor = MikuColors.OnPrimaryContainer,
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
                    text = "Manage Tracked Music Apps",
                    style = MaterialTheme.typography.titleMedium,
                    color = MikuColors.OnSurface,
                )
                Text(
                    text = summaryText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MikuColors.OnSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            MikuChevronBadge()
        }
    }
}

@Composable
private fun FiltersAndIgnoreCard(
    selectedMaxDurationMinutes: Int?,
    ignoredCount: Int,
    onSelectMaxDuration: (Int?) -> Unit,
    onOpenIgnoredEntries: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        MikuCard(
            groupPosition = CardGroupPosition.TOP,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Max Track Duration",
                    style = MaterialTheme.typography.titleSmall,
                    color = MikuColors.OnSurface,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Skip podcasts, livestreams, and long mixes longer than this limit",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MikuColors.OnSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MAX_DURATION_OPTIONS.forEach { (minutes, label) ->
                        val selected = selectedMaxDurationMinutes == minutes
                        Surface(
                            onClick = { onSelectMaxDuration(minutes) },
                            shape = RoundedCornerShape(999.dp),
                            color = if (selected) MikuColors.Primary else MikuColors.ChipSurface,
                            border = BorderStroke(
                                1.dp,
                                if (selected) MikuColors.Primary else MikuColors.SecondaryContainer,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 44.dp),
                        ) {
                            Box(
                                modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) MikuColors.OnPrimary else MikuColors.OnSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }

        MikuCard(
            groupPosition = CardGroupPosition.BOTTOM,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                val ignoreSubtitle = when (ignoredCount) {
                    0 -> "No hidden songs or artists"
                    1 -> "1 hidden song or artist • tap to restore"
                    else -> "$ignoredCount hidden songs & artists • tap to restore"
                }
                SettingsActionRow(
                    icon = Icons.Rounded.VisibilityOff,
                    title = "Ignored Entries",
                    subtitle = ignoreSubtitle,
                    statusText = "$ignoredCount",
                    statusColor = if (ignoredCount > 0) MikuColors.Primary else MikuColors.OnSurfaceVariant,
                    onClick = onOpenIgnoredEntries,
                )
            }
        }
    }
}

@Composable
private fun BackupAndRestoreCard(
    backupState: BackupProgressState,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
) {
    MikuCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Export a portable .zip archive containing your listening history, settings, tracked apps, ignore list, and cached cover art.",
                style = MaterialTheme.typography.bodyMedium,
                color = MikuColors.OnSurfaceVariant,
            )

            if (backupState.isRunning) {
                val actionLabel = if (backupState.isImport) "Restoring backup..." else "Exporting backup..."
                val pct = (backupState.progress * 100).toInt().coerceIn(0, 100)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = actionLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = MikuColors.Primary,
                        )
                        Text(
                            text = "$pct%",
                            style = MaterialTheme.typography.labelLarge,
                            color = MikuColors.OnSurfaceVariant,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { backupState.progress.coerceIn(0f, 1f) },
                        color = MikuColors.Primary,
                        trackColor = MikuColors.ChipSurface,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onExportBackup,
                    enabled = !backupState.isRunning,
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
                        imageVector = Icons.Rounded.Upload,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Export Backup",
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                OutlinedButton(
                    onClick = onImportBackup,
                    enabled = !backupState.isRunning,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MikuColors.BrandTeal),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 44.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = null,
                        tint = MikuColors.Primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Import Backup",
                        color = MikuColors.Primary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun ExtrasAndSupportCard(
    uiState: SettingsUiState,
    onTogglePreviewWrapped: (Boolean) -> Unit,
    onToggleBannerParticles: (Boolean) -> Unit,
    onEditGreetingName: () -> Unit,
    onOpenSupportUrl: () -> Unit,
    onOpenAbout: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        MikuCard(
            groupPosition = CardGroupPosition.TOP,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                SettingsToggleRow(
                    title = "Preview Current Year Wrapped",
                    subtitle = "Unlock ${uiState.currentYear} Wrapped slides and poster before December 15",
                    checked = uiState.prefs.previewWrappedEarly,
                    onCheckedChange = onTogglePreviewWrapped,
                )
            }
        }

        MikuCard(
            groupPosition = CardGroupPosition.MIDDLE,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                SettingsToggleRow(
                    title = "Banner Particle Animation",
                    subtitle = "Animate drifting teal constellation particles on the Home banner",
                    checked = uiState.prefs.bannerParticlesEnabled,
                    onCheckedChange = onToggleBannerParticles,
                )
            }
        }

        MikuCard(
            groupPosition = CardGroupPosition.MIDDLE,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                SettingsActionRow(
                    icon = Icons.Rounded.Person,
                    title = "Banner Greeting Name",
                    subtitle = "Shown on Home banner: \"Hi, ${uiState.prefs.greetingName}\"",
                    statusText = "Edit",
                    statusColor = MikuColors.Primary,
                    onClick = onEditGreetingName,
                )
            }
        }

        MikuCard(
            groupPosition = CardGroupPosition.MIDDLE,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                SettingsActionRow(
                    icon = Icons.Rounded.Favorite,
                    title = "Support the Developer",
                    subtitle = "Support MikuSongsTracker on Trakteer (QRIS, GoPay, OVO, DANA)",
                    trailingIcon = Icons.AutoMirrored.Rounded.OpenInNew,
                    statusColor = MikuColors.AccentCoral,
                    onClick = onOpenSupportUrl,
                )
            }
        }

        MikuCard(
            groupPosition = CardGroupPosition.BOTTOM,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                SettingsActionRow(
                    icon = Icons.Rounded.Info,
                    title = "About & Credits",
                    subtitle = "v${BuildConfig.VERSION_NAME} • GPL-3.0 • MikuRay design attribution",
                    showChevronBadge = true,
                    statusColor = MikuColors.Primary,
                    onClick = onOpenAbout,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrackedAppsBottomSheet(
    apps: List<TrackedAppItem>,
    isLoading: Boolean,
    errorMessage: String?,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    onToggleApp: (String, Boolean) -> Unit,
    onRequestClearHistory: (TrackedAppItem) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }

    val filtered = remember(apps, query) {
        val q = query.trim()
        if (q.isEmpty()) {
            apps
        } else {
            apps.filter { item ->
                item.displayName.contains(q, ignoreCase = true) ||
                    item.packageName.contains(q, ignoreCase = true)
            }
        }
    }
    val pinnedApps = remember(filtered) { filtered.filter { it.isPinned } }
    val otherApps = remember(filtered) { filtered.filterNot { it.isPinned } }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MikuColors.CardElevated,
        contentColor = MikuColors.OnSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 320.dp, max = 640.dp)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Tracked Music Apps",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MikuColors.OnSurface,
            )
            Text(
                text = "Turning an app off stops future tracking only. Recorded history stays intact unless cleared.",
                style = MaterialTheme.typography.bodyMedium,
                color = MikuColors.OnSurfaceVariant,
            )

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Search apps") },
                placeholder = { Text("App name or package") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = MikuColors.Primary,
                    )
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear search",
                                tint = MikuColors.OnSurfaceVariant,
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MikuColors.Primary,
                    unfocusedBorderColor = MikuColors.SecondaryContainer,
                    focusedTextColor = MikuColors.OnSurface,
                    unfocusedTextColor = MikuColors.OnSurface,
                    focusedContainerColor = MikuColors.Card,
                    unfocusedContainerColor = MikuColors.Card,
                ),
                modifier = Modifier.fillMaxWidth(),
            )

            if (errorMessage != null) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MikuColors.Warning.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, MikuColors.Warning.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = errorMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MikuColors.Warning,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onRetry) {
                            Text(
                                text = "Retry",
                                color = MikuColors.Primary,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }

            if (isLoading && apps.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = MikuColors.Primary)
                }
            } else if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (query.isBlank()) {
                            "No launcher or tracked apps found."
                        } else {
                            "No apps matching \"$query\""
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MikuColors.OnSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (pinnedApps.isNotEmpty()) {
                        item(key = "header_pinned_apps") {
                            Text(
                                text = "Music & Seen Apps",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MikuColors.Primary,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        items(
                            items = pinnedApps,
                            key = { "pinned:${it.packageName}" },
                        ) { app ->
                            TrackedAppRow(
                                app = app,
                                onToggle = { enabled -> onToggleApp(app.packageName, enabled) },
                                onRequestClearHistory = { onRequestClearHistory(app) },
                            )
                        }
                    }

                    if (otherApps.isNotEmpty()) {
                        item(key = "header_other_apps") {
                            Text(
                                text = "All Installed Apps",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MikuColors.OnSurfaceVariant,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                        items(
                            items = otherApps,
                            key = { "other:${it.packageName}" },
                        ) { app ->
                            TrackedAppRow(
                                app = app,
                                onToggle = { enabled -> onToggleApp(app.packageName, enabled) },
                                onRequestClearHistory = { onRequestClearHistory(app) },
                            )
                        }
                    }
                }
            }
        }
    }
}

internal fun shouldShowClearHistoryOverflow(app: TrackedAppItem): Boolean = app.playCount > 0

internal fun formatClearAppHistoryMessage(app: TrackedAppItem): String {
    val countPhrase = if (app.playCount > 0) {
        val word = if (app.playCount == 1) "play" else "plays"
        "all ${app.playCount} recorded $word"
    } else {
        "any recorded plays"
    }
    return "Permanently delete $countPhrase from ${app.displayName}? Your tracking toggle and other apps' plays will stay untouched."
}

@Composable
private fun TrackedAppRow(
    app: TrackedAppItem,
    onToggle: (Boolean) -> Unit,
    onRequestClearHistory: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val showOverflow = shouldShowClearHistoryOverflow(app)

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MikuColors.Card,
        border = BorderStroke(
            1.dp,
            if (app.enabled) MikuColors.Primary.copy(alpha = 0.35f) else MikuColors.SecondaryContainer.copy(alpha = 0.5f),
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ScallopedBadge(
                containerColor = if (app.isKnownMusicApp || app.enabled) {
                    MikuColors.PrimaryContainer
                } else {
                    MikuColors.ChipSurface
                },
                contentColor = if (app.isKnownMusicApp || app.enabled) {
                    MikuColors.OnPrimaryContainer
                } else {
                    MikuColors.OnSurfaceVariant
                },
                size = 38.dp,
            ) {
                Icon(
                    imageVector = if (app.isKnownMusicApp) Icons.Rounded.MusicNote else Icons.Rounded.Apps,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = app.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MikuColors.OnSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val metaParts = buildList {
                    if (app.playCount > 0) {
                        val word = if (app.playCount == 1) "play" else "plays"
                        add("${app.playCount} $word (${formatListeningHours(app.totalDurationMs)})")
                    } else if (app.isKnownMusicApp) {
                        add("Known music app")
                    } else if (app.hasBeenSeen) {
                        add("Seen in media sessions")
                    }
                    if (!app.isInstalled) {
                        add("Not installed")
                    }
                }
                Text(
                    text = if (metaParts.isNotEmpty()) {
                        "${metaParts.joinToString(" • ")} • ${app.packageName}"
                    } else {
                        app.packageName
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MikuColors.OnSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (showOverflow) {
                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "More options for ${app.displayName}",
                            tint = MikuColors.OnSurfaceVariant,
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
                                    text = "Clear history",
                                    color = MikuColors.AccentCoral,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = null,
                                    tint = MikuColors.AccentCoral,
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onRequestClearHistory()
                            },
                        )
                    }
                }
            }

            Switch(
                checked = app.enabled,
                onCheckedChange = onToggle,
                colors = mikuSwitchColors(),
            )
        }
    }
}

@Composable
private fun ClearAppHistoryDialog(
    app: TrackedAppItem,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MikuColors.CardElevated,
        titleContentColor = MikuColors.OnSurface,
        textContentColor = MikuColors.OnSurfaceVariant,
        title = {
            Text(
                text = "Clear ${app.displayName} history?",
                style = MaterialTheme.typography.titleMedium,
            )
        },
        text = {
            Text(
                text = formatClearAppHistoryMessage(app),
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MikuColors.AccentCoral,
                    contentColor = MikuColors.OnPrimary,
                ),
            ) {
                Text("Clear history", fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = MikuColors.OnSurfaceVariant)
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IgnoredEntriesBottomSheet(
    entries: List<IgnoredEntryEntity>,
    onDismiss: () -> Unit,
    onRestoreEntry: (Long) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MikuColors.CardElevated,
        contentColor = MikuColors.OnSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 240.dp, max = 560.dp)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Ignored Songs & Artists",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MikuColors.OnSurface,
            )
            Text(
                text = "Restoring an entry resumes tracking future plays for that song or artist.",
                style = MaterialTheme.typography.bodyMedium,
                color = MikuColors.OnSurfaceVariant,
            )

            if (entries.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MikuColors.Card,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 24.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "No ignored entries",
                            style = MaterialTheme.typography.titleSmall,
                            color = MikuColors.OnSurface,
                        )
                        Text(
                            text = "Tracks or artists hidden from Top Songs / Top Artists will appear here.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MikuColors.OnSurfaceVariant,
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(
                        items = entries,
                        key = { "ignored:${it.id}" },
                    ) { entry ->
                        val typeLabel = if (entry.type == IgnoredEntryEntity.TYPE_ARTIST) {
                            "Artist"
                        } else {
                            "Song"
                        }
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MikuColors.Card,
                            border = BorderStroke(1.dp, MikuColors.SecondaryContainer.copy(alpha = 0.6f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = MikuColors.PrimaryContainer,
                                ) {
                                    Text(
                                        text = typeLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MikuColors.OnPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    )
                                }
                                Text(
                                    text = entry.displayLabel,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MikuColors.OnSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                OutlinedButton(
                                    onClick = { onRestoreEntry(entry.id) },
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, MikuColors.Primary),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                    modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                                ) {
                                    Text(
                                        text = "Restore",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MikuColors.Primary,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EditGreetingDialog(
    currentName: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var text by remember(currentName) { mutableStateOf(currentName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MikuColors.CardElevated,
        titleContentColor = MikuColors.OnSurface,
        textContentColor = MikuColors.OnSurfaceVariant,
        title = {
            Text(
                text = "Home Banner Greeting",
                style = MaterialTheme.typography.titleMedium,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Customize the name shown in \"Hi, ...\" on the Home banner.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Greeting name") },
                    placeholder = { Text("master") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MikuColors.Primary,
                        unfocusedBorderColor = MikuColors.SecondaryContainer,
                        focusedTextColor = MikuColors.OnSurface,
                        unfocusedTextColor = MikuColors.OnSurface,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(text) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MikuColors.Primary,
                    contentColor = MikuColors.OnPrimary,
                ),
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = MikuColors.OnSurfaceVariant)
            }
        },
    )
}

@Composable
private fun AboutAndCreditsDialog(
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MikuColors.CardElevated,
        titleContentColor = MikuColors.OnSurface,
        textContentColor = MikuColors.OnSurfaceVariant,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ScallopedBadge(
                    containerColor = MikuColors.BrandTeal,
                    contentColor = MikuColors.OnPrimary,
                    size = 36.dp,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Column {
                    Text(
                        text = "MikuSongsTracker",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                        style = MaterialTheme.typography.labelMedium,
                        color = MikuColors.Primary,
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Local-first offline music listening tracker and annual Wrapped generator, with no accounts, no cloud sync, and no tracking telemetry.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "License: GNU General Public License v3.0 (GPL-3.0).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MikuColors.OnSurface,
                )
                Text(
                    text = "Visual Reference: Dark Miku-teal Material 3 palette and select Hatsune Miku UI assets adapted from MikuRay (https://github.com/HatsuneMikuUwU/MikuRay, GPL-3.0). No V2Ray, Xray, proxy, or VPN code or permissions are included.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "Hatsune Miku is a character and trademark of Crypton Future Media, Inc. Visual assets are included strictly for non-commercial open-source distribution under GPL-3.0 attribution.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MikuColors.OnSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MikuColors.Primary,
                    contentColor = MikuColors.OnPrimary,
                ),
            ) {
                Text("Close")
            }
        },
    )
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    badgeLabel: String? = null,
    badgeColor: Color? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clickable(role = Role.Switch) { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MikuColors.OnSurface,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (badgeLabel != null && badgeColor != null) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = badgeColor.copy(alpha = 0.16f),
                    ) {
                        Text(
                            text = badgeLabel,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = badgeColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MikuColors.OnSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = mikuSwitchColors(),
        )
    }
}

@Composable
private fun SettingsActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    statusColor: Color,
    onClick: () -> Unit,
    statusText: String? = null,
    trailingIcon: ImageVector? = null,
    showChevronBadge: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = statusColor,
            modifier = Modifier.size(20.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MikuColors.OnSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MikuColors.OnSurfaceVariant,
            )
        }
        if (statusText != null) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = statusColor.copy(alpha = 0.16f),
            ) {
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = statusColor,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }
        if (showChevronBadge) {
            MikuChevronBadge()
        } else if (trailingIcon != null) {
            Icon(
                imageVector = trailingIcon,
                contentDescription = null,
                tint = statusColor,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun mikuSwitchColors() = SwitchDefaults.colors(
    checkedThumbColor = MikuColors.OnPrimary,
    checkedTrackColor = MikuColors.Primary,
    uncheckedThumbColor = MikuColors.OnSurfaceVariant,
    uncheckedTrackColor = MikuColors.ChipSurface,
    uncheckedBorderColor = MikuColors.Outline,
)
