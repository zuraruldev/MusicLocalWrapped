package com.zuraruldev.mikusongstracker.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * User-configurable tracking, filtering, Wrapped preview, and personalization settings.
 */
data class UserPrefs(
    val trackingPaused: Boolean = false,
    val maxDurationMinutes: Int? = 20,
    val disconnectWarningEnabled: Boolean = true,
    val persistentNotificationEnabled: Boolean = false,
    val previewWrappedEarly: Boolean = false,
    val bannerParticlesEnabled: Boolean = true,
    val greetingName: String = "master",
    val supportUrl: String = "https://github.com/zuraruldev/MusicLocalWrapped",
)

/**
 * Preferences DataStore wrapper exposing reactive [UserPrefs] and atomic suspend mutators.
 */
class AppPreferences internal constructor(
    private val dataStore: DataStore<Preferences>,
) {
    constructor(context: Context) : this(dataStoreFor(context))

    val prefsFlow: Flow<UserPrefs> = dataStore.data
        .catch { error ->
            if (error is IOException) {
                emit(emptyPreferences())
            } else {
                throw error
            }
        }
        .map { prefs ->
            val defaults = UserPrefs()
            // Sentinel <= 0 distinguishes an explicit "Off" (null) setting from an unset key (default 20).
            val maxDuration = when (val stored = prefs[KEY_MAX_DURATION_MINUTES]) {
                null -> defaults.maxDurationMinutes
                in Int.MIN_VALUE..0 -> null
                else -> stored
            }
            UserPrefs(
                trackingPaused = prefs[KEY_TRACKING_PAUSED] ?: defaults.trackingPaused,
                maxDurationMinutes = maxDuration,
                disconnectWarningEnabled = prefs[KEY_DISCONNECT_WARNING_ENABLED] ?: defaults.disconnectWarningEnabled,
                persistentNotificationEnabled = prefs[KEY_PERSISTENT_NOTIFICATION_ENABLED]
                    ?: defaults.persistentNotificationEnabled,
                previewWrappedEarly = prefs[KEY_PREVIEW_WRAPPED_EARLY] ?: defaults.previewWrappedEarly,
                bannerParticlesEnabled = prefs[KEY_BANNER_PARTICLES_ENABLED]
                    ?: defaults.bannerParticlesEnabled,
                greetingName = prefs[KEY_GREETING_NAME]?.takeIf { it.isNotBlank() } ?: defaults.greetingName,
                supportUrl = prefs[KEY_SUPPORT_URL]?.takeIf { it.isNotBlank() } ?: defaults.supportUrl,
            )
        }

    suspend fun currentPrefs(): UserPrefs = prefsFlow.first()

    suspend fun setTrackingPaused(paused: Boolean) {
        dataStore.edit { it[KEY_TRACKING_PAUSED] = paused }
    }

    suspend fun setMaxDurationMinutes(minutes: Int?) {
        dataStore.edit { writeMaxDuration(it, minutes) }
    }

    suspend fun setDisconnectWarningEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_DISCONNECT_WARNING_ENABLED] = enabled }
    }

    suspend fun setPersistentNotificationEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_PERSISTENT_NOTIFICATION_ENABLED] = enabled }
    }

    suspend fun setPreviewWrappedEarly(enabled: Boolean) {
        dataStore.edit { it[KEY_PREVIEW_WRAPPED_EARLY] = enabled }
    }

    suspend fun setBannerParticlesEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_BANNER_PARTICLES_ENABLED] = enabled }
    }

    suspend fun setGreetingName(name: String) {
        val cleaned = name.trim().ifEmpty { UserPrefs().greetingName }
        dataStore.edit { it[KEY_GREETING_NAME] = cleaned }
    }

    suspend fun setSupportUrl(url: String) {
        val cleaned = url.trim().ifEmpty { UserPrefs().supportUrl }
        dataStore.edit { it[KEY_SUPPORT_URL] = cleaned }
    }

    suspend fun setAll(prefs: UserPrefs) {
        val defaults = UserPrefs()
        dataStore.edit { store ->
            store[KEY_TRACKING_PAUSED] = prefs.trackingPaused
            writeMaxDuration(store, prefs.maxDurationMinutes)
            store[KEY_DISCONNECT_WARNING_ENABLED] = prefs.disconnectWarningEnabled
            store[KEY_PERSISTENT_NOTIFICATION_ENABLED] = prefs.persistentNotificationEnabled
            store[KEY_PREVIEW_WRAPPED_EARLY] = prefs.previewWrappedEarly
            store[KEY_BANNER_PARTICLES_ENABLED] = prefs.bannerParticlesEnabled
            store[KEY_GREETING_NAME] = prefs.greetingName.trim().ifEmpty { defaults.greetingName }
            store[KEY_SUPPORT_URL] = prefs.supportUrl.trim().ifEmpty { defaults.supportUrl }
        }
    }

    private fun writeMaxDuration(store: MutablePreferences, minutes: Int?) {
        store[KEY_MAX_DURATION_MINUTES] = minutes?.takeIf { it > 0 } ?: MAX_DURATION_OFF_SENTINEL
    }

    private companion object {
        const val PREFS_FILE_NAME = "miku_songs_prefs"
        const val MAX_DURATION_OFF_SENTINEL = -1

        val KEY_TRACKING_PAUSED = booleanPreferencesKey("tracking_paused")
        val KEY_MAX_DURATION_MINUTES = intPreferencesKey("max_duration_minutes")
        val KEY_DISCONNECT_WARNING_ENABLED = booleanPreferencesKey("disconnect_warning_enabled")
        val KEY_PERSISTENT_NOTIFICATION_ENABLED = booleanPreferencesKey("persistent_notification_enabled")
        val KEY_PREVIEW_WRAPPED_EARLY = booleanPreferencesKey("preview_wrapped_early")
        val KEY_BANNER_PARTICLES_ENABLED = booleanPreferencesKey("banner_particles_enabled")
        val KEY_GREETING_NAME = stringPreferencesKey("greeting_name")
        val KEY_SUPPORT_URL = stringPreferencesKey("support_url")

        val storesByPath = ConcurrentHashMap<String, DataStore<Preferences>>()

        fun dataStoreFor(context: Context): DataStore<Preferences> {
            val appContext = context.applicationContext ?: context
            val file = appContext.preferencesDataStoreFile(PREFS_FILE_NAME)
            return storesByPath.computeIfAbsent(file.canonicalPath) {
                PreferenceDataStoreFactory.create(
                    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                    produceFile = { file },
                )
            }
        }
    }
}
