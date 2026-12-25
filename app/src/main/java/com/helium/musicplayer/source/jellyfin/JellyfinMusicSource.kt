package com.helium.musicplayer.source.jellyfin

import com.helium.musicplayer.core.model.Album
import com.helium.musicplayer.core.model.AlbumListType
import com.helium.musicplayer.core.model.Artist
import com.helium.musicplayer.core.model.LyricLine
import com.helium.musicplayer.core.model.Lyrics
import com.helium.musicplayer.core.model.Playlist
import com.helium.musicplayer.core.model.SearchResult
import com.helium.musicplayer.core.model.ServerConfig
import com.helium.musicplayer.core.model.SourceType
import com.helium.musicplayer.core.model.Track
import com.helium.musicplayer.data.NetworkQualityMonitor
import com.helium.musicplayer.source.MusicSource
import com.helium.musicplayer.source.local.LrcParser
import com.helium.musicplayer.source.navidrome.SubsonicAuth
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@Serializable
private data class JellyfinAuthRequest(
    @SerialName("Username") val username: String,
    @SerialName("Pw") val password: String
)

@Serializable
private data class JellyfinAuthResponse(
    @SerialName("AccessToken") val accessToken: String = "",
    @SerialName("User") val user: JellyfinUserDto? = null
)

@Serializable
private data class JellyfinUserDto(
    @SerialName("Id") val id: String = "",
    @SerialName("Name") val name: String = ""
)

@Serializable
private data class JellyfinSystemInfo(
    @SerialName("ServerName") val serverName: String = "Jellyfin",
    @SerialName("Version") val version: String = ""
)

@Serializable
private data class JellyfinItemsResponse(
    @SerialName("Items") val items: List<JellyfinItemDto> = emptyList()
)

@Serializable
private data class JellyfinUserDataDto(
    @SerialName("IsFavorite") val isFavorite: Boolean = false
)

@Serializable
private data class JellyfinItemDto(
    @SerialName("Id") val id: String,
    @SerialName("Name") val name: String = "未知",
    @SerialName("Album") val album: String? = null,
    @SerialName("AlbumId") val albumId: String? = null,
    @SerialName("AlbumArtist") val albumArtist: String? = null,
    @SerialName("Artists") val artists: List<String> = emptyList(),
    @SerialName("RunTimeTicks") val runTimeTicks: Long? = null,
    @SerialName("IndexNumber") val indexNumber: Int? = null,
    @SerialName("ParentIndexNumber") val parentIndexNumber: Int? = null,
    @SerialName("ProductionYear") val productionYear: Int? = null,
    @SerialName("ChildCount") val childCount: Int? = null,
    @SerialName("Container") val container: String? = null,
    @SerialName("Bitrate") val bitrate: Int? = null,
    @SerialName("NormalizationGain") val normalizationGain: Float? = null,
    @SerialName("UserData") val userData: JellyfinUserDataDto? = null
)

@Serializable
private data class JellyfinLyricsResponse(
    @SerialName("Lyrics") val lyrics: List<JellyfinLyricLineDto> = emptyList()
)

@Serializable
private data class JellyfinLyricLineDto(
    @SerialName("Text") val text: String = "",
    @SerialName("Start") val start: Long? = null // ticks (10,000 ticks = 1 ms)
)

class JellyfinMusicSource(
    val config: ServerConfig,
    private val httpClient: OkHttpClient,
    private val networkMonitor: NetworkQualityMonitor? = null
) : MusicSource {

    companion object {
        private const val AUTH_CLIENT_HEADER =
            """MediaBrowser Client="HeliumMusicPlayer", Device="Android", DeviceId="helium-android-v2", Version="0.2.0""""
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    }

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private class HttpStatusException(val code: Int, message: String) : IOException(message)

    private val authMutex = Mutex()

    @Volatile
    private var accessToken: String? = null

    @Volatile
    private var userId: String? = null

    @Volatile
    private var resolvedBaseUrl: String = SubsonicAuth.normalizeBaseUrl(config.baseUrl)

    override val sourceId: String = config.id
    override val sourceType: SourceType = SourceType.JELLYFIN
    override val displayName: String = config.name.ifBlank { "Jellyfin" }

    private suspend fun ensureSession(forceRefresh: Boolean = false): Pair<String, String> {
        val base = SubsonicAuth.normalizeBaseUrl(
            networkMonitor?.resolvePreferredBaseUrl(config) ?: config.baseUrl
        )
        resolvedBaseUrl = base
        if (!forceRefresh) {
            val tok = accessToken
            val uid = userId
            if (!tok.isNullOrBlank() && !uid.isNullOrBlank()) {
                return tok to uid
            }
        }
        return authMutex.withLock {
            if (!forceRefresh) {
                val tok = accessToken
                val uid = userId
                if (!tok.isNullOrBlank() && !uid.isNullOrBlank()) {
                    return@withLock tok to uid
                }
            }
            accessToken = null
            userId = null
            val payload = json.encodeToString(
                JellyfinAuthRequest(username = config.username, password = config.password)
            )
            val req = Request.Builder()
                .url("$base/Users/AuthenticateByName")
                .header("Authorization", AUTH_CLIENT_HEADER)
                .header("Accept", "application/json")
                .post(payload.toRequestBody(JSON_MEDIA))
                .build()
            val body = httpClient.newCall(req).awaitBody()
            val parsed = json.decodeFromString(JellyfinAuthResponse.serializer(), body)
            val newToken = parsed.accessToken.takeIf { it.isNotBlank() }
                ?: throw IOException("Jellyfin 认证未返回 AccessToken")
            val newUserId = parsed.user?.id?.takeIf { it.isNotBlank() }
                ?: throw IOException("Jellyfin 认证未返回用户 ID")
            accessToken = newToken
            userId = newUserId
            newToken to newUserId
        }
    }

    private suspend fun authorizedGet(path: String, params: Map<String, String> = emptyMap()): String {
        suspend fun execute(token: String): String {
            val urlBuilder = "$resolvedBaseUrl/$path".toHttpUrlOrNull()?.newBuilder()
                ?: throw IllegalArgumentException("无效的 Jellyfin 地址: $resolvedBaseUrl")
            params.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }
            val req = Request.Builder()
                .url(urlBuilder.build())
                .header("Authorization", """$AUTH_CLIENT_HEADER, Token="$token"""")
                .header("Accept", "application/json")
                .get()
                .build()
            return httpClient.newCall(req).awaitBody()
        }

        val (token, _) = ensureSession()
        return try {
            execute(token)
        } catch (e: HttpStatusException) {
            if (e.code == 401) {
                val (refreshedToken, _) = ensureSession(forceRefresh = true)
                execute(refreshedToken)
            } else {
                throw e
            }
        }
    }

    override suspend fun testConnection(): Result<String> = runCatching {
        ensureSession()
        val infoJson = runCatching { authorizedGet("System/Info/Public") }.getOrNull()
        val info = infoJson?.let {
            runCatching { json.decodeFromString(JellyfinSystemInfo.serializer(), it) }.getOrNull()
        }
        val label = listOfNotNull(info?.serverName, info?.version?.takeIf { it.isNotBlank() })
            .joinToString(" ")
            .ifBlank { "Jellyfin" }
        "连接成功：$label"
    }

    override suspend fun getLibraryCounts(): Result<com.helium.musicplayer.core.model.LibraryCounts?> =
        runCatching {
            val (_, uid) = ensureSession()
            val body = authorizedGet("Items/Counts", mapOf("UserId" to uid))
            val obj = json.decodeFromString(
                kotlinx.serialization.json.JsonObject.serializer(),
                body
            )
            fun intField(name: String): Int =
                obj[name]?.toString()?.toIntOrNull() ?: 0
            com.helium.musicplayer.core.model.LibraryCounts(
                tracks = intField("SongCount"),
                albums = intField("AlbumCount"),
                artists = intField("ArtistCount"),
                playlists = 0
            )
        }

    override suspend fun getTracks(limit: Int, offset: Int): Result<List<Track>> = runCatching {
        val (token, uid) = ensureSession()
        val body = authorizedGet(
            "Users/$uid/Items",
            mapOf(
                "IncludeItemTypes" to "Audio",
                "Recursive" to "true",
                "SortBy" to "DateCreated,SortName",
                "SortOrder" to "Descending",
                "StartIndex" to offset.toString(),
                "Limit" to limit.toString(),
                "Fields" to "BasicSyncInfo,MediaSources"
            )
        )
        json.decodeFromString(JellyfinItemsResponse.serializer(), body)
            .items.map { it.toTrack(token, uid) }
    }

    override suspend fun getAlbums(
        type: AlbumListType,
        size: Int,
        offset: Int
    ): Result<List<Album>> = runCatching {
        val (token, uid) = ensureSession()
        val sortBy = when (type) {
            AlbumListType.NEWEST -> "DateCreated"
            AlbumListType.FREQUENT -> "PlayCount"
            AlbumListType.RANDOM -> "Random"
            AlbumListType.ALPHABETICAL -> "SortName"
            AlbumListType.RECENT -> "DatePlayed,DateCreated"
        }
        val body = authorizedGet(
            "Users/$uid/Items",
            mapOf(
                "IncludeItemTypes" to "MusicAlbum",
                "Recursive" to "true",
                "SortBy" to sortBy,
                "SortOrder" to if (type == AlbumListType.ALPHABETICAL) "Ascending" else "Descending",
                "StartIndex" to offset.toString(),
                "Limit" to size.toString()
            )
        )
        json.decodeFromString(JellyfinItemsResponse.serializer(), body)
            .items.map { it.toAlbum(token) }
    }

    override suspend fun getAlbumTracks(album: Album): Result<List<Track>> = runCatching {
        val (token, uid) = ensureSession()
        val body = authorizedGet(
            "Users/$uid/Items",
            mapOf(
                "ParentId" to album.remoteId,
                "IncludeItemTypes" to "Audio",
                "SortBy" to "ParentIndexNumber,IndexNumber,SortName"
            )
        )
        json.decodeFromString(JellyfinItemsResponse.serializer(), body)
            .items.map { it.toTrack(token, uid) }
    }

    override suspend fun getArtists(): Result<List<Artist>> = runCatching {
        val (token, uid) = ensureSession()
        val pageSize = 500
        var startIndex = 0
        val allItems = mutableListOf<JellyfinItemDto>()
        while (startIndex < 10_000) {
            val body = authorizedGet(
                "Artists/AlbumArtists",
                mapOf(
                    "UserId" to uid,
                    "StartIndex" to startIndex.toString(),
                    "Limit" to pageSize.toString()
                )
            )
            val page = json.decodeFromString(JellyfinItemsResponse.serializer(), body).items
            allItems += page
            if (page.size < pageSize) break
            startIndex += pageSize
        }
        val activeToken = accessToken ?: token
        allItems.distinctBy { it.id }.map { item ->
            Artist(
                id = "$sourceId:${item.id}",
                sourceId = sourceId,
                sourceType = sourceType,
                sourceName = displayName,
                remoteId = item.id,
                name = item.name,
                albumCount = item.childCount ?: 0,
                coverArtUrl = buildImageUrl(item.id, activeToken, 300),
                coverArtKey = item.id
            )
        }
    }

    override suspend fun getArtistAlbums(artist: Artist): Result<List<Album>> = runCatching {
        val (token, uid) = ensureSession()
        val body = authorizedGet(
            "Users/$uid/Items",
            mapOf(
                "AlbumArtistIds" to artist.remoteId,
                "IncludeItemTypes" to "MusicAlbum",
                "Recursive" to "true",
                "SortBy" to "ProductionYear,SortName",
                "SortOrder" to "Descending"
            )
        )
        json.decodeFromString(JellyfinItemsResponse.serializer(), body)
            .items.map { it.toAlbum(token) }
    }

    override suspend fun getPlaylists(): Result<List<Playlist>> = runCatching {
        val (token, uid) = ensureSession()
        val body = authorizedGet(
            "Users/$uid/Items",
            mapOf(
                "IncludeItemTypes" to "Playlist",
                "Recursive" to "true"
            )
        )
        json.decodeFromString(JellyfinItemsResponse.serializer(), body)
            .items.map { item ->
                Playlist(
                    id = "$sourceId:${item.id}",
                    sourceId = sourceId,
                    sourceType = sourceType,
                    sourceName = displayName,
                    remoteId = item.id,
                    name = item.name,
                    songCount = item.childCount ?: 0,
                    durationMs = (item.runTimeTicks ?: 0L) / 10_000L,
                    coverArtUrl = buildImageUrl(item.id, token, 512),
                    coverArtKey = item.id
                )
            }
    }

    override suspend fun getPlaylistTracks(playlist: Playlist): Result<List<Track>> = runCatching {
        val (token, uid) = ensureSession()
        val body = authorizedGet(
            "Playlists/${playlist.remoteId}/Items",
            mapOf("UserId" to uid)
        )
        json.decodeFromString(JellyfinItemsResponse.serializer(), body)
            .items.map { it.toTrack(token, uid) }
    }

    override suspend fun getStarredTracks(): Result<List<Track>> = runCatching {
        val (token, uid) = ensureSession()
        val pageSize = 500
        var startIndex = 0
        val allItems = mutableListOf<JellyfinItemDto>()
        while (startIndex < 10_000) {
            val body = authorizedGet(
                "Users/$uid/Items",
                mapOf(
                    "IncludeItemTypes" to "Audio",
                    "Recursive" to "true",
                    "IsFavorite" to "true",
                    "StartIndex" to startIndex.toString(),
                    "Limit" to pageSize.toString()
                )
            )
            val page = json.decodeFromString(JellyfinItemsResponse.serializer(), body).items
            allItems += page
            if (page.size < pageSize) break
            startIndex += pageSize
        }
        val activeToken = accessToken ?: token
        allItems.distinctBy { it.id }.map { it.toTrack(activeToken, uid).copy(isStarred = true) }
    }

    override suspend fun search(query: String): Result<SearchResult> = runCatching {
        val q = query.trim()
        if (q.isEmpty()) return@runCatching SearchResult()
        val (token, uid) = ensureSession()
        val tracksBody = authorizedGet(
            "Users/$uid/Items",
            mapOf(
                "SearchTerm" to q,
                "IncludeItemTypes" to "Audio",
                "Recursive" to "true",
                "Limit" to "50"
            )
        )
        val albumsBody = authorizedGet(
            "Users/$uid/Items",
            mapOf(
                "SearchTerm" to q,
                "IncludeItemTypes" to "MusicAlbum",
                "Recursive" to "true",
                "Limit" to "20"
            )
        )
        val tracks = json.decodeFromString(JellyfinItemsResponse.serializer(), tracksBody)
            .items.map { it.toTrack(token, uid) }
        val albums = json.decodeFromString(JellyfinItemsResponse.serializer(), albumsBody)
            .items.map { it.toAlbum(token) }
        SearchResult(tracks = tracks, albums = albums)
    }

    override suspend fun getLyrics(track: Track): Result<Lyrics?> = runCatching {
        val body = runCatching { authorizedGet("Audio/${track.remoteId}/Lyrics") }.getOrNull()
            ?: return@runCatching null
        val resp = json.decodeFromString(JellyfinLyricsResponse.serializer(), body)
        val synced = resp.lyrics.mapNotNull { line ->
            val startTicks = line.start ?: return@mapNotNull null
            val text = line.text.trim()
            if (text.isEmpty()) null else LyricLine(timestampMs = startTicks / 10_000L, text = text)
        }.sortedBy { it.timestampMs }
        if (synced.isNotEmpty()) {
            Lyrics(syncedLines = synced)
        } else {
            val plain = resp.lyrics.joinToString("\n") { it.text }.trim()
            if (plain.isNotBlank()) LrcParser.parse(plain) ?: Lyrics(plainText = plain) else null
        }
    }

    override suspend fun setStarred(track: Track, starred: Boolean): Result<Unit> = runCatching {
        suspend fun execute(token: String, uid: String) {
            val url = "$resolvedBaseUrl/Users/$uid/FavoriteItems/${track.remoteId}"
            val builder = Request.Builder()
                .url(url)
                .header("Authorization", """$AUTH_CLIENT_HEADER, Token="$token"""")
            val req = if (starred) {
                builder.post("".toRequestBody(JSON_MEDIA)).build()
            } else {
                builder.delete().build()
            }
            httpClient.newCall(req).awaitBody()
        }

        val (token, uid) = ensureSession()
        try {
            execute(token, uid)
        } catch (e: HttpStatusException) {
            if (e.code == 401) {
                val (refreshedToken, refreshedUid) = ensureSession(forceRefresh = true)
                execute(refreshedToken, refreshedUid)
            } else {
                throw e
            }
        }
    }

    private fun buildStreamUrl(itemId: String, token: String, uid: String): String {
        val (bitrateKbps, format) = networkMonitor?.resolveBitrateAndFormat(config)
            ?: (config.maxBitRateKbps to config.preferredFormat)
        return if (bitrateKbps > 0) {
            val codec = if (format.isBlank() || format == "raw") "mp3" else format
            "$resolvedBaseUrl/Audio/$itemId/universal?UserId=$uid&api_key=$token&Container=opus,mp3,aac,m4a,flac,wav&AudioCodec=$codec&MaxStreamingBitrate=${bitrateKbps * 1000}"
        } else {
            "$resolvedBaseUrl/Audio/$itemId/stream?static=true&api_key=$token"
        }
    }

    private fun buildImageUrl(itemId: String, token: String, maxWidth: Int): String {
        return "$resolvedBaseUrl/Items/$itemId/Images/Primary?maxWidth=$maxWidth&quality=90&api_key=$token"
    }

    private fun JellyfinItemDto.toTrack(token: String, uid: String): Track {
        val coverId = albumId ?: id
        return Track(
            id = "$sourceId:$id",
            sourceId = sourceId,
            sourceType = sourceType,
            sourceName = displayName,
            remoteId = id,
            title = name,
            artist = artists.firstOrNull() ?: albumArtist ?: "未知艺术家",
            album = album ?: "未知专辑",
            albumId = albumId,
            durationMs = (runTimeTicks ?: 0L) / 10_000L,
            trackNumber = indexNumber,
            discNumber = parentIndexNumber,
            year = productionYear,
            bitRateKbps = bitrate?.let { it / 1000 },
            suffix = container,
            streamUrl = buildStreamUrl(id, token, uid),
            coverArtUrl = buildImageUrl(coverId, token, 512),
            coverArtKey = coverId,
            isStarred = userData?.isFavorite == true,
            replayGainTrackDb = normalizationGain
        )
    }

    private fun JellyfinItemDto.toAlbum(token: String): Album = Album(
        id = "$sourceId:$id",
        sourceId = sourceId,
        sourceType = sourceType,
        sourceName = displayName,
        remoteId = id,
        title = name,
        artist = albumArtist ?: artists.firstOrNull() ?: "未知艺术家",
        year = productionYear,
        songCount = childCount ?: 0,
        durationMs = (runTimeTicks ?: 0L) / 10_000L,
        coverArtUrl = buildImageUrl(id, token, 512),
        coverArtKey = id
    )

    private suspend fun Call.awaitBody(): String = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { resp ->
                    if (!resp.isSuccessful) {
                        cont.resumeWithException(
                            HttpStatusException(resp.code, "Jellyfin HTTP ${resp.code}: ${resp.message}")
                        )
                        return
                    }
                    cont.resume(resp.body?.string().orEmpty())
                }
            }
        })
    }
}
