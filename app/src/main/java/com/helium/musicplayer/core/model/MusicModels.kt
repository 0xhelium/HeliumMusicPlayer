package com.helium.musicplayer.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class SourceType(val displayLabel: String) {
    LOCAL("本地音乐"),
    NAVIDROME("Navidrome"),
    JELLYFIN("Jellyfin"),
    WEBDAV("WebDAV"),
    GOOGLE_DRIVE("Google Drive")
}

@Serializable
enum class PlayerCoverStyle(val label: String, val subtitle: String) {
    CLASSIC("经典方封", "干练微圆角封面 + 呼吸缩放"),
    VINYL("黑胶唱片", "旋转黑胶沟槽 + 联动金属唱臂"),
    IMMERSIVE("沉浸全屏", "全幅背景封面 + 底部迷你歌词"),
    CD_CASE("实体 CD 盒", "透明书脊 + 侧出旋转光盘"),
    LYRICS_FIRST("歌词优先", "顶部小封面 + 大幅羽化歌词")
}

@Serializable
enum class MiniPlayerStyle(val label: String, val subtitle: String) {
    FROSTED_GLASS("毛玻璃", "霜化半透明层 + 高光细描边"),
    TRANSLUCENT("半透明轻盈", "高通透玻璃感，底图自然透出"),
    ADAPTIVE_GLOW("封面流光", "实时提取封面主色柔和渐变"),
    CLASSIC_SOLID("经典实体", "不透明实色悬浮卡片，高对比易读")
}

@Serializable
enum class LocalScanMode(val label: String) {
    ALL("全部扫描"),
    INCLUDE_ONLY("仅扫描指定目录"),
    EXCLUDE("排除指定目录")
}

@Serializable
enum class ThemeMode(val label: String) {
    SYSTEM("跟随系统"),
    LIGHT("浅色"),
    DARK("深色"),
    AMOLED("纯黑 OLED")
}

@Serializable
enum class AppColorTheme(
    val label: String,
    val lightAccentHex: Long,
    val darkAccentHex: Long
) {
    WARM_SAND_OLIVE("暖砂橄榄金", 0xFF8A731F, 0xFFD4B84A),
    HELIUM_BLUE("氦蓝", 0xFF1A73E8, 0xFF64A9FF),
    SALT_TEAL("椒盐青", 0xFF00897B, 0xFF4DB6AC),
    SAKURA_ROSE("樱绯粉", 0xFFD81B60, 0xFFF06292),
    AMBER_GOLD("琥珀金", 0xFFD97706, 0xFFFBBF24),
    VIOLET_MIST("暮紫", 0xFF7C3AED, 0xFFA78BFA),
    EMERALD_MINT("森绿", 0xFF15803D, 0xFF4ADE80)
}

@Serializable
enum class ReplayGainMode(val label: String) {
    OFF("关闭"),
    TRACK("单曲均衡"),
    ALBUM("专辑均衡")
}

enum class AlbumListType(val apiValue: String) {
    RECENT("recent"),
    NEWEST("newest"),
    FREQUENT("frequent"),
    ALPHABETICAL("alphabeticalByName"),
    RANDOM("random")
}

@Serializable
data class ServerConfig(
    val id: String,
    val name: String,
    val type: SourceType = SourceType.NAVIDROME,
    val baseUrl: String,
    val localBaseUrl: String = "",
    val username: String,
    val password: String,
    val maxBitRateKbps: Int = 0, // Wi-Fi bitrate cap; 0 = lossless raw
    val preferredFormat: String = "raw",
    val cellularMaxBitRateKbps: Int = 192, // Cellular bitrate cap; 0 = lossless raw
    val cellularFormat: String = "opus",
    val enabled: Boolean = true,
    val useLegacyAuth: Boolean = false,
    // Google Drive OAuth2 fields (supports PKCE browser sign-in & direct Refresh Token)
    val googleDriveFolderId: String = "",
    val googleDriveFolderName: String = "",
    val googleClientId: String = "",
    val googleClientSecret: String = "",
    val googleRefreshToken: String = ""
)

@Serializable
data class Track(
    val id: String,
    val sourceId: String,
    val sourceType: SourceType,
    val sourceName: String,
    val remoteId: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: String? = null,
    val artistId: String? = null,
    val durationMs: Long = 0L,
    val trackNumber: Int? = null,
    val discNumber: Int? = null,
    val year: Int? = null,
    val genre: String? = null,
    val bitRateKbps: Int? = null,
    val sampleRateHz: Int? = null,
    val bitDepth: Int? = null,
    val suffix: String? = null,
    val streamUrl: String,
    val coverArtUrl: String? = null,
    val coverArtKey: String? = null,
    val isStarred: Boolean = false,
    val localFilePath: String? = null,
    val offlineFilePath: String? = null,
    val replayGainTrackDb: Float? = null,
    val replayGainAlbumDb: Float? = null,
    val replayGainPeak: Float? = null,
    val playCount: Int = 0,
    val lastPlayedMs: Long? = null,
    val createdMs: Long? = null
) {
    val isDownloadedOffline: Boolean
        get() = !offlineFilePath.isNullOrBlank()

    val effectivePlaybackUri: String
        get() = offlineFilePath?.takeIf { it.isNotBlank() }?.let { "file://$it" } ?: streamUrl

    val qualityBadge: String?
        get() {
            val fmt = suffix?.uppercase()?.takeIf { it.isNotBlank() }
            val br = bitRateKbps?.takeIf { it > 0 }?.let { "${it}k" }
            return when {
                fmt != null && br != null -> "$fmt · $br"
                fmt != null -> fmt
                br != null -> br
                else -> null
            }
        }
}

data class Album(
    val id: String,
    val sourceId: String,
    val sourceType: SourceType,
    val sourceName: String,
    val remoteId: String,
    val title: String,
    val artist: String,
    val artistId: String? = null,
    val year: Int? = null,
    val songCount: Int = 0,
    val durationMs: Long = 0L,
    val coverArtUrl: String? = null,
    val coverArtKey: String? = null
)

data class Artist(
    val id: String,
    val sourceId: String,
    val sourceType: SourceType,
    val sourceName: String,
    val remoteId: String,
    val name: String,
    val albumCount: Int = 0,
    val coverArtUrl: String? = null,
    val coverArtKey: String? = null
)

data class Playlist(
    val id: String,
    val sourceId: String,
    val sourceType: SourceType,
    val sourceName: String,
    val remoteId: String,
    val name: String,
    val songCount: Int = 0,
    val durationMs: Long = 0L,
    val coverArtUrl: String? = null,
    val coverArtKey: String? = null,
    val comment: String? = null
)

data class LyricLine(
    val timestampMs: Long,
    val text: String,
    val secondaryText: String? = null
)

data class Lyrics(
    val syncedLines: List<LyricLine> = emptyList(),
    val plainText: String? = null
) {
    val isSynced: Boolean get() = syncedLines.isNotEmpty()
    val isEmpty: Boolean get() = syncedLines.isEmpty() && plainText.isNullOrBlank()
}

data class SearchResult(
    val tracks: List<Track> = emptyList(),
    val albums: List<Album> = emptyList(),
    val artists: List<Artist> = emptyList()
)

data class LibraryCounts(
    val tracks: Int = 0,
    val albums: Int = 0,
    val artists: Int = 0,
    val playlists: Int = 0
)

@Serializable
enum class RepeatMode {
    OFF,
    ALL,
    ONE
}

data class EqualizerBandState(
    val bandIndex: Int,
    val centerFreqHz: Int,
    val minLevelMb: Int,
    val maxLevelMb: Int,
    val currentLevelMb: Int
)

data class EqualizerUiState(
    val available: Boolean = false,
    val enabled: Boolean = false,
    val presetIndex: Int = -1,
    val presets: List<String> = emptyList(),
    val bands: List<EqualizerBandState> = emptyList()
)

data class SleepTimerState(
    val active: Boolean = false,
    val stopAfterCurrentTrack: Boolean = false,
    val remainingMs: Long = 0L
)

data class ArtistEnrichment(
    val artistName: String,
    val avatarUrl: String? = null,
    val bio: String? = null,
    val sourceName: String? = null
)

data class PlaybackUiState(
    val currentTrack: Track? = null,
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val lyrics: Lyrics? = null,
    val isLoadingLyrics: Boolean = false,
    val isTranslatingLyrics: Boolean = false,
    val hasAiTranslation: Boolean = false,
    val lyricOffsetMs: Long = 0L,
    val autoplayEnabled: Boolean = true,
    val isAppendingAutoplay: Boolean = false,
    val lastSkipDirection: Int = 1,
    val sleepTimer: SleepTimerState = SleepTimerState(),
    val equalizer: EqualizerUiState = EqualizerUiState(),
    val activeReplayGainDb: Float? = null,
    val errorMessage: String? = null
)

@Serializable
data class SavedPlaybackSnapshot(
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val positionMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF
)
