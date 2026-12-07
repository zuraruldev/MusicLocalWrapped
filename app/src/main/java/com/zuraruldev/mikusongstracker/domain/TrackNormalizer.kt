package com.zuraruldev.mikusongstracker.domain

import java.util.Locale

/**
 * Normalizes track, artist, and album metadata into canonical lowercase grouping keys
 * so the same song played across multiple apps combines cleanly.
 */
object TrackNormalizer {
    private val WHITESPACE_REGEX = Regex("\\s+")
    private val BLANK_ALBUM_VALUES = setOf("unknown", "unknown album", "<unknown>")
    private val BLANK_ARTIST_VALUES = setOf("<unknown>", "unknown artist")

    fun normalizeSegment(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return raw.trim().replace(WHITESPACE_REGEX, " ").lowercase(Locale.ROOT)
    }

    fun trackKey(title: String, artist: String?): String =
        "${normalizeSegment(title)}|${artistKey(artist)}"

    fun artistKey(artist: String?): String {
        val normalized = normalizeSegment(artist)
        return if (normalized.isEmpty() || normalized in BLANK_ARTIST_VALUES) {
            "unknown artist"
        } else {
            normalized
        }
    }

    fun albumKey(album: String?, artist: String?): String? {
        val normalizedAlbum = normalizeSegment(album)
        if (normalizedAlbum.isEmpty() || normalizedAlbum in BLANK_ALBUM_VALUES) {
            return null
        }
        return "$normalizedAlbum|${artistKey(artist)}"
    }
}
