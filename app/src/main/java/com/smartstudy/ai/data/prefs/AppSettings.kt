package com.smartstudy.ai.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.smartstudy.ai.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "app_settings")

/** Device-only settings. Study settings that should sync live in Room (user_preferences). */
data class DeviceSettings(
    val serverUrl: String = BuildConfig.DEFAULT_API_URL,
    val aiEnabled: Boolean = true,
    val darkTheme: Boolean = true,
    val biometricLock: Boolean = false,
    val signedInEmail: String? = null,
    val streakReminders: Boolean = true,
    val weeklyGoal: Int = 70,
)

@Singleton
class AppSettings @Inject constructor(@ApplicationContext private val context: Context) {
    private object K {
        val user = stringPreferencesKey("current_user_id")
        val server = stringPreferencesKey("server_url")
        val ai = booleanPreferencesKey("ai_enabled")
        val dark = booleanPreferencesKey("dark_theme")
        val bio = booleanPreferencesKey("biometric_lock")
        val email = stringPreferencesKey("signed_in_email")
        val seq = longPreferencesKey("sync_server_seq")
        val streak = booleanPreferencesKey("streak_reminders")
        val goal = androidx.datastore.preferences.core.intPreferencesKey("weekly_goal")
    }

    /** Null until onboarding finishes; the nav graph uses this to pick the start screen. */
    val currentUserId: Flow<String?> = context.dataStore.data.map { it[K.user] }

    val device: Flow<DeviceSettings> = context.dataStore.data.map { p ->
        DeviceSettings(
            serverUrl = p[K.server] ?: BuildConfig.DEFAULT_API_URL,
            aiEnabled = p[K.ai] ?: true,
            darkTheme = p[K.dark] ?: true,
            biometricLock = p[K.bio] ?: false,
            signedInEmail = p[K.email],
            streakReminders = p[K.streak] ?: true,
            weeklyGoal = p[K.goal] ?: 70,
        )
    }

    suspend fun requireUserId(): String =
        currentUserId.first() ?: error("No profile yet: onboarding has not finished")

    suspend fun setCurrentUser(id: String) = context.dataStore.edit { it[K.user] = id }

    suspend fun update(transform: (DeviceSettings) -> DeviceSettings) {
        val next = transform(device.first())
        context.dataStore.edit {
            it[K.server] = next.serverUrl.trimEnd('/')
            it[K.ai] = next.aiEnabled
            it[K.dark] = next.darkTheme
            it[K.bio] = next.biometricLock
            it[K.streak] = next.streakReminders
            it[K.goal] = next.weeklyGoal.coerceIn(10, 500)
            if (next.signedInEmail == null) it.remove(K.email) else it[K.email] = next.signedInEmail
        }
    }

    suspend fun syncSeq(): Long = context.dataStore.data.first()[K.seq] ?: 0L
    suspend fun setSyncSeq(v: Long) = context.dataStore.edit { it[K.seq] = v }

    suspend fun clearAll() = context.dataStore.edit { it.clear() }
}
