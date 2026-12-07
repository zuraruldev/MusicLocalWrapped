package com.zuraruldev.mikusongstracker.tracking

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * High-level status of background music tracking shown on the Home badge and Settings screen.
 */
enum class TrackingHealth {
    TRACKING,
    PAUSED,
    PERMISSION_MISSING,
    DISCONNECTED,
}

/**
 * Lightweight preview of the track currently playing in an active monitored player.
 */
data class NowPlayingPreview(
    val title: String,
    val artist: String,
    val appName: String,
)

/**
 * Process-wide reactive state shared between [MediaTrackingService], [TrackingWatchdogWorker],
 * and the UI layer.
 */
object TrackingStatusRegistry {
    private val _isServiceBound = MutableStateFlow(false)
    val isServiceBound: StateFlow<Boolean> = _isServiceBound.asStateFlow()

    private val _nowPlaying = MutableStateFlow<NowPlayingPreview?>(null)
    val nowPlaying: StateFlow<NowPlayingPreview?> = _nowPlaying.asStateFlow()

    internal fun setServiceBound(bound: Boolean) {
        _isServiceBound.value = bound
    }

    internal fun setNowPlaying(preview: NowPlayingPreview?) {
        _nowPlaying.value = preview
    }

    /**
     * Resolves overall tracking health with strict priority:
     * [TrackingHealth.PERMISSION_MISSING] > [TrackingHealth.PAUSED] >
     * [TrackingHealth.DISCONNECTED] > [TrackingHealth.TRACKING].
     */
    fun computeHealth(
        hasNotificationAccess: Boolean,
        isBound: Boolean,
        isPaused: Boolean,
    ): TrackingHealth = when {
        !hasNotificationAccess -> TrackingHealth.PERMISSION_MISSING
        isPaused -> TrackingHealth.PAUSED
        !isBound -> TrackingHealth.DISCONNECTED
        else -> TrackingHealth.TRACKING
    }
}
