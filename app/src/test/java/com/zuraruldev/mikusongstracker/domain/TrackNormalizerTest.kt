package com.zuraruldev.mikusongstracker.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackNormalizerTest {
    @Test
    fun matchesAcrossCaseAndExtraSpaces() {
        assertEquals(
            TrackNormalizer.trackKey("  Riptide ", "Vance   Joy"),
            TrackNormalizer.trackKey("riptide", "vance joy"),
        )
        assertEquals("hello world", TrackNormalizer.normalizeSegment("  Hello\t  World \n "))
        assertEquals("", TrackNormalizer.normalizeSegment(null))
    }

    @Test
    fun blankAlbumReturnsNullKey() {
        assertNull(TrackNormalizer.albumKey("", "starrducc"))
        assertNull(TrackNormalizer.albumKey("   ", "starrducc"))
        assertNull(TrackNormalizer.albumKey(null, "starrducc"))
        assertNull(TrackNormalizer.albumKey("<unknown>", "starrducc"))
        assertNull(TrackNormalizer.albumKey("Unknown Album", "starrducc"))
        assertNull(TrackNormalizer.albumKey("unknown", "starrducc"))

        val validAlbumKey = TrackNormalizer.albumKey("Constant Companions", "Jamie Paige")
        assertNotNull(validAlbumKey)
        assertEquals("constant companions|jamie paige", validAlbumKey)
    }

    @Test
    fun blankArtistFallsBackCleanly() {
        assertEquals("unknown artist", TrackNormalizer.artistKey(""))
        assertEquals("unknown artist", TrackNormalizer.artistKey("   "))
        assertEquals("unknown artist", TrackNormalizer.artistKey(null))
        assertTrue(TrackNormalizer.trackKey("Indila - love story", "").isNotBlank())
    }
}
