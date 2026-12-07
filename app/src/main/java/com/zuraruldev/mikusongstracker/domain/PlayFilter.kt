package com.zuraruldev.mikusongstracker.domain

/**
 * Filters non-music playback (blank metadata, short clips, ad placeholders, long podcasts/videos,
 * and user-ignored tracks or artists) before sessions are created or counted.
 */
object PlayFilter {
    private const val MIN_DURATION_MS = 15_000L
    private val AD_TITLES = setOf("advertisement", "spotify")
    private val AD_ARTISTS = setOf("", "spotify", "<unknown>", "unknown artist")

    fun isIgnored(
        title: String?,
        artist: String?,
        durationMs: Long,
        maxDurationMinutes: Int?,
        ignoredTrackKeys: Set<String>,
        ignoredArtistKeys: Set<String>,
    ): Boolean {
        if (title.isNullOrBlank()) return true
        val normalizedTitle = TrackNormalizer.normalizeSegment(title)
        if (normalizedTitle.isEmpty()) return true
        if (durationMs in 1L until MIN_DURATION_MS) return true
        if (maxDurationMinutes != null && maxDurationMinutes > 0) {
            val maxDurationMs = maxDurationMinutes.toLong() * 60_000L
            if (durationMs > maxDurationMs) return true
        }

        val normalizedArtist = TrackNormalizer.normalizeSegment(artist)
        if (normalizedTitle in AD_TITLES && normalizedArtist in AD_ARTISTS) {
            return true
        }

        val trackKey = TrackNormalizer.trackKey(title, artist)
        val artistKey = TrackNormalizer.artistKey(artist)
        return trackKey in ignoredTrackKeys || artistKey in ignoredArtistKeys
    }
}
