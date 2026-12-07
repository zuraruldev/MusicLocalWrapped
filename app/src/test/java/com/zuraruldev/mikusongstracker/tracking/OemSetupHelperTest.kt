package com.zuraruldev.mikusongstracker.tracking

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OemSetupHelperTest {
    private lateinit var context: Application

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners", null)
    }

    @Test
    fun oppoAndRealmeReceiveColorOsSteps() {
        val oppo = OemSetupHelper.guidanceForManufacturer("OPPO")
        val realme = OemSetupHelper.guidanceForManufacturer("realme")

        assertTrue(oppo.manufacturerTitle.contains("OPPO", ignoreCase = true))
        assertTrue(realme.manufacturerTitle.contains("Realme", ignoreCase = true))
        assertTrue(oppo.steps.isNotEmpty())
        assertTrue(realme.steps.isNotEmpty())

        val oppoJoined = oppo.steps.joinToString("\n")
        val realmeJoined = realme.steps.joinToString("\n")
        assertTrue(
            "Expected OPPO guidance to mention Auto-launch, got: $oppoJoined",
            oppoJoined.contains("auto-launch", ignoreCase = true) ||
                oppoJoined.contains("autostart", ignoreCase = true),
        )
        assertTrue(
            "Expected OPPO guidance to mention Allow background activity, got: $oppoJoined",
            oppoJoined.contains("allow background activity", ignoreCase = true),
        )
        assertTrue(
            "Expected Realme guidance to mention Auto-launch, got: $realmeJoined",
            realmeJoined.contains("auto-launch", ignoreCase = true) ||
                realmeJoined.contains("autostart", ignoreCase = true),
        )
        assertTrue(
            "Expected Realme guidance to mention Allow background activity, got: $realmeJoined",
            realmeJoined.contains("allow background activity", ignoreCase = true),
        )
    }

    @Test
    fun xiaomiSamsungAndGenericReturnDistinctGuidance() {
        val xiaomi = OemSetupHelper.guidanceForManufacturer("Xiaomi")
        val samsung = OemSetupHelper.guidanceForManufacturer("samsung")
        val google = OemSetupHelper.guidanceForManufacturer("Google")

        assertTrue(xiaomi.steps.isNotEmpty())
        assertTrue(samsung.steps.isNotEmpty())
        assertTrue(google.steps.isNotEmpty())

        assertNotEquals(xiaomi.manufacturerTitle, samsung.manufacturerTitle)
        assertNotEquals(xiaomi.manufacturerTitle, google.manufacturerTitle)
        assertNotEquals(samsung.manufacturerTitle, google.manufacturerTitle)

        assertNotEquals(xiaomi.steps, samsung.steps)
        assertNotEquals(xiaomi.steps, google.steps)
        assertNotEquals(samsung.steps, google.steps)

        assertTrue(xiaomi.steps.joinToString("\n").contains("autostart", ignoreCase = true))
        assertTrue(samsung.steps.joinToString("\n").contains("unrestricted", ignoreCase = true))
        assertTrue(google.steps.joinToString("\n").contains("battery", ignoreCase = true))
    }

    @Test
    fun trackingHealthPriorityOrder() {
        // PERMISSION_MISSING beats PAUSED, DISCONNECTED, and TRACKING.
        assertEquals(
            TrackingHealth.PERMISSION_MISSING,
            TrackingStatusRegistry.computeHealth(
                hasNotificationAccess = false,
                isBound = false,
                isPaused = false,
            ),
        )
        assertEquals(
            TrackingHealth.PERMISSION_MISSING,
            TrackingStatusRegistry.computeHealth(
                hasNotificationAccess = false,
                isBound = true,
                isPaused = true,
            ),
        )

        // PAUSED beats DISCONNECTED and TRACKING when permission is granted.
        assertEquals(
            TrackingHealth.PAUSED,
            TrackingStatusRegistry.computeHealth(
                hasNotificationAccess = true,
                isBound = false,
                isPaused = true,
            ),
        )
        assertEquals(
            TrackingHealth.PAUSED,
            TrackingStatusRegistry.computeHealth(
                hasNotificationAccess = true,
                isBound = true,
                isPaused = true,
            ),
        )

        // DISCONNECTED beats TRACKING when permission is granted and not paused.
        assertEquals(
            TrackingHealth.DISCONNECTED,
            TrackingStatusRegistry.computeHealth(
                hasNotificationAccess = true,
                isBound = false,
                isPaused = false,
            ),
        )

        // TRACKING when permission granted, bound, and not paused.
        assertEquals(
            TrackingHealth.TRACKING,
            TrackingStatusRegistry.computeHealth(
                hasNotificationAccess = true,
                isBound = true,
                isPaused = false,
            ),
        )
    }

    @Test
    fun notificationAccessDetectsEnabledListenerInSettings() {
        assertFalse(OemSetupHelper.hasNotificationAccess(context))

        val listenerComponent = ComponentName(context, MediaTrackingService::class.java)
        Settings.Secure.putString(
            context.contentResolver,
            "enabled_notification_listeners",
            listenerComponent.flattenToString(),
        )

        assertTrue(OemSetupHelper.hasNotificationAccess(context))
    }

    @Test
    fun intentsTargetNotificationAndBatteryOptimizationSettings() {
        assertEquals(
            Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS,
            OemSetupHelper.notificationAccessIntent().action,
        )

        // Without a system Battery Optimization handler, safely falls back to App Details.
        val fallbackIntent = OemSetupHelper.batteryOptimizationIntent(context)
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, fallbackIntent.action)
        assertEquals("package:${context.packageName}", fallbackIntent.dataString)

        // When Settings handles ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS, returns it directly.
        val shadowPm = Shadows.shadowOf(context.packageManager)
        val settingsComponent = ComponentName("com.android.settings", "com.android.settings.BatteryOptActivity")
        shadowPm.addActivityIfNotPresent(settingsComponent)
        shadowPm.addIntentFilterForActivity(
            settingsComponent,
            IntentFilter(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
            },
        )
        val batteryIntent = OemSetupHelper.batteryOptimizationIntent(context)
        assertEquals(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS, batteryIntent.action)
    }

    @Test
    fun batteryOptimizationReadsPowerManagerExemptionState() {
        val powerManager = context.getSystemService(PowerManager::class.java)
        val shadowPower = Shadows.shadowOf(powerManager)
        assertFalse(OemSetupHelper.isIgnoringBatteryOptimizations(context))

        shadowPower.setIgnoringBatteryOptimizations(context.packageName, true)
        assertTrue(OemSetupHelper.isIgnoringBatteryOptimizations(context))
    }
}
