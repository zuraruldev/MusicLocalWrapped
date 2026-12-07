package com.zuraruldev.mikusongstracker.tracking

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import java.util.Locale

/**
 * Manufacturer-tailored background execution instructions for keeping notification tracking alive.
 */
data class OemGuidance(
    val manufacturerTitle: String,
    val steps: List<String>,
)

/**
 * Permission checks, deep-link Settings intents, and OEM battery-killer guidance for
 * OPPO/ColorOS (OPPO A17 baseline), Realme, OnePlus, Xiaomi/HyperOS, Samsung OneUI, Vivo,
 * and standard Android devices.
 */
object OemSetupHelper {
    private val COLOROS_STEPS = listOf(
        "Open Settings → Apps → App management → MikuSongsTracker → Battery usage.",
        "Enable Allow background activity (and Allow foreground activity if shown).",
        "Enable Auto-launch (or Startup manager) for MikuSongsTracker so tracking restarts after reboot.",
        "Optional: Lock MikuSongsTracker in Recents or enable Quiet Persistent Notification in Settings if plays still drop.",
    )

    private val XIAOMI_STEPS = listOf(
        "Open Settings → Apps → Manage apps → MikuSongsTracker → Autostart and turn on Background autostart.",
        "Open Battery saver on the same screen and select No restrictions.",
        "Open Recents, long-press MikuSongsTracker, and tap the Lock icon so HyperOS/MIUI keeps the listener bound.",
    )

    private val SAMSUNG_STEPS = listOf(
        "Open Settings → Apps → MikuSongsTracker → Battery and select Unrestricted.",
        "Open Settings → Device care → Battery → Background usage limits → Never auto sleeping apps and add MikuSongsTracker.",
        "Keep Adaptive battery restriction off for MikuSongsTracker if One UI unbinds Notification Access.",
    )

    private val VIVO_STEPS = listOf(
        "Open Settings → Battery → Background power consumption management → MikuSongsTracker and select High background power usage.",
        "Open iManager (or Settings → Apps → Autostart) and enable Auto-start for MikuSongsTracker.",
        "Lock MikuSongsTracker in Recents if tracking disconnects while the screen is off.",
    )

    private val HUAWEI_STEPS = listOf(
        "Open Settings → Apps → App launch → MikuSongsTracker and switch off Manage automatically.",
        "Enable Auto-launch, Secondary launch, and Run in background.",
        "Lock MikuSongsTracker in Recents to prevent EMUI/HarmonyOS from closing the listener.",
    )

    private val GENERIC_STEPS = listOf(
        "Open Battery Optimization settings and set MikuSongsTracker to Unrestricted (Don't optimize).",
        "Confirm Notification Access stays enabled for MikuSongsTracker in System Settings.",
        "Keep Disconnect Warnings enabled so MikuSongsTracker can rebind and alert you if Android ever drops the listener.",
    )

    private const val ENABLED_NOTIFICATION_LISTENERS = "enabled_notification_listeners"

    fun hasNotificationAccess(context: Context): Boolean {
        val component = ComponentName(context, MediaTrackingService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            val nm = context.getSystemService(NotificationManager::class.java)
            if (runCatching { nm?.isNotificationListenerAccessGranted(component) == true }.getOrDefault(false)) {
                return true
            }
        }
        val flat = runCatching {
            Settings.Secure.getString(context.contentResolver, ENABLED_NOTIFICATION_LISTENERS)
        }.getOrNull()
        if (flat.isNullOrBlank()) {
            return false
        }
        return flat.split(':').any { token ->
            val parsed = ComponentName.unflattenFromString(token.trim())
            parsed != null && parsed.packageName == context.packageName
        }
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return runCatching {
            powerManager.isIgnoringBatteryOptimizations(context.packageName)
        }.getOrDefault(false)
    }

    fun guidanceForManufacturer(manufacturer: String): OemGuidance {
        return when (manufacturer.trim().lowercase(Locale.ROOT)) {
            "oppo" -> OemGuidance(
                manufacturerTitle = "OPPO (ColorOS)",
                steps = COLOROS_STEPS,
            )
            "realme" -> OemGuidance(
                manufacturerTitle = "Realme (ColorOS / Realme UI)",
                steps = COLOROS_STEPS,
            )
            "oneplus" -> OemGuidance(
                manufacturerTitle = "OnePlus (OxygenOS / ColorOS)",
                steps = COLOROS_STEPS,
            )
            "xiaomi", "redmi", "poco" -> OemGuidance(
                manufacturerTitle = "Xiaomi / Redmi / POCO (HyperOS / MIUI)",
                steps = XIAOMI_STEPS,
            )
            "samsung" -> OemGuidance(
                manufacturerTitle = "Samsung (One UI)",
                steps = SAMSUNG_STEPS,
            )
            "vivo", "iqoo" -> OemGuidance(
                manufacturerTitle = "Vivo / iQOO (Funtouch OS)",
                steps = VIVO_STEPS,
            )
            "huawei", "honor" -> OemGuidance(
                manufacturerTitle = "Huawei / Honor",
                steps = HUAWEI_STEPS,
            )
            else -> OemGuidance(
                manufacturerTitle = "Standard Android",
                steps = GENERIC_STEPS,
            )
        }
    }

    fun notificationAccessIntent(): Intent =
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)

    fun batteryOptimizationIntent(context: Context): Intent {
        val optimizationIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        if (optimizationIntent.resolveActivity(context.packageManager) != null) {
            return optimizationIntent
        }
        return Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null),
        )
    }
}
