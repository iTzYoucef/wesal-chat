package com.wesal.chat.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.gson.Gson
import com.wesal.chat.data.model.ThemeMode
import com.wesal.chat.data.model.User
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "wesal_prefs")

class PreferencesManager(private val context: Context) {
    private val gson = Gson()

    companion object {
        const val DEFAULT_SERVER_URL = "http://10.0.2.2:3000"
        private val KEY_TOKEN = stringPreferencesKey("auth_token")
        private val KEY_USER = stringPreferencesKey("current_user")
        private val KEY_SERVER_URL = stringPreferencesKey("server_url")
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_USE_SERVER = booleanPreferencesKey("use_server_mode")
        private val KEY_LAST_BACKUP = longPreferencesKey("last_drive_backup_at")
    }

    val tokenFlow: Flow<String?> = context.dataStore.data.map { it[KEY_TOKEN] }

    val userFlow: Flow<User?> = context.dataStore.data.map { prefs ->
        prefs[KEY_USER]?.let {
            runCatching { gson.fromJson(it, User::class.java) }.getOrNull()
        }
    }

    val serverUrlFlow: Flow<String> = context.dataStore.data.map { prefs ->
        normalizeServerUrl(prefs[KEY_SERVER_URL] ?: DEFAULT_SERVER_URL)
    }

    val themeModeFlow: Flow<ThemeMode> = context.dataStore.data.map { prefs ->
        ThemeMode.fromKey(prefs[KEY_THEME_MODE])
    }

    val useServerModeFlow: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[KEY_USE_SERVER] ?: false // Default: serverless local + Google Drive backup!
    }

    val lastBackupAtFlow: Flow<Long> = context.dataStore.data.map { prefs ->
        prefs[KEY_LAST_BACKUP] ?: 0L
    }

    suspend fun getToken(): String? = tokenFlow.first()

    suspend fun getServerUrl(): String = serverUrlFlow.first()

    suspend fun getUseServerMode(): Boolean = useServerModeFlow.first()

    suspend fun getLastBackupAt(): Long = lastBackupAtFlow.first()

    suspend fun saveSession(token: String, user: User) {
        context.dataStore.edit { prefs ->
            prefs[KEY_TOKEN] = token
            prefs[KEY_USER] = gson.toJson(user)
        }
    }

    suspend fun updateUser(user: User) {
        context.dataStore.edit { prefs ->
            prefs[KEY_USER] = gson.toJson(user)
        }
    }

    suspend fun clearSession() {
        context.dataStore.edit { prefs ->
            prefs.remove(KEY_TOKEN)
            prefs.remove(KEY_USER)
        }
    }

    suspend fun saveServerUrl(url: String) {
        val normalized = normalizeServerUrl(url)
        context.dataStore.edit { prefs ->
            prefs[KEY_SERVER_URL] = normalized
        }
    }

    suspend fun saveThemeMode(mode: ThemeMode) {
        context.dataStore.edit { prefs ->
            prefs[KEY_THEME_MODE] = mode.key
        }
    }

    suspend fun saveUseServerMode(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[KEY_USE_SERVER] = enabled
        }
    }

    suspend fun saveLastBackupAt(timestamp: Long) {
        context.dataStore.edit { prefs ->
            prefs[KEY_LAST_BACKUP] = timestamp
        }
    }

    fun normalizeServerUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) return DEFAULT_SERVER_URL
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "http://$trimmed"
        }
    }
}
