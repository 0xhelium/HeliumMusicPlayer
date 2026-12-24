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

    private val remoteSources = mutableMapOf<String, MusicSource>()

    private fun createRemoteSource(cfg: ServerConfig): MusicSource {
        remoteSourceFactory?.let { return it(cfg) }
        return when (cfg.type) {
            SourceType.NAVIDROME -> NavidromeMusicSource(cfg, httpClient, networkMonitor)
            SourceType.JELLYFIN -> JellyfinMusicSource(cfg, httpClient, networkMonitor)
            SourceType.WEBDAV -> WebDavMusicSource(cfg, httpClient, authStore, networkMonitor)
            SourceType.LOCAL -> localSource
        }
    }

    fun syncSources(servers: List<ServerConfig>, localEnabled: Boolean): List<MusicSource> {
        remoteSources.clear()
        servers.filter { it.enabled }.forEach { cfg ->
            remoteSources[cfg.id] = createRemoteSource(cfg)
        }
        return buildList {
            if (localEnabled) add(localSource)
            addAll(remoteSources.values)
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
                val tracksRes = source.getTracks(limit = TRACK_PAGE_SIZE, offset = 0)
                val albumsRes = source.getAlbums(type = albumListType, size = ALBUM_PAGE_SIZE, offset = 0)
                val artistsRes = source.getArtists()
                val playlistsRes = source.getPlaylists()
                val starredRes = source.getStarredTracks()
                val exactCounts = countsDeferred.await()

                val tracks = tracksRes.getOrDefault(emptyList()).applyOfflinePaths(offlineMap)
                val albums = albumsRes.getOrDefault(emptyList())
                val artists = artistsRes.getOrDefault(emptyList())
                val playlists = playlistsRes.getOrDefault(emptyList())
                val starred = starredRes.getOrDefault(emptyList()).applyOfflinePaths(offlineMap)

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
                    hasMoreTracks = tracks.size >= TRACK_PAGE_SIZE || totalTracks > tracks.size,
                    hasMoreAlbums = albums.size >= ALBUM_PAGE_SIZE || totalAlbums > albums.size,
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
            errors = perSourceResults.flatMap { it.errors }.distinct()
        )
    }

    suspend fun loadMoreTracks(
        servers: List<ServerConfig>,
        localEnabled: Boolean,
        sourceFilter: String,
        offset: Int
    ): Pair<List<Track>, Boolean> = coroutineScope {
        val sources = resolveSources(servers, localEnabled, sourceFilter)
        val offlineMap = offlineDownloadManager?.getOfflinePathMap().orEmpty()
        val batches = sources.map { src ->
            async {
                src.getTracks(limit = TRACK_PAGE_SIZE, offset = offset)
                    .getOrDefault(emptyList())
                    .applyOfflinePaths(offlineMap)
            }
        }.awaitAll()
        val merged = batches.flatten()
        if (merged.isNotEmpty()) {
            cacheDao?.upsertTracks(merged.map { it.toCachedEntity() })
        }
        val hasMore = batches.any { it.size >= TRACK_PAGE_SIZE }
        merged to hasMore
    }

    suspend fun loadMoreAlbums(
        servers: List<ServerConfig>,
        localEnabled: Boolean,
        sourceFilter: String,
        albumListType: AlbumListType,
        offset: Int
    ): Pair<List<Album>, Boolean> = coroutineScope {
        val sources = resolveSources(servers, localEnabled, sourceFilter)
        val batches = sources.map { src ->
            async {
                src.getAlbums(type = albumListType, size = ALBUM_PAGE_SIZE, offset = offset)
                    .getOrDefault(emptyList())
            }
        }.awaitAll()
        val merged = batches.flatten()
        val hasMore = batches.any { it.size >= ALBUM_PAGE_SIZE }
        merged to hasMore
    }

    suspend fun search(
        query: String,
        servers: List<ServerConfig>,
        localEnabled: Boolean,
        sourceFilter: String
    ): SearchResult = coroutineScope {
        val q = query.trim()
        if (q.isEmpty()) return@coroutineScope SearchResult()
        val offlineMap = offlineDownloadManager?.getOfflinePathMap().orEmpty()
        val sources = resolveSources(servers, localEnabled, sourceFilter)
        val results = sources.map { src ->
            async { src.search(q).getOrDefault(SearchResult()) }
        }.awaitAll()
        SearchResult(
            tracks = results.flatMap { it.tracks }.applyOfflinePaths(offlineMap),
            albums = results.flatMap { it.albums },
            artists = results.flatMap { it.artists }
        )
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
}
