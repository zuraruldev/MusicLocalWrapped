package com.zuraruldev.mikusongstracker.tracking

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.service.notification.NotificationListenerService

/**
 * Ensures the periodic watchdog is scheduled and nudges Android to rebind [MediaTrackingService]
 * after device reboot or app update.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        val appContext = context ?: return
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }

        runCatching { TrackingWatchdogScheduler.ensureScheduled(appContext) }
        if (OemSetupHelper.hasNotificationAccess(appContext)) {
            runCatching {
                NotificationListenerService.requestRebind(
                    ComponentName(appContext, MediaTrackingService::class.java),
                )
            }
        }
    }
}
