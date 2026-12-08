package com.zuraruldev.mikusongstracker.data.art

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.zuraruldev.mikusongstracker.data.db.MikuDatabase
import com.zuraruldev.mikusongstracker.data.db.StatsDao
import com.zuraruldev.mikusongstracker.domain.TrackNormalizer
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import java.io.File
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CoverArtRepositoryTest {
    private lateinit var context: Context
    private lateinit var db: MikuDatabase
    private lateinit var statsDao: StatsDao

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, MikuDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        statsDao = db.statsDao()
        File(context.filesDir, "art").deleteRecursively()
    }

    @After
    fun tearDown() {
        File(context.filesDir, "art").deleteRecursively()
        db.close()
    }

    @Test
    fun tier1InlineBitmapDownscalesAndCachesForTrackAndAlbum() = runTest {
        val repository = CoverArtRepository(
            context = context,
            statsDao = statsDao,
            remoteFetcher = RecordingRemoteArtFetcher { null },
        )
        val trackKey = TrackNormalizer.trackKey("Mesmerizer", "32ki")
        val albumKey = requireNotNull(TrackNormalizer.albumKey("Vocaloid Hits", "32ki"))
        val largeBitmap = Bitmap.createBitmap(1200, 1200, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.CYAN)
        }

        val savedPath = repository.cacheArtIfNeeded(
            CoverArtRequest(
                trackKey = trackKey,
                albumKey = albumKey,
                inlineBitmap = largeBitmap,
                notificationLargeIcon = null,
                artUri = null,
                title = "Mesmerizer",
                artist = "32ki",
            ),
        )

        assertNotNull(savedPath)
        val savedFile = File(requireNotNull(savedPath))
        assertTrue(savedFile.exists())
        assertTrue(savedFile.parentFile == repository.artDirectory())
        assertTrue(savedFile.name.endsWith(".webp"))

        val decoded = BitmapFactory.decodeFile(savedPath)
        assertNotNull(decoded)
        assertTrue("Expected width <= 1024, was ${decoded.width}", decoded.width <= 1024)
        assertTrue("Expected height <= 1024, was ${decoded.height}", decoded.height <= 1024)
        assertEquals(1024, decoded.width)
        assertEquals(1024, decoded.height)

        val trackCache = statsDao.getArtCache(trackKey)
        val albumCache = statsDao.getArtCache(albumKey)
        assertNotNull(trackCache)
        assertNotNull(albumCache)
        assertEquals(savedPath, trackCache?.filePath)
        assertEquals(savedPath, albumCache?.filePath)
    }

    @Test
    fun cacheHitSkipsRedundantFetch() = runTest {
        val remoteFetcher = RecordingRemoteArtFetcher {
            Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)
        }
        val repository = CoverArtRepository(
            context = context,
            statsDao = statsDao,
            remoteFetcher = remoteFetcher,
        )
        val trackKey = TrackNormalizer.trackKey("Tell Your World", "livetune")
        val albumKey = requireNotNull(TrackNormalizer.albumKey("Re:Dial", "livetune"))
        val inline = Bitmap.createBitmap(600, 600, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.MAGENTA)
        }

        val firstPath = repository.cacheArtIfNeeded(
            CoverArtRequest(
                trackKey = trackKey,
                albumKey = null,
                inlineBitmap = inline,
                notificationLargeIcon = null,
                artUri = null,
                title = "Tell Your World",
                artist = "livetune",
            ),
        )
        assertNotNull(firstPath)

        val secondPath = repository.cacheArtIfNeeded(
            CoverArtRequest(
                trackKey = trackKey,
                albumKey = albumKey,
                inlineBitmap = null,
                notificationLargeIcon = null,
                artUri = "https://example.com/should-not-fetch.jpg",
                title = "Tell Your World",
                artist = "livetune",
            ),
        )

        assertEquals(firstPath, secondPath)
        assertEquals(0, remoteFetcher.calls.size)
        assertEquals(firstPath, statsDao.getArtCache(albumKey)?.filePath)
    }

    @Test
    fun securityExceptionOnContentUriFallsBackGracefully() = runTest {
        val provider = SecurityExceptionContentProvider().apply {
            attachInfo(
                context,
                ProviderInfo().apply {
                    authority = "private.provider"
                    exported = false
                },
            )
        }
        ShadowContentResolver.registerProviderInternal("private.provider", provider)

        val remoteFetcher = RecordingRemoteArtFetcher { null }
        val repository = CoverArtRepository(
            context = context,
            statsDao = statsDao,
            remoteFetcher = remoteFetcher,
        )
        val trackKey = TrackNormalizer.trackKey("Secret Song", "Hidden Artist")

        val result = repository.cacheArtIfNeeded(
            CoverArtRequest(
                trackKey = trackKey,
                albumKey = null,
                inlineBitmap = null,
                notificationLargeIcon = null,
                artUri = "content://private.provider/secret",
                title = "Secret Song",
                artist = "Hidden Artist",
            ),
        )

        assertNull(result)
        assertNull(statsDao.getArtCache(trackKey))
        assertTrue(remoteFetcher.calls.isEmpty())
    }

    @Test
    fun tier3HttpsUriUsesRemoteFetcherAndSaves() = runTest {
        val remoteBitmap = Bitmap.createBitmap(960, 720, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.GREEN)
        }
        val remoteFetcher = RecordingRemoteArtFetcher { remoteBitmap }
        val repository = CoverArtRepository(
            context = context,
            statsDao = statsDao,
            remoteFetcher = remoteFetcher,
        )
        val trackKey = TrackNormalizer.trackKey("World is Mine", "ryo (supercell)")
        val albumKey = requireNotNull(TrackNormalizer.albumKey("supercell", "ryo (supercell)"))

        val savedPath = repository.cacheArtIfNeeded(
            CoverArtRequest(
                trackKey = trackKey,
                albumKey = albumKey,
                inlineBitmap = null,
                notificationLargeIcon = null,
                artUri = "https://example.com/cover.jpg",
                title = "World is Mine",
                artist = "ryo (supercell)",
            ),
        )

        assertEquals(listOf("https://example.com/cover.jpg"), remoteFetcher.calls)
        assertNotNull(savedPath)
        val savedFile = File(requireNotNull(savedPath))
        assertTrue(savedFile.exists())
        val decoded = BitmapFactory.decodeFile(savedPath)
        assertNotNull(decoded)
        assertEquals(960, decoded.width)
        assertEquals(720, decoded.height)
        assertEquals(savedPath, statsDao.getArtCache(trackKey)?.filePath)
        assertEquals(savedPath, statsDao.getArtCache(albumKey)?.filePath)
    }

    @Test
    fun offlineRemoteUriFallsBackWithoutThrowing() = runTest {
        val remoteFetcher = RecordingRemoteArtFetcher {
            throw IOException("Network unreachable")
        }
        val repository = CoverArtRepository(
            context = context,
            statsDao = statsDao,
            remoteFetcher = remoteFetcher,
        )
        val trackKey = TrackNormalizer.trackKey("Offline Track", "Offline Artist")

        val result = repository.cacheArtIfNeeded(
            CoverArtRequest(
                trackKey = trackKey,
                albumKey = null,
                inlineBitmap = null,
                notificationLargeIcon = null,
                artUri = "https://example.com/offline.jpg",
                title = "Offline Track",
                artist = "Offline Artist",
            ),
        )

        assertNull(result)
        assertEquals(listOf("https://example.com/offline.jpg"), remoteFetcher.calls)
        assertNull(statsDao.getArtCache(trackKey))
        assertFalse(repository.artDirectory().listFiles()?.any { it.name.endsWith(".tmp") } == true)
    }

    @Test
    fun nonHttpsUriIsRejectedWithoutCallingRemoteFetcher() = runTest {
        val remoteFetcher = RecordingRemoteArtFetcher {
            Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        }
        val repository = CoverArtRepository(
            context = context,
            statsDao = statsDao,
            remoteFetcher = remoteFetcher,
        )
        val trackKey = TrackNormalizer.trackKey("Cleartext Track", "Cleartext Artist")

        val result = repository.cacheArtIfNeeded(
            CoverArtRequest(
                trackKey = trackKey,
                albumKey = null,
                inlineBitmap = null,
                notificationLargeIcon = null,
                artUri = "http://example.com/insecure.jpg",
                title = "Cleartext Track",
                artist = "Cleartext Artist",
            ),
        )

        assertNull(result)
        assertTrue(remoteFetcher.calls.isEmpty())
        assertNull(statsDao.getArtCache(trackKey))
    }

    @Test
    fun tier1NotificationLargeIconUsedWhenInlineBitmapIsNull() = runTest {
        val remoteFetcher = RecordingRemoteArtFetcher { null }
        val repository = CoverArtRepository(
            context = context,
            statsDao = statsDao,
            remoteFetcher = remoteFetcher,
        )
        val trackKey = TrackNormalizer.trackKey("Melt", "ryo")
        val notifIcon = Bitmap.createBitmap(800, 400, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.BLUE)
        }

        val savedPath = repository.cacheArtIfNeeded(
            CoverArtRequest(
                trackKey = trackKey,
                albumKey = null,
                inlineBitmap = null,
                notificationLargeIcon = notifIcon,
                artUri = "https://example.com/offline-unavailable.jpg",
                title = "Melt",
                artist = "ryo",
            ),
        )

        assertNotNull(savedPath)
        assertEquals(listOf("https://example.com/offline-unavailable.jpg"), remoteFetcher.calls)
        val decoded = BitmapFactory.decodeFile(savedPath)
        assertEquals(800, decoded.width)
        assertEquals(400, decoded.height)
    }

    @Test
    fun missingCachedFileOnDiskTriggersRefresh() = runTest {
        val remoteFetcher = RecordingRemoteArtFetcher {
            Bitmap.createBitmap(320, 320, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.YELLOW)
            }
        }
        val repository = CoverArtRepository(
            context = context,
            statsDao = statsDao,
            remoteFetcher = remoteFetcher,
        )
        val trackKey = TrackNormalizer.trackKey("Senbonzakura", "Kurousa-P")
        val initialBitmap = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888)

        val firstPath = repository.cacheArtIfNeeded(
            CoverArtRequest(
                trackKey = trackKey,
                albumKey = null,
                inlineBitmap = initialBitmap,
                notificationLargeIcon = null,
                artUri = null,
                title = "Senbonzakura",
                artist = "Kurousa-P",
            ),
        )
        assertNotNull(firstPath)
        assertTrue(File(requireNotNull(firstPath)).delete())

        val refreshedPath = repository.cacheArtIfNeeded(
            CoverArtRequest(
                trackKey = trackKey,
                albumKey = null,
                inlineBitmap = null,
                notificationLargeIcon = null,
                artUri = "https://example.com/refetch.jpg",
                title = "Senbonzakura",
                artist = "Kurousa-P",
            ),
        )

        assertEquals(firstPath, refreshedPath)
        assertTrue(File(requireNotNull(refreshedPath)).exists())
        assertEquals(listOf("https://example.com/refetch.jpg"), remoteFetcher.calls)
    }

    @Test
    fun recycledTier1BitmapReturnsNullWithoutThrowing() = runTest {
        val repository = CoverArtRepository(
            context = context,
            statsDao = statsDao,
            remoteFetcher = RecordingRemoteArtFetcher { null },
        )
        val trackKey = TrackNormalizer.trackKey("Recycled Track", "Test Artist")
        val recycled = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).apply {
            recycle()
        }

        val result = repository.cacheArtIfNeeded(
            CoverArtRequest(
                trackKey = trackKey,
                albumKey = null,
                inlineBitmap = recycled,
                notificationLargeIcon = null,
                artUri = null,
                title = "Recycled Track",
                artist = "Test Artist",
            ),
        )

        assertNull(result)
        assertNull(statsDao.getArtCache(trackKey))
    }

    @Test
    fun concurrentCallsOnFreshArtDirectoryBothSucceed() = runTest {
        val repository = CoverArtRepository(
            context = context,
            statsDao = statsDao,
            remoteFetcher = RecordingRemoteArtFetcher { null },
        )
        assertFalse(repository.artDirectory().exists())

        val trackKeyA = TrackNormalizer.trackKey("Concurrent A", "Artist A")
        val trackKeyB = TrackNormalizer.trackKey("Concurrent B", "Artist B")
        val bitmapA = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val bitmapB = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.CYAN) }

        val results = listOf(
            async {
                repository.cacheArtIfNeeded(
                    CoverArtRequest(
                        trackKey = trackKeyA,
                        albumKey = null,
                        inlineBitmap = bitmapA,
                        notificationLargeIcon = null,
                        artUri = null,
                        title = "Concurrent A",
                        artist = "Artist A",
                    ),
                )
            },
            async {
                repository.cacheArtIfNeeded(
                    CoverArtRequest(
                        trackKey = trackKeyB,
                        albumKey = null,
                        inlineBitmap = bitmapB,
                        notificationLargeIcon = null,
                        artUri = null,
                        title = "Concurrent B",
                        artist = "Artist B",
                    ),
                )
            },
        ).awaitAll()

        assertNotNull(results[0])
        assertNotNull(results[1])
        assertTrue(File(requireNotNull(results[0])).exists())
        assertTrue(File(requireNotNull(results[1])).exists())
    }

    @Test
    fun lowResNotificationIconYieldsToHighResHttpsArt() = runTest {
        val highRes = Bitmap.createBitmap(800, 800, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.BLUE)
        }
        val tinyIcon = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.RED)
        }
        val remoteFetcher = RecordingRemoteArtFetcher { highRes }
        val repository = CoverArtRepository(
            context = context,
            statsDao = statsDao,
            remoteFetcher = remoteFetcher,
        )
        val trackKey = TrackNormalizer.trackKey("Lagtrain", "inabakumori")

        val savedPath = repository.cacheArtIfNeeded(
            CoverArtRequest(
                trackKey = trackKey,
                albumKey = null,
                inlineBitmap = null,
                notificationLargeIcon = tinyIcon,
                artUri = "https://example.com/lagtrain-hd.jpg",
                title = "Lagtrain",
                artist = "inabakumori",
            ),
        )

        assertNotNull(savedPath)
        assertEquals(listOf("https://example.com/lagtrain-hd.jpg"), remoteFetcher.calls)
        val decoded = BitmapFactory.decodeFile(savedPath)
        assertNotNull(decoded)
        assertEquals(800, decoded.width)
        assertEquals(800, decoded.height)
    }

    @Test
    fun cachedLowResCoverAutomaticallyUpgradesWhenSharperSourceArrives() = runTest {
        val repository = CoverArtRepository(
            context = context,
            statsDao = statsDao,
            remoteFetcher = RecordingRemoteArtFetcher { null },
        )
        val trackKey = TrackNormalizer.trackKey("15.000 Langkah", "starrducc")
        val tinyIcon = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.GRAY)
        }

        val initialPath = repository.cacheArtIfNeeded(
            CoverArtRequest(
                trackKey = trackKey,
                albumKey = null,
                inlineBitmap = null,
                notificationLargeIcon = tinyIcon,
                artUri = null,
                title = "15.000 Langkah",
                artist = "starrducc",
            ),
        )
        assertNotNull(initialPath)
        val initialDecoded = BitmapFactory.decodeFile(initialPath)
        assertEquals(48, initialDecoded.width)

        val sharpArt = Bitmap.createBitmap(1024, 1024, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.CYAN)
        }
        val upgradedPath = repository.cacheArtIfNeeded(
            CoverArtRequest(
                trackKey = trackKey,
                albumKey = null,
                inlineBitmap = sharpArt,
                notificationLargeIcon = null,
                artUri = null,
                title = "15.000 Langkah",
                artist = "starrducc",
            ),
        )

        assertEquals(initialPath, upgradedPath)
        val upgradedDecoded = BitmapFactory.decodeFile(upgradedPath)
        assertNotNull(upgradedDecoded)
        assertEquals(1024, upgradedDecoded.width)
        assertEquals(1024, upgradedDecoded.height)
    }

    private class RecordingRemoteArtFetcher(
        private val provider: suspend (String) -> Bitmap?,
    ) : RemoteArtFetcher {
        val calls = mutableListOf<String>()

        override suspend fun fetchBitmap(url: String): Bitmap? {
            calls += url
            return provider(url)
        }
    }

    private class SecurityExceptionContentProvider : ContentProvider() {
        override fun onCreate(): Boolean = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor? {
            throw SecurityException("Permission Denial: reading $uri")
        }

        override fun getType(uri: Uri): String? = null

        override fun insert(uri: Uri, values: ContentValues?): Uri? = null

        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<out String>?,
        ): Int = 0

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            throw SecurityException("Permission Denial: opening $uri")
        }
    }
}
