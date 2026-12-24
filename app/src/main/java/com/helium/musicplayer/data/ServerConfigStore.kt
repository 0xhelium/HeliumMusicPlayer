package com.helium.musicplayer.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.helium.musicplayer.core.model.AppColorTheme
import com.helium.musicplayer.core.model.ReplayGainMode
import com.helium.musicplayer.core.model.SavedPlaybackSnapshot
import com.helium.musicplayer.core.model.ServerConfig
import com.helium.musicplayer.core.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.heliumDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "helium_music_settings"
)

data class AppPreferences(
    val servers: List<ServerConfig> = emptyList(),
    val localEnabled: Boolean = true,
    val selectedSourceFilter: String = SOURCE_FILTER_ALL,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val colorTheme: AppColorTheme = AppColorTheme.WARM_SAND_OLIVE,
    val dynamicPlayerBackground: Boolean = true,
    val replayGainMode: ReplayGainMode = ReplayGainMode.TRACK,
    val bluetoothLyricsEnabled: Boolean = false,
    val streamCacheLimitMb: Int = 1024,
    val deepSeekApiKey: String = "",
    val deepSeekBaseUrl: String = DEFAULT_DEEPSEEK_BASE_URL,
    val deepSeekModel: String = DEFAULT_DEEPSEEK_MODEL,
    val deepSeekCandidateLimit: Int = DEFAULT_DEEPSEEK_CANDIDATE_LIMIT,
    val offlineModeEnabled: Boolean = false,
    val autoplayEnabled: Boolean = true,
    val crossfadeDurationSec: Int = 0,
    val lyricAlignmentLeft: Boolean = false,
    val searchHistory: List<String> = emptyList()
) {
    val hasDeepSeekConfigured: Boolean get() = deepSeekApiKey.isNotBlank()

    companion object {
        const val SOURCE_FILTER_ALL = "all"
        const val DEFAULT_DEEPSEEK_BASE_URL = "https://api.deepseek.com"
        const val DEFAULT_DEEPSEEK_MODEL = "deepseek-chat"
        const val DEFAULT_DEEPSEEK_CANDIDATE_LIMIT = 450
    }
}

class ServerConfigStore(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private object Keys {
        val SERVERS_JSON = stringPreferencesKey("servers_json")
        val LOCAL_ENABLED = booleanPreferencesKey("local_enabled")
        val SOURCE_FILTER = stringPreferencesKey("source_filter")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val COLOR_THEME = stringPreferencesKey("color_theme")
        val DYNAMIC_PLAYER_BG = booleanPreferencesKey("dynamic_player_bg")
        val REPLAY_GAIN_MODE = stringPreferencesKey("replay_gain_mode")
        val BLUETOOTH_LYRICS = booleanPreferencesKey("bluetooth_lyrics")
        val STREAM_CACHE_LIMIT_MB = intPreferencesKey("stream_cache_limit_mb")
        val PLAYBACK_SNAPSHOT_JSON = stringPreferencesKey("playback_snapshot_json")
        val DEEPSEEK_API_KEY = stringPreferencesKey("deepseek_api_key")
        val DEEPSEEK_BASE_URL = stringPreferencesKey("deepseek_base_url")
        val DEEPSEEK_MODEL = stringPreferencesKey("deepseek_model")
        val DEEPSEEK_CANDIDATE_LIMIT = intPreferencesKey("deepseek_candidate_limit")
        val OFFLINE_MODE_ENABLED = booleanPreferencesKey("offline_mode_enabled")
        val AUTOPLAY_ENABLED = booleanPreferencesKey("autoplay_enabled")
        val CROSSFADE_DURATION_SEC = intPreferencesKey("crossfade_duration_sec")
        val LYRIC_ALIGNMENT_LEFT = booleanPreferencesKey("lyric_alignment_left")
        val SEARCH_HISTORY_JSON = stringPreferencesKey("search_history_json")
    }

    val preferencesFlow: Flow<AppPreferences> = context.heliumDataStore.data.map { prefs ->
        val servers = decodeServers(prefs[Keys.SERVERS_JSON])
        val themeMode = prefs[Keys.THEME_MODE]?.let {
            runCatching { ThemeMode.valueOf(it) }.getOrNull()
        } ?: ThemeMode.SYSTEM
        val colorTheme = prefs[Keys.COLOR_THEME]?.let {
            runCatching { AppColorTheme.valueOf(it) }.getOrNull()
        } ?: AppColorTheme.WARM_SAND_OLIVE
        val replayGainMode = prefs[Keys.REPLAY_GAIN_MODE]?.let {
            runCatching { ReplayGainMode.valueOf(it) }.getOrNull()
        } ?: ReplayGainMode.TRACK
        val searchHistory = prefs[Keys.SEARCH_HISTORY_JSON]?.let { raw ->
            runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
        }.orEmpty()

        AppPreferences(
            servers = servers,
            localEnabled = prefs[Keys.LOCAL_ENABLED] ?: true,
            selectedSourceFilter = prefs[Keys.SOURCE_FILTER] ?: AppPreferences.SOURCE_FILTER_ALL,
            themeMode = themeMode,
            colorTheme = colorTheme,
            dynamicPlayerBackground = prefs[Keys.DYNAMIC_PLAYER_BG] ?: true,
            replayGainMode = replayGainMode,
            bluetoothLyricsEnabled = prefs[Keys.BLUETOOTH_LYRICS] ?: false,
            streamCacheLimitMb = prefs[Keys.STREAM_CACHE_LIMIT_MB] ?: 1024,
            deepSeekApiKey = prefs[Keys.DEEPSEEK_API_KEY].orEmpty(),
            deepSeekBaseUrl = prefs[Keys.DEEPSEEK_BASE_URL]
                ?.takeIf { it.isNotBlank() } ?: AppPreferences.DEFAULT_DEEPSEEK_BASE_URL,
            deepSeekModel = prefs[Keys.DEEPSEEK_MODEL]
                ?.takeIf { it.isNotBlank() } ?: AppPreferences.DEFAULT_DEEPSEEK_MODEL,
            deepSeekCandidateLimit = (prefs[Keys.DEEPSEEK_CANDIDATE_LIMIT]
                ?: AppPreferences.DEFAULT_DEEPSEEK_CANDIDATE_LIMIT).coerceIn(150, 500),
            offlineModeEnabled = prefs[Keys.OFFLINE_MODE_ENABLED] ?: false,
            autoplayEnabled = prefs[Keys.AUTOPLAY_ENABLED] ?: true,
            crossfadeDurationSec = (prefs[Keys.CROSSFADE_DURATION_SEC] ?: 0).coerceIn(0, 8),
            lyricAlignmentLeft = prefs[Keys.LYRIC_ALIGNMENT_LEFT] ?: false,
            searchHistory = searchHistory
        )
    }

    suspend fun upsertServer(server: ServerConfig) {
        context.heliumDataStore.edit { prefs ->
            val current = decodeServers(prefs[Keys.SERVERS_JSON])
            val updated = current.filterNot { it.id == server.id } + server
            prefs[Keys.SERVERS_JSON] = json.encodeToString(updated)
        }
    }

    suspend fun deleteServer(serverId: String) {
        context.heliumDataStore.edit { prefs ->
            val current = decodeServers(prefs[Keys.SERVERS_JSON])
            val updated = current.filterNot { it.id == serverId }
            prefs[Keys.SERVERS_JSON] = json.encodeToString(updated)
            if (prefs[Keys.SOURCE_FILTER] == serverId) {
                prefs[Keys.SOURCE_FILTER] = AppPreferences.SOURCE_FILTER_ALL
            }
        }
    }

    suspend fun setLocalEnabled(enabled: Boolean) {
        context.heliumDataStore.edit { it[Keys.LOCAL_ENABLED] = enabled }
    }

    suspend fun setSelectedSourceFilter(sourceFilter: String) {
        context.heliumDataStore.edit { it[Keys.SOURCE_FILTER] = sourceFilter }
    }

    suspend fun setThemeMode(themeMode: ThemeMode) {
        context.heliumDataStore.edit { it[Keys.THEME_MODE] = themeMode.name }
    }

    suspend fun setColorTheme(colorTheme: AppColorTheme) {
        context.heliumDataStore.edit { it[Keys.COLOR_THEME] = colorTheme.name }
    }

    suspend fun setDynamicPlayerBackground(enabled: Boolean) {
        context.heliumDataStore.edit { it[Keys.DYNAMIC_PLAYER_BG] = enabled }
    }

    suspend fun setReplayGainMode(mode: ReplayGainMode) {
        context.heliumDataStore.edit { it[Keys.REPLAY_GAIN_MODE] = mode.name }
    }

    suspend fun setBluetoothLyricsEnabled(enabled: Boolean) {
        context.heliumDataStore.edit { it[Keys.BLUETOOTH_LYRICS] = enabled }
    }

    suspend fun setStreamCacheLimitMb(limitMb: Int) {
        context.heliumDataStore.edit { it[Keys.STREAM_CACHE_LIMIT_MB] = limitMb }
    }

    suspend fun setOfflineModeEnabled(enabled: Boolean) {
        context.heliumDataStore.edit { it[Keys.OFFLINE_MODE_ENABLED] = enabled }
    }

    suspend fun setAutoplayEnabled(enabled: Boolean) {
        context.heliumDataStore.edit { it[Keys.AUTOPLAY_ENABLED] = enabled }
    }

    suspend fun setCrossfadeDurationSec(seconds: Int) {
        context.heliumDataStore.edit { it[Keys.CROSSFADE_DURATION_SEC] = seconds.coerceIn(0, 8) }
    }

    suspend fun setLyricAlignmentLeft(leftAligned: Boolean) {
        context.heliumDataStore.edit { it[Keys.LYRIC_ALIGNMENT_LEFT] = leftAligned }
    }

    suspend fun recordSearchQuery(query: String) {
        val trimmed = query.trim()
        if (trimmed.length < 2) return
        context.heliumDataStore.edit { prefs ->
            val current = prefs[Keys.SEARCH_HISTORY_JSON]?.let { raw ->
                runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
            }.orEmpty()
            val updated = (listOf(trimmed) + current.filterNot { it.equals(trimmed, ignoreCase = true) }).take(12)
            prefs[Keys.SEARCH_HISTORY_JSON] = json.encodeToString(updated)
        }
    }

    suspend fun removeSearchQuery(query: String) {
        context.heliumDataStore.edit { prefs ->
            val current = prefs[Keys.SEARCH_HISTORY_JSON]?.let { raw ->
                runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
            }.orEmpty()
            prefs[Keys.SEARCH_HISTORY_JSON] = json.encodeToString(current.filterNot { it == query })
        }
    }

    suspend fun clearSearchHistory() {
        context.heliumDataStore.edit { prefs ->
            prefs[Keys.SEARCH_HISTORY_JSON] = "[]"
        }
    }

    suspend fun updateDeepSeekConfig(
        apiKey: String,
        baseUrl: String,
        model: String,
        candidateLimit: Int
    ) {
        context.heliumDataStore.edit { prefs ->
            prefs[Keys.DEEPSEEK_API_KEY] = apiKey.trim()
            prefs[Keys.DEEPSEEK_BASE_URL] = baseUrl.trim()
                .trimEnd('/')
                .ifBlank { AppPreferences.DEFAULT_DEEPSEEK_BASE_URL }
            prefs[Keys.DEEPSEEK_MODEL] = model.trim()
                .ifBlank { AppPreferences.DEFAULT_DEEPSEEK_MODEL }
            prefs[Keys.DEEPSEEK_CANDIDATE_LIMIT] = candidateLimit.coerceIn(150, 500)
        }
    }

    suspend fun savePlaybackSnapshot(snapshot: SavedPlaybackSnapshot) {
        val trimmed = snapshot.copy(queue = snapshot.queue.take(500))
        context.heliumDataStore.edit { prefs ->
            prefs[Keys.PLAYBACK_SNAPSHOT_JSON] = json.encodeToString(trimmed)
        }
    }

    suspend fun loadPlaybackSnapshot(): SavedPlaybackSnapshot? {
        val raw = context.heliumDataStore.data.first()[Keys.PLAYBACK_SNAPSHOT_JSON] ?: return null
        return runCatching { json.decodeFromString<SavedPlaybackSnapshot>(raw) }.getOrNull()
    }

    private fun decodeServers(raw: String?): List<ServerConfig> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<ServerConfig>>(raw) }
            .getOrDefault(emptyList())
    }
}
