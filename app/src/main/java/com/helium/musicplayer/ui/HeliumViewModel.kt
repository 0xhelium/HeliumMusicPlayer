package com.helium.musicplayer.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.helium.musicplayer.AppContainer
import com.helium.musicplayer.core.model.Album
import com.helium.musicplayer.core.model.AlbumListType
import com.helium.musicplayer.core.model.AppColorTheme
import com.helium.musicplayer.core.model.Artist
import com.helium.musicplayer.core.model.PlaybackUiState
import com.helium.musicplayer.core.model.Playlist
import com.helium.musicplayer.core.model.ReplayGainMode
import com.helium.musicplayer.core.model.SearchResult
import com.helium.musicplayer.core.model.ServerConfig
import com.helium.musicplayer.core.model.ThemeMode
import com.helium.musicplayer.core.model.Track
import com.helium.musicplayer.data.AppPreferences
import com.helium.musicplayer.data.LibraryRepository
import com.helium.musicplayer.data.NetworkQualityMonitor
import com.helium.musicplayer.data.OfflineDownloadManager
import com.helium.musicplayer.data.ServerConfigStore
import com.helium.musicplayer.data.db.OfflineTrackEntity
import com.helium.musicplayer.player.AudioCacheManager
import com.helium.musicplayer.player.PlaybackController
import com.helium.musicplayer.source.local.LocalMusicSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class LibraryTab(val label: String) {
    TRACKS("歌曲"),
    ALBUMS("专辑"),
    ARTISTS("歌手"),
    PLAYLISTS("歌单"),
    STARRED("收藏")
}

data class LibraryUiState(
    val selectedTab: LibraryTab = LibraryTab.TRACKS,
    val albumListType: AlbumListType = AlbumListType.RECENT,
    val tracks: List<Track> = emptyList(),
    val albums: List<Album> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val starredTracks: List<Track> = emptyList(),
    val totalTrackCount: Int = 0,
    val totalAlbumCount: Int = 0,
    val totalArtistCount: Int = 0,
    val totalPlaylistCount: Int = 0,
    val isLoading: Boolean = false,
    val isLoadingMoreTracks: Boolean = false,
    val isLoadingMoreAlbums: Boolean = false,
    val hasMoreTracks: Boolean = false,
    val hasMoreAlbums: Boolean = false,
    val tracksOffset: Int = 0,
    val albumsOffset: Int = 0,
    val errors: List<String> = emptyList()
) {
    val displayTrackCount: Int get() = maxOf(totalTrackCount, tracks.size)
    val displayAlbumCount: Int get() = maxOf(totalAlbumCount, albums.size)
    val displayArtistCount: Int get() = maxOf(totalArtistCount, artists.size)
    val displayPlaylistCount: Int get() = maxOf(totalPlaylistCount, playlists.size)
}

data class SearchUiState(
    val query: String = "",
    val result: SearchResult = SearchResult(),
    val isSearching: Boolean = false
)

data class AlbumDetailUiState(
    val album: Album? = null,
    val tracks: List<Track> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null
)

data class ArtistDetailUiState(
    val artist: Artist? = null,
    val albums: List<Album> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null
)

data class PlaylistDetailUiState(
    val playlist: Playlist? = null,
    val tracks: List<Track> = emptyList(),
    val isLoading: Boolean = false,
    val canEdit: Boolean = false,
    val error: String? = null
)

data class UpdateUiState(
    val isChecking: Boolean = false,
    val updateInfo: com.helium.musicplayer.update.UpdateInfo? = null,
    val showDialog: Boolean = false,
    val isDownloading: Boolean = false,
    val downloadProgress: Float = 0f,
    val statusText: String? = null
)

data class AiPlaylistUiState(
    val isGenerating: Boolean = false,
    val isSavingToServer: Boolean = false,
    val candidatePoolSizeHint: Int = 0,
    val playlist: com.helium.musicplayer.data.ai.AiGeneratedPlaylist? = null,
    val error: String? = null,
    val savedBanner: String? = null
)

data class AiInsightUiState(
    val isGenerating: Boolean = false,
    val insight: com.helium.musicplayer.data.ai.AiListeningInsight? = null,
    val error: String? = null
)

class HeliumViewModel(
    private val configStore: ServerConfigStore,
    private val localSource: LocalMusicSource,
    private val libraryRepository: LibraryRepository,
    val playbackController: PlaybackController,
    private val offlineDownloadManager: OfflineDownloadManager,
    private val audioCacheManager: AudioCacheManager,
    private val networkMonitor: NetworkQualityMonitor,
    val updateChecker: com.helium.musicplayer.update.GitHubUpdateChecker,
    private val deepSeekService: com.helium.musicplayer.data.ai.DeepSeekService,
    private val cacheDao: com.helium.musicplayer.data.db.LibraryCacheDao,
    private val getCoverCacheBytes: () -> Long,
    private val clearCoverCacheAction: () -> Unit
) : ViewModel() {

    val preferences: StateFlow<AppPreferences> = configStore.preferencesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = AppPreferences()
    )

    val playbackState: StateFlow<PlaybackUiState> = playbackController.state

    val offlineTracks: StateFlow<List<OfflineTrackEntity>> = offlineDownloadManager.offlineTracksFlow
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val activeDownloads: StateFlow<Map<String, Float>> = offlineDownloadManager.activeDownloads

    private val _libraryState = MutableStateFlow(LibraryUiState())
    val libraryState: StateFlow<LibraryUiState> = _libraryState.asStateFlow()

    private val _statsWindowDays = MutableStateFlow(7)
    private val recentPlayHistory = cacheDao.observeRecentPlayHistory(2000)
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val homeDashboardState: StateFlow<com.helium.musicplayer.ui.screens.HomeDashboardUiState> =
        kotlinx.coroutines.flow.combine(
            _libraryState,
            recentPlayHistory,
            _statsWindowDays
        ) { lib, history, windowDays ->
            val buckets = com.helium.musicplayer.data.ListeningStatsEngine.computeRediscoveryBuckets(
                tracks = lib.tracks,
                history = history
            )
            val stats = com.helium.musicplayer.data.ListeningStatsEngine.computeStats(
                history = history,
                starredCount = lib.starredTracks.size,
                windowDays = windowDays
            )
            val recentShortcuts = com.helium.musicplayer.data.ListeningStatsEngine.buildRecentShortcuts(
                history = history,
                artists = lib.artists,
                albums = lib.albums,
                playlists = lib.playlists,
                buckets = buckets
            )
            com.helium.musicplayer.ui.screens.HomeDashboardUiState(
                buckets = buckets,
                stats = stats,
                recentShortcuts = recentShortcuts,
                statsWindowDays = windowDays
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = com.helium.musicplayer.ui.screens.HomeDashboardUiState()
        )

    private val _searchState = MutableStateFlow(SearchUiState())
    val searchState: StateFlow<SearchUiState> = _searchState.asStateFlow()

    private val _albumDetail = MutableStateFlow(AlbumDetailUiState())
    val albumDetail: StateFlow<AlbumDetailUiState> = _albumDetail.asStateFlow()

    private val _artistDetail = MutableStateFlow(ArtistDetailUiState())
    val artistDetail: StateFlow<ArtistDetailUiState> = _artistDetail.asStateFlow()

    private val _playlistDetail = MutableStateFlow(PlaylistDetailUiState())
    val playlistDetail: StateFlow<PlaylistDetailUiState> = _playlistDetail.asStateFlow()

    private val _streamCacheSizeBytes = MutableStateFlow(0L)
    val streamCacheSizeBytes: StateFlow<Long> = _streamCacheSizeBytes.asStateFlow()

    private val _coverCacheSizeBytes = MutableStateFlow(0L)
    val coverCacheSizeBytes: StateFlow<Long> = _coverCacheSizeBytes.asStateFlow()

    private val _updateState = MutableStateFlow(UpdateUiState())
    val updateState: StateFlow<UpdateUiState> = _updateState.asStateFlow()

    private val _aiPlaylistState = MutableStateFlow(AiPlaylistUiState())
    val aiPlaylistState: StateFlow<AiPlaylistUiState> = _aiPlaylistState.asStateFlow()

    private val _aiInsightState = MutableStateFlow(AiInsightUiState())
    val aiInsightState: StateFlow<AiInsightUiState> = _aiInsightState.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private var libraryJob: Job? = null
    private var searchJob: Job? = null
    private var bannerJob: Job? = null
    private var aiPlaylistJob: Job? = null

    init {
        playbackController.connect()
        refreshCacheSize()
        checkForUpdates(manual = false)
        viewModelScope.launch {
            configStore.preferencesFlow
                .distinctUntilChangedBy { Triple(it.servers, it.localEnabled, it.selectedSourceFilter) }
                .collectLatest { prefs ->
                    loadLibrary(prefs, _libraryState.value.albumListType)
                }
        }
    }

    fun setStatsWindowDays(days: Int) {
        _statsWindowDays.value = if (days == 30) 30 else 7
    }

    fun playMix(kind: com.helium.musicplayer.data.MixKind) {
        val lib = _libraryState.value
        val mixTracks = com.helium.musicplayer.data.ListeningStatsEngine.sampleMix(
            kind = kind,
            tracks = lib.tracks,
            starredTracks = lib.starredTracks,
            history = recentPlayHistory.value
        )
        if (mixTracks.isEmpty()) {
            showBanner("当前曲库暂无可采样的歌曲")
        } else {
            playbackController.playQueue(mixTracks, 0)
            showBanner("已重新采样「${kind.title}」(${mixTracks.size} 首)")
        }
    }

    fun showBanner(message: String) {
        bannerJob?.cancel()
        _statusBanner.value = message
        bannerJob = viewModelScope.launch {
            delay(2600L)
            _statusBanner.value = null
        }
    }

    fun selectLibraryTab(tab: LibraryTab) {
        _libraryState.update { it.copy(selectedTab = tab) }
    }

    fun selectAlbumListType(type: AlbumListType) {
        _libraryState.update { it.copy(albumListType = type) }
        loadLibrary(preferences.value, type)
    }

    fun selectSourceFilter(sourceId: String) {
        viewModelScope.launch {
            configStore.setSelectedSourceFilter(sourceId)
        }
    }

    fun refreshLibrary(clearLocalCache: Boolean = true) {
        if (clearLocalCache) {
            localSource.clearCache()
            networkMonitor.clearLanCache()
        }
        refreshCacheSize()
        loadLibrary(preferences.value, _libraryState.value.albumListType)
    }

    private fun loadLibrary(prefs: AppPreferences, albumListType: AlbumListType) {
        libraryJob?.cancel()
        libraryJob = viewModelScope.launch {
            // 1. Instantly hydrate UI from Room cache for zero-wait cold start & offline browsing
            val cached = libraryRepository.loadCachedLibrary(
                servers = prefs.servers,
                localEnabled = prefs.localEnabled,
                sourceFilter = prefs.selectedSourceFilter
            )
            if (cached != null && _libraryState.value.tracks.isEmpty()) {
                _libraryState.update {
                    it.copy(
                        tracks = cached.tracks,
                        albums = cached.albums,
                        artists = cached.artists,
                        playlists = cached.playlists,
                        starredTracks = cached.starredTracks,
                        totalTrackCount = maxOf(it.totalTrackCount, cached.totalTrackCount),
                        totalAlbumCount = maxOf(it.totalAlbumCount, cached.totalAlbumCount),
                        totalArtistCount = maxOf(it.totalArtistCount, cached.totalArtistCount),
                        totalPlaylistCount = maxOf(it.totalPlaylistCount, cached.totalPlaylistCount)
                    )
                }
            }

            _libraryState.update {
                it.copy(
                    isLoading = cached == null && it.tracks.isEmpty(),
                    errors = emptyList()
                )
            }

            // 2. Refresh live from sources and update cache
            val snapshot = libraryRepository.loadLibrary(
                servers = prefs.servers,
                localEnabled = prefs.localEnabled,
                sourceFilter = prefs.selectedSourceFilter,
                albumListType = albumListType
            )
            val loadedTracks = snapshot.tracks.ifEmpty { cached?.tracks.orEmpty() }
            val loadedAlbums = snapshot.albums.ifEmpty { cached?.albums.orEmpty() }
            val loadedArtists = snapshot.artists.ifEmpty { cached?.artists.orEmpty() }
            val loadedPlaylists = snapshot.playlists.ifEmpty { cached?.playlists.orEmpty() }
            _libraryState.update {
                it.copy(
                    tracks = loadedTracks,
                    albums = loadedAlbums,
                    artists = loadedArtists,
                    playlists = loadedPlaylists,
                    starredTracks = snapshot.starredTracks,
                    totalTrackCount = maxOf(snapshot.totalTrackCount, loadedTracks.size),
                    totalAlbumCount = maxOf(snapshot.totalAlbumCount, loadedAlbums.size),
                    totalArtistCount = maxOf(snapshot.totalArtistCount, loadedArtists.size),
                    totalPlaylistCount = maxOf(snapshot.totalPlaylistCount, loadedPlaylists.size),
                    isLoading = false,
                    hasMoreTracks = snapshot.hasMoreTracks,
                    hasMoreAlbums = snapshot.hasMoreAlbums,
                    tracksOffset = LibraryRepository.TRACK_PAGE_SIZE,
                    albumsOffset = LibraryRepository.ALBUM_PAGE_SIZE,
                    errors = snapshot.errors
                )
            }

            // 3. Quietly fetch remaining pages in background (up to 5000 tracks) so Home mixes & rediscovery cover full library
            if (snapshot.hasMoreTracks && loadedTracks.isNotEmpty()) {
                var offset = LibraryRepository.TRACK_PAGE_SIZE
                val maxAutoSync = 5000
                while (offset < maxAutoSync) {
                    val (nextBatch, more) = libraryRepository.loadMoreTracks(
                        servers = prefs.servers,
                        localEnabled = prefs.localEnabled,
                        sourceFilter = prefs.selectedSourceFilter,
                        offset = offset
                    )
                    if (nextBatch.isEmpty()) {
                        _libraryState.update { it.copy(hasMoreTracks = false) }
                        break
                    }
                    offset += LibraryRepository.TRACK_PAGE_SIZE
                    _libraryState.update { state ->
                        val merged = (state.tracks + nextBatch).distinctBy { it.id }
                        state.copy(
                            tracks = merged,
                            totalTrackCount = maxOf(state.totalTrackCount, merged.size),
                            hasMoreTracks = more,
                            tracksOffset = offset
                        )
                    }
                    if (!more) break
                }
            }
        }
    }

    fun loadMoreTracks() {
        val cur = _libraryState.value
        if (cur.isLoadingMoreTracks || !cur.hasMoreTracks) return
        viewModelScope.launch {
            _libraryState.update { it.copy(isLoadingMoreTracks = true) }
            val prefs = preferences.value
            val (nextBatch, hasMore) = libraryRepository.loadMoreTracks(
                servers = prefs.servers,
                localEnabled = prefs.localEnabled,
                sourceFilter = prefs.selectedSourceFilter,
                offset = cur.tracksOffset
            )
            _libraryState.update { state ->
                val merged = (state.tracks + nextBatch).distinctBy { it.id }
                state.copy(
                    tracks = merged,
                    isLoadingMoreTracks = false,
                    hasMoreTracks = hasMore && nextBatch.isNotEmpty(),
                    tracksOffset = state.tracksOffset + LibraryRepository.TRACK_PAGE_SIZE
                )
            }
        }
    }

    fun loadMoreAlbums() {
        val cur = _libraryState.value
        if (cur.isLoadingMoreAlbums || !cur.hasMoreAlbums) return
        viewModelScope.launch {
            _libraryState.update { it.copy(isLoadingMoreAlbums = true) }
            val prefs = preferences.value
            val (nextBatch, hasMore) = libraryRepository.loadMoreAlbums(
                servers = prefs.servers,
                localEnabled = prefs.localEnabled,
                sourceFilter = prefs.selectedSourceFilter,
                albumListType = cur.albumListType,
                offset = cur.albumsOffset
            )
            _libraryState.update { state ->
                val merged = (state.albums + nextBatch).distinctBy { it.id }
                state.copy(
                    albums = merged,
                    isLoadingMoreAlbums = false,
                    hasMoreAlbums = hasMore && nextBatch.isNotEmpty(),
                    albumsOffset = state.albumsOffset + LibraryRepository.ALBUM_PAGE_SIZE
                )
            }
        }
    }

    fun openAlbum(album: Album) {
        _albumDetail.value = AlbumDetailUiState(album = album, isLoading = true)
        viewModelScope.launch {
            val res = libraryRepository.getAlbumTracks(album)
            _albumDetail.update {
                it.copy(
                    tracks = res.getOrDefault(emptyList()),
                    isLoading = false,
                    error = res.exceptionOrNull()?.message
                )
            }
        }
    }

    fun openArtist(artist: Artist) {
        _artistDetail.value = ArtistDetailUiState(artist = artist, isLoading = true)
        viewModelScope.launch {
            val res = libraryRepository.getArtistAlbums(artist)
            _artistDetail.update {
                it.copy(
                    albums = res.getOrDefault(emptyList()),
                    isLoading = false,
                    error = res.exceptionOrNull()?.message
                )
            }
        }
    }

    fun openPlaylist(playlist: Playlist) {
        val writable = libraryRepository.getSourceById(playlist.sourceId)?.supportsPlaylistWrite == true
        _playlistDetail.value = PlaylistDetailUiState(
            playlist = playlist,
            isLoading = true,
            canEdit = writable
        )
        viewModelScope.launch {
            val res = libraryRepository.getPlaylistTracks(playlist)
            _playlistDetail.update {
                it.copy(
                    tracks = res.getOrDefault(emptyList()),
                    isLoading = false,
                    error = res.exceptionOrNull()?.message
                )
            }
        }
    }

    fun getWritablePlaylistSources(): List<Pair<String, String>> {
        return libraryRepository.getWritablePlaylistSources().map { it.sourceId to it.displayName }
    }

    fun createPlaylist(sourceId: String, name: String, initialTrack: Track? = null) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val ids = if (initialTrack != null && initialTrack.sourceId == sourceId) {
                listOf(initialTrack.remoteId)
            } else emptyList()
            val res = libraryRepository.createPlaylist(sourceId, trimmed, ids)
            res.onSuccess {
                showBanner("已创建歌单「$trimmed」")
                refreshLibrary(clearLocalCache = false)
            }.onFailure { err ->
                showBanner("创建失败：${err.message}")
            }
        }
    }

    fun addTrackToPlaylist(playlist: Playlist, track: Track) {
        viewModelScope.launch {
            val res = libraryRepository.addTracksToPlaylist(playlist, listOf(track))
            res.onSuccess {
                showBanner("已添加到歌单「${playlist.name}」")
                refreshLibrary(clearLocalCache = false)
            }.onFailure { err ->
                showBanner("添加失败：${err.message}")
            }
        }
    }

    fun removeTrackFromPlaylist(playlist: Playlist, index: Int) {
        viewModelScope.launch {
            val res = libraryRepository.removeTrackFromPlaylist(playlist, index)
            res.onSuccess {
                showBanner("已从歌单移除")
                openPlaylist(playlist)
                refreshLibrary(clearLocalCache = false)
            }.onFailure { err ->
                showBanner("移除失败：${err.message}")
            }
        }
    }

    fun renamePlaylist(playlist: Playlist, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val res = libraryRepository.renamePlaylist(playlist, trimmed)
            res.onSuccess {
                val updated = playlist.copy(name = trimmed)
                _playlistDetail.update { it.copy(playlist = updated) }
                showBanner("已重命名为「$trimmed」")
                refreshLibrary(clearLocalCache = false)
            }.onFailure { err ->
                showBanner("重命名失败：${err.message}")
            }
        }
    }

    fun deletePlaylist(playlist: Playlist, onDeleted: () -> Unit) {
        viewModelScope.launch {
            val res = libraryRepository.deletePlaylist(playlist)
            res.onSuccess {
                showBanner("已删除歌单「${playlist.name}」")
                refreshLibrary(clearLocalCache = false)
                onDeleted()
            }.onFailure { err ->
                showBanner("删除失败：${err.message}")
            }
        }
    }

    fun downloadTrack(track: Track) {
        showBanner("开始离线下载：${track.title}")
        offlineDownloadManager.enqueueDownload(track) {
            viewModelScope.launch {
                val map = offlineDownloadManager.getOfflinePathMap()
                val path = map[track.id]
                applyOfflinePathUpdate(track.id, path)
                if (path != null) showBanner("离线下载完成：${track.title}")
            }
        }
    }

    fun downloadTracksBatch(tracks: List<Track>, label: String) {
        if (tracks.isEmpty()) return
        showBanner("已加入离线下载队列：$label (${tracks.size} 首)")
        offlineDownloadManager.enqueueBatchDownload(tracks) {
            viewModelScope.launch {
                val map = offlineDownloadManager.getOfflinePathMap()
                tracks.forEach { t -> applyOfflinePathUpdate(t.id, map[t.id]) }
                showBanner("离线下载完成：$label")
            }
        }
    }

    fun deleteOfflineTrack(trackId: String) {
        viewModelScope.launch {
            offlineDownloadManager.deleteDownload(trackId)
            applyOfflinePathUpdate(trackId, null)
            showBanner("已删除离线缓存文件")
        }
    }

    fun clearAllOfflineDownloads() {
        viewModelScope.launch {
            offlineDownloadManager.clearAllDownloads()
            refreshLibrary(clearLocalCache = false)
            showBanner("已清空全部离线下载")
        }
    }

    fun refreshCacheSize() {
        viewModelScope.launch(Dispatchers.IO) {
            _streamCacheSizeBytes.value = audioCacheManager.getCacheSizeBytes()
            _coverCacheSizeBytes.value = getCoverCacheBytes()
        }
    }

    fun clearStreamCache() {
        viewModelScope.launch(Dispatchers.IO) {
            audioCacheManager.clearCache()
            _streamCacheSizeBytes.value = audioCacheManager.getCacheSizeBytes()
            showBanner("已清理流媒体播放缓存")
        }
    }

    fun clearCoverCache() {
        viewModelScope.launch(Dispatchers.IO) {
            clearCoverCacheAction()
            _coverCacheSizeBytes.value = getCoverCacheBytes()
            showBanner("已清理封面图片缓存")
        }
    }

    private fun applyOfflinePathUpdate(trackId: String, offlinePath: String?) {
        playbackController.updateTrackOfflinePath(trackId, offlinePath)
        _libraryState.update { state ->
            state.copy(
                tracks = state.tracks.map { if (it.id == trackId) it.copy(offlineFilePath = offlinePath) else it },
                starredTracks = state.starredTracks.map { if (it.id == trackId) it.copy(offlineFilePath = offlinePath) else it }
            )
        }
        _albumDetail.update { state ->
            state.copy(tracks = state.tracks.map { if (it.id == trackId) it.copy(offlineFilePath = offlinePath) else it })
        }
        _playlistDetail.update { state ->
            state.copy(tracks = state.tracks.map { if (it.id == trackId) it.copy(offlineFilePath = offlinePath) else it })
        }
    }

    fun updateSearchQuery(query: String) {
        _searchState.update { it.copy(query = query) }
        searchJob?.cancel()
        if (query.isBlank()) {
            _searchState.update { it.copy(result = SearchResult(), isSearching = false) }
            return
        }
        searchJob = viewModelScope.launch {
            delay(300L)
            _searchState.update { it.copy(isSearching = true) }
            val prefs = preferences.value
            val result = libraryRepository.search(
                query = query,
                servers = prefs.servers,
                localEnabled = prefs.localEnabled,
                sourceFilter = prefs.selectedSourceFilter
            )
            _searchState.update { it.copy(result = result, isSearching = false) }
        }
    }

    fun playTracks(tracks: List<Track>, startIndex: Int = 0) {
        playbackController.playQueue(tracks, startIndex)
    }

    fun playNext(track: Track) {
        playbackController.playNext(track)
        showBanner("下一首播放：${track.title}")
    }

    fun addToQueue(track: Track) {
        playbackController.addToQueue(track)
        showBanner("已加入播放队列：${track.title}")
    }

    fun toggleStarred(track: Track) {
        val nextStarred = !track.isStarred
        viewModelScope.launch {
            val res = libraryRepository.setStarred(track, nextStarred)
            if (res.isSuccess) {
                playbackController.updateTrackStarred(track.id, nextStarred)
                _libraryState.update { state ->
                    val updatedTracks = state.tracks.map {
                        if (it.id == track.id) it.copy(isStarred = nextStarred) else it
                    }
                    val updatedStarred = if (nextStarred) {
                        (listOf(track.copy(isStarred = true)) + state.starredTracks).distinctBy { it.id }
                    } else {
                        state.starredTracks.filterNot { it.id == track.id }
                    }
                    state.copy(tracks = updatedTracks, starredTracks = updatedStarred)
                }
                _albumDetail.update { state ->
                    state.copy(tracks = state.tracks.map { if (it.id == track.id) it.copy(isStarred = nextStarred) else it })
                }
                _playlistDetail.update { state ->
                    state.copy(tracks = state.tracks.map { if (it.id == track.id) it.copy(isStarred = nextStarred) else it })
                }
            }
        }
    }

    suspend fun testServerConnection(config: ServerConfig): Result<String> {
        return libraryRepository.testServerConfig(config)
    }

    fun saveServer(config: ServerConfig) {
        viewModelScope.launch { configStore.upsertServer(config) }
    }

    fun deleteServer(serverId: String) {
        viewModelScope.launch { configStore.deleteServer(serverId) }
    }

    fun setLocalEnabled(enabled: Boolean) {
        viewModelScope.launch { configStore.setLocalEnabled(enabled) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { configStore.setThemeMode(mode) }
    }

    fun setColorTheme(colorTheme: AppColorTheme) {
        viewModelScope.launch { configStore.setColorTheme(colorTheme) }
    }

    fun setDynamicPlayerBackground(enabled: Boolean) {
        viewModelScope.launch { configStore.setDynamicPlayerBackground(enabled) }
    }

    fun setReplayGainMode(mode: ReplayGainMode) {
        viewModelScope.launch { configStore.setReplayGainMode(mode) }
    }

    fun setBluetoothLyricsEnabled(enabled: Boolean) {
        viewModelScope.launch { configStore.setBluetoothLyricsEnabled(enabled) }
    }

    fun setStreamCacheLimitMb(limitMb: Int) {
        viewModelScope.launch { configStore.setStreamCacheLimitMb(limitMb) }
    }

    fun checkForUpdates(manual: Boolean) {
        if (_updateState.value.isChecking) return
        viewModelScope.launch {
            _updateState.update { it.copy(isChecking = true, statusText = if (manual) "正在从 GitHub Release 检查更新..." else it.statusText) }
            val result = updateChecker.checkLatestRelease(com.helium.musicplayer.BuildConfig.VERSION_NAME)
            result.onSuccess { info ->
                _updateState.update {
                    it.copy(
                        isChecking = false,
                        updateInfo = info,
                        showDialog = info.hasUpdate,
                        statusText = if (info.hasUpdate) {
                            "发现新版本 ${info.latestVersion}"
                        } else {
                            "当前已是最新版本 (${info.currentVersion})"
                        }
                    )
                }
                if (manual && !info.hasUpdate) {
                    showBanner("当前已是最新版本 v${info.currentVersion}")
                }
            }.onFailure { err ->
                _updateState.update {
                    it.copy(
                        isChecking = false,
                        statusText = if (manual) "检查失败：${err.message}" else it.statusText
                    )
                }
                if (manual) {
                    showBanner("检查更新失败：${err.message ?: "请检查网络"}")
                }
            }
        }
    }

    fun dismissUpdateDialog() {
        _updateState.update { it.copy(showDialog = false) }
    }

    fun downloadAndInstallUpdate(context: android.content.Context) {
        val info = _updateState.value.updateInfo ?: return
        val apkUrl = info.apkDownloadUrl ?: return
        if (_updateState.value.isDownloading) return
        viewModelScope.launch {
            _updateState.update { it.copy(isDownloading = true, downloadProgress = 0f) }
            val res = updateChecker.downloadApk(
                context = context,
                downloadUrl = apkUrl,
                fileName = info.apkFileName ?: "HeliumMusicPlayer-${info.latestVersion}.apk",
                onProgress = { progress ->
                    _updateState.update { it.copy(downloadProgress = progress) }
                }
            )
            _updateState.update { it.copy(isDownloading = false) }
            res.onSuccess { file ->
                _updateState.update { it.copy(showDialog = false) }
                runCatching {
                    context.startActivity(updateChecker.buildInstallIntent(context, file))
                }.onFailure { err ->
                    showBanner("无法拉起安装器：${err.message}")
                }
            }.onFailure { err ->
                showBanner("安装包下载失败：${err.message}")
            }
        }
    }

    fun updateDeepSeekConfig(
        apiKey: String,
        baseUrl: String,
        model: String,
        candidateLimit: Int
    ) {
        viewModelScope.launch {
            configStore.updateDeepSeekConfig(
                apiKey = apiKey,
                baseUrl = baseUrl,
                model = model,
                candidateLimit = candidateLimit
            )
            showBanner("已保存 DeepSeek 配置")
        }
    }

    suspend fun testDeepSeekConnection(
        apiKey: String,
        baseUrl: String,
        model: String
    ): Result<String> {
        return deepSeekService.testConnection(
            apiKey = apiKey,
            baseUrl = baseUrl,
            model = model
        )
    }

    fun generateAiPlaylist(
        scenePrompt: String? = null,
        targetCount: Int = 25
    ) {
        val prefs = preferences.value
        if (!prefs.hasDeepSeekConfigured) {
            _aiPlaylistState.update {
                it.copy(error = "请先在「设置 → AI 智能歌单 (DeepSeek)」中填写 API Key")
            }
            return
        }
        val lib = _libraryState.value
        val totalAvailable = (lib.tracks + lib.starredTracks).distinctBy { it.id }.size
        val poolHint = minOf(totalAvailable, prefs.deepSeekCandidateLimit)

        aiPlaylistJob?.cancel()
        aiPlaylistJob = viewModelScope.launch {
            _aiPlaylistState.update {
                it.copy(
                    isGenerating = true,
                    candidatePoolSizeHint = poolHint,
                    error = null,
                    savedBanner = null
                )
            }
            val result = deepSeekService.generatePlaylist(
                apiKey = prefs.deepSeekApiKey,
                baseUrl = prefs.deepSeekBaseUrl,
                model = prefs.deepSeekModel,
                tracks = lib.tracks,
                starredTracks = lib.starredTracks,
                history = recentPlayHistory.value,
                scenePrompt = scenePrompt,
                targetCount = targetCount,
                candidateLimit = prefs.deepSeekCandidateLimit
            )
            result.onSuccess { generated ->
                _aiPlaylistState.update {
                    it.copy(
                        isGenerating = false,
                        playlist = generated,
                        error = null
                    )
                }
            }.onFailure { err ->
                _aiPlaylistState.update {
                    it.copy(
                        isGenerating = false,
                        error = err.message ?: "生成歌单失败，请稍后重试"
                    )
                }
            }
        }
    }

    fun saveAiPlaylistToServer(sourceId: String, customName: String? = null) {
        val generated = _aiPlaylistState.value.playlist ?: return
        val remoteIds = generated.picks
            .map { it.track }
            .filter { it.sourceId == sourceId }
            .map { it.remoteId }
            .distinct()
        if (remoteIds.isEmpty()) {
            showBanner("当前 AI 歌单中没有属于该远程服务器的歌曲")
            return
        }
        val name = (customName?.trim()?.takeIf { it.isNotBlank() } ?: generated.title).take(48)
        viewModelScope.launch {
            _aiPlaylistState.update { it.copy(isSavingToServer = true, savedBanner = null) }
            val res = libraryRepository.createPlaylist(
                sourceId = sourceId,
                name = name,
                initialRemoteTrackIds = remoteIds
            )
            res.onSuccess {
                _aiPlaylistState.update {
                    it.copy(
                        isSavingToServer = false,
                        savedBanner = "已保存为在线歌单「$name」（${remoteIds.size} 首）"
                    )
                }
                showBanner("已保存歌单「$name」至服务器")
                refreshLibrary(clearLocalCache = false)
            }.onFailure { err ->
                _aiPlaylistState.update {
                    it.copy(
                        isSavingToServer = false,
                        error = "保存歌单失败：${err.message}"
                    )
                }
            }
        }
    }

    fun generateAiListeningInsight() {
        val prefs = preferences.value
        if (!prefs.hasDeepSeekConfigured) {
            showBanner("请先在设置中填写 DeepSeek API Key")
            return
        }
        if (_aiInsightState.value.isGenerating) return
        val stats = homeDashboardState.value.stats
        val tracks = _libraryState.value.tracks
        val history = recentPlayHistory.value
        viewModelScope.launch {
            _aiInsightState.update { it.copy(isGenerating = true, error = null) }
            val res = deepSeekService.generateListeningInsight(
                apiKey = prefs.deepSeekApiKey,
                baseUrl = prefs.deepSeekBaseUrl,
                model = prefs.deepSeekModel,
                stats = stats,
                tracks = tracks,
                history = history
            )
            res.onSuccess { insight ->
                _aiInsightState.update { it.copy(isGenerating = false, insight = insight, error = null) }
            }.onFailure { err ->
                _aiInsightState.update {
                    it.copy(isGenerating = false, error = err.message ?: "AI 点评生成失败")
                }
            }
        }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return HeliumViewModel(
                configStore = container.serverConfigStore,
                localSource = container.localMusicSource,
                libraryRepository = container.libraryRepository,
                playbackController = container.playbackController,
                offlineDownloadManager = container.offlineDownloadManager,
                audioCacheManager = container.audioCacheManager,
                networkMonitor = container.networkMonitor,
                updateChecker = container.updateChecker,
                deepSeekService = container.deepSeekService,
                cacheDao = container.database.libraryCacheDao(),
                getCoverCacheBytes = { container.getCoverCacheSizeBytes() },
                clearCoverCacheAction = { container.clearCoverCache() }
            ) as T
        }
    }
}
