package com.zuraruldev.mikusongstracker.tracking

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.zuraruldev.mikusongstracker.MainActivity
import com.zuraruldev.mikusongstracker.data.prefs.AppPreferences
import com.zuraruldev.mikusongstracker.data.prefs.UserPrefs
import com.zuraruldev.mikusongstracker.ui.Routes
import kotlinx.coroutines.runBlocking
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
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TrackingWatchdogWorkerTest {
    private lateinit var context: Application
    private lateinit var appPreferences: AppPreferences
    private lateinit var notificationManager: NotificationManager

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        appPreferences = AppPreferences(context)
        notificationManager = context.getSystemService(NotificationManager::class.java)
        runBlocking {
            appPreferences.setAll(UserPrefs())
        }
        TrackingStatusRegistry.setServiceBound(false)
        TrackingStatusRegistry.setNowPlaying(null)
        Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners", null)
        Shadows.shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        notificationManager.cancelAll()
    }

    @After
    fun tearDown() {
        TrackingStatusRegistry.setServiceBound(false)
        TrackingStatusRegistry.setNowPlaying(null)
        notificationManager.cancelAll()
    }

    @Test
    fun postsDisconnectWarningOnlyWhenPermissionGrantedAndUnboundAndEnabled() = runBlocking {
        grantNotificationListenerAccess()
        TrackingStatusRegistry.setServiceBound(false)
        appPreferences.setTrackingPaused(false)
        appPreferences.setDisconnectWarningEnabled(true)

        var rebindCalls = 0
        val worker = buildWorker(
            onRebind = {
                rebindCalls++
                true
            },
        )

        val result = worker.doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        assertEquals(1, rebindCalls)

        val shadowNm = Shadows.shadowOf(notificationManager)
        val channel = notificationManager.getNotificationChannel(TrackingWatchdogWorker.ALERT_CHANNEL_ID)
        assertNotNull(channel)
        assertEquals("tracking_alerts", TrackingWatchdogWorker.ALERT_CHANNEL_ID)

        val posted = shadowNm.allNotifications
        assertEquals(1, posted.size)
        val notification = posted.single()
        assertEquals("tracking_alerts", notification.channelId)

        val contentPendingIntent = notification.contentIntent
        assertNotNull(contentPendingIntent)
        val savedIntent = Shadows.shadowOf(contentPendingIntent).savedIntent
        assertEquals(MainActivity::class.java.name, savedIntent.component?.className)
        assertEquals(MainActivity.ACTION_OPEN_TRACKING_SETUP, savedIntent.action)
        assertTrue((savedIntent.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
        assertTrue((savedIntent.flags and Intent.FLAG_ACTIVITY_CLEAR_TOP) != 0)
        assertEquals(
            Routes.SETTINGS,
            MainActivity.resolveTargetRoute(savedIntent, hasNotificationAccess = true),
        )
    }

    @Test
    fun staysSilentWhenBoundOrPaused() = runBlocking {
        grantNotificationListenerAccess()
        appPreferences.setDisconnectWarningEnabled(true)

        var rebindCalls = 0

        // Case 1: Service is already bound.
        TrackingStatusRegistry.setServiceBound(true)
        appPreferences.setTrackingPaused(false)
        val boundResult = buildWorker(onRebind = { rebindCalls++; true }).doWork()
        assertEquals(ListenableWorker.Result.success(), boundResult)
        assertEquals(0, rebindCalls)
        assertTrue(Shadows.shadowOf(notificationManager).allNotifications.isEmpty())

        // Case 2: Tracking is paused (even though service is unbound).
        TrackingStatusRegistry.setServiceBound(false)
        appPreferences.setTrackingPaused(true)
        val pausedResult = buildWorker(onRebind = { rebindCalls++; true }).doWork()
        assertEquals(ListenableWorker.Result.success(), pausedResult)
        assertEquals(0, rebindCalls)
        assertTrue(Shadows.shadowOf(notificationManager).allNotifications.isEmpty())
    }

    @Test
    fun staysSilentWhenPermissionMissingOrDisconnectWarningDisabled() = runBlocking {
        var rebindCalls = 0

        // Permission missing -> no rebind, no alert.
        TrackingStatusRegistry.setServiceBound(false)
        appPreferences.setTrackingPaused(false)
        appPreferences.setDisconnectWarningEnabled(true)
        val noPermResult = buildWorker(onRebind = { rebindCalls++; true }).doWork()
        assertEquals(ListenableWorker.Result.success(), noPermResult)
        assertEquals(0, rebindCalls)
        assertTrue(Shadows.shadowOf(notificationManager).allNotifications.isEmpty())

        // Permission granted, unbound, but disconnect warning disabled -> rebind attempted quietly, no alert.
        grantNotificationListenerAccess()
        appPreferences.setDisconnectWarningEnabled(false)
        val disabledAlertResult = buildWorker(onRebind = { rebindCalls++; true }).doWork()
        assertEquals(ListenableWorker.Result.success(), disabledAlertResult)
        assertEquals(1, rebindCalls)
        assertTrue(Shadows.shadowOf(notificationManager).allNotifications.isEmpty())
    }

    @Test
    fun skipsNotificationSafelyWhenPostNotificationsDenied() = runBlocking {
        grantNotificationListenerAccess()
        TrackingStatusRegistry.setServiceBound(false)
        appPreferences.setTrackingPaused(false)
        appPreferences.setDisconnectWarningEnabled(true)
        Shadows.shadowOf(context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)

        var rebindCalls = 0
        val result = buildWorker(onRebind = { rebindCalls++; true }).doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        assertEquals(1, rebindCalls)
        assertTrue(Shadows.shadowOf(notificationManager).allNotifications.isEmpty())
    }

    @Test
    fun cancelsActiveDisconnectWarningOnReconnectOrWhenDisabled() = runBlocking {
        grantNotificationListenerAccess()
        TrackingStatusRegistry.setServiceBound(false)
        appPreferences.setTrackingPaused(false)
        appPreferences.setDisconnectWarningEnabled(true)

        // Post an active disconnect warning first.
        buildWorker(onRebind = { true }).doWork()
        assertEquals(1, Shadows.shadowOf(notificationManager).allNotifications.size)

        // Turning disconnectWarningEnabled off cancels the existing warning notification.
        appPreferences.setDisconnectWarningEnabled(false)
        buildWorker(onRebind = { true }).doWork()
        assertTrue(Shadows.shadowOf(notificationManager).allNotifications.isEmpty())

        // Re-post warning, then verify cancelDisconnectWarning clears it directly (e.g. on service reconnect).
        appPreferences.setDisconnectWarningEnabled(true)
        buildWorker(onRebind = { true }).doWork()
        assertEquals(1, Shadows.shadowOf(notificationManager).allNotifications.size)

        TrackingWatchdogWorker.cancelDisconnectWarning(context)
        assertTrue(Shadows.shadowOf(notificationManager).allNotifications.isEmpty())
    }

    @Test
    fun schedulerEnqueuesPeriodicWorkWithKeepPolicy() {
        val hooks = WatchdogHooks(requestRebind = { true }, rebindGraceMs = 0L)
        val config = Configuration.Builder()
            .setExecutor(SynchronousExecutor())
            .setWorkerFactory(
                object : WorkerFactory() {
                    override fun createWorker(
                        appContext: Context,
                        workerClassName: String,
                        workerParameters: WorkerParameters,
                    ): ListenableWorker = TrackingWatchdogWorker(appContext, workerParameters, hooks)
                },
            )
            .build()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, config)

        TrackingWatchdogScheduler.ensureScheduled(context)
        val workManager = WorkManager.getInstance(context)
        val initialInfos = workManager.getWorkInfosForUniqueWork(TrackingWatchdogScheduler.WORK_NAME).get()
        assertEquals(1, initialInfos.size)
        val firstInfo = initialInfos.single()
        assertTrue(
            "Expected periodic work to be ENQUEUED or RUNNING, was ${firstInfo.state}",
            firstInfo.state == WorkInfo.State.ENQUEUED || firstInfo.state == WorkInfo.State.RUNNING,
        )
        assertEquals(TimeUnit.HOURS.toMillis(6), firstInfo.periodicityInfo?.repeatIntervalMillis)

        // Calling ensureScheduled again with KEEP keeps the exact existing work ID.
        TrackingWatchdogScheduler.ensureScheduled(context)
        val secondInfos = workManager.getWorkInfosForUniqueWork(TrackingWatchdogScheduler.WORK_NAME).get()
        assertEquals(1, secondInfos.size)
        assertEquals(firstInfo.id, secondInfos.single().id)

        workManager.cancelUniqueWork(TrackingWatchdogScheduler.WORK_NAME).result.get()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    private fun grantNotificationListenerAccess() {
        val component = ComponentName(context, MediaTrackingService::class.java)
        Settings.Secure.putString(
            context.contentResolver,
            "enabled_notification_listeners",
            component.flattenToString(),
        )
    }

    private fun buildWorker(onRebind: (Context) -> Boolean): TrackingWatchdogWorker {
        val hooks = WatchdogHooks(
            requestRebind = onRebind,
            rebindGraceMs = 0L,
        )
        return TestListenableWorkerBuilder<TrackingWatchdogWorker>(context)
            .setWorkerFactory(
                object : WorkerFactory() {
                    override fun createWorker(
                        appContext: Context,
                        workerClassName: String,
                        workerParameters: WorkerParameters,
                    ): ListenableWorker = TrackingWatchdogWorker(appContext, workerParameters, hooks)
                },
            )
            .build()
    }
}
