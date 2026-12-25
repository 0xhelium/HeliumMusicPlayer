package com.helium.musicplayer.source.webdav

import com.helium.musicplayer.core.model.Album
import com.helium.musicplayer.core.model.AlbumListType
import com.helium.musicplayer.core.model.Artist
import com.helium.musicplayer.core.model.Lyrics
import com.helium.musicplayer.core.model.Playlist
import com.helium.musicplayer.core.model.SearchResult
import com.helium.musicplayer.core.model.ServerConfig
import com.helium.musicplayer.core.model.SourceType
import com.helium.musicplayer.core.model.Track
import com.helium.musicplayer.data.NetworkQualityMonitor
import com.helium.musicplayer.source.MusicSource
import com.helium.musicplayer.source.RemoteAuthHeaderStore
import com.helium.musicplayer.source.local.LrcParser
import com.helium.musicplayer.source.navidrome.SubsonicAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class WebDavEntry(
    val href: String,
    val decodedPath: String,
    val name: String,
    val isCollection: Boolean
)

object WebDavXmlParser {
    private val responseRegex = Regex(
        """<(?:[a-zA-Z0-9_-]+:)?response\b[^>]*>(.*?)</(?:[a-zA-Z0-9_-]+:)?response>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    )
    private val hrefRegex = Regex(
        """<(?:[a-zA-Z0-9_-]+:)?href\b[^>]*>(.*?)</(?:[a-zA-Z0-9_-]+:)?href>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    )
    private val collectionRegex = Regex(
        """<(?:[a-zA-Z0-9_-]+:)?collection\b[^>]*/?>""",
        RegexOption.IGNORE_CASE
    )

    fun parsePropfind(xml: String): List<WebDavEntry> {
        return responseRegex.findAll(xml).mapNotNull { match ->
            val block = match.groupValues[1]
            val hrefRaw = hrefRegex.find(block)?.groupValues?.get(1)?.trim() ?: return@mapNotNull null
            val decoded = runCatching { URLDecoder.decode(hrefRaw, "UTF-8") }.getOrDefault(hrefRaw)
            val isCollection = collectionRegex.containsMatchIn(block) || decoded.endsWith("/")
            val cleanName = decoded.trimEnd('/').substringAfterLast('/')
            WebDavEntry(
                href = hrefRaw,
                decodedPath = decoded,
                name = cleanName,
                isCollection = isCollection
            )
        }.toList()
    }
}

class WebDavMusicSource(
    val config: ServerConfig,
    private val httpClient: OkHttpClient,
    private val authStore: RemoteAuthHeaderStore? = null,
    private val networkMonitor: NetworkQualityMonitor? = null
) : MusicSource {

    companion object {
        private val AUDIO_EXTENSIONS = setOf("flac", "mp3", "m4a", "aac", "ogg", "opus", "wav", "alac", "wma")
        private val COVER_FILENAMES = setOf("cover.jpg", "cover.png", "folder.jpg", "folder.png", "front.jpg", "album.jpg")
        private val XML_MEDIA = "application/xml; charset=utf-8".toMediaType()
        private const val PROPFIND_BODY =
            """<?xml version="1.0" encoding="utf-8"?><D:propfind xmlns:D="DAV:"><D:prop><D:resourcetype/><D:getcontentlength/></D:prop></D:propfind>"""
    }

    override val sourceId: String = config.id
    override val sourceType: SourceType = SourceType.WEBDAV
    override val displayName: String = config.name.ifBlank { "WebDAV" }

    @Volatile
    private var cachedTracks: List<Track> = emptyList()

    @Volatile
    private var lastScanTimestampMs: Long = 0L

    @Volatile
    private var lrcUrlByBasePath: Map<String, String> = emptyMap()

    private val scanMutex = Mutex()

    init {
        registerCredentials(config.baseUrl)
        if (config.localBaseUrl.isNotBlank()) {
            registerCredentials(config.localBaseUrl)
        }
    }

    private fun registerCredentials(url: String) {
        if (config.username.isNotBlank()) {
            authStore?.registerBasicAuth(url, config.username, config.password)
        }
    }

    private suspend fun effectiveBaseUrl(): String {
        val raw = networkMonitor?.resolvePreferredBaseUrl(config) ?: config.baseUrl
        val normalized = SubsonicAuth.normalizeBaseUrl(raw)
        registerCredentials(normalized)
        return normalized
    }

    override suspend fun testConnection(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val base = effectiveBaseUrl()
            val baseHttpUrl = "$base/".toHttpUrlOrNull()
            val entries = propfind("$base/", baseHttpUrl)
            "WebDAV 连接成功，根目录下发现 ${entries.size} 项"
        }
    }

    override suspend fun getLibraryCounts(): Result<com.helium.musicplayer.core.model.LibraryCounts?> =
        withContext(Dispatchers.IO) {
            runCatching {
                val all = ensureScanned()
                com.helium.musicplayer.core.model.LibraryCounts(
                    tracks = all.size,
                    albums = all.map { it.albumId ?: it.album }.distinct().size,
                    artists = all.map { it.artist }.distinct().size,
                    playlists = 0
                )
            }
        }

    override suspend fun getTracks(limit: Int, offset: Int): Result<List<Track>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val all = if (offset > 0) ensureScanned() else ensureScanned(forceFresh = true)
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
            val tracks = ensureScanned()
            val albums = tracks.groupBy { it.albumId ?: it.album }.map { (key, list) ->
                val first = list.first()
                Album(
                    id = "$sourceId:$key",
                    sourceId = sourceId,
                    sourceType = sourceType,
                    sourceName = displayName,
                    remoteId = key,
                    title = first.album,
                    artist = first.artist,
                    songCount = list.size,
                    coverArtUrl = first.coverArtUrl
                )
            }
            val sorted = when (type) {
                AlbumListType.RANDOM -> albums.shuffled()
                else -> albums.sortedBy { it.title.lowercase() }
            }
            if (offset >= sorted.size) emptyList()
            else sorted.subList(offset, (offset + size).coerceAtMost(sorted.size))
        }
    }

    override suspend fun getAlbumTracks(album: Album): Result<List<Track>> = withContext(Dispatchers.IO) {
        runCatching {
            ensureScanned().filter { (it.albumId ?: it.album) == album.remoteId }
        }
    }

    override suspend fun getArtists(): Result<List<Artist>> = withContext(Dispatchers.IO) {
        runCatching {
            ensureScanned().groupBy { it.artist }.map { (artistName, songs) ->
                Artist(
                    id = "$sourceId:$artistName",
                    sourceId = sourceId,
                    sourceType = sourceType,
                    sourceName = displayName,
                    remoteId = artistName,
                    name = artistName,
                    albumCount = songs.map { it.album }.distinct().size,
                    coverArtUrl = songs.firstOrNull()?.coverArtUrl
                )
            }.sortedBy { it.name.lowercase() }
        }
    }

    override suspend fun getArtistAlbums(artist: Artist): Result<List<Album>> = withContext(Dispatchers.IO) {
        runCatching {
            getAlbums(size = 500).getOrDefault(emptyList()).filter { it.artist == artist.name }
        }
    }

    override suspend fun getPlaylists(): Result<List<Playlist>> = Result.success(emptyList())
    override suspend fun getPlaylistTracks(playlist: Playlist): Result<List<Track>> = Result.success(emptyList())
    override suspend fun getStarredTracks(): Result<List<Track>> = Result.success(emptyList())

    override suspend fun search(query: String): Result<SearchResult> = withContext(Dispatchers.IO) {
        runCatching {
            val q = query.trim().lowercase()
            if (q.isEmpty()) return@runCatching SearchResult()
            val tracks = ensureScanned().filter {
                it.title.lowercase().contains(q) ||
                    it.artist.lowercase().contains(q) ||
                    it.album.lowercase().contains(q)
            }
            SearchResult(tracks = tracks)
        }
    }

    override suspend fun getLyrics(track: Track): Result<Lyrics?> = withContext(Dispatchers.IO) {
        runCatching {
            val baseKey = track.remoteId.substringBeforeLast('.')
            val lrcUrl = lrcUrlByBasePath[baseKey] ?: return@runCatching null
            val baseHttpUrl = "${effectiveBaseUrl()}/".toHttpUrlOrNull()
            if (!isSameOrigin(baseHttpUrl, lrcUrl)) {
                return@runCatching null
            }
            val reqBuilder = Request.Builder().url(lrcUrl).get()
            if (config.username.isNotBlank()) {
                reqBuilder.header("Authorization", Credentials.basic(config.username, config.password))
            }
            val raw = httpClient.newCall(reqBuilder.build()).awaitBody()
            LrcParser.parse(raw)
        }
    }

    override suspend fun setStarred(track: Track, starred: Boolean): Result<Unit> = Result.success(Unit)

    private suspend fun ensureScanned(forceFresh: Boolean = false): List<Track> {
        val now = System.currentTimeMillis()
        val existing = cachedTracks
        if (existing.isNotEmpty() && (!forceFresh || now - lastScanTimestampMs < 5_000L)) {
            return existing
        }
        return scanMutex.withLock {
            val lockedNow = System.currentTimeMillis()
            val lockedExisting = cachedTracks
            if (lockedExisting.isNotEmpty() && (!forceFresh || lockedNow - lastScanTimestampMs < 5_000L)) {
                return@withLock lockedExisting
            }
            scanRecursive()
        }
    }

    private suspend fun scanRecursive(maxDepth: Int = 4, maxDirs: Int = 80): List<Track> {
        val base = effectiveBaseUrl()
        val baseUri = URI("$base/")
        val baseHttpUrl = "$base/".toHttpUrlOrNull()
        val origin = "${baseUri.scheme}://${baseUri.authority}"

        val queue = ArrayDeque<Pair<String, Int>>()
        queue.add("$base/" to 0)
        val visited = mutableSetOf<String>()
        val tracks = mutableListOf<Track>()
        val lrcMap = mutableMapOf<String, String>()
        var dirsScanned = 0

        while (queue.isNotEmpty() && dirsScanned < maxDirs) {
            val (dirUrl, depth) = queue.removeFirst()
            val normalizedDir = dirUrl.trimEnd('/') + "/"
            if (!isSameOrigin(baseHttpUrl, normalizedDir)) continue
            if (!visited.add(normalizedDir)) continue
            dirsScanned++

            val entries = runCatching { propfind(normalizedDir, baseHttpUrl) }.getOrDefault(emptyList())
            val dirPathNormalized = runCatching { URI(normalizedDir).path.trimEnd('/') }.getOrDefault("")
            val children = entries.filter { entry ->
                val p = runCatching { URI(entry.href).path.trimEnd('/') }.getOrDefault(entry.decodedPath.trimEnd('/'))
                p != dirPathNormalized && entry.name.isNotBlank()
            }

            val coverEntry = children.firstOrNull { !it.isCollection && it.name.lowercase() in COVER_FILENAMES }
            val coverUrl = coverEntry?.let { resolveHref(origin, baseHttpUrl, it.href) }

            for (child in children) {
                val resolvedUrl = resolveHref(origin, baseHttpUrl, child.href) ?: continue
                if (child.isCollection) {
                    if (depth < maxDepth) {
                        queue.add(resolvedUrl to (depth + 1))
                    }
                } else {
                    val ext = child.name.substringAfterLast('.', "").lowercase()
                    if (ext == "lrc") {
                        lrcMap[child.decodedPath.substringBeforeLast('.')] = resolvedUrl
                    } else if (ext in AUDIO_EXTENSIONS) {
                        val segments = child.decodedPath.trim('/').split('/')
                        val fileNameNoExt = child.name.substringBeforeLast('.')
                        val albumName = segments.getOrNull(segments.lastIndex - 1)?.ifBlank { "WebDAV" } ?: "WebDAV"
                        val artistName = segments.getOrNull(segments.lastIndex - 2)?.ifBlank { displayName } ?: displayName
                        val cleanTitle = fileNameNoExt.replace(Regex("""^\d{1,3}[\s._-]+"""), "").ifBlank { fileNameNoExt }
                        val trackNum = Regex("""^(\d{1,3})[\s._-]""").find(fileNameNoExt)?.groupValues?.get(1)?.toIntOrNull()

                        tracks += Track(
                            id = "$sourceId:${child.decodedPath}",
                            sourceId = sourceId,
                            sourceType = sourceType,
                            sourceName = displayName,
                            remoteId = child.decodedPath,
                            title = cleanTitle,
                            artist = artistName,
                            album = albumName,
                            albumId = albumName,
                            trackNumber = trackNum,
                            suffix = ext,
                            streamUrl = resolvedUrl,
                            coverArtUrl = coverUrl
                        )
                    }
                }
            }
        }

        lrcUrlByBasePath = lrcMap
        cachedTracks = tracks
        lastScanTimestampMs = System.currentTimeMillis()
        return tracks
    }

    internal fun resolveHref(origin: String, baseHttpUrl: HttpUrl?, href: String): String? {
        val candidate = when {
            href.startsWith("http://", true) || href.startsWith("https://", true) -> href
            href.startsWith("/") -> "$origin$href"
            else -> "$origin/$href"
        }
        return if (isSameOrigin(baseHttpUrl, candidate)) candidate else null
    }

    private fun isSameOrigin(baseHttpUrl: HttpUrl?, targetUrl: String): Boolean {
        val base = baseHttpUrl ?: return false
        val target = targetUrl.toHttpUrlOrNull() ?: return false
        return base.scheme.equals(target.scheme, ignoreCase = true) &&
            base.host.equals(target.host, ignoreCase = true) &&
            base.port == target.port
    }

    private suspend fun propfind(url: String, baseHttpUrl: HttpUrl?): List<WebDavEntry> {
        if (!isSameOrigin(baseHttpUrl, url)) {
            throw IOException("Refused cross-origin WebDAV PROPFIND: $url")
        }
        val reqBuilder = Request.Builder()
            .url(url)
            .method("PROPFIND", PROPFIND_BODY.toRequestBody(XML_MEDIA))
            .header("Depth", "1")
        if (config.username.isNotBlank()) {
            reqBuilder.header("Authorization", Credentials.basic(config.username, config.password))
        }
        val body = httpClient.newCall(reqBuilder.build()).awaitBody()
        return WebDavXmlParser.parsePropfind(body)
    }

    private suspend fun Call.awaitBody(): String = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { resp ->
                    if (!resp.isSuccessful && resp.code != 207) {
                        cont.resumeWithException(IOException("WebDAV HTTP ${resp.code}: ${resp.message}"))
                        return
                    }
                    cont.resume(resp.body?.string().orEmpty())
                }
            }
        })
    }
}
