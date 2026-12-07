package com.zuraruldev.mikusongstracker.domain

import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackSessionTrackerTest {
    private fun createTracker(
        maxDurationMinutes: () -> Int? = { 20 },
        ignoredTracks: () -> Set<String> = { emptySet() },
        ignoredArtists: () -> Set<String> = { emptySet() },
    ): PlaybackSessionTracker =
        PlaybackSessionTracker(
            maxDurationProvider = maxDurationMinutes,
            ignoredTracksProvider = ignoredTracks,
            ignoredArtistsProvider = ignoredArtists,
        )

    private fun snapshot(
        pkg: String = "com.spotify.music",
        appName: String = "Spotify",
        title: String? = "World Is Mine",
        artist: String? = "ryo",
        album: String? = "supercell",
        durationMs: Long = 240_000L,
        positionMs: Long = 0L,
        isPlaying: Boolean = true,
    ): PlaybackSnapshot =
        PlaybackSnapshot(
            sourcePackage = pkg,
            sourceAppName = appName,
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            positionMs = positionMs,
            isPlaying = isPlaying,
        )

    @Test
    fun countsShortTrackAtFiftyPercent() {
        val tracker = createTracker()
        assertTrue(tracker.onSnapshot(snapshot(durationMs = 40_000L, positionMs = 0L), 0L).isEmpty())
        assertTrue(tracker.onSnapshot(snapshot(durationMs = 40_000L, positionMs = 19_000L), 19_000L).isEmpty())

        val actions = tracker.onSnapshot(snapshot(durationMs = 40_000L, positionMs = 20_000L), 20_000L)
        assertEquals(1, actions.size)
        val record = actions.single() as TrackerAction.RecordNewPlay
        assertEquals(20_000L, record.event.listenedDurationMs)
        assertEquals(40_000L, record.event.trackDurationMs)
    }

    @Test
    fun countsLongTrackAtThirtySeconds() {
        val tracker = createTracker()
        assertTrue(tracker.onSnapshot(snapshot(durationMs = 240_000L, positionMs = 0L), 0L).isEmpty())
        assertTrue(tracker.onSnapshot(snapshot(durationMs = 240_000L, positionMs = 29_000L), 29_000L).isEmpty())

        val actions = tracker.onSnapshot(snapshot(durationMs = 240_000L, positionMs = 30_000L), 30_000L)
        assertEquals(1, actions.size)
        val record = actions.single() as TrackerAction.RecordNewPlay
        assertEquals(30_000L, record.event.listenedDurationMs)
    }

    @Test
    fun zeroOrNegativeDurationRequires30Seconds() {
        val tracker = createTracker()

        assertTrue(tracker.onSnapshot(snapshot(pkg = "pkg.zero", durationMs = 0L, positionMs = 0L), 0L).isEmpty())
        assertTrue(tracker.onSnapshot(snapshot(pkg = "pkg.zero", durationMs = 0L, positionMs = 1_000L), 1_000L).isEmpty())
        assertTrue(tracker.onSnapshot(snapshot(pkg = "pkg.zero", durationMs = 0L, positionMs = 29_000L), 29_000L).isEmpty())
        val zeroActions = tracker.onSnapshot(snapshot(pkg = "pkg.zero", durationMs = 0L, positionMs = 30_000L), 30_000L)
        assertEquals(1, zeroActions.size)
        assertTrue(zeroActions.single() is TrackerAction.RecordNewPlay)

        assertTrue(tracker.onSnapshot(snapshot(pkg = "pkg.neg", durationMs = -1L, positionMs = 0L), 0L).isEmpty())
        assertTrue(tracker.onSnapshot(snapshot(pkg = "pkg.neg", durationMs = -1L, positionMs = 1_000L), 1_000L).isEmpty())
        assertTrue(tracker.onSnapshot(snapshot(pkg = "pkg.neg", durationMs = -1L, positionMs = 29_000L), 29_000L).isEmpty())
        val negActions = tracker.onSnapshot(snapshot(pkg = "pkg.neg", durationMs = -1L, positionMs = 30_000L), 30_000L)
        assertEquals(1, negActions.size)
        assertTrue(negActions.single() is TrackerAction.RecordNewPlay)
    }

    @Test
    fun pausedTimeDoesNotCountTowardThresholdOrHours() {
        val tracker = createTracker()

        assertTrue(tracker.onSnapshot(snapshot(positionMs = 0L, isPlaying = true), 0L).isEmpty())
        assertTrue(tracker.onSnapshot(snapshot(positionMs = 15_000L, isPlaying = false), 15_000L).isEmpty())
        assertTrue(tracker.onSnapshot(snapshot(positionMs = 15_000L, isPlaying = true), 75_000L).isEmpty())
        assertTrue(tracker.onSnapshot(snapshot(positionMs = 29_000L, isPlaying = true), 89_000L).isEmpty())

        val actions = tracker.onSnapshot(snapshot(positionMs = 30_000L, isPlaying = true), 90_000L)
        assertEquals(1, actions.size)
        val record = actions.single() as TrackerAction.RecordNewPlay
        assertEquals(30_000L, record.event.listenedDurationMs)
    }

    @Test
    fun sameTrackMetadataTicksDoNotDoubleCount() {
        val tracker = createTracker()
        tracker.onSnapshot(snapshot(positionMs = 0L, isPlaying = true), 0L)
        val firstQualify = tracker.onSnapshot(snapshot(positionMs = 30_000L, isPlaying = true), 30_000L)
        assertEquals(1, firstQualify.size)
        val sessionId = (firstQualify.single() as TrackerAction.RecordNewPlay).event.sessionId

        for (tick in 1..5) {
            val timeMs = 30_000L + tick * 5_000L
            val tickActions = tracker.onSnapshot(snapshot(positionMs = timeMs, isPlaying = true), timeMs)
            assertEquals(1, tickActions.size)
            val update = tickActions.single() as TrackerAction.UpdatePlayDuration
            assertEquals(sessionId, update.sessionId)
            assertEquals(timeMs, update.listenedDurationMs)
        }
    }

    @Test
    fun loopingSameTrackCountsSecondPlay() {
        val tracker = createTracker()
        tracker.onSnapshot(snapshot(durationMs = 200_000L, positionMs = 0L, isPlaying = true), 0L)
        val firstPlayActions = tracker.onSnapshot(snapshot(durationMs = 200_000L, positionMs = 30_000L, isPlaying = true), 30_000L)
        val firstEvent = (firstPlayActions.single() as TrackerAction.RecordNewPlay).event

        tracker.onSnapshot(snapshot(durationMs = 200_000L, positionMs = 180_000L, isPlaying = true), 180_000L)

        val loopActions = tracker.onSnapshot(snapshot(durationMs = 200_000L, positionMs = 2_000L, isPlaying = true), 202_000L)
        assertEquals(1, loopActions.size)
        val flushedFirst = loopActions.single() as TrackerAction.UpdatePlayDuration
        assertEquals(firstEvent.sessionId, flushedFirst.sessionId)
        assertEquals(202_000L, flushedFirst.listenedDurationMs)

        val secondPlayActions = tracker.onSnapshot(snapshot(durationMs = 200_000L, positionMs = 32_000L, isPlaying = true), 232_000L)
        assertEquals(1, secondPlayActions.size)
        val secondEvent = (secondPlayActions.single() as TrackerAction.RecordNewPlay).event
        assertTrue(secondEvent.sessionId != firstEvent.sessionId)
        assertEquals(30_000L, secondEvent.listenedDurationMs)
    }

    @Test
    fun qualifyingAcrossNewYearBoundaryUsesQualificationTimestamp() {
        val tracker = createTracker()
        val zone = ZoneId.systemDefault()
        val startMs = LocalDateTime.of(2026, 12, 31, 23, 59, 40).atZone(zone).toInstant().toEpochMilli()
        val qualifyMs = LocalDateTime.of(2027, 1, 1, 0, 0, 10).atZone(zone).toInstant().toEpochMilli()

        assertTrue(tracker.onSnapshot(snapshot(durationMs = 240_000L, positionMs = 0L), startMs).isEmpty())

        val actions = tracker.onSnapshot(snapshot(durationMs = 240_000L, positionMs = 30_000L), qualifyMs)
        assertEquals(1, actions.size)
        val event = (actions.single() as TrackerAction.RecordNewPlay).event
        assertEquals(qualifyMs, event.playedAtEpochMs)
        assertEquals(2027, java.time.Instant.ofEpochMilli(event.playedAtEpochMs).atZone(zone).year)
    }

    @Test
    fun capsRunawayDurationIfPlayerFreezesInPlayingState() {
        val threeHoursMs = 3L * 60L * 60_000L

        val unboundedTracker = createTracker(maxDurationMinutes = { null })
        unboundedTracker.onSnapshot(snapshot(durationMs = 240_000L, positionMs = 0L, isPlaying = true), 0L)
        val firstPlay = unboundedTracker.onSnapshot(snapshot(durationMs = 240_000L, positionMs = 30_000L, isPlaying = true), 30_000L)
        val sessionId = (firstPlay.single() as TrackerAction.RecordNewPlay).event.sessionId
        val flushedNoLimit = unboundedTracker.flushAll(30_000L + threeHoursMs)
        assertEquals(1, flushedNoLimit.size)
        val updateNoLimit = flushedNoLimit.single() as TrackerAction.UpdatePlayDuration
        assertEquals(sessionId, updateNoLimit.sessionId)
        assertEquals(30L * 60_000L, updateNoLimit.listenedDurationMs)

        val limitedTracker = createTracker(maxDurationMinutes = { 20 })
        limitedTracker.onSnapshot(snapshot(durationMs = 240_000L, positionMs = 0L, isPlaying = true), 0L)
        limitedTracker.onSnapshot(snapshot(durationMs = 240_000L, positionMs = 30_000L, isPlaying = true), 30_000L)
        val flushedLimited = limitedTracker.flushAll(30_000L + threeHoursMs)
        assertEquals(1, flushedLimited.size)
        val updateLimited = flushedLimited.single() as TrackerAction.UpdatePlayDuration
        assertEquals(20L * 60_000L, updateLimited.listenedDurationMs)
    }

    @Test
    fun unreportedDurationStopsAccruingPastMaxDurationMinutes() {
        val tracker = createTracker(maxDurationMinutes = { 20 })
        tracker.onSnapshot(snapshot(durationMs = 0L, positionMs = 0L, isPlaying = true), 0L)
        val qualified = tracker.onSnapshot(snapshot(durationMs = 0L, positionMs = 30_000L, isPlaying = true), 30_000L)
        assertEquals(1, qualified.size)

        val atCap = tracker.onSnapshot(snapshot(durationMs = 0L, positionMs = 25L * 60_000L, isPlaying = true), 25L * 60_000L)
        assertEquals(1, atCap.size)
        assertEquals(20L * 60_000L, (atCap.single() as TrackerAction.UpdatePlayDuration).listenedDurationMs)

        val pastCap = tracker.onSnapshot(snapshot(durationMs = 0L, positionMs = 35L * 60_000L, isPlaying = true), 35L * 60_000L)
        assertTrue(pastCap.isEmpty())
    }

    @Test
    fun staleMetadataDebounceDiscardsTransientTrackWithoutBleedingTime() {
        val tracker = createTracker()
        assertTrue(
            tracker.onSnapshot(
                snapshot(title = "Previous Song", durationMs = 20_000L, positionMs = 0L, isPlaying = true),
                0L,
            ).isEmpty(),
        )
        assertTrue(
            tracker.onSnapshot(
                snapshot(title = "New Song", durationMs = 40_000L, positionMs = 0L, isPlaying = true),
                1_000L,
            ).isEmpty(),
        )
        assertTrue(
            tracker.onSnapshot(
                snapshot(title = "New Song", durationMs = 40_000L, positionMs = 19_000L, isPlaying = true),
                20_000L,
            ).isEmpty(),
        )
        val qualified = tracker.onSnapshot(
            snapshot(title = "New Song", durationMs = 40_000L, positionMs = 20_000L, isPlaying = true),
            21_000L,
        )
        assertEquals(1, qualified.size)
        val event = (qualified.single() as TrackerAction.RecordNewPlay).event
        assertEquals("New Song", event.title)
        assertEquals(20_000L, event.listenedDurationMs)
    }

    @Test
    fun separatePackagesMaintainIndependentSessions() {
        val tracker = createTracker()
        tracker.onSnapshot(snapshot(pkg = "com.spotify.music", title = "Song A", durationMs = 40_000L), 0L)
        tracker.onSnapshot(snapshot(pkg = "com.android.music", title = "Song B", durationMs = 60_000L), 5_000L)

        val spotifyQualify = tracker.onSnapshot(snapshot(pkg = "com.spotify.music", title = "Song A", durationMs = 40_000L), 20_000L)
        assertEquals(1, spotifyQualify.size)
        assertEquals("Song A", (spotifyQualify.single() as TrackerAction.RecordNewPlay).event.title)

        val removedSpotify = tracker.onSessionRemoved("com.spotify.music", 25_000L)
        assertEquals(1, removedSpotify.size)
        assertEquals(25_000L, (removedSpotify.single() as TrackerAction.UpdatePlayDuration).listenedDurationMs)

        val localQualify = tracker.onSnapshot(snapshot(pkg = "com.android.music", title = "Song B", durationMs = 60_000L), 35_000L)
        assertEquals(1, localQualify.size)
        assertEquals("Song B", (localQualify.single() as TrackerAction.RecordNewPlay).event.title)
        assertEquals(30_000L, (localQualify.single() as TrackerAction.RecordNewPlay).event.listenedDurationMs)
    }

    @Test
    fun switchingToAdFlushesQualifiedSongWithoutRecordingAd() {
        val tracker = createTracker()
        tracker.onSnapshot(snapshot(title = "Real Song", durationMs = 200_000L, positionMs = 0L), 0L)
        val qualified = tracker.onSnapshot(snapshot(title = "Real Song", durationMs = 200_000L, positionMs = 30_000L), 30_000L)
        val sessionId = (qualified.single() as TrackerAction.RecordNewPlay).event.sessionId

        val adSwitch = tracker.onSnapshot(snapshot(title = "Advertisement", artist = "", durationMs = 30_000L, positionMs = 0L), 45_000L)
        assertEquals(1, adSwitch.size)
        val flushed = adSwitch.single() as TrackerAction.UpdatePlayDuration
        assertEquals(sessionId, flushed.sessionId)
        assertEquals(45_000L, flushed.listenedDurationMs)

        assertTrue(tracker.onSnapshot(snapshot(title = "Advertisement", artist = "", durationMs = 30_000L, positionMs = 30_000L), 75_000L).isEmpty())
        assertTrue(tracker.flushAll(90_000L).isEmpty())
    }
}
