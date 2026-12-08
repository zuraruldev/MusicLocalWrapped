package com.zuraruldev.mikusongstracker.tracking

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.zuraruldev.mikusongstracker.R
import com.zuraruldev.mikusongstracker.data.KnownMusicApps
import com.zuraruldev.mikusongstracker.data.art.CoverArtRepository
import com.zuraruldev.mikusongstracker.data.db.IgnoredEntryEntity
import com.zuraruldev.mikusongstracker.data.db.MikuDatabase
import com.zuraruldev.mikusongstracker.data.db.PlayEventEntity
import com.zuraruldev.mikusongstracker.data.db.StatsDao
import com.zuraruldev.mikusongstracker.data.db.TrackedAppEntity
import com.zuraruldev.mikusongstracker.data.prefs.AppPreferences
import com.zuraruldev.mikusongstracker.data.prefs.UserPrefs
import com.zuraruldev.mikusongstracker.domain.PlayFilter
import com.zuraruldev.mikusongstracker.domain.PlaybackSessionTracker
import com.zuraruldev.mikusongstracker.domain.PlaybackSnapshot
import com.zuraruldev.mikusongstracker.domain.TrackNormalizer
import com.zuraruldev.mikusongstracker.domain.TrackerAction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

/**
 * Returns the first non-blank trimmed string value for the given [MediaMetadata] [keys],
 * ensuring empty-string (`""`) or whitespace tags fall through to subsequent fallback keys.
 */
internal fun MediaMetadata?.firstNonBlankString(vararg keys: String): String? =
    keys.firstNotNullOfOrNull { key ->
        this?.getString(key)?.trim()?.takeIf { it.isNotEmpty() }
    }

internal fun extractInlineBitmap(metadata: MediaMetadata?): Bitmap? {
    if (metadata == null) return null
    return metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
        ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_ART)
}

internal fun extractDisplayIconBitmap(metadata: MediaMetadata?): Bitmap? =
    metadata?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)

internal fun extractArtUri(metadata: MediaMetadata?): String? =
    metadata.firstNonBlankString(
        MediaMetadata.METADATA_KEY_ALBUM_ART_URI,
        MediaMetadata.METADATA_KEY_ART_URI,
        MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI,
    )

internal data class PendingArtSource(
    val inlineBitmap: Bitmap?,
    val notificationLargeIcon: Bitmap?,
    val artUri: String?,
)

/**
 * Updates cached cover art metadata for [trackKey], refreshing [PendingArtSource.notificationLargeIcon]
 * whenever no inline bitmap is present so delayed media notification updates replace stale icons.
 */
internal fun cachePendingArtMetadata(
    cache: MutableMap<String, PendingArtSource>,
    trackKey: String,
    metadata: MediaMetadata?,
    fetchNotificationIcon: () -> Bitmap?,
) {
    if (metadata == null) return
    val existing = cache[trackKey]
    val inlineBitmap = extractInlineBitmap(metadata) ?: existing?.inlineBitmap
    val artUri = extractArtUri(metadata) ?: existing?.artUri
    val notificationIcon = if (inlineBitmap == null) {
        fetchNotificationIcon()
            ?: extractDisplayIconBitmap(metadata)
            ?: existing?.notificationLargeIcon
    } else {
        null
    }

    if (inlineBitmap != null || notificationIcon != null || !artUri.isNullOrBlank()) {
        cache[trackKey] = PendingArtSource(
            inlineBitmap = inlineBitmap,
            notificationLargeIcon = notificationIcon,
            artUri = artUri,
        )
    }
}

/**
 * Resolves the final [PendingArtSource] when a qualified play is recorded, refreshing the
 * notification large icon from the settled active notification when `inlineBitmap == null` and
 * `artUri == null` (or when a potentially stale notification icon was cached earlier).
 */
internal fun resolveArtSourceForNewPlay(
    cache: MutableMap<String, PendingArtSource>,
    trackKey: String,
    metadataFallback: MediaMetadata?,
    fallbackTrackKey: String?,
    fetchNotificationIcon: () -> Bitmap?,
): PendingArtSource? {
    val cached = cache.remove(trackKey)
    val isCurrentTrack = fallbackTrackKey == trackKey
    if (cached != null) {
        val shouldRefreshNotificationIcon = isCurrentTrack &&
            cached.inlineBitmap == null &&
            (cached.artUri.isNullOrBlank() || cached.notificationLargeIcon != null)
        if (!shouldRefreshNotificationIcon) {
            return cached
        }
        val refreshedIcon = fetchNotificationIcon() ?: cached.notificationLargeIcon
        return cached.copy(notificationLargeIcon = refreshedIcon)
    }
    if (metadataFallback != null && isCurrentTrack) {
        val inline = extractInlineBitmap(metadataFallback)
        val uri = extractArtUri(metadataFallback)
        val notifIcon = if (inline == null) {
            fetchNotificationIcon() ?: extractDisplayIconBitmap(metadataFallback)
        } else {
            null
        }
        if (inline != null || notifIcon != null || !uri.isNullOrBlank()) {
            return PendingArtSource(inline, notifIcon, uri)
        }
    }
    return null
}

/**
 * Listens to active Android [MediaController] sessions via [NotificationListenerService] and
 * [MediaSessionManager], drives [PlaybackSessionTracker], persists qualified plays and duration
 * updates to Room, caches cover art via [CoverArtRepository], and optionally runs a quiet
 * foreground keep-alive notification on aggressive OEM ROMs.
 */
class MediaTrackingService : NotificationListenerService() {

    private data class RegisteredController(
        val controller: MediaController,
        val callback: MediaController.Callback,
    )

    private sealed interface PersistWork {
        data class Action(
            val action: TrackerAction,
            val artSource: PendingArtSource?,
        ) : PersistWork

        data class RegisterTrackedApp(
            val packageName: String,
            val displayName: String,
            val isKnownMusicApp: Boolean,
            val lastSeenEpochMs: Long,
        ) : PersistWork
    }

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(serviceJob + Dispatchers.Main.immediate)

    // Dedicated persistence scope + unbounded FIFO channel guarantees RecordNewPlay inserts
    // complete and populate sessionPlayIds before any subsequent UpdatePlayDuration or teardown flush.
    private val persistJob = SupervisorJob()
    private val persistScope = CoroutineScope(persistJob + Dispatchers.IO)
    private val persistChannel = Channel<PersistWork>(Channel.UNLIMITED)

    private val artJob = SupervisorJob()
    private val artScope = CoroutineScope(artJob + Dispatchers.IO)

    private lateinit var statsDao: StatsDao
    private lateinit var appPreferences: AppPreferences
    private lateinit var coverArtRepository: CoverArtRepository
    private var mediaSessionManager: MediaSessionManager? = null

    private var connectedJob: Job? = null
    private var tickerJob: Job? = null
    private var sessionsListenerRegistered = false
    private var isForegroundActive = false
    private var lastKeepAliveText: String? = null

    @Volatile
    private var currentPrefs: UserPrefs = UserPrefs()

    @Volatile
    private var trackedAppsByPkg: Map<String, TrackedAppEntity> = emptyMap()

    @Volatile
    private var ignoredTrackKeys: Set<String> = emptySet()

    @Volatile
    private var ignoredArtistKeys: Set<String> = emptySet()

    private val provisionalTrackedApps = ConcurrentHashMap<String, TrackedAppEntity>()
    private val appLabelCache = ConcurrentHashMap<String, String>()
    private val controllersByToken = LinkedHashMap<MediaSession.Token, RegisteredController>()
    private val pendingArtByTrackKey = object : LinkedHashMap<String, PendingArtSource>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PendingArtSource>?): Boolean =
            size > MAX_PENDING_ART_CACHE
    }

    // Accessed strictly from the single persistChannel consumer coroutine.
    private val sessionPlayIds = object : LinkedHashMap<Long, Long>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Long>?): Boolean =
            size > MAX_SESSION_PLAY_ID_CACHE
    }

    private val tracker = PlaybackSessionTracker(
        maxDurationProvider = { currentPrefs.maxDurationMinutes },
        ignoredTracksProvider = { ignoredTrackKeys },
        ignoredArtistsProvider = { ignoredArtistKeys },
    )

    private val sessionsChangedListener =
        MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
            handleActiveSessionsChanged(controllers.orEmpty())
        }

    override fun onCreate() {
        super.onCreate()
        statsDao = MikuDatabase.getInstance(applicationContext).statsDao()
        appPreferences = AppPreferences(applicationContext)
        coverArtRepository = CoverArtRepository(applicationContext, statsDao)
        mediaSessionManager = getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager

        persistScope.launch {
            for (work in persistChannel) {
                withContext(NonCancellable) {
                    try {
                        processPersistWork(work)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        // Keep the single-writer persistence loop alive across transient DB errors.
                    }
                }
            }
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        TrackingStatusRegistry.setServiceBound(true)
        TrackingWatchdogWorker.cancelDisconnectWarning(applicationContext)
        connectedJob?.cancel()
        connectedJob = serviceScope.launch {
            hydrateInitialState()
            startReactiveCollectors()
            attachSessionListener()
        }
    }

    override fun onListenerDisconnected() {
        teardownConnection(clearServiceBound = true)
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        teardownConnection(clearServiceBound = true)
        serviceJob.cancel()
        persistChannel.close()
        super.onDestroy()
    }

    private suspend fun hydrateInitialState() {
        currentPrefs = appPreferences.prefsFlow.first()
        updateTrackedAppsSnapshot(statsDao.observeTrackedApps().first())
        updateIgnoredSnapshot(statsDao.observeIgnoredEntries().first())
        updateForegroundKeepAlive(currentPrefs.persistentNotificationEnabled)
    }

    private fun CoroutineScope.startReactiveCollectors() {
        launch {
            appPreferences.prefsFlow.collect { updatedPrefs ->
                if (updatedPrefs == currentPrefs) return@collect
                val previousPaused = currentPrefs.trackingPaused
                val previousKeepAlive = currentPrefs.persistentNotificationEnabled
                currentPrefs = updatedPrefs

                if (updatedPrefs.persistentNotificationEnabled != previousKeepAlive) {
                    updateForegroundKeepAlive(updatedPrefs.persistentNotificationEnabled)
                }

                if (!previousPaused && updatedPrefs.trackingPaused) {
                    flushActiveSessions(System.currentTimeMillis())
                    TrackingStatusRegistry.setNowPlaying(null)
                    if (isForegroundActive) {
                        updateForegroundKeepAlive(enabled = true)
                    }
                    syncTickerState()
                } else if (previousPaused && !updatedPrefs.trackingPaused) {
                    reprocessAllTrackedPackages(System.currentTimeMillis())
                }
            }
        }

        launch {
            statsDao.observeTrackedApps().collect { apps ->
                val previousApps = trackedAppsByPkg
                val nextByPkg = apps.associateBy { it.packageName }
                if (nextByPkg == previousApps) return@collect
                updateTrackedAppsSnapshot(apps)

                val nowMs = System.currentTimeMillis()
                val newlyDisabled = previousApps.values
                    .filter { prev -> prev.enabled && trackedAppsByPkg[prev.packageName]?.enabled == false }
                    .map { it.packageName }
                for (pkg in newlyDisabled) {
                    dispatchTrackerActions(tracker.onSessionRemoved(pkg, nowMs))
                }

                if (newlyDisabled.isNotEmpty() || apps.any { it.enabled }) {
                    if (!currentPrefs.trackingPaused) {
                        reprocessAllTrackedPackages(nowMs)
                    } else {
                        refreshNowPlayingAndTicker()
                    }
                }
            }
        }

        launch {
            statsDao.observeIgnoredEntries().collect { entries ->
                updateIgnoredSnapshot(entries)
            }
        }
    }

    private fun updateTrackedAppsSnapshot(apps: List<TrackedAppEntity>) {
        val byPkg = apps.associateBy { it.packageName }
        trackedAppsByPkg = byPkg
        for (pkg in byPkg.keys) {
            provisionalTrackedApps.remove(pkg)
        }
    }

    private fun updateIgnoredSnapshot(entries: List<IgnoredEntryEntity>) {
        val tracks = HashSet<String>()
        val artists = HashSet<String>()
        for (entry in entries) {
            when (entry.type) {
                IgnoredEntryEntity.TYPE_TRACK -> tracks += entry.normalizedKey
                IgnoredEntryEntity.TYPE_ARTIST -> artists += entry.normalizedKey
            }
        }
        ignoredTrackKeys = tracks
        ignoredArtistKeys = artists
    }

    private fun attachSessionListener() {
        val manager = mediaSessionManager ?: return
        val component = ComponentName(this, MediaTrackingService::class.java)
        runCatching {
            if (!sessionsListenerRegistered) {
                manager.addOnActiveSessionsChangedListener(sessionsChangedListener, component, mainHandler)
                sessionsListenerRegistered = true
            }
            val currentControllers = manager.getActiveSessions(component)
            handleActiveSessionsChanged(currentControllers)
        }.onFailure { error ->
            if (error is SecurityException) {
                TrackingStatusRegistry.setServiceBound(false)
            }
        }
    }

    private fun teardownConnection(clearServiceBound: Boolean) {
        connectedJob?.cancel()
        connectedJob = null
        tickerJob?.cancel()
        tickerJob = null

        unregisterAllControllers()
        if (sessionsListenerRegistered) {
            runCatching {
                mediaSessionManager?.removeOnActiveSessionsChangedListener(sessionsChangedListener)
            }
            sessionsListenerRegistered = false
        }

        flushActiveSessions(System.currentTimeMillis())
        pendingArtByTrackKey.clear()
        TrackingStatusRegistry.setNowPlaying(null)
        if (clearServiceBound) {
            TrackingStatusRegistry.setServiceBound(false)
        }
        stopForegroundSafely()
    }

    private fun unregisterAllControllers() {
        for (entry in controllersByToken.values) {
            runCatching { entry.controller.unregisterCallback(entry.callback) }
        }
        controllersByToken.clear()
    }

    private fun handleActiveSessionsChanged(controllers: List<MediaController>) {
        val nowMs = System.currentTimeMillis()
        val activeFiltered = controllers.filter { it.packageName.isNotBlank() && it.packageName != packageName }
        val activeTokens = activeFiltered.map { it.sessionToken }.toSet()

        val previousPackages = controllersByToken.values.map { it.controller.packageName }.toSet()
        val removedTokens = controllersByToken.keys.filter { it !in activeTokens }
        for (token in removedTokens) {
            controllersByToken.remove(token)?.let { registered ->
                runCatching { registered.controller.unregisterCallback(registered.callback) }
            }
        }

        for (controller in activeFiltered) {
            if (controller.sessionToken !in controllersByToken) {
                val callback = createControllerCallback(controller)
                runCatching { controller.registerCallback(callback, mainHandler) }
                controllersByToken[controller.sessionToken] = RegisteredController(controller, callback)
            }
        }

        val currentPackages = controllersByToken.values.map { it.controller.packageName }.toSet()
        for (removedPkg in previousPackages - currentPackages) {
            dispatchTrackerActions(tracker.onSessionRemoved(removedPkg, nowMs))
        }

        for (pkg in currentPackages) {
            ensureTrackedAppRegistered(pkg, nowMs)
            processPackageControllers(pkg, nowMs, captureArtMetadata = true)
        }

        refreshNowPlayingAndTicker()
    }

    private fun createControllerCallback(controller: MediaController): MediaController.Callback {
        return object : MediaController.Callback() {
            override fun onPlaybackStateChanged(state: PlaybackState?) {
                val nowMs = System.currentTimeMillis()
                ensureTrackedAppRegistered(controller.packageName, nowMs)
                processPackageControllers(
                    packageName = controller.packageName,
                    nowMs = nowMs,
                    preferredToken = controller.sessionToken,
                    captureArtMetadata = true,
                )
                refreshNowPlayingAndTicker()
            }

            override fun onMetadataChanged(metadata: MediaMetadata?) {
                val nowMs = System.currentTimeMillis()
                ensureTrackedAppRegistered(controller.packageName, nowMs)
                processPackageControllers(
                    packageName = controller.packageName,
                    nowMs = nowMs,
                    preferredToken = controller.sessionToken,
                    captureArtMetadata = true,
                )
                refreshNowPlayingAndTicker()
            }

            override fun onSessionDestroyed() {
                val nowMs = System.currentTimeMillis()
                controllersByToken.remove(controller.sessionToken)?.let { registered ->
                    runCatching { registered.controller.unregisterCallback(registered.callback) }
                }
                val hasRemaining = controllersByToken.values.any {
                    it.controller.packageName == controller.packageName
                }
                if (!hasRemaining) {
                    dispatchTrackerActions(tracker.onSessionRemoved(controller.packageName, nowMs))
                } else {
                    processPackageControllers(controller.packageName, nowMs, captureArtMetadata = true)
                }
                refreshNowPlayingAndTicker()
            }
        }
    }

    private fun reprocessAllTrackedPackages(nowMs: Long) {
        val pkgs = controllersByToken.values.map { it.controller.packageName }.toSet()
        for (pkg in pkgs) {
            ensureTrackedAppRegistered(pkg, nowMs)
            processPackageControllers(pkg, nowMs, captureArtMetadata = true)
        }
        refreshNowPlayingAndTicker()
    }

    private fun processPackageControllers(
        packageName: String,
        nowMs: Long,
        preferredToken: MediaSession.Token? = null,
        captureArtMetadata: Boolean,
    ) {
        if (currentPrefs.trackingPaused) return
        if (!isPackageEnabled(packageName)) return

        val controller = selectRepresentativeController(packageName, preferredToken) ?: return
        val metadata = controller.metadata
        val playbackState = controller.playbackState
        val snapshot = buildSnapshot(packageName, metadata, playbackState)

        val snapshotTrackKey = snapshot.title?.takeIf { it.isNotBlank() }?.let {
            TrackNormalizer.trackKey(it, snapshot.artist)
        }
        if (captureArtMetadata && snapshotTrackKey != null) {
            cachePendingArtMetadata(
                cache = pendingArtByTrackKey,
                trackKey = snapshotTrackKey,
                metadata = metadata,
                fetchNotificationIcon = { extractNotificationLargeIcon(packageName) },
            )
        }

        val actions = tracker.onSnapshot(snapshot, nowMs)
        dispatchTrackerActions(
            actions = actions,
            metadataFallback = metadata,
            fallbackTrackKey = snapshotTrackKey,
            pkgFallback = packageName,
        )
    }

    private fun selectRepresentativeController(
        packageName: String,
        preferredToken: MediaSession.Token?,
    ): MediaController? {
        val candidates = controllersByToken.values
            .map { it.controller }
            .filter { it.packageName == packageName }
        if (candidates.isEmpty()) return null
        if (candidates.size == 1) return candidates.first()

        val playing = candidates.filter { isPlayingState(it.playbackState?.state) }
        if (playing.isNotEmpty()) {
            return playing.firstOrNull { it.sessionToken == preferredToken } ?: playing.first()
        }
        return candidates.firstOrNull { it.sessionToken == preferredToken }
            ?: candidates.maxByOrNull { it.playbackState?.lastPositionUpdateTime ?: 0L }
            ?: candidates.first()
    }

    private fun buildSnapshot(
        packageName: String,
        metadata: MediaMetadata?,
        state: PlaybackState?,
    ): PlaybackSnapshot {
        val title = metadata.firstNonBlankString(
            MediaMetadata.METADATA_KEY_TITLE,
            MediaMetadata.METADATA_KEY_DISPLAY_TITLE,
        )
        val artist = metadata.firstNonBlankString(
            MediaMetadata.METADATA_KEY_ARTIST,
            MediaMetadata.METADATA_KEY_ALBUM_ARTIST,
            MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE,
            MediaMetadata.METADATA_KEY_AUTHOR,
            MediaMetadata.METADATA_KEY_WRITER,
        )
        val album = metadata.firstNonBlankString(
            MediaMetadata.METADATA_KEY_ALBUM,
        )
        val durationMs = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0L) ?: 0L
        val isPlaying = isPlayingState(state?.state)
        val positionMs = estimatePositionMs(state, durationMs)

        return PlaybackSnapshot(
            sourcePackage = packageName,
            sourceAppName = resolveDisplayName(packageName),
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            positionMs = positionMs,
            isPlaying = isPlaying,
        )
    }

    private fun estimatePositionMs(state: PlaybackState?, durationMs: Long): Long {
        if (state == null) return -1L
        val basePosition = state.position
        if (basePosition < 0L) return -1L
        if (!isPlayingState(state.state) || state.lastPositionUpdateTime <= 0L) {
            return basePosition
        }
        val elapsedMs = (SystemClock.elapsedRealtime() - state.lastPositionUpdateTime).coerceAtLeast(0L)
        val speed = if (state.playbackSpeed > 0f) state.playbackSpeed else 1.0f
        val estimated = basePosition + (elapsedMs * speed).toLong()
        return if (durationMs > 0L) minOf(estimated, durationMs) else estimated
    }

    private fun extractNotificationLargeIcon(packageName: String): Bitmap? {
        val notifications = try {
            activeNotifications
        } catch (_: SecurityException) {
            return null
        } catch (_: RuntimeException) {
            return null
        } ?: return null
        val match = notifications
            .filter { it.packageName == packageName }
            .maxByOrNull { sbn ->
                val extras = sbn.notification.extras
                val isMediaStyle = extras?.getString(Notification.EXTRA_TEMPLATE)
                    ?.contains("MediaStyle") == true
                val hasMediaSession = extras?.containsKey(Notification.EXTRA_MEDIA_SESSION) == true
                val hasLargeIcon = sbn.notification.getLargeIcon() != null
                (if (hasMediaSession || isMediaStyle) 2 else 0) + (if (hasLargeIcon) 1 else 0)
            } ?: return null

        val largeIcon = match.notification.getLargeIcon() ?: return null
        return try {
            val drawable = largeIcon.loadDrawable(this) ?: return null
            drawableToBitmap(drawable)
        } catch (_: SecurityException) {
            null
        } catch (_: RuntimeException) {
            null
        }
    }

    private fun drawableToBitmap(drawable: Drawable): Bitmap? {
        if (drawable is BitmapDrawable) {
            return drawable.bitmap
        }
        val width = drawable.intrinsicWidth.takeIf { it > 0 }?.coerceAtMost(MAX_FALLBACK_ICON_PX)
            ?: DEFAULT_FALLBACK_ICON_PX
        val height = drawable.intrinsicHeight.takeIf { it > 0 }?.coerceAtMost(MAX_FALLBACK_ICON_PX)
            ?: DEFAULT_FALLBACK_ICON_PX
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bitmap
    }

    private fun refreshNowPlayingAndTicker() {
        val playingPreview = computeActiveNowPlaying()
        TrackingStatusRegistry.setNowPlaying(playingPreview)
        if (isForegroundActive) {
            // Update foreground notification quietly only when track changes or paused state flips.
            updateForegroundKeepAlive(enabled = true)
        }
        syncTickerState()
    }

    private fun computeActiveNowPlaying(): NowPlayingPreview? {
        if (currentPrefs.trackingPaused) return null
        val maxDurationMinutes = currentPrefs.maxDurationMinutes
        val ignoredTracks = ignoredTrackKeys
        val ignoredArtists = ignoredArtistKeys

        val playingController = controllersByToken.values
            .map { it.controller }
            .firstOrNull { controller ->
                val pkg = controller.packageName
                isPackageEnabled(pkg) && isPlayingState(controller.playbackState?.state)
            } ?: return null

        val snapshot = buildSnapshot(
            playingController.packageName,
            playingController.metadata,
            playingController.playbackState,
        )
        val title = snapshot.title?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val isIgnored = PlayFilter.isIgnored(
            title = title,
            artist = snapshot.artist,
            durationMs = snapshot.durationMs,
            maxDurationMinutes = maxDurationMinutes,
            ignoredTrackKeys = ignoredTracks,
            ignoredArtistKeys = ignoredArtists,
        )
        if (isIgnored) return null

        val artist = snapshot.artist?.trim()
            ?.takeIf { it.isNotEmpty() && !it.equals("<unknown>", ignoreCase = true) }
            ?: "Unknown Artist"

        return NowPlayingPreview(
            title = title,
            artist = artist,
            appName = snapshot.sourceAppName,
        )
    }

    private fun syncTickerState() {
        val shouldTick = !currentPrefs.trackingPaused && controllersByToken.values.any { entry ->
            isPackageEnabled(entry.controller.packageName) &&
                isPlayingState(entry.controller.playbackState?.state)
        }
        if (shouldTick) {
            if (tickerJob?.isActive != true) {
                tickerJob = serviceScope.launch {
                    while (isActive) {
                        delay(TICK_INTERVAL_MS)
                        onTickerElapsed()
                    }
                }
            }
        } else {
            tickerJob?.cancel()
            tickerJob = null
        }
    }

    private fun onTickerElapsed() {
        if (currentPrefs.trackingPaused) {
            syncTickerState()
            return
        }
        val nowMs = System.currentTimeMillis()
        val pkgs = controllersByToken.values.map { it.controller.packageName }.toSet()
        for (pkg in pkgs) {
            if (isPackageEnabled(pkg)) {
                processPackageControllers(pkg, nowMs, captureArtMetadata = false)
            }
        }
        refreshNowPlayingAndTicker()
    }

    private fun flushActiveSessions(nowMs: Long) {
        dispatchTrackerActions(tracker.flushAll(nowMs))
    }

    private fun dispatchTrackerActions(
        actions: List<TrackerAction>,
        metadataFallback: MediaMetadata? = null,
        fallbackTrackKey: String? = null,
        pkgFallback: String? = null,
    ) {
        if (actions.isEmpty()) return
        for (action in actions) {
            val artSource = if (action is TrackerAction.RecordNewPlay) {
                val pkg = pkgFallback ?: action.event.sourcePackage
                resolveArtSourceForNewPlay(
                    cache = pendingArtByTrackKey,
                    trackKey = action.event.trackKey,
                    metadataFallback = metadataFallback,
                    fallbackTrackKey = fallbackTrackKey,
                    fetchNotificationIcon = { extractNotificationLargeIcon(pkg) },
                )
            } else {
                null
            }
            persistChannel.trySend(PersistWork.Action(action, artSource))
        }
    }

    private suspend fun processPersistWork(work: PersistWork) {
        when (work) {
            is PersistWork.RegisterTrackedApp -> {
                val existing = statsDao.getTrackedApp(work.packageName)
                if (existing == null) {
                    statsDao.upsertTrackedApp(
                        TrackedAppEntity(
                            packageName = work.packageName,
                            displayName = work.displayName,
                            enabled = work.isKnownMusicApp,
                            isKnownMusicApp = work.isKnownMusicApp,
                            lastSeenEpochMs = work.lastSeenEpochMs,
                        ),
                    )
                }
            }

            is PersistWork.Action -> handleTrackerAction(work.action, work.artSource)
        }
    }

    private suspend fun handleTrackerAction(action: TrackerAction, artSource: PendingArtSource?) {
        when (action) {
            is TrackerAction.RecordNewPlay -> {
                val event = action.event
                val localDateTime = Instant.ofEpochMilli(event.playedAtEpochMs)
                    .atZone(ZoneId.systemDefault())
                val playId = statsDao.insertPlay(
                    PlayEventEntity(
                        playedAtEpochMs = event.playedAtEpochMs,
                        year = localDateTime.year,
                        month = localDateTime.monthValue,
                        dayOfMonth = localDateTime.dayOfMonth,
                        title = event.title,
                        artist = event.artist,
                        album = event.album,
                        trackKey = event.trackKey,
                        artistKey = event.artistKey,
                        albumKey = event.albumKey,
                        sourcePackage = event.sourcePackage,
                        sourceAppName = event.sourceAppName,
                        listenedDurationMs = event.listenedDurationMs,
                        trackDurationMs = event.trackDurationMs,
                    ),
                )
                sessionPlayIds[event.sessionId] = playId

                val repo = coverArtRepository
                artScope.launch {
                    try {
                        repo.cacheArtIfNeeded(
                            com.zuraruldev.mikusongstracker.data.art.CoverArtRequest(
                                trackKey = event.trackKey,
                                albumKey = event.albumKey,
                                inlineBitmap = artSource?.inlineBitmap,
                                notificationLargeIcon = artSource?.notificationLargeIcon,
                                artUri = artSource?.artUri,
                                title = event.title,
                                artist = event.artist,
                            ),
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        // Cover art failures must never disrupt playback tracking.
                    }
                }
            }

            is TrackerAction.UpdatePlayDuration -> {
                val playId = sessionPlayIds[action.sessionId] ?: return
                statsDao.updatePlayDuration(playId, action.listenedDurationMs)
            }
        }
    }

    private fun ensureTrackedAppRegistered(packageName: String, nowMs: Long) {
        if (packageName in trackedAppsByPkg || provisionalTrackedApps.containsKey(packageName)) {
            return
        }
        val appLabel = resolveAppLabel(packageName)
        val isKnown = KnownMusicApps.isLikelyMusicApp(packageName, appLabel)
        val provisional = TrackedAppEntity(
            packageName = packageName,
            displayName = appLabel,
            enabled = isKnown,
            isKnownMusicApp = isKnown,
            lastSeenEpochMs = nowMs,
        )
        provisionalTrackedApps[packageName] = provisional
        persistChannel.trySend(
            PersistWork.RegisterTrackedApp(
                packageName = packageName,
                displayName = appLabel,
                isKnownMusicApp = isKnown,
                lastSeenEpochMs = nowMs,
            ),
        )
    }

    private fun isPackageEnabled(packageName: String): Boolean {
        val entity = trackedAppsByPkg[packageName] ?: provisionalTrackedApps[packageName]
        return entity?.enabled == true
    }

    private fun resolveDisplayName(packageName: String): String {
        return trackedAppsByPkg[packageName]?.displayName
            ?: provisionalTrackedApps[packageName]?.displayName
            ?: resolveAppLabel(packageName)
    }

    private fun resolveAppLabel(packageName: String): String {
        return appLabelCache.computeIfAbsent(packageName) { pkg ->
            runCatching {
                val appInfo = packageManager.getApplicationInfo(pkg, 0)
                packageManager.getApplicationLabel(appInfo).toString().trim()
            }.getOrNull()?.takeIf { it.isNotEmpty() } ?: pkg
        }
    }

    private fun updateForegroundKeepAlive(enabled: Boolean) {
        if (!enabled) {
            stopForegroundSafely()
            return
        }
        val contentText = keepAliveContentText()
        if (isForegroundActive && contentText == lastKeepAliveText) {
            return
        }
        ensureKeepAliveChannel()
        val notification = buildKeepAliveNotification(contentText)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    KEEP_ALIVE_NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                )
            } else {
                startForeground(KEEP_ALIVE_NOTIFICATION_ID, notification)
            }
            isForegroundActive = true
            lastKeepAliveText = contentText
        } catch (_: SecurityException) {
            isForegroundActive = false
            lastKeepAliveText = null
        } catch (_: IllegalStateException) {
            isForegroundActive = false
            lastKeepAliveText = null
        }
    }

    private fun stopForegroundSafely() {
        if (!isForegroundActive) return
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        isForegroundActive = false
        lastKeepAliveText = null
    }

    private fun ensureKeepAliveChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(KEEP_ALIVE_CHANNEL_ID) != null) return

        val channel = NotificationChannel(
            KEEP_ALIVE_CHANNEL_ID,
            "Background Tracking Status",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Optional quiet status notification to help prevent battery savers from stopping music tracking."
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun keepAliveContentText(): String {
        val active = TrackingStatusRegistry.nowPlaying.value
        return when {
            currentPrefs.trackingPaused -> "Tracking paused"
            active != null -> "${active.title} • ${active.artist}"
            else -> "Listening for active music players"
        }
    }

    private fun buildKeepAliveNotification(contentText: String): Notification {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
        val contentIntent = launchIntent?.let { intent ->
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            PendingIntent.getActivity(
                this,
                REQUEST_CODE_KEEP_ALIVE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        return NotificationCompat.Builder(this, KEEP_ALIVE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tracking_notification)
            .setContentTitle("MikuSongsTracker")
            .setContentText(contentText)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .apply {
                if (contentIntent != null) {
                    setContentIntent(contentIntent)
                }
            }
            .build()
    }

    private fun isPlayingState(state: Int?): Boolean = state == PlaybackState.STATE_PLAYING

    private companion object {
        const val KEEP_ALIVE_CHANNEL_ID = "tracking_keep_alive"
        const val KEEP_ALIVE_NOTIFICATION_ID = 1001
        const val REQUEST_CODE_KEEP_ALIVE = 1001
        const val TICK_INTERVAL_MS = 5_000L
        const val MAX_PENDING_ART_CACHE = 16
        const val MAX_SESSION_PLAY_ID_CACHE = 64
        const val MAX_FALLBACK_ICON_PX = 1024
        const val DEFAULT_FALLBACK_ICON_PX = 256
    }
}
