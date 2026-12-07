package com.zuraruldev.mikusongstracker.tracking

import android.graphics.Bitmap
import android.media.MediaMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MediaTrackingServiceTest {

    @Test
    fun firstNonBlankStringSkipsEmptyAndWhitespaceValues() {
        val metadata = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, "")
            .putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, "  World is Mine  ")
            .putString(MediaMetadata.METADATA_KEY_ARTIST, "   ")
            .putString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST, "")
            .putString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, " ryo ")
            .putString(MediaMetadata.METADATA_KEY_ALBUM, "  ")
            .putString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI, "")
            .putString(MediaMetadata.METADATA_KEY_ART_URI, "   ")
            .putString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI, "https://example.com/art.png")
            .build()

        assertEquals(
            "World is Mine",
            metadata.firstNonBlankString(
                MediaMetadata.METADATA_KEY_TITLE,
                MediaMetadata.METADATA_KEY_DISPLAY_TITLE,
            ),
        )
        assertEquals(
            "ryo",
            metadata.firstNonBlankString(
                MediaMetadata.METADATA_KEY_ARTIST,
                MediaMetadata.METADATA_KEY_ALBUM_ARTIST,
                MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE,
            ),
        )
        assertNull(metadata.firstNonBlankString(MediaMetadata.METADATA_KEY_ALBUM))
        assertEquals("https://example.com/art.png", extractArtUri(metadata))

        val nullMetadata: MediaMetadata? = null
        assertNull(nullMetadata.firstNonBlankString(MediaMetadata.METADATA_KEY_TITLE))
    }

    @Test
    fun cachePendingArtMetadataRefreshesNotificationLargeIconWhenInlineBitmapNull() {
        val staleBitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        val settledBitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        val inlineBitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        val cache = linkedMapOf<String, PendingArtSource>()
        val trackKey = "world is mine|ryo"

        val metadataWithoutInline = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, "World is Mine")
            .build()

        // First callback captures a stale notification icon at track switch.
        cachePendingArtMetadata(
            cache = cache,
            trackKey = trackKey,
            metadata = metadataWithoutInline,
            fetchNotificationIcon = { staleBitmap },
        )
        assertSame(staleBitmap, cache[trackKey]?.notificationLargeIcon)

        // Subsequent callback refreshes notificationLargeIcon instead of locking onto staleBitmap.
        cachePendingArtMetadata(
            cache = cache,
            trackKey = trackKey,
            metadata = metadataWithoutInline,
            fetchNotificationIcon = { settledBitmap },
        )
        assertSame(settledBitmap, cache[trackKey]?.notificationLargeIcon)

        // If a later lookup returns null, keep the previously captured non-null notification icon.
        cachePendingArtMetadata(
            cache = cache,
            trackKey = trackKey,
            metadata = metadataWithoutInline,
            fetchNotificationIcon = { null },
        )
        assertSame(settledBitmap, cache[trackKey]?.notificationLargeIcon)

        // Once inlineBitmap arrives, inline art takes over and notificationLargeIcon clears.
        val metadataWithInline = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, "World is Mine")
            .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, inlineBitmap)
            .build()
        cachePendingArtMetadata(
            cache = cache,
            trackKey = trackKey,
            metadata = metadataWithInline,
            fetchNotificationIcon = { error("Should not fetch notification icon when inline art exists") },
        )
        assertSame(inlineBitmap, cache[trackKey]?.inlineBitmap)
        assertNull(cache[trackKey]?.notificationLargeIcon)
    }

    @Test
    fun resolveArtSourceForNewPlayRefreshesActiveTrackNotificationIconAndSkipsFlushedTracks() {
        val staleBitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        val settledBitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        val inlineBitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        val trackKey = "mesmerizer|32ki"
        val metadata = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, "Mesmerizer")
            .build()

        // Case 1: Active track with inlineBitmap == null && artUri == null refreshes from settled notification.
        val activeCache = linkedMapOf(
            trackKey to PendingArtSource(
                inlineBitmap = null,
                notificationLargeIcon = staleBitmap,
                artUri = null,
            ),
        )
        val resolvedActive = resolveArtSourceForNewPlay(
            cache = activeCache,
            trackKey = trackKey,
            metadataFallback = metadata,
            fallbackTrackKey = trackKey,
            fetchNotificationIcon = { settledBitmap },
        )
        assertNotNull(resolvedActive)
        assertSame(settledBitmap, resolvedActive?.notificationLargeIcon)
        assertNull(activeCache[trackKey])

        // Case 2: Falls back to cached notification icon when fresh lookup returns null.
        val fallbackCache = linkedMapOf(
            trackKey to PendingArtSource(
                inlineBitmap = null,
                notificationLargeIcon = staleBitmap,
                artUri = null,
            ),
        )
        val resolvedFallback = resolveArtSourceForNewPlay(
            cache = fallbackCache,
            trackKey = trackKey,
            metadataFallback = metadata,
            fallbackTrackKey = trackKey,
            fetchNotificationIcon = { null },
        )
        assertSame(staleBitmap, resolvedFallback?.notificationLargeIcon)

        // Case 3: Inline bitmap and pure artUri entries do not overwrite with notification icons.
        val inlineCache = linkedMapOf(
            trackKey to PendingArtSource(
                inlineBitmap = inlineBitmap,
                notificationLargeIcon = null,
                artUri = null,
            ),
        )
        val resolvedInline = resolveArtSourceForNewPlay(
            cache = inlineCache,
            trackKey = trackKey,
            metadataFallback = metadata,
            fallbackTrackKey = trackKey,
            fetchNotificationIcon = { error("Should not query notification icon when inline art is cached") },
        )
        assertSame(inlineBitmap, resolvedInline?.inlineBitmap)

        val uriOnlyCache = linkedMapOf(
            trackKey to PendingArtSource(
                inlineBitmap = null,
                notificationLargeIcon = null,
                artUri = "https://example.com/cover.jpg",
            ),
        )
        val resolvedUri = resolveArtSourceForNewPlay(
            cache = uriOnlyCache,
            trackKey = trackKey,
            metadataFallback = metadata,
            fallbackTrackKey = trackKey,
            fetchNotificationIcon = { error("Should not query notification icon when only artUri is cached") },
        )
        assertEquals("https://example.com/cover.jpg", resolvedUri?.artUri)
        assertNull(resolvedUri?.notificationLargeIcon)

        // Case 4: Flushed previous track during skip (fallbackTrackKey != trackKey) keeps cached icon without querying next track's notification.
        val flushedCache = linkedMapOf(
            trackKey to PendingArtSource(
                inlineBitmap = null,
                notificationLargeIcon = staleBitmap,
                artUri = null,
            ),
        )
        val resolvedFlushed = resolveArtSourceForNewPlay(
            cache = flushedCache,
            trackKey = trackKey,
            metadataFallback = metadata,
            fallbackTrackKey = "next song|other artist",
            fetchNotificationIcon = { error("Should not query active notification for an already-switched track") },
        )
        assertSame(staleBitmap, resolvedFlushed?.notificationLargeIcon)
    }
}
