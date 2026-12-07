package com.zuraruldev.mikusongstracker.di

import android.content.Context
import androidx.room.withTransaction
import com.zuraruldev.mikusongstracker.data.art.CoverArtRepository
import com.zuraruldev.mikusongstracker.data.backup.BackupManager
import com.zuraruldev.mikusongstracker.data.db.MikuDatabase
import com.zuraruldev.mikusongstracker.data.db.StatsDao
import com.zuraruldev.mikusongstracker.data.prefs.AppPreferences
import com.zuraruldev.mikusongstracker.data.wrapped.WrappedRepository

/**
 * Manual application-scoped dependency container exposing singletons for storage,
 * cover art caching, zip backup/restore, preferences, and Wrapped aggregation.
 */
class AppContainer(context: Context) {
    private val appContext: Context = context.applicationContext ?: context

    val database: MikuDatabase by lazy {
        MikuDatabase.getInstance(appContext)
    }

    val statsDao: StatsDao by lazy {
        database.statsDao()
    }

    val appPreferences: AppPreferences by lazy {
        AppPreferences(appContext)
    }

    val coverArtRepository: CoverArtRepository by lazy {
        CoverArtRepository(appContext, statsDao)
    }

    val backupManager: BackupManager by lazy {
        BackupManager(
            statsDao = statsDao,
            appPreferences = appPreferences,
            artDir = coverArtRepository.artDirectory(),
            runInTransaction = { block -> database.withTransaction { block() } },
        )
    }

    val wrappedRepository: WrappedRepository by lazy {
        WrappedRepository(statsDao)
    }
}
