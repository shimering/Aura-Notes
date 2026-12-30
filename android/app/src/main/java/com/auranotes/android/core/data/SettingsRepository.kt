package com.auranotes.android.core.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.auranotes.android.core.model.AppSettings
import com.auranotes.android.core.model.TabletToolbarPrefs
import com.auranotes.android.core.model.WritingOptions
import com.auranotes.android.feature.sync.AuthUser
import com.auranotes.android.feature.sync.PersistedCookie
import com.auranotes.android.feature.sync.SyncLogic
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import java.util.UUID

private val Context.auraDataStore: DataStore<Preferences> by preferencesDataStore(name = "aura_settings")

class SettingsRepository(private val context: Context) {

    companion object {
        const val DEFAULT_SYNC_ORIGIN = "https://aura-notes-pwa.gazarxperia.workers.dev"
    }

    private object Keys {
        val APP_SETTINGS = stringPreferencesKey("app_settings_json")
        val WRITING_OPTIONS = stringPreferencesKey("writing_options_json")
        val TABLET_TOOLBAR = stringPreferencesKey("tablet_toolbar_json")
        val MENU_OPACITY = floatPreferencesKey("menu_opacity")
        val CLIENT_DEVICE_ID = stringPreferencesKey("client_device_id")
        val DELETED_TOMBSTONES = stringPreferencesKey("deleted_tombstones_json")
        val SYNC_ORIGIN = stringPreferencesKey("sync_origin")
        val PERSISTED_COOKIES = stringPreferencesKey("persisted_cookies_json")
        val CACHED_AUTH_USER = stringPreferencesKey("cached_auth_user_json")
        val BEARER_TOKEN = stringPreferencesKey("auth_bearer_token")
        val GEMINI_API_KEY = stringPreferencesKey("gemini_api_key_local")
    }

    val appSettings: Flow<AppSettings> = context.auraDataStore.data.map { prefs ->
        prefs[Keys.APP_SETTINGS]?.let { raw ->
            runCatching { AuraJson.decodeFromString<AppSettings>(raw) }.getOrNull()
        } ?: AppSettings()
    }

    val writingOptions: Flow<WritingOptions> = context.auraDataStore.data.map { prefs ->
        prefs[Keys.WRITING_OPTIONS]?.let { raw ->
            runCatching { AuraJson.decodeFromString<WritingOptions>(raw) }.getOrNull()
        } ?: WritingOptions()
    }

    val tabletToolbarPrefs: Flow<TabletToolbarPrefs> = context.auraDataStore.data.map { prefs ->
        prefs[Keys.TABLET_TOOLBAR]?.let { raw ->
            runCatching { AuraJson.decodeFromString<TabletToolbarPrefs>(raw) }.getOrNull()
        } ?: TabletToolbarPrefs()
    }

    val menuOpacity: Flow<Float> = context.auraDataStore.data.map { prefs ->
        (prefs[Keys.MENU_OPACITY] ?: 0.25f).coerceIn(0.10f, 1.0f)
    }

    val syncOrigin: Flow<String> = context.auraDataStore.data.map { prefs ->
        prefs[Keys.SYNC_ORIGIN]?.trim()?.trimEnd('/')?.ifEmpty { DEFAULT_SYNC_ORIGIN } ?: DEFAULT_SYNC_ORIGIN
    }

    val geminiApiKey: Flow<String> = context.auraDataStore.data.map { prefs ->
        prefs[Keys.GEMINI_API_KEY] ?: ""
    }

    val cachedAuthUser: Flow<AuthUser?> = context.auraDataStore.data.map { prefs ->
        prefs[Keys.CACHED_AUTH_USER]?.let { raw ->
            runCatching { AuraJson.decodeFromString<AuthUser>(raw) }.getOrNull()
        }
    }

    suspend fun getAppSettingsOnce(): AppSettings = appSettings.first()

    suspend fun getSyncOriginOnce(): String = syncOrigin.first()

    suspend fun setSyncOrigin(origin: String) {
        val clean = origin.trim().trimEnd('/').ifEmpty { DEFAULT_SYNC_ORIGIN }
        context.auraDataStore.edit { it[Keys.SYNC_ORIGIN] = clean }
    }

    suspend fun getOrCreateDeviceId(): String {
        val existing = context.auraDataStore.data.first()[Keys.CLIENT_DEVICE_ID]
        if (!existing.isNullOrBlank()) return existing
        val created = "android-${UUID.randomUUID().toString().take(12)}"
        context.auraDataStore.edit { it[Keys.CLIENT_DEVICE_ID] = created }
        return created
    }

    suspend fun getDeletedTombstones(): Map<String, Long> {
        val raw = context.auraDataStore.data.first()[Keys.DELETED_TOMBSTONES] ?: return emptyMap()
        val parsed = runCatching { AuraJson.decodeFromString<Map<String, Long>>(raw) }.getOrDefault(emptyMap())
        return SyncLogic.pruneTombstones(parsed)
    }

    suspend fun recordDeletedNoteId(id: String, deletedAt: Long = System.currentTimeMillis()) {
        mergeDeletedTombstones(mapOf(id to deletedAt))
    }

    suspend fun mergeDeletedTombstones(incoming: Map<String, Long>) {
        if (incoming.isEmpty()) return
        context.auraDataStore.edit { prefs ->
            val current = prefs[Keys.DELETED_TOMBSTONES]?.let { raw ->
                runCatching { AuraJson.decodeFromString<Map<String, Long>>(raw) }.getOrNull()
            } ?: emptyMap()
            val merged = SyncLogic.pruneTombstones(current).toMutableMap()
            for ((id, ts) in SyncLogic.pruneTombstones(incoming)) {
                merged[id] = maxOf(merged[id] ?: 0L, ts)
            }
            prefs[Keys.DELETED_TOMBSTONES] = AuraJson.encodeToString(merged)
        }
    }

    suspend fun loadPersistedCookies(): List<PersistedCookie> {
        val raw = context.auraDataStore.data.first()[Keys.PERSISTED_COOKIES] ?: return emptyList()
        return runCatching { AuraJson.decodeFromString<List<PersistedCookie>>(raw) }.getOrDefault(emptyList())
    }

    suspend fun savePersistedCookies(cookies: List<PersistedCookie>) {
        context.auraDataStore.edit { prefs ->
            prefs[Keys.PERSISTED_COOKIES] = AuraJson.encodeToString(cookies)
        }
    }

    suspend fun getBearerToken(): String? =
        context.auraDataStore.data.first()[Keys.BEARER_TOKEN]?.takeIf { it.isNotBlank() }

    suspend fun setBearerToken(token: String?) {
        context.auraDataStore.edit { prefs ->
            if (token.isNullOrBlank()) prefs.remove(Keys.BEARER_TOKEN)
            else prefs[Keys.BEARER_TOKEN] = token.trim()
        }
    }

    suspend fun setGeminiApiKey(key: String) {
        context.auraDataStore.edit { prefs ->
            val clean = key.trim()
            if (clean.isEmpty()) prefs.remove(Keys.GEMINI_API_KEY)
            else prefs[Keys.GEMINI_API_KEY] = clean
        }
    }

    suspend fun setCachedAuthUser(user: AuthUser?) {
        context.auraDataStore.edit { prefs ->
            if (user == null) prefs.remove(Keys.CACHED_AUTH_USER)
            else prefs[Keys.CACHED_AUTH_USER] = AuraJson.encodeToString(user)
        }
    }

    suspend fun updateAppSettings(transform: (AppSettings) -> AppSettings) {
        context.auraDataStore.edit { prefs ->
            val current = prefs[Keys.APP_SETTINGS]?.let { raw ->
                runCatching { AuraJson.decodeFromString<AppSettings>(raw) }.getOrNull()
            } ?: AppSettings()
            val updated = transform(current).copy(updatedAt = System.currentTimeMillis())
            prefs[Keys.APP_SETTINGS] = AuraJson.encodeToString(updated)
        }
    }

    suspend fun updateWritingOptions(transform: (WritingOptions) -> WritingOptions) {
        context.auraDataStore.edit { prefs ->
            val current = prefs[Keys.WRITING_OPTIONS]?.let { raw ->
                runCatching { AuraJson.decodeFromString<WritingOptions>(raw) }.getOrNull()
            } ?: WritingOptions()
            prefs[Keys.WRITING_OPTIONS] = AuraJson.encodeToString(transform(current))
        }
    }

    suspend fun updateTabletToolbarPrefs(transform: (TabletToolbarPrefs) -> TabletToolbarPrefs) {
        context.auraDataStore.edit { prefs ->
            val current = prefs[Keys.TABLET_TOOLBAR]?.let { raw ->
                runCatching { AuraJson.decodeFromString<TabletToolbarPrefs>(raw) }.getOrNull()
            } ?: TabletToolbarPrefs()
            prefs[Keys.TABLET_TOOLBAR] = AuraJson.encodeToString(transform(current))
        }
    }

    suspend fun setMenuOpacity(opacity: Float) {
        context.auraDataStore.edit { prefs ->
            prefs[Keys.MENU_OPACITY] = opacity.coerceIn(0.10f, 1.0f)
        }
    }
}
