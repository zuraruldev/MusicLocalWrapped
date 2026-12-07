package com.zuraruldev.mikusongstracker.domain

/**
 * Immutable snapshot of a media controller's state observed by the notification listener.
 */
data class PlaybackSnapshot(
    val sourcePackage: String,
    val sourceAppName: String,
    val title: String?,
    val artist: String?,
    val album: String?,
    val durationMs: Long,
    val positionMs: Long,
    val isPlaying: Boolean,
)

/**
 * Qualified listen emitted once a session crosses the active playback threshold.
 */
data class QualifiedPlayEvent(
    val sessionId: Long,
    val playedAtEpochMs: Long,
    val title: String,
    val artist: String,
    val album: String?,
    val trackKey: String,
    val artistKey: String,
    val albumKey: String?,
    val sourcePackage: String,
    val sourceAppName: String,
    val listenedDurationMs: Long,
    val trackDurationMs: Long,
)

/**
 * Persistence commands produced by [PlaybackSessionTracker].
 */
sealed interface TrackerAction {
    data class RecordNewPlay(val event: QualifiedPlayEvent) : TrackerAction

    data class UpdatePlayDuration(val sessionId: Long, val listenedDurationMs: Long) : TrackerAction
}

/**
 * Pure-Kotlin per-package playback state machine that tracks active playing time,
 * enforces listen thresholds, filters ads/podcasts, detects track loops, and caps
 * runaway durations if a player freezes in the playing state.
 */
class PlaybackSessionTracker(
    private val maxDurationProvider: () -> Int?,
    private val ignoredTracksProvider: () -> Set<String>,
    private val ignoredArtistsProvider: () -> Set<String>,
) {
    private data class ActiveSession(
        val sessionId: Long,
        val sourcePackage: String,
        var sourceAppName: String,
        var title: String,
        var artist: String,
        var album: String?,
        val trackKey: String,
        val artistKey: String,
        var albumKey: String?,
        var trackDurationMs: Long,
        val sessionStartMs: Long,
        var lastUpdatedMs: Long,
        var lastIsPlaying: Boolean,
        var previousPositionMs: Long,
        var activeListenedMs: Long = 0L,
        var alreadyQualified: Boolean = false,
        var lastEmittedDurationMs: Long = 0L,
    )

    private val sessions = LinkedHashMap<String, ActiveSession>()
    private var nextSessionId = 1L

    fun onSnapshot(snapshot: PlaybackSnapshot, nowMs: Long): List<TrackerAction> {
        val maxDurationMinutes = maxDurationProvider()
        val ignoredTracks = ignoredTracksProvider()
        val ignoredArtists = ignoredArtistsProvider()

        val existing = sessions[snapshot.sourcePackage]
        val title = snapshot.title
        val isIgnored = PlayFilter.isIgnored(
            title = title,
            artist = snapshot.artist,
            durationMs = snapshot.durationMs,
            maxDurationMinutes = maxDurationMinutes,
            ignoredTrackKeys = ignoredTracks,
            ignoredArtistKeys = ignoredArtists,
        )

        if (isIgnored || title.isNullOrBlank()) {
            if (existing == null) return emptyList()
            sessions.remove(snapshot.sourcePackage)
            val isSameTrack = !title.isNullOrBlank() &&
                TrackNormalizer.trackKey(title, snapshot.artist) == existing.trackKey
            if (isSameTrack) return emptyList()
            return flushSession(
                session = existing,
                nowMs = nowMs,
                maxDurationMinutes = maxDurationMinutes,
                ignoredTracks = ignoredTracks,
                ignoredArtists = ignoredArtists,
                discardIfStaleSwitch = true,
            )
        }

        val incomingTrackKey = TrackNormalizer.trackKey(title, snapshot.artist)
        if (existing == null) {
            sessions[snapshot.sourcePackage] = startSession(snapshot, title, incomingTrackKey, nowMs)
            return emptyList()
        }

        val trackChanged = existing.trackKey != incomingTrackKey
        val looped = !trackChanged &&
            existing.alreadyQualified &&
            existing.previousPositionMs > LOOP_PREVIOUS_MIN_POSITION_MS &&
            snapshot.positionMs in 0L..LOOP_RESTART_MAX_POSITION_MS
        if (trackChanged || looped) {
            sessions.remove(snapshot.sourcePackage)
            val actions = flushSession(
                session = existing,
                nowMs = nowMs,
                maxDurationMinutes = maxDurationMinutes,
                ignoredTracks = ignoredTracks,
                ignoredArtists = ignoredArtists,
                discardIfStaleSwitch = trackChanged,
            )
            sessions[snapshot.sourcePackage] = startSession(snapshot, title, incomingTrackKey, nowMs)
            return actions
        }

        updateSessionMetadata(existing, title, snapshot)
        accrueActiveDuration(existing, nowMs, maxDurationMinutes)
        existing.lastIsPlaying = snapshot.isPlaying
        if (snapshot.positionMs >= 0L) {
            existing.previousPositionMs = snapshot.positionMs
        }

        return evaluateAction(existing, nowMs)
    }

    fun onSessionRemoved(sourcePackage: String, nowMs: Long): List<TrackerAction> {
        val existing = sessions.remove(sourcePackage) ?: return emptyList()
        return flushSession(
            session = existing,
            nowMs = nowMs,
            maxDurationMinutes = maxDurationProvider(),
            ignoredTracks = ignoredTracksProvider(),
            ignoredArtists = ignoredArtistsProvider(),
            discardIfStaleSwitch = false,
        )
    }

    fun flushAll(nowMs: Long): List<TrackerAction> {
        if (sessions.isEmpty()) return emptyList()
        val maxDurationMinutes = maxDurationProvider()
        val ignoredTracks = ignoredTracksProvider()
        val ignoredArtists = ignoredArtistsProvider()

        val activeList = sessions.values.toList()
        sessions.clear()

        val actions = ArrayList<TrackerAction>()
        for (session in activeList) {
            actions += flushSession(
                session = session,
                nowMs = nowMs,
                maxDurationMinutes = maxDurationMinutes,
                ignoredTracks = ignoredTracks,
                ignoredArtists = ignoredArtists,
                discardIfStaleSwitch = false,
            )
        }
        return actions
    }

    private fun startSession(
        snapshot: PlaybackSnapshot,
        rawTitle: String,
        trackKey: String,
        nowMs: Long,
    ): ActiveSession {
        val cleanTitle = rawTitle.trim()
        val cleanArtist = sanitizeArtist(snapshot.artist)
        val artistKey = TrackNormalizer.artistKey(snapshot.artist)
        val albumKey = TrackNormalizer.albumKey(snapshot.album, snapshot.artist)
        val cleanAlbum = if (albumKey != null) snapshot.album?.trim() else null

        return ActiveSession(
            sessionId = nextSessionId++,
            sourcePackage = snapshot.sourcePackage,
            sourceAppName = snapshot.sourceAppName,
            title = cleanTitle,
            artist = cleanArtist,
            album = cleanAlbum,
            trackKey = trackKey,
            artistKey = artistKey,
            albumKey = albumKey,
            trackDurationMs = snapshot.durationMs.coerceAtLeast(0L),
            sessionStartMs = nowMs,
            lastUpdatedMs = nowMs,
            lastIsPlaying = snapshot.isPlaying,
            previousPositionMs = snapshot.positionMs,
        )
    }

    private fun updateSessionMetadata(session: ActiveSession, rawTitle: String, snapshot: PlaybackSnapshot) {
        if (session.trackDurationMs <= 0L && snapshot.durationMs > 0L) {
            session.trackDurationMs = snapshot.durationMs
        }
        if (!session.alreadyQualified) {
            session.sourceAppName = snapshot.sourceAppName
            session.title = rawTitle.trim()
            session.artist = sanitizeArtist(snapshot.artist)
            if (session.albumKey == null) {
                val updatedAlbumKey = TrackNormalizer.albumKey(snapshot.album, snapshot.artist)
                if (updatedAlbumKey != null) {
                    session.albumKey = updatedAlbumKey
                    session.album = snapshot.album?.trim()
                }
            }
        }
    }

    private fun flushSession(
        session: ActiveSession,
        nowMs: Long,
        maxDurationMinutes: Int?,
        ignoredTracks: Set<String>,
        ignoredArtists: Set<String>,
        discardIfStaleSwitch: Boolean,
    ): List<TrackerAction> {
        if (discardIfStaleSwitch &&
            !session.alreadyQualified &&
            (nowMs - session.sessionStartMs) <= STALE_METADATA_DEBOUNCE_MS
        ) {
            return emptyList()
        }

        accrueActiveDuration(session, nowMs, maxDurationMinutes)
        if (!session.alreadyQualified &&
            PlayFilter.isIgnored(
                title = session.title,
                artist = session.artist,
                durationMs = session.trackDurationMs,
                maxDurationMinutes = maxDurationMinutes,
                ignoredTrackKeys = ignoredTracks,
                ignoredArtistKeys = ignoredArtists,
            )
        ) {
            return emptyList()
        }
        return evaluateAction(session, nowMs)
    }

    private fun accrueActiveDuration(
        session: ActiveSession,
        nowMs: Long,
        maxDurationMinutes: Int?,
    ) {
        if (session.lastIsPlaying) {
            val elapsedMs = (nowMs - session.lastUpdatedMs).coerceAtLeast(0L)
            val capMs = sessionDurationCapMs(session.trackDurationMs, maxDurationMinutes)
            val remainingAllowance = (capMs - session.activeListenedMs).coerceAtLeast(0L)
            session.activeListenedMs += minOf(elapsedMs, remainingAllowance)
        }
        session.lastUpdatedMs = nowMs
    }

    private fun evaluateAction(session: ActiveSession, nowMs: Long): List<TrackerAction> {
        val thresholdMs = thresholdMsFor(session.trackDurationMs)
        if (!session.alreadyQualified) {
            if (session.activeListenedMs < thresholdMs) return emptyList()
            session.alreadyQualified = true
            session.lastEmittedDurationMs = session.activeListenedMs
            return listOf(TrackerAction.RecordNewPlay(buildQualifiedEvent(session, nowMs)))
        }

        if (session.activeListenedMs > session.lastEmittedDurationMs) {
            session.lastEmittedDurationMs = session.activeListenedMs
            return listOf(
                TrackerAction.UpdatePlayDuration(
                    sessionId = session.sessionId,
                    listenedDurationMs = session.activeListenedMs,
                ),
            )
        }
        return emptyList()
    }

    private fun buildQualifiedEvent(session: ActiveSession, playedAtEpochMs: Long): QualifiedPlayEvent =
        QualifiedPlayEvent(
            sessionId = session.sessionId,
            playedAtEpochMs = playedAtEpochMs,
            title = session.title,
            artist = session.artist,
            album = session.album,
            trackKey = session.trackKey,
            artistKey = session.artistKey,
            albumKey = session.albumKey,
            sourcePackage = session.sourcePackage,
            sourceAppName = session.sourceAppName,
            listenedDurationMs = session.activeListenedMs,
            trackDurationMs = session.trackDurationMs,
        )

    private fun thresholdMsFor(durationMs: Long): Long =
        if (durationMs > 0L) minOf(MAX_QUALIFY_THRESHOLD_MS, durationMs / 2L) else MAX_QUALIFY_THRESHOLD_MS

    private fun sessionDurationCapMs(trackDurationMs: Long, maxDurationMinutes: Int?): Long {
        val baseCapMs = maxOf(trackDurationMs, DEFAULT_RUNAWAY_CAP_MS)
        val configuredCapMs = maxDurationMinutes?.takeIf { it > 0 }?.let { it.toLong() * 60_000L }
        return if (configuredCapMs != null) minOf(baseCapMs, configuredCapMs) else baseCapMs
    }

    private fun sanitizeArtist(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        return if (trimmed.isEmpty() || trimmed.equals("<unknown>", ignoreCase = true)) {
            "Unknown Artist"
        } else {
            trimmed
        }
    }

    private companion object {
        const val MAX_QUALIFY_THRESHOLD_MS = 30_000L
        const val DEFAULT_RUNAWAY_CAP_MS = 30L * 60_000L
        const val STALE_METADATA_DEBOUNCE_MS = 1_500L
        const val LOOP_PREVIOUS_MIN_POSITION_MS = 30_000L
        const val LOOP_RESTART_MAX_POSITION_MS = 10_000L
    }
}
