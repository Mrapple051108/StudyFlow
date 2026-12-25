package com.studyflow.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.studyflow.core.model.SyncConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.IOException

private val Context.studyFlowDataStore: DataStore<Preferences> by preferencesDataStore(name = "studyflow_prefs")

class SettingsStore(
    context: Context,
    private val tokenVault: TokenVault
) {
    private val dataStore = context.applicationContext.studyFlowDataStore
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val activeSessionsSerializer = MapSerializer(String.serializer(), String.serializer())

    private val safePrefs: Flow<Preferences> = dataStore.data.catch { error ->
        if (error is IOException) emit(emptyPreferences()) else throw error
    }

    val themeMode: Flow<String> = safePrefs.map { prefs ->
        val mode = prefs[KEY_THEME_MODE] ?: THEME_SYSTEM
        if (mode in VALID_THEMES) mode else THEME_SYSTEM
    }

    suspend fun setThemeMode(mode: String) {
        val normalized = if (mode in VALID_THEMES) mode else THEME_SYSTEM
        dataStore.edit { prefs ->
            prefs[KEY_THEME_MODE] = normalized
        }
    }

    val currentCourseId: Flow<String?> = safePrefs.map { prefs ->
        prefs[KEY_CURRENT_COURSE_ID]?.takeIf { it.isNotBlank() }
    }

    suspend fun setCurrentCourseId(id: String?) {
        dataStore.edit { prefs ->
            if (id.isNullOrBlank()) {
                prefs.remove(KEY_CURRENT_COURSE_ID)
            } else {
                prefs[KEY_CURRENT_COURSE_ID] = id.trim()
            }
        }
    }

    val seededOnce: Flow<Boolean> = safePrefs.map { prefs ->
        prefs[KEY_SEEDED_ONCE] ?: false
    }

    suspend fun markSeededOnce() {
        dataStore.edit { prefs ->
            prefs[KEY_SEEDED_ONCE] = true
        }
    }

    val syncConfigFlow: Flow<SyncConfig> = combine(
        safePrefs,
        tokenVault.hasTokenFlow
    ) { prefs, hasToken ->
        SyncConfig(
            repo = prefs[KEY_SYNC_REPO]?.takeIf { it.isNotBlank() } ?: DEFAULT_REPO,
            branch = prefs[KEY_SYNC_BRANCH]?.takeIf { it.isNotBlank() } ?: DEFAULT_BRANCH,
            mirrorPrefix = prefs[KEY_SYNC_MIRROR_PREFIX].orEmpty(),
            proxyUrl = prefs[KEY_SYNC_PROXY_URL].orEmpty(),
            useSystemProxy = prefs[KEY_SYNC_USE_SYSTEM_PROXY] ?: true,
            hasToken = hasToken
        )
    }

    suspend fun getSyncConfig(): SyncConfig = syncConfigFlow.first()

    suspend fun saveSyncConfig(
        repo: String,
        branch: String,
        mirrorPrefix: String,
        proxyUrl: String,
        useSystemProxy: Boolean,
        token: String? = null,
        clearToken: Boolean = false
    ) {
        val cleanRepo = repo.trim().ifEmpty { DEFAULT_REPO }
        val cleanBranch = branch.trim().ifEmpty { DEFAULT_BRANCH }
        val cleanMirror = mirrorPrefix.trim()
        val cleanProxy = proxyUrl.trim()

        dataStore.edit { prefs ->
            prefs[KEY_SYNC_REPO] = cleanRepo
            prefs[KEY_SYNC_BRANCH] = cleanBranch
            prefs[KEY_SYNC_MIRROR_PREFIX] = cleanMirror
            prefs[KEY_SYNC_PROXY_URL] = cleanProxy
            prefs[KEY_SYNC_USE_SYSTEM_PROXY] = useSystemProxy
        }

        if (clearToken) {
            tokenVault.clearToken()
        } else if (!token.isNullOrBlank()) {
            tokenVault.saveToken(token.trim())
        }
    }

    val activeSessionsFlow: Flow<Map<String, String>> = safePrefs.map { prefs ->
        decodeActiveSessions(prefs[KEY_ACTIVE_SESSIONS_JSON])
    }

    suspend fun getActiveSession(courseId: String): String? {
        return activeSessionsFlow.first()[courseId]
    }

    suspend fun setActiveSession(courseId: String, sessionId: String?) {
        dataStore.edit { prefs ->
            val current = decodeActiveSessions(prefs[KEY_ACTIVE_SESSIONS_JSON]).toMutableMap()
            if (sessionId.isNullOrBlank()) {
                current.remove(courseId)
            } else {
                current[courseId] = sessionId
            }
            prefs[KEY_ACTIVE_SESSIONS_JSON] = json.encodeToString(activeSessionsSerializer, current)
        }
    }

    private fun decodeActiveSessions(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            json.decodeFromString(activeSessionsSerializer, raw)
        }.getOrDefault(emptyMap())
    }

    companion object {
        const val THEME_SYSTEM = "system"
        const val THEME_LIGHT = "light"
        const val THEME_DARK = "dark"
        private val VALID_THEMES = setOf(THEME_SYSTEM, THEME_LIGHT, THEME_DARK)

        const val DEFAULT_REPO = "Mrapple051108/StudyFlow"
        const val DEFAULT_BRANCH = "main"

        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_CURRENT_COURSE_ID = stringPreferencesKey("current_course_id")
        private val KEY_SEEDED_ONCE = booleanPreferencesKey("seeded_once")
        private val KEY_SYNC_REPO = stringPreferencesKey("sync_repo")
        private val KEY_SYNC_BRANCH = stringPreferencesKey("sync_branch")
        private val KEY_SYNC_MIRROR_PREFIX = stringPreferencesKey("sync_mirror_prefix")
        private val KEY_SYNC_PROXY_URL = stringPreferencesKey("sync_proxy_url")
        private val KEY_SYNC_USE_SYSTEM_PROXY = booleanPreferencesKey("sync_use_system_proxy")
        private val KEY_ACTIVE_SESSIONS_JSON = stringPreferencesKey("active_sessions_json")
    }
}
