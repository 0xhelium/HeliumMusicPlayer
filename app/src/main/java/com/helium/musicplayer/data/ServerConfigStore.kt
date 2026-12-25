package com.helium.musicplayer.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.helium.musicplayer.core.model.AppColorTheme
import com.helium.musicplayer.core.model.LocalScanMode
import com.helium.musicplayer.core.model.MiniPlayerStyle
import com.helium.musicplayer.core.model.PlayerCoverStyle
import com.helium.musicplayer.core.model.ReplayGainMode
import com.helium.musicplayer.core.model.SavedPlaybackSnapshot
import com.helium.musicplayer.core.model.ServerConfig
import com.helium.musicplayer.core.model.SourceType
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
    val playerCoverStyle: PlayerCoverStyle = PlayerCoverStyle.CLASSIC,
    val miniPlayerStyle: MiniPlayerStyle = MiniPlayerStyle.FROSTED_GLASS,
    val playbackSpeed: Float = 1.0f,
    val replayGainMode: ReplayGainMode = ReplayGainMode.TRACK,
    val bluetoothLyricsEnabled: Boolean = false,
    val vivoOriginOsCardEnabled: Boolean = true,
    val streamCacheLimitMb: Int = 1024,
    val deepSeekApiKey: String = "",
    val deepSeekBaseUrl: String = DEFAULT_DEEPSEEK_BASE_URL,
    val deepSeekModel: String = DEFAULT_DEEPSEEK_MODEL,
    val deepSeekCandidateLimit: Int = DEFAULT_DEEPSEEK_CANDIDATE_LIMIT,
    val offlineModeEnabled: Boolean = false,
    val autoplayEnabled: Boolean = true,
    val crossfadeDurationSec: Int = 0,
    val lyricAlignmentLeft: Boolean = false,
    val searchHistory: List<String> = emptyList(),
    // Public Metadata Enrichment settings
    val metadataEnrichEnabled: Boolean = true,
    val enrichCoversEnabled: Boolean = true,
    val enrichLyricsEnabled: Boolean = true,
    val enrichArtistInfoEnabled: Boolean = true,
    val enrichUseLrclib: Boolean = true,
    val enrichUseItunes: Boolean = true,
    val enrichUseMusicBrainz: Boolean = true,
    val enrichUseDeezer: Boolean = true,
    val enrichUseWikipedia: Boolean = true,
    val customLyricsApiUrl: String = "",
    val lastFmApiKey: String = "",
    // Local music folder scan settings
    val localScanMode: LocalScanMode = LocalScanMode.ALL,
    val localIncludedFolders: List<String> = emptyList(),
    val localExcludedFolders: List<String> = emptyList(),
    val localMinDurationSec: Int = 30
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
        val PLAYER_COVER_STYLE = stringPreferencesKey("player_cover_style")
        val MINI_PLAYER_STYLE = stringPreferencesKey("mini_player_style")
        val PLAYBACK_SPEED = floatPreferencesKey("playback_speed")
        val REPLAY_GAIN_MODE = stringPreferencesKey("replay_gain_mode")
        val BLUETOOTH_LYRICS = booleanPreferencesKey("bluetooth_lyrics")
        val VIVO_ORIGIN_OS_CARD = booleanPreferencesKey("vivo_origin_os_card")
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

        val METADATA_ENRICH_ENABLED = booleanPreferencesKey("metadata_enrich_enabled")
        val ENRICH_COVERS_ENABLED = booleanPreferencesKey("enrich_covers_enabled")
        val ENRICH_LYRICS_ENABLED = booleanPreferencesKey("enrich_lyrics_enabled")
        val ENRICH_ARTIST_INFO_ENABLED = booleanPreferencesKey("enrich_artist_info_enabled")
        val ENRICH_USE_LRCLIB = booleanPreferencesKey("enrich_use_lrclib")
        val ENRICH_USE_ITUNES = booleanPreferencesKey("enrich_use_itunes")
        val ENRICH_USE_MUSICBRAINZ = booleanPreferencesKey("enrich_use_musicbrainz")
        val ENRICH_USE_DEEZER = booleanPreferencesKey("enrich_use_deezer")
        val ENRICH_USE_WIKIPEDIA = booleanPreferencesKey("enrich_use_wikipedia")
        val CUSTOM_LYRICS_API_URL = stringPreferencesKey("custom_lyrics_api_url")
        val LASTFM_API_KEY = stringPreferencesKey("lastfm_api_key")

        val LOCAL_SCAN_MODE = stringPreferencesKey("local_scan_mode")
        val LOCAL_INCLUDED_FOLDERS_JSON = stringPreferencesKey("local_included_folders_json")
        val LOCAL_EXCLUDED_FOLDERS_JSON = stringPreferencesKey("local_excluded_folders_json")
        val LOCAL_MIN_DURATION_SEC = intPreferencesKey("local_min_duration_sec")
    }

    val preferencesFlow: Flow<AppPreferences> = context.heliumDataStore.data.map { prefs ->
        val servers = decodeServers(prefs[Keys.SERVERS_JSON])
        val themeMode = prefs[Keys.THEME_MODE]?.let {
            runCatching { ThemeMode.valueOf(it) }.getOrNull()
        } ?: ThemeMode.SYSTEM
        val colorTheme = prefs[Keys.COLOR_THEME]?.let {
            runCatching { AppColorTheme.valueOf(it) }.getOrNull()
        } ?: AppColorTheme.WARM_SAND_OLIVE
        val coverStyle = prefs[Keys.PLAYER_COVER_STYLE]?.let {
            runCatching { PlayerCoverStyle.valueOf(it) }.getOrNull()
        } ?: PlayerCoverStyle.CLASSIC
        val miniPlayerStyle = prefs[Keys.MINI_PLAYER_STYLE]?.let {
            runCatching { MiniPlayerStyle.valueOf(it) }.getOrNull()
        } ?: MiniPlayerStyle.FROSTED_GLASS
        val replayGainMode = prefs[Keys.REPLAY_GAIN_MODE]?.let {
            runCatching { ReplayGainMode.valueOf(it) }.getOrNull()
        } ?: ReplayGainMode.TRACK
        val localScanMode = prefs[Keys.LOCAL_SCAN_MODE]?.let {
            runCatching { LocalScanMode.valueOf(it) }.getOrNull()
        } ?: LocalScanMode.ALL
        val searchHistory = decodeStringList(prefs[Keys.SEARCH_HISTORY_JSON])
        val includedFolders = decodeStringList(prefs[Keys.LOCAL_INCLUDED_FOLDERS_JSON])
        val excludedFolders = decodeStringList(prefs[Keys.LOCAL_EXCLUDED_FOLDERS_JSON])
        val rawFilter = prefs[Keys.SOURCE_FILTER] ?: AppPreferences.SOURCE_FILTER_ALL
        val validFilter = if (
            rawFilter == AppPreferences.SOURCE_FILTER_ALL ||
            rawFilter == "local" ||
            servers.any { it.id == rawFilter }
        ) rawFilter else AppPreferences.SOURCE_FILTER_ALL

        AppPreferences(
            servers = servers,
            localEnabled = prefs[Keys.LOCAL_ENABLED] ?: true,
            selectedSourceFilter = validFilter,
            themeMode = themeMode,
            colorTheme = colorTheme,
            dynamicPlayerBackground = prefs[Keys.DYNAMIC_PLAYER_BG] ?: true,
            playerCoverStyle = coverStyle,
            miniPlayerStyle = miniPlayerStyle,
            playbackSpeed = (prefs[Keys.PLAYBACK_SPEED] ?: 1.0f).coerceIn(0.5f, 2.0f),
            replayGainMode = replayGainMode,
            bluetoothLyricsEnabled = prefs[Keys.BLUETOOTH_LYRICS] ?: false,
            vivoOriginOsCardEnabled = prefs[Keys.VIVO_ORIGIN_OS_CARD] ?: true,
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
            searchHistory = searchHistory,
            metadataEnrichEnabled = prefs[Keys.METADATA_ENRICH_ENABLED] ?: true,
            enrichCoversEnabled = prefs[Keys.ENRICH_COVERS_ENABLED] ?: true,
            enrichLyricsEnabled = prefs[Keys.ENRICH_LYRICS_ENABLED] ?: true,
            enrichArtistInfoEnabled = prefs[Keys.ENRICH_ARTIST_INFO_ENABLED] ?: true,
            enrichUseLrclib = prefs[Keys.ENRICH_USE_LRCLIB] ?: true,
            enrichUseItunes = prefs[Keys.ENRICH_USE_ITUNES] ?: true,
            enrichUseMusicBrainz = prefs[Keys.ENRICH_USE_MUSICBRAINZ] ?: true,
            enrichUseDeezer = prefs[Keys.ENRICH_USE_DEEZER] ?: true,
            enrichUseWikipedia = prefs[Keys.ENRICH_USE_WIKIPEDIA] ?: true,
            customLyricsApiUrl = prefs[Keys.CUSTOM_LYRICS_API_URL].orEmpty(),
            lastFmApiKey = prefs[Keys.LASTFM_API_KEY].orEmpty(),
            localScanMode = localScanMode,
            localIncludedFolders = includedFolders,
            localExcludedFolders = excludedFolders,
            localMinDurationSec = (prefs[Keys.LOCAL_MIN_DURATION_SEC] ?: 30).coerceIn(0, 300)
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

    suspend fun setPlayerCoverStyle(style: PlayerCoverStyle) {
        context.heliumDataStore.edit { it[Keys.PLAYER_COVER_STYLE] = style.name }
    }

    suspend fun setMiniPlayerStyle(style: MiniPlayerStyle) {
        context.heliumDataStore.edit { it[Keys.MINI_PLAYER_STYLE] = style.name }
    }

    suspend fun setPlaybackSpeed(speed: Float) {
        context.heliumDataStore.edit { it[Keys.PLAYBACK_SPEED] = speed.coerceIn(0.5f, 2.0f) }
    }

    suspend fun setReplayGainMode(mode: ReplayGainMode) {
        context.heliumDataStore.edit { it[Keys.REPLAY_GAIN_MODE] = mode.name }
    }

    suspend fun setBluetoothLyricsEnabled(enabled: Boolean) {
        context.heliumDataStore.edit { it[Keys.BLUETOOTH_LYRICS] = enabled }
    }

    suspend fun setVivoOriginOsCardEnabled(enabled: Boolean) {
        context.heliumDataStore.edit { it[Keys.VIVO_ORIGIN_OS_CARD] = enabled }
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

    suspend fun updateMetadataEnrichConfig(
        enabled: Boolean? = null,
        covers: Boolean? = null,
        lyrics: Boolean? = null,
        artistInfo: Boolean? = null,
        useLrclib: Boolean? = null,
        useItunes: Boolean? = null,
        useMusicBrainz: Boolean? = null,
        useDeezer: Boolean? = null,
        useWikipedia: Boolean? = null,
        customLyricsApiUrl: String? = null,
        lastFmApiKey: String? = null
    ) {
        context.heliumDataStore.edit { prefs ->
            enabled?.let { prefs[Keys.METADATA_ENRICH_ENABLED] = it }
            covers?.let { prefs[Keys.ENRICH_COVERS_ENABLED] = it }
            lyrics?.let { prefs[Keys.ENRICH_LYRICS_ENABLED] = it }
            artistInfo?.let { prefs[Keys.ENRICH_ARTIST_INFO_ENABLED] = it }
            useLrclib?.let { prefs[Keys.ENRICH_USE_LRCLIB] = it }
            useItunes?.let { prefs[Keys.ENRICH_USE_ITUNES] = it }
            useMusicBrainz?.let { prefs[Keys.ENRICH_USE_MUSICBRAINZ] = it }
            useDeezer?.let { prefs[Keys.ENRICH_USE_DEEZER] = it }
            useWikipedia?.let { prefs[Keys.ENRICH_USE_WIKIPEDIA] = it }
            customLyricsApiUrl?.let { prefs[Keys.CUSTOM_LYRICS_API_URL] = it.trim() }
            lastFmApiKey?.let { prefs[Keys.LASTFM_API_KEY] = it.trim() }
        }
    }

    suspend fun setLocalScanMode(mode: LocalScanMode) {
        context.heliumDataStore.edit { it[Keys.LOCAL_SCAN_MODE] = mode.name }
    }

    suspend fun setLocalIncludedFolders(folders: List<String>) {
        context.heliumDataStore.edit {
            it[Keys.LOCAL_INCLUDED_FOLDERS_JSON] = json.encodeToString(folders.distinct())
        }
    }

    suspend fun setLocalExcludedFolders(folders: List<String>) {
        context.heliumDataStore.edit {
            it[Keys.LOCAL_EXCLUDED_FOLDERS_JSON] = json.encodeToString(folders.distinct())
        }
    }

    suspend fun setLocalMinDurationSec(seconds: Int) {
        context.heliumDataStore.edit { it[Keys.LOCAL_MIN_DURATION_SEC] = seconds.coerceIn(0, 300) }
    }

    suspend fun recordSearchQuery(query: String) {
        val trimmed = query.trim()
        if (trimmed.length < 2) return
        context.heliumDataStore.edit { prefs ->
            val current = decodeStringList(prefs[Keys.SEARCH_HISTORY_JSON])
            val updated = (listOf(trimmed) + current.filterNot { it.equals(trimmed, ignoreCase = true) }).take(12)
            prefs[Keys.SEARCH_HISTORY_JSON] = json.encodeToString(updated)
        }
    }

    suspend fun removeSearchQuery(query: String) {
        context.heliumDataStore.edit { prefs ->
            val current = decodeStringList(prefs[Keys.SEARCH_HISTORY_JSON])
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
            .filterNot { it.type == SourceType.GOOGLE_DRIVE }
    }

    private fun decodeStringList(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<String>>(raw) }
            .getOrDefault(emptyList())
    }
}
