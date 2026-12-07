package com.zuraruldev.mikusongstracker.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * Local Room SQLite database for play history, ignore list, tracked apps, and cover art cache.
 */
@Database(
    entities = [
        PlayEventEntity::class,
        IgnoredEntryEntity::class,
        TrackedAppEntity::class,
        ArtCacheEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class MikuDatabase : RoomDatabase() {
    abstract fun statsDao(): StatsDao

    companion object {
        private const val DATABASE_NAME = "miku_songs_tracker.db"

        @Volatile
        private var instance: MikuDatabase? = null

        fun getInstance(context: Context): MikuDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    MikuDatabase::class.java,
                    DATABASE_NAME,
                ).build().also { instance = it }
            }
        }
    }
}
