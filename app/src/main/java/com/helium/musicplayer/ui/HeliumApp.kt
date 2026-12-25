package com.helium.musicplayer.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.helium.musicplayer.core.model.ServerConfig
import com.helium.musicplayer.core.model.Track
import com.helium.musicplayer.ui.components.AddToPlaylistSheet
import com.helium.musicplayer.ui.components.AiPlaylistSheet
import com.helium.musicplayer.ui.components.AudioSpecsDialog
import com.helium.musicplayer.ui.components.MiniPlayerBar
import com.helium.musicplayer.ui.components.MonthlyReportSheet
import com.helium.musicplayer.ui.components.formatFileSize
import com.helium.musicplayer.ui.screens.AlbumDetailScreen
import com.helium.musicplayer.ui.screens.ArtistDetailScreen
import com.helium.musicplayer.ui.screens.HomeScreen
import com.helium.musicplayer.ui.screens.LibraryScreen
import com.helium.musicplayer.ui.screens.NowPlayingScreen
import com.helium.musicplayer.ui.screens.PlaylistDetailScreen
import com.helium.musicplayer.ui.screens.PlaylistsTabScreen
import com.helium.musicplayer.ui.screens.SearchScreen
import com.helium.musicplayer.ui.screens.ServerEditorScreen
import com.helium.musicplayer.ui.screens.SettingsScreen
import com.helium.musicplayer.ui.theme.HeliumTheme
import com.moriafly.salt.ui.SaltTheme
import com.moriafly.salt.ui.Text
import com.moriafly.salt.ui.UnstableSaltUiApi
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private enum class MainTab(val label: String, val icon: ImageVector) {
    HOME("首页", Icons.Rounded.Home),
    LIBRARY("曲库", Icons.Rounded.LibraryMusic),
    PLAYLISTS("歌单", Icons.AutoMirrored.Rounded.QueueMusic)
}

private sealed interface SubRoute {
    data object Search : SubRoute
    data object Settings : SubRoute
    data class AlbumDetail(val album: com.helium.musicplayer.core.model.Album) : SubRoute
    data class ArtistDetail(val artist: com.helium.musicplayer.core.model.Artist) : SubRoute
    data class PlaylistDetail(val playlist: com.helium.musicplayer.core.model.Playlist) : SubRoute
    data class ServerEditor(val server: ServerConfig?) : SubRoute
}

@OptIn(UnstableSaltUiApi::class)
@Composable
fun HeliumApp(viewModel: HeliumViewModel) {
    val context = LocalContext.current
    val appScope = rememberCoroutineScope()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
    val homeDashboardState by viewModel.homeDashboardState.collectAsStateWithLifecycle()
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val searchState by viewModel.searchState.collectAsStateWithLifecycle()
    val albumDetail by viewModel.albumDetail.collectAsStateWithLifecycle()
    val artistDetail by viewModel.artistDetail.collectAsStateWithLifecycle()
    val playlistDetail by viewModel.playlistDetail.collectAsStateWithLifecycle()
    val offlineTracks by viewModel.offlineTracks.collectAsStateWithLifecycle()
    val activeDownloads by viewModel.activeDownloads.collectAsStateWithLifecycle()
    val streamCacheSizeBytes by viewModel.streamCacheSizeBytes.collectAsStateWithLifecycle()
    val coverCacheSizeBytes by viewModel.coverCacheSizeBytes.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val aiPlaylistState by viewModel.aiPlaylistState.collectAsStateWithLifecycle()
    val aiInsightState by viewModel.aiInsightState.collectAsStateWithLifecycle()
    val artistAvatarMap by viewModel.artistAvatarMap.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()

    val mainPagerState = rememberPagerState(initialPage = 0, pageCount = { MainTab.entries.size })
    var subRouteStack by remember { mutableStateOf<List<SubRoute>>(emptyList()) }
    var showNowPlaying by rememberSaveable { mutableStateOf(false) }
    var dismissedNowPlayingByGesture by remember { mutableStateOf(false) }
    var nowPlayingDismissFraction by remember { mutableFloatStateOf(0f) }
    var showAiPlaylistSheet by remember { mutableStateOf(false) }
    var showMonthlyReport by remember { mutableStateOf(false) }
    var specsDialogTrack by remember { mutableStateOf<Track?>(null) }
    var playlistPickerTrack by remember { mutableStateOf<Track?>(null) }

    val audioPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

    var hasLocalAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, audioPermission) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val granted = results[audioPermission] == true ||
            ContextCompat.checkSelfPermission(context, audioPermission) ==
            PackageManager.PERMISSION_GRANTED
        hasLocalAudioPermission = granted
        if (granted) {
            viewModel.refreshLibrary(clearLocalCache = true)
        }
    }

    // Proactively request POST_NOTIFICATIONS on Android 13+ so Media3's MediaStyle notification
    // is active for system media controls & vivo OriginOS Atomic Player recognition.
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* Media3 updates notification automatically once granted */ }

    var hasPromptedNotificationPermission by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !hasPromptedNotificationPermission &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            hasPromptedNotificationPermission = true
            runCatching {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    fun requestPermissions() {
        val toRequest = buildList {
            add(audioPermission)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
        permissionLauncher.launch(toRequest)
    }

    LaunchedEffect(hasLocalAudioPermission) {
        if (hasLocalAudioPermission) {
            viewModel.refreshLibrary(clearLocalCache = true)
        }
    }

    LaunchedEffect(subRouteStack) {
        when (val top = subRouteStack.lastOrNull()) {
            SubRoute.Settings -> viewModel.refreshCacheSize()
            is SubRoute.AlbumDetail -> {
                if (albumDetail.album?.id != top.album.id) {
                    viewModel.openAlbum(top.album)
                }
            }
            is SubRoute.ArtistDetail -> {
                if (artistDetail.artist?.id != top.artist.id) {
                    viewModel.openArtist(top.artist)
                }
            }
            is SubRoute.PlaylistDetail -> {
                if (playlistDetail.playlist?.id != top.playlist.id) {
                    viewModel.openPlaylist(top.playlist)
                }
            }
            else -> Unit
        }
    }

    LaunchedEffect(showNowPlaying) {
        if (!showNowPlaying) {
            nowPlayingDismissFraction = 0f
        }
    }

    fun pushRoute(route: SubRoute) {
        subRouteStack = subRouteStack + route
    }

    fun openSearch() {
        viewModel.clearSearchState()
        pushRoute(SubRoute.Search)
    }

    fun navigateToMainTab(tab: MainTab) {
        appScope.launch {
            mainPagerState.animateScrollToPage(tab.ordinal)
        }
    }

    fun popRoute() {
        if (subRouteStack.isNotEmpty()) {
            subRouteStack = subRouteStack.dropLast(1)
        }
    }

    BackHandler(enabled = showNowPlaying || subRouteStack.isNotEmpty()) {
        if (showNowPlaying) {
            dismissedNowPlayingByGesture = false
            showNowPlaying = false
        } else {
            popRoute()
        }
    }

    val targetBackdropScale = if (showNowPlaying) {
        0.965f + (1f - 0.965f) * nowPlayingDismissFraction.coerceIn(0f, 1f)
    } else {
        1f
    }
    val backdropScale by animateFloatAsState(
        targetValue = targetBackdropScale,
        animationSpec = tween(durationMillis = if (nowPlayingDismissFraction > 0f) 40 else 240, easing = FastOutSlowInEasing),
        label = "backdropScale"
    )
    val backdropAlpha by animateFloatAsState(
        targetValue = if (showNowPlaying) {
            0.86f + 0.14f * nowPlayingDismissFraction.coerceIn(0f, 1f)
        } else 1f,
        animationSpec = tween(durationMillis = 200),
        label = "backdropAlpha"
    )

    HeliumTheme(
        themeMode = preferences.themeMode,
        colorTheme = preferences.colorTheme
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(SaltTheme.colors.background)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = backdropScale
                        scaleY = backdropScale
                        alpha = backdropAlpha
                    }
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    val activeSubRoute = subRouteStack.lastOrNull()
                    AnimatedContent(
                        targetState = activeSubRoute,
                        transitionSpec = {
                            val enteringSub = targetState != null && initialState == null
                            val exitingSub = targetState == null && initialState != null
                            if (enteringSub || (targetState != null && initialState != null)) {
                                (slideInHorizontally(
                                    animationSpec = tween(200, easing = FastOutSlowInEasing),
                                    initialOffsetX = { it / 6 }
                                ) + fadeIn(tween(180))) togetherWith
                                    fadeOut(tween(140))
                            } else if (exitingSub) {
                                fadeIn(tween(180)) togetherWith
                                    (slideOutHorizontally(
                                        animationSpec = tween(190, easing = FastOutSlowInEasing),
                                        targetOffsetX = { it / 6 }
                                    ) + fadeOut(tween(150)))
                            } else {
                                fadeIn(tween(150)) togetherWith fadeOut(tween(120))
                            }
                        },
                        label = "subRouteTransition"
                    ) { route ->
                        if (route != null) {
                            when (route) {
                                SubRoute.Search -> SearchScreen(
                                    state = searchState,
                                    searchHistory = preferences.searchHistory,
                                    artistAvatarMap = artistAvatarMap,
                                    currentTrackId = playbackState.currentTrack?.id,
                                    isPlaying = playbackState.isPlaying,
                                    activeDownloads = activeDownloads,
                                    onBack = { popRoute() },
                                    onQueryChange = { viewModel.updateSearchQuery(it) },
                                    onRemoveHistory = { viewModel.removeSearchHistoryItem(it) },
                                    onClearHistory = { viewModel.clearSearchHistory() },
                                    onPlayTracks = { tracks, idx -> viewModel.playTracks(tracks, idx) },
                                    onPlayNext = { viewModel.playNext(it) },
                                    onAddToQueue = { viewModel.addToQueue(it) },
                                    onAddToPlaylist = { playlistPickerTrack = it },
                                    onDownloadOffline = { viewModel.downloadTrack(it) },
                                    onDeleteOffline = { viewModel.deleteOfflineTrack(it) },
                                    onShowSpecs = { specsDialogTrack = it },
                                    onToggleStar = { viewModel.toggleStarred(it) },
                                    onOpenAlbum = { album ->
                                        viewModel.openAlbum(album)
                                        pushRoute(SubRoute.AlbumDetail(album))
                                    },
                                    onOpenArtist = { artist ->
                                        viewModel.openArtist(artist)
                                        pushRoute(SubRoute.ArtistDetail(artist))
                                    }
                                )

                                SubRoute.Settings -> SettingsScreen(
                                    preferences = preferences,
                                    hasLocalAudioPermission = hasLocalAudioPermission,
                                    streamCacheSizeBytes = streamCacheSizeBytes,
                                    coverCacheSizeBytes = coverCacheSizeBytes,
                                    offlineTracks = offlineTracks,
                                    onBack = { popRoute() },
                                    onAddServer = { pushRoute(SubRoute.ServerEditor(null)) },
                                    onEditServer = { server -> pushRoute(SubRoute.ServerEditor(server)) },
                                    onToggleLocalEnabled = { viewModel.setLocalEnabled(it) },
                                    onRequestLocalPermission = { requestPermissions() },
                                    onRescanLocal = { viewModel.refreshLibrary(clearLocalCache = true) },
                                    onDiscoverLocalFolders = { viewModel.discoverLocalAudioFolders() },
                                    onSelectLocalScanMode = { viewModel.setLocalScanMode(it) },
                                    onUpdateLocalIncludedFolders = { viewModel.setLocalIncludedFolders(it) },
                                    onUpdateLocalExcludedFolders = { viewModel.setLocalExcludedFolders(it) },
                                    onSelectLocalMinDurationSec = { viewModel.setLocalMinDurationSec(it) },
                                    onSelectThemeMode = { viewModel.setThemeMode(it) },
                                    onSelectColorTheme = { viewModel.setColorTheme(it) },
                                    onSelectCoverStyle = { viewModel.setPlayerCoverStyle(it) },
                                    onSelectMiniPlayerStyle = { viewModel.setMiniPlayerStyle(it) },
                                    onToggleDynamicPlayerBg = { viewModel.setDynamicPlayerBackground(it) },
                                    onSelectReplayGainMode = { viewModel.setReplayGainMode(it) },
                                    onToggleBluetoothLyrics = { viewModel.setBluetoothLyricsEnabled(it) },
                                    onToggleVivoOriginOsCard = { viewModel.setVivoOriginOsCardEnabled(it) },
                                    onToggleOfflineMode = { viewModel.setOfflineModeEnabled(it) },
                                    onToggleAutoplay = { viewModel.setAutoplayEnabled(it) },
                                    onSelectCrossfadeSec = { viewModel.setCrossfadeDurationSec(it) },
                                    onToggleLyricAlignmentLeft = { viewModel.setLyricAlignmentLeft(it) },
                                    onUpdateMetadataEnrich = { en, cov, lyr, art, lrc, itu, mb, dz, wk, customLrc, lfm ->
                                        viewModel.updateMetadataEnrichConfig(
                                            enabled = en,
                                            covers = cov,
                                            lyrics = lyr,
                                            artistInfo = art,
                                            useLrclib = lrc,
                                            useItunes = itu,
                                            useMusicBrainz = mb,
                                            useDeezer = dz,
                                            useWikipedia = wk,
                                            customLyricsApiUrl = customLrc,
                                            lastFmApiKey = lfm
                                        )
                                    },
                                    onClearMetadataEnrichCache = { viewModel.clearMetadataEnrichCache() },
                                    onSelectCacheLimitMb = { viewModel.setStreamCacheLimitMb(it) },
                                    onClearStreamCache = { viewModel.clearStreamCache() },
                                    onClearCoverCache = { viewModel.clearCoverCache() },
                                    onClearAllOffline = { viewModel.clearAllOfflineDownloads() },
                                    onSaveDeepSeekConfig = { apiKey, baseUrl, model, limit ->
                                        viewModel.updateDeepSeekConfig(apiKey, baseUrl, model, limit)
                                    },
                                    onTestDeepSeekConnection = { apiKey, baseUrl, model ->
                                        viewModel.testDeepSeekConnection(apiKey, baseUrl, model)
                                    },
                                    updateState = updateState,
                                    onCheckForUpdates = { viewModel.checkForUpdates(manual = true) }
                                )

                                is SubRoute.AlbumDetail -> AlbumDetailScreen(
                                    state = albumDetail,
                                    currentTrackId = playbackState.currentTrack?.id,
                                    isPlaying = playbackState.isPlaying,
                                    activeDownloads = activeDownloads,
                                    onBack = { popRoute() },
                                    onPlayTracks = { tracks, idx -> viewModel.playTracks(tracks, idx) },
                                    onPlayNext = { viewModel.playNext(it) },
                                    onAddToQueue = { viewModel.addToQueue(it) },
                                    onAddToPlaylist = { playlistPickerTrack = it },
                                    onDownloadTrack = { viewModel.downloadTrack(it) },
                                    onDownloadAll = { tracks, label -> viewModel.downloadTracksBatch(tracks, label) },
                                    onDeleteOffline = { viewModel.deleteOfflineTrack(it) },
                                    onShowSpecs = { specsDialogTrack = it },
                                    onToggleStar = { viewModel.toggleStarred(it) }
                                )

                                is SubRoute.ArtistDetail -> ArtistDetailScreen(
                                    state = artistDetail,
                                    onBack = { popRoute() },
                                    onOpenAlbum = { album ->
                                        viewModel.openAlbum(album)
                                        pushRoute(SubRoute.AlbumDetail(album))
                                    },
                                    onRefreshArtistInfo = { viewModel.refreshCurrentArtistInfo() }
                                )

                                is SubRoute.PlaylistDetail -> PlaylistDetailScreen(
                                    state = playlistDetail,
                                    currentTrackId = playbackState.currentTrack?.id,
                                    isPlaying = playbackState.isPlaying,
                                    activeDownloads = activeDownloads,
                                    onBack = { popRoute() },
                                    onPlayTracks = { tracks, idx -> viewModel.playTracks(tracks, idx) },
                                    onPlayNext = { viewModel.playNext(it) },
                                    onAddToQueue = { viewModel.addToQueue(it) },
                                    onDownloadTrack = { viewModel.downloadTrack(it) },
                                    onDownloadAll = { tracks, label -> viewModel.downloadTracksBatch(tracks, label) },
                                    onDeleteOffline = { viewModel.deleteOfflineTrack(it) },
                                    onShowSpecs = { specsDialogTrack = it },
                                    onToggleStar = { viewModel.toggleStarred(it) },
                                    onRenamePlaylist = { pl, newName -> viewModel.renamePlaylist(pl, newName) },
                                    onDeletePlaylist = { pl -> viewModel.deletePlaylist(pl) { popRoute() } },
                                    onRemoveTrackAt = { pl, idx -> viewModel.removeTrackFromPlaylist(pl, idx) }
                                )

                                is SubRoute.ServerEditor -> ServerEditorScreen(
                                    existingServer = route.server,
                                    onBack = { popRoute() },
                                    onTestConnection = { cfg -> viewModel.testServerConnection(cfg) },
                                    onSave = { cfg -> viewModel.saveServer(cfg) },
                                    onDelete = route.server?.let { srv ->
                                        { viewModel.deleteServer(srv.id) }
                                    }
                                )
                            }
                        } else {
                            // Horizontal swipeable main pages (首页 / 曲库 / 歌单) with smooth pager physics
                            HorizontalPager(
                                state = mainPagerState,
                                beyondViewportPageCount = 1,
                                modifier = Modifier.fillMaxSize()
                            ) { page ->
                                when (MainTab.entries[page]) {
                                    MainTab.HOME -> HomeScreen(
                                        preferences = preferences,
                                        libraryState = libraryState,
                                        dashboardState = homeDashboardState,
                                        aiInsightState = aiInsightState,
                                        currentTrackId = playbackState.currentTrack?.id,
                                        isPlaying = playbackState.isPlaying,
                                        onOpenSearch = { openSearch() },
                                        onOpenSettings = { pushRoute(SubRoute.Settings) },
                                        onRefresh = { viewModel.refreshLibrary(clearLocalCache = true) },
                                        onToggleOfflineMode = { viewModel.setOfflineModeEnabled(it) },
                                        onNavigateLibraryTab = { libTab ->
                                            viewModel.selectLibraryTab(libTab)
                                            navigateToMainTab(MainTab.LIBRARY)
                                        },
                                        onNavigatePlaylistsTab = { navigateToMainTab(MainTab.PLAYLISTS) },
                                        onPlayMix = { viewModel.playMix(it) },
                                        onOpenAiPlaylist = { showAiPlaylistSheet = true },
                                        onGenerateAiInsight = { viewModel.generateAiListeningInsight() },
                                        onOpenMonthlyReport = { showMonthlyReport = true },
                                        onSaveBucketAsPlaylist = { title, tracks ->
                                            viewModel.saveBucketAsPlaylist(title, tracks)
                                        },
                                        onPlayTracks = { tracks, idx -> viewModel.playTracks(tracks, idx) },
                                        onToggleStar = { viewModel.toggleStarred(it) },
                                        onOpenAlbum = { album ->
                                            viewModel.openAlbum(album)
                                            pushRoute(SubRoute.AlbumDetail(album))
                                        },
                                        onOpenArtist = { artist ->
                                            viewModel.openArtist(artist)
                                            pushRoute(SubRoute.ArtistDetail(artist))
                                        },
                                        onOpenPlaylist = { playlist ->
                                            viewModel.openPlaylist(playlist)
                                            pushRoute(SubRoute.PlaylistDetail(playlist))
                                        },
                                        onSelectStatsWindow = { viewModel.setStatsWindowDays(it) }
                                    )

                                    MainTab.LIBRARY -> LibraryScreen(
                                        preferences = preferences,
                                        libraryState = libraryState,
                                        artistAvatarMap = artistAvatarMap,
                                        currentTrackId = playbackState.currentTrack?.id,
                                        isPlaying = playbackState.isPlaying,
                                        activeDownloads = activeDownloads,
                                        writablePlaylistSources = viewModel.getWritablePlaylistSources(),
                                        hasLocalAudioPermission = hasLocalAudioPermission,
                                        onOpenSearch = { openSearch() },
                                        onEnsureArtistAvatar = { viewModel.ensureArtistAvatarEnriched(it) },
                                        onRequestLocalPermission = { requestPermissions() },
                                        onRefresh = { viewModel.refreshLibrary(clearLocalCache = true) },
                                        onLoadMoreTracks = { viewModel.loadMoreTracks() },
                                        onLoadMoreAlbums = { viewModel.loadMoreAlbums() },
                                        onSelectSourceFilter = { viewModel.selectSourceFilter(it) },
                                        onSelectTab = { viewModel.selectLibraryTab(it) },
                                        onSelectAlbumListType = { viewModel.selectAlbumListType(it) },
                                        onPlayTracks = { tracks, idx -> viewModel.playTracks(tracks, idx) },
                                        onPlayNext = { viewModel.playNext(it) },
                                        onAddToQueue = { viewModel.addToQueue(it) },
                                        onPlayNextBatch = { viewModel.playNextBatch(it) },
                                        onAddToQueueBatch = { viewModel.addTracksToQueueBatch(it) },
                                        onDownloadBatch = { tracks, label -> viewModel.downloadTracksBatch(tracks, label) },
                                        onAddToPlaylist = { playlistPickerTrack = it },
                                        onDownloadOffline = { viewModel.downloadTrack(it) },
                                        onDeleteOffline = { viewModel.deleteOfflineTrack(it) },
                                        onShowSpecs = { specsDialogTrack = it },
                                        onToggleStar = { viewModel.toggleStarred(it) },
                                        onOpenAlbum = { album ->
                                            viewModel.openAlbum(album)
                                            pushRoute(SubRoute.AlbumDetail(album))
                                        },
                                        onOpenArtist = { artist ->
                                            viewModel.openArtist(artist)
                                            pushRoute(SubRoute.ArtistDetail(artist))
                                        },
                                        onOpenPlaylist = { playlist ->
                                            viewModel.openPlaylist(playlist)
                                            pushRoute(SubRoute.PlaylistDetail(playlist))
                                        },
                                        onCreatePlaylist = { sourceId, name -> viewModel.createPlaylist(sourceId, name) },
                                        onAddServer = { pushRoute(SubRoute.ServerEditor(null)) }
                                    )

                                    MainTab.PLAYLISTS -> PlaylistsTabScreen(
                                        playlists = libraryState.playlists,
                                        writableSources = viewModel.getWritablePlaylistSources(),
                                        hasDeepSeekConfigured = preferences.hasDeepSeekConfigured,
                                        onOpenSearch = { openSearch() },
                                        onOpenPlaylist = { playlist ->
                                            viewModel.openPlaylist(playlist)
                                            pushRoute(SubRoute.PlaylistDetail(playlist))
                                        },
                                        onCreatePlaylist = { sourceId, name -> viewModel.createPlaylist(sourceId, name) },
                                        onPlayMix = { viewModel.playMix(it) },
                                        onOpenAiPlaylist = { showAiPlaylistSheet = true },
                                        onRefresh = { viewModel.refreshLibrary(clearLocalCache = false) }
                                    )
                                }
                            }
                        }
                    }

                    // Floating MiniPlayerBar overlay — scrolling lists glide smoothly underneath
                    androidx.compose.animation.AnimatedVisibility(
                        visible = playbackState.currentTrack != null && subRouteStack.lastOrNull() !is SubRoute.ServerEditor,
                        enter = slideInVertically(
                            animationSpec = tween(220, easing = FastOutSlowInEasing),
                            initialOffsetY = { it / 2 }
                        ) + fadeIn(tween(180)),
                        exit = slideOutVertically(
                            animationSpec = tween(180, easing = FastOutSlowInEasing),
                            targetOffsetY = { it / 2 }
                        ) + fadeOut(tween(140)),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 2.dp)
                    ) {
                        MiniPlayerBar(
                            playbackState = playbackState,
                            style = preferences.miniPlayerStyle,
                            onOpenNowPlaying = {
                                dismissedNowPlayingByGesture = false
                                showNowPlaying = true
                            },
                            onTogglePlayPause = { viewModel.playbackController.togglePlayPause() },
                            onToggleStar = { viewModel.toggleStarred(it) },
                            onSkipNext = { viewModel.playbackController.skipNext() },
                            onSkipPrevious = { viewModel.playbackController.skipPrevious() }
                        )
                    }
                }

                // Crisp subtle-corner Bottom Navigation Dock with real-time sliding pill synced to HorizontalPager
                AnimatedVisibility(
                    visible = subRouteStack.isEmpty(),
                    enter = fadeIn(tween(160)),
                    exit = fadeOut(tween(120))
                ) {
                    val dockShape = RoundedCornerShape(8.dp)
                    val tabShape = RoundedCornerShape(6.dp)
                    val tabCount = MainTab.entries.size
                    val pagerPosition = (mainPagerState.currentPage + mainPagerState.currentPageOffsetFraction)
                        .coerceIn(0f, (tabCount - 1).toFloat())

                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 12.dp, bottom = 8.dp, top = 2.dp)
                            .clip(dockShape)
                            .background(SaltTheme.colors.subBackground)
                            .border(Dp.Hairline, SaltTheme.colors.stroke, dockShape)
                            .padding(4.dp)
                    ) {
                        val gap = 4.dp
                        val tabWidth = (maxWidth - gap * (tabCount - 1)) / tabCount
                        val stepPx = with(androidx.compose.ui.platform.LocalDensity.current) {
                            (tabWidth + gap).toPx()
                        }

                        // Sliding highlight pill synchronized 1:1 with finger drag
                        Box(
                            modifier = Modifier
                                .offset { IntOffset((pagerPosition * stepPx).roundToInt(), 0) }
                                .width(tabWidth)
                                .height(38.dp)
                                .clip(tabShape)
                                .background(SaltTheme.colors.highlight)
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(gap)
                        ) {
                            MainTab.entries.forEachIndexed { idx, tab ->
                                val selected = mainPagerState.currentPage == idx
                                val tabFg by animateColorAsState(
                                    targetValue = if (selected) SaltTheme.colors.onHighlight else SaltTheme.colors.subText,
                                    animationSpec = tween(160),
                                    label = "dockTabFg"
                                )
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(38.dp)
                                        .clip(tabShape)
                                        .clickable { navigateToMainTab(tab) },
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = tab.icon,
                                        contentDescription = tab.label,
                                        tint = tabFg,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = tab.label,
                                        color = tabFg,
                                        fontSize = 13.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Full-screen Now Playing overlay with smooth gesture-aware exit (no double-animation on swipe-down)
            AnimatedVisibility(
                visible = showNowPlaying,
                enter = slideInVertically(
                    animationSpec = tween(260, easing = FastOutSlowInEasing),
                    initialOffsetY = { it }
                ),
                exit = if (dismissedNowPlayingByGesture) {
                    ExitTransition.None
                } else {
                    slideOutVertically(
                        animationSpec = tween(220, easing = FastOutSlowInEasing),
                        targetOffsetY = { it }
                    )
                }
            ) {
                NowPlayingScreen(
                    playbackState = playbackState,
                    dynamicBackgroundEnabled = preferences.dynamicPlayerBackground,
                    coverStyle = preferences.playerCoverStyle,
                    lyricAlignmentLeft = preferences.lyricAlignmentLeft,
                    metadataEnrichEnabled = preferences.metadataEnrichEnabled,
                    onSelectCoverStyle = { viewModel.setPlayerCoverStyle(it) },
                    onSelectPlaybackSpeed = { viewModel.setPlaybackSpeed(it) },
                    onRematchMetadata = { viewModel.rematchCurrentTrackMetadata() },
                    onOpenArtistByTrack = { track ->
                        dismissedNowPlayingByGesture = false
                        nowPlayingDismissFraction = 0f
                        showNowPlaying = false
                        val artist = viewModel.openArtistForTrack(track)
                        pushRoute(SubRoute.ArtistDetail(artist))
                    },
                    onOpenAlbumByTrack = { track ->
                        dismissedNowPlayingByGesture = false
                        nowPlayingDismissFraction = 0f
                        showNowPlaying = false
                        val album = viewModel.openAlbumForTrack(track)
                        pushRoute(SubRoute.AlbumDetail(album))
                    },
                    onSearchCoverCandidates = { title, artist ->
                        viewModel.searchCoverCandidates(title, artist)
                    },
                    onApplyManualCover = { trackId, coverUrl, sourceName ->
                        viewModel.applyManualCover(trackId, coverUrl, sourceName)
                    },
                    onSearchLyricsCandidates = { title, artist ->
                        viewModel.searchLyricsCandidates(title, artist)
                    },
                    onApplyManualLyrics = { trackId, syncedLrc, plainText, sourceName ->
                        viewModel.applyManualLyrics(trackId, syncedLrc, plainText, sourceName)
                    },
                    onToggleLyricAlignment = {
                        viewModel.setLyricAlignmentLeft(!preferences.lyricAlignmentLeft)
                    },
                    onTranslateLyrics = { viewModel.translateCurrentLyrics() },
                    onToggleAutoplay = { viewModel.setAutoplayEnabled(it) },
                    onFeedback = { viewModel.showBanner(it) },
                    onDismissDragFraction = { nowPlayingDismissFraction = it },
                    onGestureDismiss = {
                        dismissedNowPlayingByGesture = true
                        nowPlayingDismissFraction = 0f
                        showNowPlaying = false
                    },
                    onDismiss = {
                        dismissedNowPlayingByGesture = false
                        nowPlayingDismissFraction = 0f
                        showNowPlaying = false
                    },
                    onTogglePlayPause = { viewModel.playbackController.togglePlayPause() },
                    onSkipNext = { viewModel.playbackController.skipNext() },
                    onSkipPrevious = { viewModel.playbackController.skipPrevious() },
                    onSeekTo = { viewModel.playbackController.seekTo(it) },
                    onToggleShuffle = { viewModel.playbackController.toggleShuffle() },
                    onCycleRepeat = { viewModel.playbackController.cycleRepeatMode() },
                    onToggleStar = { viewModel.toggleStarred(it) },
                    onAdjustLyricOffset = { viewModel.playbackController.adjustLyricOffset(it) },
                    onResetLyricOffset = { viewModel.playbackController.resetLyricOffset() },
                    onSelectQueueIndex = { viewModel.playbackController.skipToQueueIndex(it) },
                    onMoveQueueItem = { from, to -> viewModel.playbackController.moveQueueItem(from, to) },
                    onRemoveQueueItem = { idx -> viewModel.playbackController.removeFromQueue(idx) },
                    onClearQueue = { viewModel.playbackController.clearQueue() },
                    onSetSleepTimerMinutes = { mins -> viewModel.playbackController.setSleepTimerMinutes(mins) },
                    onSetSleepAfterCurrentTrack = { viewModel.playbackController.setSleepAfterCurrentTrack() },
                    onCancelSleepTimer = { viewModel.playbackController.cancelSleepTimer() },
                    onSetEqualizerEnabled = { viewModel.playbackController.equalizerController.setEnabled(it) },
                    onSelectEqualizerPreset = { viewModel.playbackController.equalizerController.selectPreset(it) },
                    onSetEqualizerBandLevel = { band, lvl ->
                        viewModel.playbackController.equalizerController.setBandLevel(band, lvl)
                    }
                )
            }

            // Crisp subtle-corner floating toast banner
            AnimatedVisibility(
                visible = statusBanner != null,
                enter = fadeIn(tween(150)),
                exit = fadeOut(tween(150)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 12.dp, start = 24.dp, end = 24.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(SaltTheme.colors.highlight)
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = statusBanner.orEmpty(),
                        color = SaltTheme.colors.onHighlight,
                        style = SaltTheme.textStyles.sub
                    )
                }
            }
        }

        specsDialogTrack?.let { track ->
            AudioSpecsDialog(
                track = track,
                activeReplayGainDb = if (track.id == playbackState.currentTrack?.id) {
                    playbackState.activeReplayGainDb
                } else null,
                onDismiss = { specsDialogTrack = null }
            )
        }

        playlistPickerTrack?.let { track ->
            AddToPlaylistSheet(
                track = track,
                playlists = libraryState.playlists,
                onSelectPlaylist = { pl -> viewModel.addTrackToPlaylist(pl, track) },
                onCreateAndAdd = { name -> viewModel.createPlaylist(track.sourceId, name, track) },
                onDismiss = { playlistPickerTrack = null }
            )
        }

        if (showAiPlaylistSheet) {
            AiPlaylistSheet(
                state = aiPlaylistState,
                isConfigured = preferences.hasDeepSeekConfigured,
                candidateLimit = preferences.deepSeekCandidateLimit,
                writableSources = viewModel.getWritablePlaylistSources(),
                onDismiss = { showAiPlaylistSheet = false },
                onOpenSettings = { pushRoute(SubRoute.Settings) },
                onGenerate = { scenePrompt, targetCount ->
                    viewModel.generateAiPlaylist(scenePrompt = scenePrompt, targetCount = targetCount)
                },
                onRefine = { instruction -> viewModel.refineAiPlaylist(instruction) },
                onRemovePick = { trackId -> viewModel.removeAiPlaylistPick(trackId) },
                onPlayTracks = { tracks, idx -> viewModel.playTracks(tracks, idx) },
                onSaveToServer = { sourceId, title ->
                    viewModel.saveAiPlaylistToServer(sourceId = sourceId, customName = title)
                }
            )
        }

        if (showMonthlyReport) {
            val reportData = remember(homeDashboardState, aiInsightState.insight) {
                viewModel.buildMonthlyReportData()
            }
            MonthlyReportSheet(
                report = reportData,
                onDismiss = { showMonthlyReport = false },
                onFeedback = { viewModel.showBanner(it) }
            )
        }

        val pendingUpdate = updateState.updateInfo
        if (updateState.showDialog && pendingUpdate != null) {
            AlertDialog(
                onDismissRequest = { if (!updateState.isDownloading) viewModel.dismissUpdateDialog() },
                containerColor = SaltTheme.colors.subBackground,
                shape = RoundedCornerShape(8.dp),
                title = {
                    Text(
                        text = "发现新版本 ${pendingUpdate.latestVersion}",
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Column {
                        Text(
                            text = "当前版本：v${pendingUpdate.currentVersion}",
                            color = SaltTheme.colors.subText,
                            style = SaltTheme.textStyles.sub
                        )
                        if (pendingUpdate.apkSizeBytes > 0L) {
                            Text(
                                text = "安装包大小：${formatFileSize(pendingUpdate.apkSizeBytes)}",
                                color = SaltTheme.colors.subText,
                                style = SaltTheme.textStyles.sub
                            )
                        }
                        Spacer(modifier = Modifier.padding(top = 8.dp))
                        Text(
                            text = pendingUpdate.releaseNotes.take(600),
                            color = SaltTheme.colors.text,
                            style = SaltTheme.textStyles.sub
                        )
                        if (updateState.isDownloading) {
                            Spacer(modifier = Modifier.padding(top = 12.dp))
                            LinearProgressIndicator(
                                progress = { updateState.downloadProgress.coerceIn(0f, 1f) },
                                color = SaltTheme.colors.highlight,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = "正在下载安装包 ${(updateState.downloadProgress * 100).toInt()}%...",
                                color = SaltTheme.colors.subText,
                                style = SaltTheme.textStyles.sub
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        enabled = !updateState.isDownloading,
                        onClick = {
                            if (pendingUpdate.apkDownloadUrl != null) {
                                viewModel.downloadAndInstallUpdate(context)
                            } else {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(pendingUpdate.releaseUrl))
                                    )
                                }
                                viewModel.dismissUpdateDialog()
                            }
                        }
                    ) {
                        Text(
                            text = if (pendingUpdate.apkDownloadUrl != null) "直接下载安装" else "前往 GitHub",
                            color = SaltTheme.colors.highlight
                        )
                    }
                },
                dismissButton = {
                    TextButton(
                        enabled = !updateState.isDownloading,
                        onClick = { viewModel.dismissUpdateDialog() }
                    ) {
                        Text("稍后再说", color = SaltTheme.colors.subText)
                    }
                }
            )
        }
    }
}
