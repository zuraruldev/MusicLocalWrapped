package com.zuraruldev.mikusongstracker.data.backup

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.zuraruldev.mikusongstracker.data.db.ArtCacheEntity
import com.zuraruldev.mikusongstracker.data.db.IgnoredEntryEntity
import com.zuraruldev.mikusongstracker.data.db.MikuDatabase
import com.zuraruldev.mikusongstracker.data.db.PlayEventEntity
import com.zuraruldev.mikusongstracker.data.db.StatsDao
import com.zuraruldev.mikusongstracker.data.db.TrackedAppEntity
import com.zuraruldev.mikusongstracker.data.prefs.AppPreferences
import com.zuraruldev.mikusongstracker.data.prefs.UserPrefs
import com.zuraruldev.mikusongstracker.domain.TrackNormalizer
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupManagerTest {
    private lateinit var context: Context
    private lateinit var db: MikuDatabase
    private lateinit var statsDao: StatsDao
    private lateinit var appPreferences: AppPreferences
    private lateinit var tempRoot: File
    private lateinit var sourceArtDir: File
    private lateinit var restoreArtDir: File

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, MikuDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        statsDao = db.statsDao()
        appPreferences = AppPreferences(context)
        tempRoot = File(context.filesDir, "backup-test-${System.nanoTime()}").apply { mkdirs() }
        sourceArtDir = File(tempRoot, "source_art").apply { mkdirs() }
        restoreArtDir = File(tempRoot, "restore_art").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        db.close()
        tempRoot.deleteRecursively()
    }

    @Test
    fun roundTripPreservesPlaysPrefsIgnoreListAndCoverArt() = runTest {
        val play1 = PlayEventEntity(
            playedAtEpochMs = 1_796_700_000_000L,
            year = 2026,
            month = 12,
            dayOfMonth = 8,
            title = "Mesmerizer",
            artist = "32ki",
            album = "Vocaloid Hits",
            trackKey = TrackNormalizer.trackKey("Mesmerizer", "32ki"),
            artistKey = TrackNormalizer.artistKey("32ki"),
            albumKey = TrackNormalizer.albumKey("Vocaloid Hits", "32ki"),
            sourcePackage = "com.heytap.music",
            sourceAppName = "Music Player",
            listenedDurationMs = 155_000L,
            trackDurationMs = 155_000L,
        )
        val play2 = PlayEventEntity(
            playedAtEpochMs = 1_796_700_300_000L,
            year = 2026,
            month = 12,
            dayOfMonth = 8,
            title = "World is Mine",
            artist = "ryo (supercell)",
            album = null,
            trackKey = TrackNormalizer.trackKey("World is Mine", "ryo (supercell)"),
            artistKey = TrackNormalizer.artistKey("ryo (supercell)"),
            albumKey = null,
            sourcePackage = "com.spotify.music",
            sourceAppName = "Spotify",
            listenedDurationMs = 250_000L,
            trackDurationMs = 255_000L,
        )
        statsDao.insertPlay(play1)
        statsDao.insertPlay(play2)

        val trackedApp = TrackedAppEntity(
            packageName = "com.heytap.music",
            displayName = "Music Player",
            enabled = true,
            isKnownMusicApp = true,
            lastSeenEpochMs = 1_796_700_300_000L,
        )
        statsDao.upsertTrackedApp(trackedApp)

        val ignoredEntry = IgnoredEntryEntity(
            type = IgnoredEntryEntity.TYPE_ARTIST,
            normalizedKey = TrackNormalizer.artistKey("Podcast Host"),
            displayLabel = "Podcast Host",
            createdAtEpochMs = 1_796_699_000_000L,
        )
        statsDao.upsertIgnoredEntry(ignoredEntry)

        val customPrefs = UserPrefs(
            trackingPaused = true,
            maxDurationMinutes = null,
            disconnectWarningEnabled = false,
            persistentNotificationEnabled = true,
            previewWrappedEarly = true,
            greetingName = "Zura",
            supportUrl = "https://ko-fi.com/zuraruldev",
        )
        appPreferences.setAll(customPrefs)

        val artBytes = byteArrayOf(0x52, 0x49, 0x46, 0x46, 0x24, 0x00, 0x00, 0x00, 0x57, 0x45, 0x42, 0x50)
        val artFileName = "mesmerizer_cover.webp"
        val sourceArtFile = File(sourceArtDir, artFileName).apply { writeBytes(artBytes) }
        statsDao.upsertArtCache(
            ArtCacheEntity(
                cacheKey = play1.trackKey,
                filePath = sourceArtFile.absolutePath,
                updatedAtEpochMs = 1_796_700_005_000L,
            ),
        )

        val exporter = BackupManager(
            statsDao = statsDao,
            appPreferences = appPreferences,
            artDir = sourceArtDir,
            runInTransaction = { block -> db.withTransaction { block() } },
        )
        val zipOut = ByteArrayOutputStream()
        val exportResult = exporter.exportZip(zipOut)
        assertEquals(2, exportResult.playsExported)
        assertEquals(1, exportResult.artFilesExported)

        // Wipe DB, prefs, and source art directory before restoring into restoreArtDir.
        db.clearAllTables()
        appPreferences.setAll(UserPrefs())
        sourceArtDir.deleteRecursively()
        assertTrue(statsDao.getAllPlays().isEmpty())
        assertTrue(statsDao.getAllTrackedApps().isEmpty())
        assertTrue(statsDao.getAllIgnoredEntries().isEmpty())
        assertTrue(statsDao.getAllArtCache().isEmpty())

        val importer = BackupManager(
            statsDao = statsDao,
            appPreferences = appPreferences,
            artDir = restoreArtDir,
            runInTransaction = { block -> db.withTransaction { block() } },
        )
        val restoreResult = importer.importZip(ByteArrayInputStream(zipOut.toByteArray()))
        assertEquals(2, restoreResult.playsImported)
        assertEquals(0, restoreResult.playsSkippedAsDuplicate)
        assertEquals(1, restoreResult.artFilesRestored)

        val restoredPlays = statsDao.getAllPlays()
        assertEquals(2, restoredPlays.size)
        assertEquals(
            listOf(play1.copy(id = restoredPlays[0].id), play2.copy(id = restoredPlays[1].id)),
            restoredPlays,
        )

        assertEquals(listOf(trackedApp), statsDao.getAllTrackedApps())

        val restoredIgnored = statsDao.getAllIgnoredEntries()
        assertEquals(1, restoredIgnored.size)
        assertEquals(ignoredEntry.type, restoredIgnored.single().type)
        assertEquals(ignoredEntry.normalizedKey, restoredIgnored.single().normalizedKey)
        assertEquals(ignoredEntry.displayLabel, restoredIgnored.single().displayLabel)
        assertEquals(ignoredEntry.createdAtEpochMs, restoredIgnored.single().createdAtEpochMs)

        assertEquals(customPrefs, appPreferences.currentPrefs())

        val restoredArtFile = File(restoreArtDir, artFileName)
        assertTrue(restoredArtFile.exists())
        assertArrayEquals(artBytes, restoredArtFile.readBytes())

        val restoredArtCache = statsDao.getAllArtCache()
        assertEquals(1, restoredArtCache.size)
        assertEquals(play1.trackKey, restoredArtCache.single().cacheKey)
        assertEquals(restoredArtFile.absolutePath, restoredArtCache.single().filePath)
    }

    @Test
    fun reimportingSameBackupDoesNotDuplicatePlays() = runTest {
        val plays = listOf(
            PlayEventEntity(
                playedAtEpochMs = 1_796_700_000_000L,
                year = 2026,
                month = 12,
                dayOfMonth = 8,
                title = "Lagtrain",
                artist = "inabakumori",
                album = "Anticyclone",
                trackKey = TrackNormalizer.trackKey("Lagtrain", "inabakumori"),
                artistKey = TrackNormalizer.artistKey("inabakumori"),
                albumKey = TrackNormalizer.albumKey("Anticyclone", "inabakumori"),
                sourcePackage = "com.spotify.music",
                sourceAppName = "Spotify",
                listenedDurationMs = 240_000L,
                trackDurationMs = 250_000L,
            ),
            PlayEventEntity(
                playedAtEpochMs = 1_796_700_500_000L,
                year = 2026,
                month = 12,
                dayOfMonth = 8,
                title = "Hibana",
                artist = "DECO*27",
                album = null,
                trackKey = TrackNormalizer.trackKey("Hibana", "DECO*27"),
                artistKey = TrackNormalizer.artistKey("DECO*27"),
                albumKey = null,
                sourcePackage = "com.heytap.music",
                sourceAppName = "Music Player",
                listenedDurationMs = 205_000L,
                trackDurationMs = 205_000L,
            ),
        )
        plays.forEach { statsDao.insertPlay(it) }

        val manager = BackupManager(
            statsDao = statsDao,
            appPreferences = appPreferences,
            artDir = sourceArtDir,
            runInTransaction = { block -> db.withTransaction { block() } },
        )
        val zipOut = ByteArrayOutputStream()
        manager.exportZip(zipOut)
        val zipBytes = zipOut.toByteArray()

        db.clearAllTables()

        val firstImport = manager.importZip(ByteArrayInputStream(zipBytes))
        assertEquals(2, firstImport.playsImported)
        assertEquals(0, firstImport.playsSkippedAsDuplicate)
        assertEquals(2, statsDao.getAllPlays().size)

        val secondImport = manager.importZip(ByteArrayInputStream(zipBytes))
        assertEquals(0, secondImport.playsImported)
        assertEquals(2, secondImport.playsSkippedAsDuplicate)
        assertEquals(2, statsDao.getAllPlays().size)
    }

    @Test
    fun importRejectsZipSlipTraversal() = runTest {
        val evilTarget = File(tempRoot.parentFile, "evil.txt").apply { delete() }
        val maliciousZip = ByteArrayOutputStream().use { baos ->
            ZipOutputStream(baos).use { zip ->
                zip.putNextEntry(ZipEntry("history.json"))
                zip.write("""{"schemaVersion":1,"exportedAtEpochMs":1000,"prefs":{}}""".toByteArray())
                zip.closeEntry()

                zip.putNextEntry(ZipEntry("art/valid.webp"))
                zip.write(byteArrayOf(1, 2, 3))
                zip.closeEntry()

                zip.putNextEntry(ZipEntry("../../evil.txt"))
                zip.write("pwned".toByteArray())
                zip.closeEntry()
            }
            baos.toByteArray()
        }

        val manager = BackupManager(
            statsDao = statsDao,
            appPreferences = appPreferences,
            artDir = restoreArtDir,
            runInTransaction = { block -> db.withTransaction { block() } },
        )

        try {
            manager.importZip(ByteArrayInputStream(maliciousZip))
            fail("Expected IllegalArgumentException for zip-slip entry")
        } catch (_: IllegalArgumentException) {
            // Expected
        }

        assertFalse(evilTarget.exists())
        assertFalse(File(tempRoot, "evil.txt").exists())
        assertTrue(restoreArtDir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun importRejectsCorruptOrMissingManifestZip() = runTest {
        val existingPlay = PlayEventEntity(
            playedAtEpochMs = 1_796_700_000_000L,
            year = 2026,
            month = 12,
            dayOfMonth = 8,
            title = "Existing Song",
            artist = "Existing Artist",
            album = null,
            trackKey = TrackNormalizer.trackKey("Existing Song", "Existing Artist"),
            artistKey = TrackNormalizer.artistKey("Existing Artist"),
            albumKey = null,
            sourcePackage = "com.spotify.music",
            sourceAppName = "Spotify",
            listenedDurationMs = 180_000L,
            trackDurationMs = 180_000L,
        )
        statsDao.insertPlay(existingPlay)
        val existingArt = File(restoreArtDir, "keep.webp").apply { writeBytes(byteArrayOf(9, 8, 7)) }

        val manager = BackupManager(
            statsDao = statsDao,
            appPreferences = appPreferences,
            artDir = restoreArtDir,
            runInTransaction = { block -> db.withTransaction { block() } },
        )

        val missingManifestZip = ByteArrayOutputStream().use { baos ->
            ZipOutputStream(baos).use { zip ->
                zip.putNextEntry(ZipEntry("art/orphan.webp"))
                zip.write(byteArrayOf(1, 2, 3, 4))
                zip.closeEntry()
            }
            baos.toByteArray()
        }

        val invalidSchemaZip = ByteArrayOutputStream().use { baos ->
            ZipOutputStream(baos).use { zip ->
                zip.putNextEntry(ZipEntry("history.json"))
                zip.write("""{"schemaVersion":999,"exportedAtEpochMs":1000,"prefs":{}}""".toByteArray())
                zip.closeEntry()
            }
            baos.toByteArray()
        }

        val invalidInputs = listOf(
            ByteArray(0),
            "not a zip archive at all".toByteArray(),
            missingManifestZip,
            invalidSchemaZip,
        )

        for (bytes in invalidInputs) {
            try {
                manager.importZip(ByteArrayInputStream(bytes))
                fail("Expected IllegalArgumentException for invalid backup bytes")
            } catch (_: IllegalArgumentException) {
                // Expected
            }
        }

        assertEquals(1, statsDao.getAllPlays().size)
        assertTrue(existingArt.exists())
        assertFalse(File(restoreArtDir, "orphan.webp").exists())
    }
}
