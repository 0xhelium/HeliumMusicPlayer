package com.helium.musicplayer.source.googledrive

import com.helium.musicplayer.core.model.Album
import com.helium.musicplayer.core.model.AlbumListType
import com.helium.musicplayer.core.model.Artist
import com.helium.musicplayer.core.model.LibraryCounts
import com.helium.musicplayer.core.model.Lyrics
import com.helium.musicplayer.core.model.Playlist
import com.helium.musicplayer.core.model.SearchResult
import com.helium.musicplayer.core.model.ServerConfig
import com.helium.musicplayer.core.model.SourceType
import com.helium.musicplayer.core.model.Track
import com.helium.musicplayer.data.db.LibraryCacheDao
import com.helium.musicplayer.data.db.LocalFavoriteEntity
import com.helium.musicplayer.source.MusicSource
import com.helium.musicplayer.source.RemoteAuthHeaderStore
import com.helium.musicplayer.source.local.LrcParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

@Serializable
private data class DriveFilesResponseDto(
    val nextPageToken: String? = null,
    val files: List<DriveFileDto> = emptyList()
)

@Serializable
private data class DriveFileDto(
    val id: String = "",
    val name: String = "",
    val mimeType: String = "",
    val size: String? = null,
    val createdTime: String? = null,
    val parents: List<String> = emptyList()
)

/**
 * Native Google Drive MusicSource powered by Google Drive REST API v3.
 * Supports dual OAuth modes (PKCE browser login & direct Refresh Token), folder-scoped
 * recursive scanning, auto-refreshing Bearer auth for ExoPlayer streaming & caching,
 * and sidecar .lrc lyrics loading.
 */
class GoogleDriveMusicSource(
    private val config: ServerConfig,
    private val httpClient: OkHttpClient,
    private val authStore: RemoteAuthHeaderStore? = null,
    private val cacheDao: LibraryCacheDao? = null,
    private val tokenEndpoint: String = GoogleDriveOAuthHelper.TOKEN_ENDPOINT,
    private val driveApiBase: String = GoogleDriveOAuthHelper.DRIVE_API_BASE
) : MusicSource {

    companion object {
        private val AUDIO_EXTENSIONS = setOf(
            "mp3", "flac", "m4a", "aac", "ogg", "opus", "wav", "alac", "wma", "ape", "dsf"
        )
        private const val FOLDER_MIME = "application/vnd.google-apps.folder"
        private const val MAX_DEPTH = 4
        private const val MAX_FILES = 1200
    }

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    override val sourceId: String = config.id
    override val sourceType: SourceType = SourceType.GOOGLE_DRIVE
    override val displayName: String = config.name.ifBlank { "Google Drive" }

    @Volatile
    private var cachedAccessToken: String? = null

    @Volatile
    private var tokenExpiresAtMs: Long = 0L

    @Volatile
    private var cachedTracks: List<Track> = emptyList()

    // Maps "parentFolderId/baseFileNameLower" -> lrcFileId for sidecar lyrics
    @Volatile
    private var sidecarLrcMap: Map<String, String> = emptyMap()

    private val tokenLock = Any()

    init {
        authStore?.registerDynamicHeader("$driveApiBase/files/") {
            runCatching { "Bearer ${ensureValidAccessTokenBlocking()}" }.getOrNull()
        }
    }

    private fun ensureValidAccessTokenBlocking(): String {
        val now = System.currentTimeMillis()
        val existing = cachedAccessToken
        if (!existing.isNullOrBlank() && now < tokenExpiresAtMs - 90_000L) {
            return existing
        }
        synchronized(tokenLock) {
            val recheck = cachedAccessToken
            if (!recheck.isNullOrBlank() && System.currentTimeMillis() < tokenExpiresAtMs - 90_000L) {
                return recheck
            }
            val bundle = GoogleDriveOAuthHelper.refreshAccessTokenBlocking(
                httpClient = httpClient,
                clientId = config.googleClientId,
                clientSecret = config.googleClientSecret,
                refreshToken = config.googleRefreshToken,
                tokenEndpoint = tokenEndpoint
            )
            cachedAccessToken = bundle.accessToken
            tokenExpiresAtMs = System.currentTimeMillis() + (bundle.expiresInSec.coerceAtLeast(300L) * 1000L)
            return bundle.accessToken
        }
    }

    private suspend fun ensureValidAccessToken(): String = withContext(Dispatchers.IO) {
        ensureValidAccessTokenBlocking()
    }

    private suspend fun loadStarredIds(): Set<String> {
        val dao = cacheDao ?: return emptySet()
        return runCatching { dao.getAllLocalFavoriteIds().toSet() }.getOrDefault(emptySet())
    }

    override suspend fun testConnection(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val token = ensureValidAccessToken()
            val email = GoogleDriveOAuthHelper.fetchUserEmail(httpClient, token, driveApiBase)
                ?: config.username.ifBlank { "Google 账号" }
            val folderLabel = config.googleDriveFolderName.ifBlank {
                config.googleDriveFolderId.ifBlank { "云盘根目录" }
            }
            "Google Drive 连接成功 · $email（目录：$folderLabel）"
        }
    }

    override suspend fun getLibraryCounts(): Result<LibraryCounts?> = withContext(Dispatchers.IO) {
        runCatching {
            val tracks = ensureTracks()
            LibraryCounts(
                tracks = tracks.size,
                albums = tracks.map { it.album }.distinct().size,
                artists = tracks.map { it.artist }.distinct().size,
                playlists = 0
            )
        }
    }

    override suspend fun getTracks(limit: Int, offset: Int): Result<List<Track>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val all = if (cachedTracks.isNotEmpty() && offset > 0) cachedTracks else scanDriveAudio()
                if (offset >= all.size) emptyList()
                else all.subList(offset, (offset + limit).coerceAtMost(all.size))
            }
        }

    override suspend fun getAlbums(
        type: AlbumListType,
        size: Int,
        offset: Int
    ): Result<List<Album>> = withContext(Dispatchers.IO) {
        runCatching {
            val grouped = ensureTracks()
                .groupBy { it.album }
                .map { (albumName, songs) ->
                    val first = songs.first()
                    Album(
                        id = "$sourceId:$albumName",
                        sourceId = sourceId,
                        sourceType = sourceType,
                        sourceName = displayName,
                        remoteId = albumName,
                        title = albumName,
                        artist = first.artist,
                        artistId = first.artistId,
                        songCount = songs.size,
                        durationMs = songs.sumOf { it.durationMs },
                        coverArtUrl = first.coverArtUrl,
                        coverArtKey = first.coverArtKey
                    )
                }
            val sorted = when (type) {
                AlbumListType.RANDOM -> grouped.shuffled()
                else -> grouped.sortedBy { it.title.lowercase() }
            }
            if (offset >= sorted.size) emptyList()
            else sorted.subList(offset, (offset + size).coerceAtMost(sorted.size))
        }
    }

    override suspend fun getAlbumTracks(album: Album): Result<List<Track>> =
        withContext(Dispatchers.IO) {
            runCatching {
                ensureTracks()
                    .filter { it.album == album.remoteId }
                    .sortedWith(compareBy<Track>({ it.trackNumber ?: Int.MAX_VALUE }, { it.title.lowercase() }))
            }
        }

    override suspend fun getArtists(): Result<List<Artist>> = withContext(Dispatchers.IO) {
        runCatching {
            ensureTracks()
                .groupBy { it.artist }
                .map { (artistName, songs) ->
                    Artist(
                        id = "$sourceId:$artistName",
                        sourceId = sourceId,
                        sourceType = sourceType,
                        sourceName = displayName,
                        remoteId = artistName,
                        name = artistName,
                        albumCount = songs.map { it.album }.distinct().size,
                        coverArtUrl = songs.first().coverArtUrl,
                        coverArtKey = songs.first().coverArtKey
                    )
                }
                .sortedBy { it.name.lowercase() }
        }
    }

    override suspend fun getArtistAlbums(artist: Artist): Result<List<Album>> =
        withContext(Dispatchers.IO) {
            runCatching {
                ensureTracks()
                    .filter { it.artist == artist.remoteId }
                    .groupBy { it.album }
                    .map { (albumName, songs) ->
                        Album(
                            id = "$sourceId:$albumName",
                            sourceId = sourceId,
                            sourceType = sourceType,
                            sourceName = displayName,
                            remoteId = albumName,
                            title = albumName,
                            artist = artist.name,
                            artistId = artist.remoteId,
                            songCount = songs.size,
                            durationMs = songs.sumOf { it.durationMs },
                            coverArtUrl = songs.first().coverArtUrl,
                            coverArtKey = songs.first().coverArtKey
                        )
                    }
                    .sortedBy { it.title.lowercase() }
            }
        }

    override suspend fun getPlaylists(): Result<List<Playlist>> = Result.success(emptyList())

    override suspend fun getPlaylistTracks(playlist: Playlist): Result<List<Track>> =
        Result.success(emptyList())

    override suspend fun getStarredTracks(): Result<List<Track>> = withContext(Dispatchers.IO) {
        runCatching {
            val starred = loadStarredIds()
            ensureTracks().filter { it.id in starred }.map { it.copy(isStarred = true) }
        }
    }

    override suspend fun setStarred(track: Track, starred: Boolean): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (starred) {
                    cacheDao?.addLocalFavorite(LocalFavoriteEntity(track.id, System.currentTimeMillis()))
                } else {
                    cacheDao?.removeLocalFavorite(track.id)
                }
                cachedTracks = cachedTracks.map {
                    if (it.id == track.id) it.copy(isStarred = starred) else it
                }
            }
        }

    override suspend fun search(query: String): Result<SearchResult> = withContext(Dispatchers.IO) {
        runCatching {
            val q = query.trim().lowercase()
            if (q.isEmpty()) return@runCatching SearchResult()
            val tracks = ensureTracks().filter {
                it.title.lowercase().contains(q) ||
                    it.artist.lowercase().contains(q) ||
                    it.album.lowercase().contains(q)
            }
            val albums = getAlbums(size = 300).getOrDefault(emptyList()).filter {
                it.title.lowercase().contains(q) || it.artist.lowercase().contains(q)
            }
            val artists = getArtists().getOrDefault(emptyList()).filter {
                it.name.lowercase().contains(q)
            }
            SearchResult(tracks = tracks, albums = albums, artists = artists)
        }
    }

    override suspend fun getLyrics(track: Track): Result<Lyrics?> = withContext(Dispatchers.IO) {
        runCatching {
            val lrcKey = track.localFilePath ?: return@runCatching null
            val lrcFileId = sidecarLrcMap[lrcKey] ?: return@runCatching null
            val token = ensureValidAccessToken()
            val req = Request.Builder()
                .url("$driveApiBase/files/$lrcFileId?alt=media")
                .header("Authorization", "Bearer $token")
                .build()
            val text = httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                resp.body?.string()
            } ?: return@runCatching null
            LrcParser.parse(text) ?: Lyrics(plainText = text.trim())
        }
    }

    private suspend fun ensureTracks(): List<Track> {
        val current = cachedTracks
        return if (current.isNotEmpty()) current else scanDriveAudio()
    }

    private suspend fun scanDriveAudio(): List<Track> {
        val token = ensureValidAccessToken()
        val starredIds = loadStarredIds()
        val rootFolderId = config.googleDriveFolderId.trim().ifBlank { "root" }
        val rootLabel = config.googleDriveFolderName.trim().ifBlank { "Google Drive" }

        val collectedTracks = mutableListOf<Track>()
        val lrcLookup = HashMap<String, String>()
        val queue = ArrayDeque<Triple<String, List<String>, Int>>()
        queue.add(Triple(rootFolderId, listOf(rootLabel), 0))
        val visitedFolders = mutableSetOf<String>()

        while (queue.isNotEmpty() && collectedTracks.size < MAX_FILES) {
            val (folderId, pathSegments, depth) = queue.removeFirst()
            if (!visitedFolders.add(folderId)) continue

            val children = listFolderChildren(token, folderId)
            val audioFiles = mutableListOf<DriveFileDto>()
            for (item in children) {
                if (item.mimeType == FOLDER_MIME) {
                    if (depth < MAX_DEPTH) {
                        queue.add(Triple(item.id, pathSegments + item.name, depth + 1))
                    }
                } else {
                    val ext = item.name.substringAfterLast('.', "").lowercase()
                    if (ext == "lrc") {
                        val base = item.name.substringBeforeLast('.').lowercase()
                        lrcLookup["$folderId/$base"] = item.id
                    } else if (item.mimeType.startsWith("audio/") || ext in AUDIO_EXTENSIONS) {
                        audioFiles += item
                    }
                }
            }

            val folderAlbum = pathSegments.lastOrNull()?.takeIf { it.isNotBlank() } ?: "Google Drive"
            val folderArtist = pathSegments.dropLast(1).lastOrNull()?.takeIf {
                it.isNotBlank() && it != rootLabel && !it.equals("Music", true)
            }

            for (file in audioFiles) {
                if (collectedTracks.size >= MAX_FILES) break
                val parsed = parseFileName(file.name, fallbackArtist = folderArtist, fallbackAlbum = folderAlbum)
                val fullId = "$sourceId:${file.id}"
                val base = file.name.substringBeforeLast('.').lowercase()
                collectedTracks += Track(
                    id = fullId,
                    sourceId = sourceId,
                    sourceType = sourceType,
                    sourceName = displayName,
                    remoteId = file.id,
                    title = parsed.title,
                    artist = parsed.artist,
                    album = parsed.album,
                    albumId = parsed.album,
                    artistId = parsed.artist,
                    trackNumber = parsed.trackNumber,
                    suffix = file.name.substringAfterLast('.', "").lowercase().takeIf { it.length in 2..5 },
                    streamUrl = "$driveApiBase/files/${file.id}?alt=media",
                    coverArtUrl = null,
                    coverArtKey = null,
                    isStarred = fullId in starredIds,
                    // Store sidecar LRC lookup key without breaking local file checks
                    localFilePath = "$folderId/$base"
                )
            }
        }

        sidecarLrcMap = lrcLookup
        cachedTracks = collectedTracks
        return collectedTracks
    }

    private fun listFolderChildren(accessToken: String, folderId: String): List<DriveFileDto> {
        val safeId = folderId.replace("'", "")
        val query = "'$safeId' in parents and trashed = false"
        val results = mutableListOf<DriveFileDto>()
        var pageToken: String? = null
        var pages = 0

        while (pages < 5) {
            val urlBuilder = "$driveApiBase/files".toHttpUrlOrNull()!!.newBuilder()
                .addQueryParameter("q", query)
                .addQueryParameter("fields", "nextPageToken,files(id,name,mimeType,size,createdTime,parents)")
                .addQueryParameter("pageSize", "200")
                .addQueryParameter("supportsAllDrives", "true")
                .addQueryParameter("includeItemsFromAllDrives", "true")
            if (!pageToken.isNullOrBlank()) {
                urlBuilder.addQueryParameter("pageToken", pageToken)
            }
            val req = Request.Builder()
                .url(urlBuilder.build())
                .header("Authorization", "Bearer $accessToken")
                .build()
            val bodyStr = httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("读取 Google Drive 文件列表失败：HTTP ${resp.code}")
                resp.body?.string().orEmpty()
            }
            val dto = json.decodeFromString(DriveFilesResponseDto.serializer(), bodyStr)
            results += dto.files
            pageToken = dto.nextPageToken
            pages++
            if (pageToken.isNullOrBlank()) break
        }
        return results
    }

    private data class ParsedAudioName(
        val title: String,
        val artist: String,
        val album: String,
        val trackNumber: Int?
    )

    private fun parseFileName(
        fileName: String,
        fallbackArtist: String?,
        fallbackAlbum: String
    ): ParsedAudioName {
        val stem = fileName.substringBeforeLast('.').trim()
        val trackNumRegex = Regex("^(\\d{1,3})[.\\-_\\s]+(.+)$")
        val match = trackNumRegex.matchEntire(stem)
        val trackNumber = match?.groupValues?.getOrNull(1)?.toIntOrNull()
        val rest = match?.groupValues?.getOrNull(2)?.trim() ?: stem

        val dashSplit = rest.split(" - ", limit = 2)
        val artist: String
        val title: String
        if (dashSplit.size == 2 && dashSplit[0].isNotBlank() && dashSplit[1].isNotBlank()) {
            artist = dashSplit[0].trim()
            title = dashSplit[1].trim()
        } else {
            artist = fallbackArtist ?: "未知艺术家"
            title = rest.ifBlank { stem }
        }
        return ParsedAudioName(
            title = title,
            artist = artist,
            album = fallbackAlbum,
            trackNumber = trackNumber
        )
    }
}
