package com.zuraruldev.mikusongstracker.ui.wrapped

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Environment
import android.os.Looper
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import com.zuraruldev.mikusongstracker.data.db.AppBreakdownRow
import com.zuraruldev.mikusongstracker.data.db.RankedAlbum
import com.zuraruldev.mikusongstracker.data.db.RankedArtist
import com.zuraruldev.mikusongstracker.data.db.RankedSong
import com.zuraruldev.mikusongstracker.data.wrapped.WrappedData
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PosterRendererTest {
    private lateinit var context: Application

    @Before
    fun setup() {
        clearFileProviderPathCache()
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        clearFileProviderPathCache()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    private fun clearFileProviderPathCache() {
        // Robolectric assigns a fresh temp dataDir per test while keeping static sCache alive in the sandbox.
        val cacheField = FileProvider::class.java.getDeclaredField("sCache").apply {
            isAccessible = true
        }
        (cacheField.get(null) as? MutableMap<*, *>)?.clear()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun renders1080x1920BitmapForFullWrappedData() {
        val banner = Bitmap.createBitmap(400, 800, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(57, 197, 187))
        }
        val topFive = listOf(
            RankedSong("mesmerizer|32ki", "Mesmerizer", "32ki", "Mesmerizer Single", 64, 11_520_000L, null),
            RankedSong("machine love|jamie paige", "Machine Love", "Jamie Paige", "Constant Companions", 48, 9_120_000L, null),
            RankedSong("monitoring|deco*27", "Monitoring", "DECO*27", "TRANSFORM", 37, 6_840_000L, null),
            RankedSong("tell your world|kz", "Tell Your World", "kz(livetune)", "Re:Dial", 29, 5_520_000L, null),
            RankedSong("world is mine|ryo", "World is Mine", "ryo (supercell)", "supercell", 21, 4_200_000L, null),
        )
        val data = WrappedData(
            year = 2026,
            totalDurationMs = 95_040_000L,
            totalSongs = 412,
            uniqueSongs = 118,
            uniqueArtists = 39,
            topSong = topFive.first(),
            topFiveSongs = topFive,
            topArtist = RankedArtist("32ki", "32ki", 98, 18_400_000L, null),
            topAlbum = RankedAlbum("constant companions|jamie paige", "Constant Companions", "Jamie Paige", 74, 13_800_000L, null),
            appBreakdown = listOf(
                AppBreakdownRow("com.heytap.music", "Music Player", 210, 48_000_000L),
                AppBreakdownRow("com.spotify.music", "Spotify", 132, 31_000_000L),
                AppBreakdownRow("com.google.android.apps.youtube.music", "YT Music", 70, 16_040_000L),
            ),
        )

        val result = PosterRenderer.renderPosterBitmap(data = data, mikuBanner = banner)
        try {
            assertEquals(1080, result.width)
            assertEquals(1920, result.height)
            assertEquals(Bitmap.Config.ARGB_8888, result.config)

            var opaqueSampleCount = 0
            var distinctColors = HashSet<Int>()
            for (y in 40 until result.height step 80) {
                for (x in 40 until result.width step 80) {
                    val pixel = result.getPixel(x, y)
                    if (Color.alpha(pixel) > 0) {
                        opaqueSampleCount++
                    }
                    distinctColors.add(pixel)
                }
            }
            assertTrue("Expected non-transparent pixels across poster", opaqueSampleCount > 50)
            assertTrue("Expected cards and text regions to render multiple colors", distinctColors.size >= 3)
        } finally {
            result.recycle()
            banner.recycle()
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun rendersPosterGracefullyWhenAlbumAndArtMissing() {
        val singleSong = RankedSong(
            trackKey = "very long track|unknown artist",
            title = "A Very Long Downloaded MP3 Title Without Album Tags That Should Ellipsize Cleanly On Canvas",
            artist = "Independent Vocaloid Producer With Long Name",
            album = null,
            playCount = 12,
            totalDurationMs = 2_400_000L,
            artFilePath = null,
        )
        val data = WrappedData(
            year = 2026,
            totalDurationMs = 2_400_000L,
            totalSongs = 12,
            uniqueSongs = 1,
            uniqueArtists = 1,
            topSong = singleSong,
            topFiveSongs = listOf(singleSong),
            topArtist = RankedArtist("independent", singleSong.artist, 12, 2_400_000L, null),
            topAlbum = null,
            appBreakdown = listOf(
                AppBreakdownRow("com.heytap.music", "Music Player", 12, 2_400_000L),
            ),
        )

        val result = PosterRenderer.renderPosterBitmap(data = data, mikuBanner = null)
        try {
            assertEquals(1080, result.width)
            assertEquals(1920, result.height)
            assertEquals(Bitmap.Config.ARGB_8888, result.config)
            assertTrue(Color.alpha(result.getPixel(540, 960)) > 0)
        } finally {
            result.recycle()
        }
    }

    @Test
    fun createSharePosterUriWritesPngAndReturnsFileProviderUri() = runTest {
        val poster = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(14, 21, 19))
        }
        try {
            val uri = PosterRenderer.createSharePosterUri(context, poster, 2026)

            assertEquals("content", uri.scheme)
            assertEquals("${context.packageName}.fileprovider", uri.authority)
            assertTrue(uri.path?.contains("shared_posters") == true)

            val shareDir = File(context.cacheDir, "shared_posters")
            val pngFiles = shareDir.listFiles { file -> file.extension == "png" }.orEmpty()
            assertTrue("Expected PNG file in shared_posters", pngFiles.isNotEmpty())
            val decoded = BitmapFactory.decodeFile(pngFiles.first().absolutePath)
            assertNotNull(decoded)
            assertEquals(1080, decoded?.width)
            assertEquals(1920, decoded?.height)
            decoded?.recycle()
        } finally {
            poster.recycle()
        }
    }

    @Test
    @Config(sdk = [28])
    fun savePosterToGalleryWritesToExternalPicturesOnApi28WithoutStoragePermission() = runTest {
        val poster = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(14, 21, 19))
        }
        try {
            val uri = PosterRenderer.savePosterToGallery(context, poster, 2025)
            assertEquals("content", uri.scheme)
            assertEquals("${context.packageName}.fileprovider", uri.authority)

            val expectedDir = File(
                context.getExternalFilesDir(Environment.DIRECTORY_PICTURES),
                "MikuSongsTracker",
            )
            val savedFiles = expectedDir.listFiles { file -> file.extension == "png" }.orEmpty()
            assertTrue("Expected saved PNG in Pictures/MikuSongsTracker", savedFiles.isNotEmpty())
        } finally {
            poster.recycle()
        }
    }

    @Test
    @Config(sdk = [34])
    fun savePosterToGalleryInsertsIntoMediaStoreOnApi34() = runTest {
        val poster = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(14, 21, 19))
        }
        try {
            val uri = PosterRenderer.savePosterToGallery(context, poster, 2026)
            assertEquals("content", uri.scheme)
            assertTrue(uri.toString().contains("media") || uri.authority == "media")
        } finally {
            poster.recycle()
        }
    }
}
