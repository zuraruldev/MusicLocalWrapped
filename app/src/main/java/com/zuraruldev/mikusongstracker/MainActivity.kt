package com.zuraruldev.mikusongstracker

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zuraruldev.mikusongstracker.tracking.OemSetupHelper
import com.zuraruldev.mikusongstracker.ui.MikuAppRoot
import com.zuraruldev.mikusongstracker.ui.Routes
import com.zuraruldev.mikusongstracker.ui.theme.MikuSongsTheme

/**
 * Single-activity Compose entry point configured with Miku dark-teal edge-to-edge system bars
 * and deep-link handling for tracking setup/disconnect notifications.
 */
class MainActivity : ComponentActivity() {

    internal var pendingTabRoute by mutableStateOf<String?>(null)
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)

        if (savedInstanceState == null) {
            pendingTabRoute = resolveTargetRoute(
                intent = intent,
                hasNotificationAccess = OemSetupHelper.hasNotificationAccess(this),
            )
        }
        val appContainer = (application as MikuSongsApp).container

        setContent {
            MikuSongsTheme {
                MikuAppRoot(
                    appContainer = appContainer,
                    pendingTabRoute = pendingTabRoute,
                    onPendingTabConsumed = { pendingTabRoute = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingTabRoute = resolveTargetRoute(
            intent = intent,
            hasNotificationAccess = OemSetupHelper.hasNotificationAccess(this),
        )
    }

    companion object {
        const val ACTION_OPEN_TRACKING_SETUP = "com.zuraruldev.mikusongstracker.action.OPEN_TRACKING_SETUP"
        const val EXTRA_TARGET_ROUTE = "extra_target_route"

        /**
         * Resolves a validated top-level destination from an incoming [Intent], returning `null`
         * for absent or unknown routes so external intents cannot crash Compose navigation.
         */
        internal fun resolveTargetRoute(
            intent: Intent?,
            hasNotificationAccess: Boolean,
        ): String? {
            if (intent == null) return null
            val rawExtra = runCatching { intent.getStringExtra(EXTRA_TARGET_ROUTE) }.getOrNull()
            if (rawExtra != null) {
                val candidate = rawExtra.trim()
                return candidate.takeIf { it in Routes.TOP_LEVEL_ROUTES }
            }

            return if (intent.action == ACTION_OPEN_TRACKING_SETUP) {
                if (hasNotificationAccess) Routes.SETTINGS else Routes.HOME
            } else {
                null
            }
        }
    }
}
