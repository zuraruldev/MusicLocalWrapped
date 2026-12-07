package com.zuraruldev.mikusongstracker.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayFilterTest {
    @Test
    fun rejectsBlankTitleAndSub15SecondClips() {
        assertTrue(
            PlayFilter.isIgnored(
                title = null,
                artist = "Artist",
                durationMs = 180_000L,
                maxDurationMinutes = 20,
                ignoredTrackKeys = emptySet(),
                ignoredArtistKeys = emptySet(),
            ),
        )
        assertTrue(
            PlayFilter.isIgnored(
                title = "   ",
                artist = "Artist",
                durationMs = 180_000L,
                maxDurationMinutes = 20,
                ignoredTrackKeys = emptySet(),
                ignoredArtistKeys = emptySet(),
            ),
        )
        assertTrue(
            PlayFilter.isIgnored(
                title = "Quick Skip",
                artist = "Artist",
                durationMs = 14_999L,
                maxDurationMinutes = 20,
                ignoredTrackKeys = emptySet(),
                ignoredArtistKeys = emptySet(),
            ),
        )
        assertFalse(
            PlayFilter.isIgnored(
                title = "Short Song",
                artist = "Artist",
                durationMs = 15_000L,
                maxDurationMinutes = 20,
                ignoredTrackKeys = emptySet(),
                ignoredArtistKeys = emptySet(),
            ),
        )
        assertFalse(
            PlayFilter.isIgnored(
                title = "Unreported Duration Track",
                artist = "Artist",
                durationMs = 0L,
                maxDurationMinutes = 20,
                ignoredTrackKeys = emptySet(),
                ignoredArtistKeys = emptySet(),
            ),
        )
        assertFalse(
            PlayFilter.isIgnored(
                title = "Negative Duration Track",
                artist = "Artist",
                durationMs = -1L,
                maxDurationMinutes = 20,
                ignoredTrackKeys = emptySet(),
                ignoredArtistKeys = emptySet(),
            ),
        )
    }

    @Test
    fun rejectsSpotifyAdPlaceholders() {
        assertTrue(
            PlayFilter.isIgnored(
                title = "Advertisement",
                artist = "",
                durationMs = 30_000L,
                maxDurationMinutes = 20,
                ignoredTrackKeys = emptySet(),
                ignoredArtistKeys = emptySet(),
            ),
        )
        assertTrue(
            PlayFilter.isIgnored(
                title = "Spotify",
                artist = "",
                durationMs = 30_000L,
                maxDurationMinutes = 20,
                ignoredTrackKeys = emptySet(),
                ignoredArtistKeys = emptySet(),
            ),
        )
        assertTrue(
            PlayFilter.isIgnored(
                title = "  advertisement  ",
                artist = null,
                durationMs = 30_000L,
                maxDurationMinutes = 20,
                ignoredTrackKeys = emptySet(),
                ignoredArtistKeys = emptySet(),
            ),
        )
        assertFalse(
            PlayFilter.isIgnored(
                title = "Spotify",
                artist = "Real Artist",
                durationMs = 180_000L,
                maxDurationMinutes = 20,
                ignoredTrackKeys = emptySet(),
                ignoredArtistKeys = emptySet(),
            ),
        )
    }

    @Test
    fun enforcesConfigurableLongTrackPodcastLimit() {
        assertTrue(
            PlayFilter.isIgnored(
                title = "Long Podcast Episode",
                artist = "Podcast",
                durationMs = 21 * 60_000L,
                maxDurationMinutes = 20,
                ignoredTrackKeys = emptySet(),
                ignoredArtistKeys = emptySet(),
            ),
        )
        assertFalse(
            PlayFilter.isIgnored(
                title = "Exact 20 Minute Track",
                artist = "Artist",
                durationMs = 20 * 60_000L,
                maxDurationMinutes = 20,
                ignoredTrackKeys = emptySet(),
                ignoredArtistKeys = emptySet(),
            ),
        )
        assertFalse(
            PlayFilter.isIgnored(
                title = "Long Podcast Episode",
                artist = "Podcast",
                durationMs = 21 * 60_000L,
                maxDurationMinutes = null,
                ignoredTrackKeys = emptySet(),
                ignoredArtistKeys = emptySet(),
            ),
        )
    }

    @Test
    fun rejectsUserIgnoredTrackAndArtist() {
        val ignoredTracks = setOf(TrackNormalizer.trackKey("Riptide", "Vance Joy"))
        val ignoredArtists = setOf(TrackNormalizer.artistKey("Some Podcast"))

        assertTrue(
            PlayFilter.isIgnored(
                title = "  Riptide ",
                artist = "VANCE   JOY",
                durationMs = 204_000L,
                maxDurationMinutes = 20,
                ignoredTrackKeys = ignoredTracks,
                ignoredArtistKeys = emptySet(),
            ),
        )
        assertTrue(
            PlayFilter.isIgnored(
                title = "Episode 42",
                artist = "  some   podcast ",
                durationMs = 300_000L,
                maxDurationMinutes = 20,
                ignoredTrackKeys = emptySet(),
                ignoredArtistKeys = ignoredArtists,
            ),
        )
        assertFalse(
            PlayFilter.isIgnored(
                title = "World Is Mine",
                artist = "ryo (supercell)",
                durationMs = 253_000L,
                maxDurationMinutes = 20,
                ignoredTrackKeys = ignoredTracks,
                ignoredArtistKeys = ignoredArtists,
            ),
        )
    }
}
