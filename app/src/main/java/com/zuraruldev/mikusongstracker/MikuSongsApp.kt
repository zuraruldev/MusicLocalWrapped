package com.zuraruldev.mikusongstracker

import android.app.Application
import androidx.work.Configuration
import com.zuraruldev.mikusongstracker.di.AppContainer
import com.zuraruldev.mikusongstracker.tracking.TrackingWatchdogScheduler

/**
 * Application entry point initializing the DI container, providing WorkManager configuration
 * on-demand, and scheduling the background tracking watchdog.
 */
class MikuSongsApp : Application(), Configuration.Provider {
    lateinit var container: AppContainer
        private set

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        TrackingWatchdogScheduler.ensureScheduled(this)
    }
}
