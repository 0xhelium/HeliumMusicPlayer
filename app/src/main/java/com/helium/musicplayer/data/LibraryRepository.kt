package com.helium.musicplayer.data

import com.helium.musicplayer.core.model.Album
import com.helium.musicplayer.core.model.AlbumListType
import com.helium.musicplayer.core.model.Artist
import com.helium.musicplayer.core.model.Lyrics
import com.helium.musicplayer.core.model.Playlist
import com.helium.musicplayer.core.model.SearchResult
import com.helium.musicplayer.core.model.ServerConfig
import com.helium.musicplayer.core.model.SourceType
import com.helium.musicplayer.core.model.Track
import com.helium.musicplayer.data.db.LibraryCacheDao
import com.helium.musicplayer.data.db.OfflineTrackEntity
import com.helium.musicplayer.data.db.toCachedEntity
import com.helium.musicplayer.data.db.toDomain
import com.helium.musicplayer.source.MusicSource
import com.helium.musicplayer.source.RemoteAuthHeaderStore
import com.helium.musicplayer.source.jellyfin.JellyfinMusicSource
import com.helium.musicplayer.source.navidrome.NavidromeMusicSource
import com.helium.musicplayer.source.webdav.WebDavMusicSource
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import okhttp3.OkHttpClient
import java.io.File

data class PagedLoadResult<T>(
    val items: List<T> = emptyList(),
    val hasMore: Boolean = false,
    val nextOffsetsBySource: Map<String, Int> = emptyMap(),
    val errors: List<String> = emptyList()
)

data class LibrarySnapshot(
    val tracks: List<Track> = emptyList(),
    val albums: List<Album> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val starredTracks: List<Track> = emptyList(),
    val totalTrackCount: Int = 0,
    val totalAlbumCount: Int = 0,
    val totalArtistCount: Int = 0,
    val totalPlaylistCount: Int = 0,
    val hasMoreTracks: Boolean = false,
    val hasMoreAlbums: Boolean = false,
    val trackOffsetsBySource: Map<String, Int> = emptyMap(),
    val albumOffsetsBySource: Map<String, Int> = emptyMap(),
    val errors: List<String> = emptyList()
)

class LibraryRepository(
    private val localSource: MusicSource,
    private val httpClient: OkHttpClient,
    private val cacheDao: LibraryCacheDao? = null,
    private val authStore: RemoteAuthHeaderStore? = null,
    private val networkMonitor: NetworkQualityMonitor? = null,
    private val offlineDownloadManager: OfflineDownloadManager? = null,
    private val remoteSourceFactory: ((ServerConfig) -> MusicSource)? = null
) {
    companion object {
        const val TRACK_PAGE_SIZE = 500
        const val ALBUM_PAGE_SIZE = 200
    }

    private val remoteSources = java.util.concurrent.ConcurrentHashMap<String, MusicSource>()

    private fun createRemoteSource(cfg: ServerConfig): MusicSource {
        remoteSourceFactory?.let { return it(cfg) }
        return when (cfg.type) {
            SourceType.NAVIDROME -> NavidromeMusicSource(cfg, httpClient, networkMonitor)
            SourceType.JELLYFIN -> JellyfinMusicSource(cfg, httpClient, networkMonitor)
            SourceType.WEBDAV -> WebDavMusicSource(cfg, httpClient, authStore, networkMonitor)
            SourceType.GOOGLE_DRIVE,
            SourceType.LOCAL -> localSource
        }
    }

    fun syncSources(servers: List<ServerConfig>, localEnabled: Boolean): List<MusicSource> {
        val enabledConfigs = servers.filter { it.enabled && it.type != SourceType.GOOGLE_DRIVE }
        val activeIds = enabledConfigs.map { it.id }.toSet()
        remoteSources.keys.retainAll(activeIds)
        val orderedRemotes = enabledConfigs.map { cfg ->
            val src = createRemoteSource(cfg)
            remoteSources[cfg.id] = src
            src
        }
        return buildList {
            if (localEnabled) add(localSource)
            addAll(orderedRemotes)
        }
    }

    fun resolveSources(
        servers: List<ServerConfig>,
        localEnabled: Boolean,
        sourceFilter: String
    ): List<MusicSource> {
        val active = syncSources(servers, localEnabled)
        return if (sourceFilter == AppPreferences.SOURCE_FILTER_ALL) {
            active
        } else {
            active.filter { it.sourceId == sourceFilter }
        }
    }

    fun getSourceById(sourceId: String): MusicSource? {
        return if (sourceId == localSource.sourceId) localSource else remoteSources[sourceId]
    }

    fun getWritablePlaylistSources(): List<MusicSource> {
        return remoteSources.values.filter { it.supportsPlaylistWrite }
    }

    suspend fun testServerConfig(config: ServerConfig): Result<String> {
        val tempSource = createRemoteSource(config)
        return tempSource.testConnection()
    }

    suspend fun loadCachedLibrary(
        servers: List<ServerConfig>,
        localEnabled: Boolean,
        sourceFilter: String
    ): LibrarySnapshot? {
        val dao = cacheDao ?: return null
        val sourceIds = resolveSources(servers, localEnabled, sourceFilter).map { it.sourceId }
        if (sourceIds.isEmpty()) return null
        val offlineMap = offlineDownloadManager?.getOfflinePathMap().orEmpty()
        val tracks = dao.getTracks(sourceIds).map { it.toDomain(offlineMap) }
        val albums = dao.getAlbums(sourceIds).map { it.toDomain() }
        val artists = dao.getArtists(sourceIds).map { it.toDomain() }
        val playlists = dao.getPlaylists(sourceIds).map { it.toDomain() }
        if (tracks.isEmpty() && albums.isEmpty() && artists.isEmpty()) return null
        return LibrarySnapshot(
            tracks = tracks,
            albums = albums,
            artists = artists,
            playlists = playlists,
            starredTracks = tracks.filter { it.isStarred },
            totalTrackCount = tracks.size,
            totalAlbumCount = albums.size,
            totalArtistCount = artists.size,
            totalPlaylistCount = playlists.size
        )
    }

    suspend fun loadLibrary(
        servers: List<ServerConfig>,
        localEnabled: Boolean,
        sourceFilter: String,
        albumListType: AlbumListType = AlbumListType.RECENT
    ): LibrarySnapshot = coroutineScope {
        val sources = resolveSources(servers, localEnabled, sourceFilter)
        if (sources.isEmpty()) return@coroutineScope LibrarySnapshot()
        val offlineMap = offlineDownloadManager?.getOfflinePathMap().orEmpty()

        val perSourceResults = sources.map { source ->
            async {
                val countsDeferred = async { source.getLibraryCounts().getOrNull() }
                val tracksDeferred = async { source.getTracks(limit = TRACK_PAGE_SIZE, offset = 0) }
                val albumsDeferred = async { source.getAlbums(type = albumListType, size = ALBUM_PAGE_SIZE, offset = 0) }
                val artistsDeferred = async { source.getArtists() }
                val playlistsDeferred = async { source.getPlaylists() }
                val starredDeferred = async { source.getStarredTracks() }

                val exactCounts = countsDeferred.await()
                val tracksRes = tracksDeferred.await()
                val albumsRes = albumsDeferred.await()
                val artistsRes = artistsDeferred.await()
                val playlistsRes = playlistsDeferred.await()
                val starredRes = starredDeferred.await()

                val tracks = if (tracksRes.isSuccess) {
                    tracksRes.getOrDefault(emptyList()).applyOfflinePaths(offlineMap)
                } else {
                    cacheDao?.getTracks(listOf(source.sourceId))
                        .orEmpty()
                        .map { it.toDomain(offlineMap) }
                }
                val albums = if (albumsRes.isSuccess) {
                    albumsRes.getOrDefault(emptyList())
                } else {
                    cacheDao?.getAlbums(listOf(source.sourceId))
                        .orEmpty()
                        .map { it.toDomain() }
                }
                val artists = if (artistsRes.isSuccess) {
                    artistsRes.getOrDefault(emptyList())
                } else {
                    cacheDao?.getArtists(listOf(source.sourceId))
                        .orEmpty()
                        .map { it.toDomain() }
                }
                val playlists = if (playlistsRes.isSuccess) {
                    playlistsRes.getOrDefault(emptyList())
                } else {
                    cacheDao?.getPlaylists(listOf(source.sourceId))
                        .orEmpty()
                        .map { it.toDomain() }
                }
                val starred = if (starredRes.isSuccess) {
                    starredRes.getOrDefault(emptyList()).applyOfflinePaths(offlineMap)
                } else {
                    cacheDao?.getTracks(listOf(source.sourceId))
                        .orEmpty()
                        .map { it.toDomain(offlineMap) }
                        .filter { it.isStarred }
                }

                // Update Room cache when fetch succeeded
                cacheDao?.let { dao ->
                    val now = System.currentTimeMillis()
                    if (tracksRes.isSuccess) {
                        dao.deleteTracksForSource(source.sourceId)
                        if (tracks.isNotEmpty()) dao.upsertTracks(tracks.map { it.toCachedEntity(now) })
                    }
                    if (albumsRes.isSuccess && albumListType == AlbumListType.RECENT) {
                        dao.deleteAlbumsForSource(source.sourceId)
                        if (albums.isNotEmpty()) dao.upsertAlbums(albums.map { it.toCachedEntity(now) })
                    }
                    if (artistsRes.isSuccess) {
                        dao.deleteArtistsForSource(source.sourceId)
                        if (artists.isNotEmpty()) dao.upsertArtists(artists.map { it.toCachedEntity(now) })
                    }
                    if (playlistsRes.isSuccess) {
                        dao.deletePlaylistsForSource(source.sourceId)
                        if (playlists.isNotEmpty()) dao.upsertPlaylists(playlists.map { it.toCachedEntity(now) })
                    }
                }

                val sourceErrors = listOfNotNull(
                    tracksRes.exceptionOrNull()?.let { "${source.displayName}: ${it.message}" },
                    albumsRes.exceptionOrNull()?.let { "${source.displayName} 专辑: ${it.message}" }
                )

                val totalTracks = maxOf(exactCounts?.tracks ?: 0, tracks.size)
                val totalAlbums = maxOf(exactCounts?.albums ?: 0, albums.size)
                val totalArtists = maxOf(exactCounts?.artists ?: 0, artists.size)
                val totalPlaylists = maxOf(exactCounts?.playlists ?: 0, playlists.size)

                val sourceHasMoreTracks = tracksRes.isSuccess &&
                    (tracks.size >= TRACK_PAGE_SIZE || totalTracks > tracks.size)
                val sourceHasMoreAlbums = albumsRes.isSuccess &&
                    (albums.size >= ALBUM_PAGE_SIZE || totalAlbums > albums.size)

                LibrarySnapshot(
                    tracks = tracks,
                    albums = albums,
                    artists = artists,
                    playlists = playlists,
                    starredTracks = starred,
                    totalTrackCount = totalTracks,
                    totalAlbumCount = totalAlbums,
                    totalArtistCount = totalArtists,
                    totalPlaylistCount = totalPlaylists,
                    hasMoreTracks = sourceHasMoreTracks,
                    hasMoreAlbums = sourceHasMoreAlbums,
                    trackOffsetsBySource = if (sourceHasMoreTracks) mapOf(source.sourceId to TRACK_PAGE_SIZE) else emptyMap(),
                    albumOffsetsBySource = if (sourceHasMoreAlbums) mapOf(source.sourceId to ALBUM_PAGE_SIZE) else emptyMap(),
                    errors = sourceErrors
                )
            }
        }.awaitAll()

        LibrarySnapshot(
            tracks = perSourceResults.flatMap { it.tracks },
            albums = perSourceResults.flatMap { it.albums },
            artists = perSourceResults.flatMap { it.artists },
            playlists = perSourceResults.flatMap { it.playlists },
            starredTracks = perSourceResults.flatMap { it.starredTracks },
            totalTrackCount = perSourceResults.sumOf { it.totalTrackCount },
            totalAlbumCount = perSourceResults.sumOf { it.totalAlbumCount },
            totalArtistCount = perSourceResults.sumOf { it.totalArtistCount },
            totalPlaylistCount = perSourceResults.sumOf { it.totalPlaylistCount },
            hasMoreTracks = perSourceResults.any { it.hasMoreTracks },
            hasMoreAlbums = perSourceResults.any { it.hasMoreAlbums },
            trackOffsetsBySource = perSourceResults.fold(emptyMap()) { acc, r -> acc + r.trackOffsetsBySource },
            albumOffsetsBySource = perSourceResults.fold(emptyMap()) { acc, r -> acc + r.albumOffsetsBySource },
            errors = perSourceResults.flatMap { it.errors }.distinct()
        )
    }

    suspend fun loadMoreTracks(
        servers: List<ServerConfig>,
        localEnabled: Boolean,
        sourceFilter: String,
        offset: Int,
        offsetsBySource: Map<String, Int> = emptyMap()
    ): PagedLoadResult<Track> = coroutineScope {
        val sources = resolveSources(servers, localEnabled, sourceFilter)
        val offlineMap = offlineDownloadManager?.getOfflinePathMap().orEmpty()
        val activeSources = if (offsetsBySource.isNotEmpty()) {
            sources.filter { it.sourceId in offsetsBySource }
        } else {
            sources
        }
        val perSource = activeSources.map { src ->
            val srcOffset = offsetsBySource[src.sourceId] ?: offset
            async {
                val res = src.getTracks(limit = TRACK_PAGE_SIZE, offset = srcOffset)
                Triple(src, srcOffset, res)
            }
        }.awaitAll()

        val merged = mutableListOf<Track>()
        val nextOffsets = LinkedHashMap<String, Int>()
        val errors = mutableListOf<String>()

        for ((src, srcOffset, res) in perSource) {
            if (res.isSuccess) {
                val batch = res.getOrDefault(emptyList()).applyOfflinePaths(offlineMap)
                merged += batch
                if (batch.size >= TRACK_PAGE_SIZE) {
                    nextOffsets[src.sourceId] = srcOffset + TRACK_PAGE_SIZE
                }
            } else {
                // Keep failed source at its current offset so a transient network drop never truncates or skips pages
                nextOffsets[src.sourceId] = srcOffset
                errors += "${src.displayName}: ${res.exceptionOrNull()?.message ?: "加载失败"}"
            }
        }

        if (merged.isNotEmpty()) {
            cacheDao?.upsertTracks(merged.map { it.toCachedEntity() })
        }
        PagedLoadResult(
            items = merged,
            hasMore = nextOffsets.isNotEmpty(),
            nextOffsetsBySource = nextOffsets,
            errors = errors
        )
    }

    suspend fun loadMoreAlbums(
        servers: List<ServerConfig>,
        localEnabled: Boolean,
        sourceFilter: String,
        albumListType: AlbumListType,
        offset: Int,
        offsetsBySource: Map<String, Int> = emptyMap()
    ): PagedLoadResult<Album> = coroutineScope {
        val sources = resolveSources(servers, localEnabled, sourceFilter)
        val activeSources = if (offsetsBySource.isNotEmpty()) {
            sources.filter { it.sourceId in offsetsBySource }
        } else {
            sources
        }
        val perSource = activeSources.map { src ->
            val srcOffset = offsetsBySource[src.sourceId] ?: offset
            async {
                val res = src.getAlbums(type = albumListType, size = ALBUM_PAGE_SIZE, offset = srcOffset)
                Triple(src, srcOffset, res)
            }
        }.awaitAll()

        val merged = mutableListOf<Album>()
        val nextOffsets = LinkedHashMap<String, Int>()
        val errors = mutableListOf<String>()

        for ((src, srcOffset, res) in perSource) {
            if (res.isSuccess) {
                val batch = res.getOrDefault(emptyList())
                merged += batch
                if (batch.size >= ALBUM_PAGE_SIZE) {
                    nextOffsets[src.sourceId] = srcOffset + ALBUM_PAGE_SIZE
                }
            } else {
                nextOffsets[src.sourceId] = srcOffset
                errors += "${src.displayName} 专辑: ${res.exceptionOrNull()?.message ?: "加载失败"}"
            }
        }

        PagedLoadResult(
            items = merged,
            hasMore = nextOffsets.isNotEmpty(),
            nextOffsetsBySource = nextOffsets,
            errors = errors
        )
    }

    suspend fun loadOfflineOnlyLibrary(
        servers: List<ServerConfig>,
        localEnabled: Boolean,
        sourceFilter: String,
        isStreamCached: (String) -> Boolean
    ): LibrarySnapshot {
        val sources = resolveSources(servers, localEnabled, sourceFilter)
        val allowedSourceIds = sources.map { it.sourceId }.toSet()
        val serverById = servers.associateBy { it.id }
        val offlineMap = offlineDownloadManager?.getOfflinePathMap().orEmpty()
        val localTracks = if (localEnabled &&
            (sourceFilter == AppPreferences.SOURCE_FILTER_ALL || sourceFilter == localSource.sourceId)
        ) {
            localSource.getTracks(limit = 5000, offset = 0).getOrDefault(emptyList())
        } else emptyList()

        val cachedRemoteTracks = cacheDao?.getTracks(sources.map { it.sourceId })
            .orEmpty()
            .map { it.toDomain(offlineMap) }
            .filter { t ->
                t.sourceType != SourceType.LOCAL &&
                    (t.isDownloadedOffline || isStreamCached(t.id))
            }

        val knownIds = HashSet<String>(localTracks.size + cachedRemoteTracks.size).apply {
            localTracks.forEach { add(it.id) }
            cachedRemoteTracks.forEach { add(it.id) }
        }

        // Also include tracks present in offline_tracks table even if missing from truncated cached_tracks
        val offlineTableTracks = cacheDao?.getAllOfflineTracks()
            .orEmpty()
            .filter { entity ->
                entity.trackId !in knownIds &&
                    (sourceFilter == AppPreferences.SOURCE_FILTER_ALL || entity.sourceId in allowedSourceIds) &&
                    File(entity.localPath).exists()
            }
            .map { entity -> entity.toOfflineTrack(serverById[entity.sourceId]) }

        val combinedTracks = (localTracks + cachedRemoteTracks + offlineTableTracks).distinctBy { it.id }
        val albumByKey = combinedTracks
            .filter { it.album.isNotBlank() }
            .groupBy { "${it.sourceId}:${it.albumId ?: it.album}" }
            .map { (_, list) ->
                val first = list.first()
                Album(
                    id = "${first.sourceId}:${first.albumId ?: first.album}",
                    sourceId = first.sourceId,
                    sourceType = first.sourceType,
                    sourceName = first.sourceName,
                    remoteId = first.albumId ?: first.album,
                    title = first.album,
                    artist = first.artist,
                    artistId = first.artistId,
                    year = first.year,
                    songCount = list.size,
                    durationMs = list.sumOf { it.durationMs },
                    coverArtUrl = first.coverArtUrl,
                    coverArtKey = first.coverArtKey
                )
            }
        val artists = combinedTracks
            .filter { it.artist.isNotBlank() }
            .groupBy { "${it.sourceId}:${it.artistId ?: it.artist}" }
            .map { (_, list) ->
                val first = list.first()
                Artist(
                    id = "${first.sourceId}:${first.artistId ?: first.artist}",
                    sourceId = first.sourceId,
                    sourceType = first.sourceType,
                    sourceName = first.sourceName,
                    remoteId = first.artistId ?: first.artist,
                    name = first.artist,
                    albumCount = list.map { it.album }.distinct().size,
                    coverArtUrl = first.coverArtUrl,
                    coverArtKey = first.coverArtKey
                )
            }
            .sortedBy { it.name.lowercase() }

        return LibrarySnapshot(
            tracks = combinedTracks,
            albums = albumByKey,
            artists = artists,
            playlists = emptyList(),
            starredTracks = combinedTracks.filter { it.isStarred },
            totalTrackCount = combinedTracks.size,
            totalAlbumCount = albumByKey.size,
            totalArtistCount = artists.size,
            totalPlaylistCount = 0,
            hasMoreTracks = false,
            hasMoreAlbums = false
        )
    }

    suspend fun search(
        query: String,
        servers: List<ServerConfig>,
        localEnabled: Boolean,
        sourceFilter: String,
        offlineModeEnabled: Boolean = false,
        inMemoryTracks: List<Track> = emptyList(),
        inMemoryAlbums: List<Album> = emptyList(),
        inMemoryArtists: List<Artist> = emptyList()
    ): SearchResult = coroutineScope {
        val q = query.trim()
        if (q.isEmpty()) return@coroutineScope SearchResult()
        val offlineMap = offlineDownloadManager?.getOfflinePathMap().orEmpty()

        // Instant local + Pinyin initial matching across loaded/cached catalog (e.g. "zjl" -> "周杰伦")
        val pinyinTracks = inMemoryTracks.filter { t ->
            com.helium.musicplayer.core.util.PinyinMatcher.matches(t.title, q) ||
                com.helium.musicplayer.core.util.PinyinMatcher.matches(t.artist, q) ||
                com.helium.musicplayer.core.util.PinyinMatcher.matches(t.album, q)
        }.take(120)
        val pinyinAlbums = inMemoryAlbums.filter { a ->
            com.helium.musicplayer.core.util.PinyinMatcher.matches(a.title, q) ||
                com.helium.musicplayer.core.util.PinyinMatcher.matches(a.artist, q)
        }.take(40)
        val pinyinArtists = inMemoryArtists.filter { ar ->
            com.helium.musicplayer.core.util.PinyinMatcher.matches(ar.name, q)
        }.take(30)

        if (offlineModeEnabled) {
            return@coroutineScope SearchResult(
                tracks = pinyinTracks.applyOfflinePaths(offlineMap),
                albums = pinyinAlbums,
                artists = pinyinArtists
            )
        }

        val sources = resolveSources(servers, localEnabled, sourceFilter)
        val results = sources.map { src ->
            async { src.search(q).getOrDefault(SearchResult()) }
        }.awaitAll()

        SearchResult(
            tracks = (results.flatMap { it.tracks } + pinyinTracks)
                .distinctBy { it.id }
                .applyOfflinePaths(offlineMap),
            albums = (results.flatMap { it.albums } + pinyinAlbums).distinctBy { it.id },
            artists = (results.flatMap { it.artists } + pinyinArtists).distinctBy { it.id }
        )
    }

    suspend fun getSimilarTracks(
        seedTrack: Track,
        fallbackPool: List<Track>,
        excludeIds: Set<String>,
        count: Int = 10,
        offlineModeEnabled: Boolean = false
    ): List<Track> {
        val offlineMap = offlineDownloadManager?.getOfflinePathMap().orEmpty()
        val remoteSimilar = if (!offlineModeEnabled) {
            getSourceById(seedTrack.sourceId)
                ?.getSimilarTracks(seedTrack, count + 6)
                ?.getOrDefault(emptyList())
                .orEmpty()
                .applyOfflinePaths(offlineMap)
        } else {
            emptyList()
        }

        val picked = LinkedHashMap<String, Track>()
        remoteSimilar.forEach { t ->
            if (t.id !in excludeIds && picked.size < count) {
                picked[t.id] = t
            }
        }

        if (picked.size < count && fallbackPool.isNotEmpty()) {
            val seedArtist = seedTrack.artist.trim().lowercase()
            val seedGenre = seedTrack.genre?.trim()?.lowercase().orEmpty()
            val sameArtistOrGenre = fallbackPool
                .filter { it.id !in excludeIds && it.id !in picked }
                .sortedByDescending { candidate ->
                    var score = 0
                    if (seedArtist.isNotBlank() && candidate.artist.trim().lowercase() == seedArtist) score += 5
                    if (seedGenre.isNotBlank() && candidate.genre?.trim()?.lowercase() == seedGenre) score += 3
                    if (candidate.isStarred) score += 2
                    score
                }
            val topCandidates = sameArtistOrGenre.take(count * 3).shuffled()
            for (t in topCandidates) {
                if (picked.size >= count) break
                picked[t.id] = t
            }
        }
        return picked.values.toList()
    }

    suspend fun getAlbumTracks(album: Album): Result<List<Track>> {
        val source = getSourceById(album.sourceId)
            ?: return Result.failure(IllegalStateException("找不到对应音乐源: ${album.sourceId}"))
        val offlineMap = offlineDownloadManager?.getOfflinePathMap().orEmpty()
        return source.getAlbumTracks(album).map { it.applyOfflinePaths(offlineMap) }
    }

    suspend fun getArtistAlbums(artist: Artist): Result<List<Album>> {
        val source = getSourceById(artist.sourceId)
            ?: return Result.failure(IllegalStateException("找不到对应音乐源: ${artist.sourceId}"))
        return source.getArtistAlbums(artist)
    }

    suspend fun getPlaylistTracks(playlist: Playlist): Result<List<Track>> {
        val source = getSourceById(playlist.sourceId)
            ?: return Result.failure(IllegalStateException("找不到对应音乐源: ${playlist.sourceId}"))
        val offlineMap = offlineDownloadManager?.getOfflinePathMap().orEmpty()
        return source.getPlaylistTracks(playlist).map { it.applyOfflinePaths(offlineMap) }
    }

    suspend fun getLyrics(track: Track): Result<Lyrics?> {
        val source = getSourceById(track.sourceId) ?: return Result.success(null)
        return source.getLyrics(track)
    }

    suspend fun setStarred(track: Track, starred: Boolean): Result<Unit> {
        val source = getSourceById(track.sourceId)
            ?: return Result.failure(IllegalStateException("找不到对应音乐源"))
        return source.setStarred(track, starred).onSuccess {
            cacheDao?.updateTrackStarred(track.id, starred)
        }
    }

    suspend fun scrobble(track: Track, submission: Boolean) {
        getSourceById(track.sourceId)?.scrobble(track, submission)
    }

    suspend fun createPlaylist(
        sourceId: String,
        name: String,
        initialRemoteTrackIds: List<String> = emptyList()
    ): Result<Playlist?> {
        val source = getSourceById(sourceId)
            ?: return Result.failure(IllegalStateException("找不到对应音乐源"))
        return source.createPlaylist(name, initialRemoteTrackIds)
    }

    suspend fun addTracksToPlaylist(playlist: Playlist, tracks: List<Track>): Result<Unit> {
        val source = getSourceById(playlist.sourceId)
            ?: return Result.failure(IllegalStateException("找不到对应音乐源"))
        val matchingRemoteIds = tracks.filter { it.sourceId == playlist.sourceId }.map { it.remoteId }
        if (matchingRemoteIds.isEmpty()) {
            return Result.failure(IllegalArgumentException("只能将同一服务器的歌曲添加到该歌单"))
        }
        return source.addTracksToPlaylist(playlist.remoteId, matchingRemoteIds)
    }

    suspend fun removeTrackFromPlaylist(playlist: Playlist, songIndex: Int): Result<Unit> {
        val source = getSourceById(playlist.sourceId)
            ?: return Result.failure(IllegalStateException("找不到对应音乐源"))
        return source.removeTrackFromPlaylist(playlist.remoteId, songIndex)
    }

    suspend fun renamePlaylist(playlist: Playlist, newName: String): Result<Unit> {
        val source = getSourceById(playlist.sourceId)
            ?: return Result.failure(IllegalStateException("找不到对应音乐源"))
        return source.renamePlaylist(playlist.remoteId, newName)
    }

    suspend fun deletePlaylist(playlist: Playlist): Result<Unit> {
        val source = getSourceById(playlist.sourceId)
            ?: return Result.failure(IllegalStateException("找不到对应音乐源"))
        return source.deletePlaylist(playlist.remoteId)
    }

    private fun List<Track>.applyOfflinePaths(offlineMap: Map<String, String>): List<Track> {
        if (offlineMap.isEmpty()) return this
        return map { track ->
            val path = offlineMap[track.id]
            if (path != null) track.copy(offlineFilePath = path) else track
        }
    }

    private fun OfflineTrackEntity.toOfflineTrack(server: ServerConfig?): Track {
        val ext = localPath.substringAfterLast('.', "").takeIf { it.length in 2..5 }
        return Track(
            id = trackId,
            sourceId = sourceId,
            sourceType = server?.type ?: SourceType.NAVIDROME,
            sourceName = server?.name?.ifBlank { server.type.displayLabel } ?: "离线下载",
            remoteId = trackId.substringAfter(':', trackId),
            title = title,
            artist = artist,
            album = album,
            suffix = ext,
            streamUrl = "file://$localPath",
            offlineFilePath = localPath
        )
    }
}
