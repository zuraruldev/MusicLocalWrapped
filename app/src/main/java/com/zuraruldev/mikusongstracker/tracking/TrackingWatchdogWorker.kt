package com.zuraruldev.mikusongstracker.tracking

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.zuraruldev.mikusongstracker.MainActivity
import com.zuraruldev.mikusongstracker.R
import com.zuraruldev.mikusongstracker.data.prefs.AppPreferences
import com.zuraruldev.mikusongstracker.data.prefs.UserPrefs
import kotlinx.coroutines.delay
import java.util.concurrent.TimeUnit

internal data class WatchdogHooks(
    val hasNotificationAccess: (Context) -> Boolean = OemSetupHelper::hasNotificationAccess,
    val isServiceBound: () -> Boolean = { TrackingStatusRegistry.isServiceBound.value },
    val readPrefs: suspend (Context) -> UserPrefs = { context -> AppPreferences(context).currentPrefs() },
    val requestRebind: (Context) -> Boolean = ::defaultRequestRebind,
    val rebindGraceMs: Long = DEFAULT_REBIND_GRACE_MS,
) {
    private companion object {
        const val DEFAULT_REBIND_GRACE_MS = 1_500L

        fun defaultRequestRebind(context: Context): Boolean = runCatching {
            NotificationListenerService.requestRebind(
                ComponentName(context, MediaTrackingService::class.java),
            )
            true
        }.getOrDefault(false)
    }
}

/**
 * Periodic WorkManager watchdog that detects silent OEM kills of [MediaTrackingService],
 * requests listener rebind, and notifies the user on channel `"tracking_alerts"` only when
 * tracking remains unbound while permission is granted and alerts are enabled.
 */
class TrackingWatchdogWorker internal constructor(
    appContext: Context,
    workerParams: WorkerParameters,
    private val hooks: WatchdogHooks,
) : CoroutineWorker(appContext, workerParams) {

    constructor(appContext: Context, workerParams: WorkerParameters) : this(
        appContext = appContext,
        workerParams = workerParams,
        hooks = WatchdogHooks(),
    )

    override suspend fun doWork(): Result {
        if (!hooks.hasNotificationAccess(applicationContext)) {
            cancelDisconnectWarning()
            return Result.success()
        }

        val prefs = hooks.readPrefs(applicationContext)
        if (prefs.trackingPaused) {
            cancelDisconnectWarning()
            return Result.success()
        }

        if (hooks.isServiceBound()) {
            cancelDisconnectWarning()
            return Result.success()
        }

        hooks.requestRebind(applicationContext)
        if (hooks.rebindGraceMs > 0L) {
            delay(hooks.rebindGraceMs)
            if (hooks.isServiceBound()) {
                cancelDisconnectWarning()
                return Result.success()
            }
        }

        if (prefs.disconnectWarningEnabled) {
            postDisconnectWarningIfPermitted()
        } else {
            cancelDisconnectWarning()
        }
        return Result.success()
    }

    private fun postDisconnectWarningIfPermitted() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val managerCompat = NotificationManagerCompat.from(applicationContext)
        if (!managerCompat.areNotificationsEnabled()) {
            return
        }

        ensureAlertChannel()

        val launchIntent = Intent(applicationContext, MainActivity::class.java).apply {
            action = MainActivity.ACTION_OPEN_TRACKING_SETUP
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }

        val contentPendingIntent = PendingIntent.getActivity(
            applicationContext,
            REQUEST_CODE_OPEN_APP,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val rebindActionIntent = OemSetupHelper.notificationAccessIntent()
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val settingsPendingIntent = PendingIntent.getActivity(
            applicationContext,
            REQUEST_CODE_OPEN_SETTINGS,
            rebindActionIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(applicationContext, ALERT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tracking_notification)
            .setContentTitle("Music tracking disconnected")
            .setContentText("Your system closed background tracking. Tap to check Battery & Notification Access settings.")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "Android stopped MikuSongsTracker's notification listener in the background. Open the app or review OEM battery settings to resume automatic tracking.",
                ),
            )
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)
            .addAction(0, "Notification settings", settingsPendingIntent)
            .build()

        try {
            managerCompat.notify(DISCONNECT_NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // Permission may be revoked concurrently on Android 13+.
        }
    }

    private fun ensureAlertChannel() {
        val manager = applicationContext.getSystemService(NotificationManager::class.java) ?: return
        val existing = manager.getNotificationChannel(ALERT_CHANNEL_ID)
        if (existing != null) return

        val channel = NotificationChannel(
            ALERT_CHANNEL_ID,
            "Tracking Alerts",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Alerts when Android stops background music tracking."
        }
        manager.createNotificationChannel(channel)
    }

    private fun cancelDisconnectWarning() {
        cancelDisconnectWarning(applicationContext)
    }

    companion object {
        const val ALERT_CHANNEL_ID = "tracking_alerts"
        private const val DISCONNECT_NOTIFICATION_ID = 1002
        private const val REQUEST_CODE_OPEN_APP = 2001
        private const val REQUEST_CODE_OPEN_SETTINGS = 2002

        fun cancelDisconnectWarning(context: Context) {
            runCatching {
                val appContext = context.applicationContext ?: context
                NotificationManagerCompat.from(appContext).cancel(DISCONNECT_NOTIFICATION_ID)
            }
        }
    }
}

/**
 * Schedules the 6-hour periodic [TrackingWatchdogWorker] with [ExistingPeriodicWorkPolicy.KEEP].
 */
object TrackingWatchdogScheduler {
    const val WORK_NAME = "miku_tracking_watchdog"
    private const val CHECK_INTERVAL_HOURS = 6L

    fun ensureScheduled(context: Context) {
        val request = PeriodicWorkRequestBuilder<TrackingWatchdogWorker>(
            CHECK_INTERVAL_HOURS,
            TimeUnit.HOURS,
        ).build()

        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }
}
