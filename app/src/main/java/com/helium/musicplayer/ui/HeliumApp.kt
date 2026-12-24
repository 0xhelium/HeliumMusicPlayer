package com.helium.musicplayer.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.helium.musicplayer.core.model.ServerConfig
import com.helium.musicplayer.core.model.Track
import com.helium.musicplayer.ui.components.AddToPlaylistSheet
import com.helium.musicplayer.ui.components.AudioSpecsDialog
import com.helium.musicplayer.ui.components.MiniPlayerBar
import com.helium.musicplayer.ui.screens.AlbumDetailScreen
import com.helium.musicplayer.ui.screens.ArtistDetailScreen
import com.helium.musicplayer.ui.screens.LibraryScreen
import com.helium.musicplayer.ui.screens.NowPlayingScreen
import com.helium.musicplayer.ui.screens.PlaylistDetailScreen
import com.helium.musicplayer.ui.screens.SearchScreen
import com.helium.musicplayer.ui.screens.ServerEditorScreen
import com.helium.musicplayer.ui.screens.SettingsScreen
import com.helium.musicplayer.ui.theme.HeliumTheme
import com.moriafly.salt.ui.BottomBar
import com.moriafly.salt.ui.BottomBarItem
import com.moriafly.salt.ui.ItemDivider
import com.moriafly.salt.ui.SaltTheme
import com.moriafly.salt.ui.Text
import com.moriafly.salt.ui.UnstableSaltUiApi

private enum class MainTab {
    LIBRARY,
    SEARCH,
    SETTINGS
}

private sealed interface SubRoute {
    data object AlbumDetail : SubRoute
    data object ArtistDetail : SubRoute
    data object PlaylistDetail : SubRoute
    data class ServerEditor(val server: ServerConfig?) : SubRoute
}

@OptIn(UnstableSaltUiApi::class)
@Composable
fun HeliumApp(viewModel: HeliumViewModel) {
    val context = LocalContext.current
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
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
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable { mutableStateOf(MainTab.LIBRARY) }
    var subRouteStack by remember { mutableStateOf<List<SubRoute>>(emptyList()) }
    var showNowPlaying by rememberSaveable { mutableStateOf(false) }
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

    LaunchedEffect(currentTab) {
        if (currentTab == MainTab.SETTINGS) {
            viewModel.refreshCacheSize()
        }
    }

    fun pushRoute(route: SubRoute) {
        subRouteStack = subRouteStack + route
    }

    fun popRoute() {
        if (subRouteStack.isNotEmpty()) {
            subRouteStack = subRouteStack.dropLast(1)
        }
    }

    BackHandler(enabled = showNowPlaying || subRouteStack.isNotEmpty()) {
        if (showNowPlaying) {
            showNowPlaying = false
        } else {
            popRoute()
        }
    }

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
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    val activeSubRoute = subRouteStack.lastOrNull()
                    if (activeSubRoute != null) {
                        when (activeSubRoute) {
                            SubRoute.AlbumDetail -> AlbumDetailScreen(
                                state = albumDetail,
                                currentTrackId = playbackState.currentTrack?.id,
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

                            SubRoute.ArtistDetail -> ArtistDetailScreen(
                                state = artistDetail,
                                onBack = { popRoute() },
                                onOpenAlbum = { album ->
                                    viewModel.openAlbum(album)
                                    pushRoute(SubRoute.AlbumDetail)
                                }
                            )

                            SubRoute.PlaylistDetail -> PlaylistDetailScreen(
                                state = playlistDetail,
                                currentTrackId = playbackState.currentTrack?.id,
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
                                existingServer = activeSubRoute.server,
                                onBack = { popRoute() },
                                onTestConnection = { cfg -> viewModel.testServerConnection(cfg) },
                                onSave = { cfg -> viewModel.saveServer(cfg) },
                                onDelete = activeSubRoute.server?.let { srv ->
                                    { viewModel.deleteServer(srv.id) }
                                }
                            )
                        }
                    } else {
                        when (currentTab) {
                            MainTab.LIBRARY -> LibraryScreen(
                                preferences = preferences,
                                libraryState = libraryState,
                                currentTrackId = playbackState.currentTrack?.id,
                                activeDownloads = activeDownloads,
                                writablePlaylistSources = viewModel.getWritablePlaylistSources(),
                                hasLocalAudioPermission = hasLocalAudioPermission,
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
                                onAddToPlaylist = { playlistPickerTrack = it },
                                onDownloadOffline = { viewModel.downloadTrack(it) },
                                onDeleteOffline = { viewModel.deleteOfflineTrack(it) },
                                onShowSpecs = { specsDialogTrack = it },
                                onToggleStar = { viewModel.toggleStarred(it) },
                                onOpenAlbum = { album ->
                                    viewModel.openAlbum(album)
                                    pushRoute(SubRoute.AlbumDetail)
                                },
                                onOpenArtist = { artist ->
                                    viewModel.openArtist(artist)
                                    pushRoute(SubRoute.ArtistDetail)
                                },
                                onOpenPlaylist = { playlist ->
                                    viewModel.openPlaylist(playlist)
                                    pushRoute(SubRoute.PlaylistDetail)
                                },
                                onCreatePlaylist = { sourceId, name -> viewModel.createPlaylist(sourceId, name) },
                                onAddServer = { pushRoute(SubRoute.ServerEditor(null)) }
                            )

                            MainTab.SEARCH -> SearchScreen(
                                state = searchState,
                                currentTrackId = playbackState.currentTrack?.id,
                                activeDownloads = activeDownloads,
                                onQueryChange = { viewModel.updateSearchQuery(it) },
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
                                    pushRoute(SubRoute.AlbumDetail)
                                },
                                onOpenArtist = { artist ->
                                    viewModel.openArtist(artist)
                                    pushRoute(SubRoute.ArtistDetail)
                                }
                            )

                            MainTab.SETTINGS -> SettingsScreen(
                                preferences = preferences,
                                hasLocalAudioPermission = hasLocalAudioPermission,
                                streamCacheSizeBytes = streamCacheSizeBytes,
                                coverCacheSizeBytes = coverCacheSizeBytes,
                                offlineTracks = offlineTracks,
                                onAddServer = { pushRoute(SubRoute.ServerEditor(null)) },
                                onEditServer = { server -> pushRoute(SubRoute.ServerEditor(server)) },
                                onToggleLocalEnabled = { viewModel.setLocalEnabled(it) },
                                onRequestLocalPermission = { requestPermissions() },
                                onRescanLocal = { viewModel.refreshLibrary(clearLocalCache = true) },
                                onSelectThemeMode = { viewModel.setThemeMode(it) },
                                onSelectColorTheme = { viewModel.setColorTheme(it) },
                                onToggleDynamicPlayerBg = { viewModel.setDynamicPlayerBackground(it) },
                                onSelectReplayGainMode = { viewModel.setReplayGainMode(it) },
                                onToggleBluetoothLyrics = { viewModel.setBluetoothLyricsEnabled(it) },
                                onSelectCacheLimitMb = { viewModel.setStreamCacheLimitMb(it) },
                                onClearStreamCache = { viewModel.clearStreamCache() },
                                onClearCoverCache = { viewModel.clearCoverCache() },
                                onClearAllOffline = { viewModel.clearAllOfflineDownloads() },
                                updateState = updateState,
                                onCheckForUpdates = { viewModel.checkForUpdates(manual = true) }
                            )
                        }
                    }
                }

                // Swipeable MiniPlayerBar above BottomBar
                if (playbackState.currentTrack != null && subRouteStack.lastOrNull() !is SubRoute.ServerEditor) {
                    MiniPlayerBar(
                        playbackState = playbackState,
                        onOpenNowPlaying = { showNowPlaying = true },
                        onTogglePlayPause = { viewModel.playbackController.togglePlayPause() },
                        onSkipNext = { viewModel.playbackController.skipNext() },
                        onSkipPrevious = { viewModel.playbackController.skipPrevious() }
                    )
                }

                if (subRouteStack.isEmpty()) {
                    ItemDivider(startIndent = Dp.Hairline)
                    BottomBar(modifier = Modifier.fillMaxWidth()) {
                        BottomBarItem(
                            state = currentTab == MainTab.LIBRARY,
                            onClick = { currentTab = MainTab.LIBRARY },
                            painter = rememberVectorPainter(Icons.Rounded.LibraryMusic),
                            text = "曲库"
                        )
                        BottomBarItem(
                            state = currentTab == MainTab.SEARCH,
                            onClick = { currentTab = MainTab.SEARCH },
                            painter = rememberVectorPainter(Icons.Rounded.Search),
                            text = "搜索"
                        )
                        BottomBarItem(
                            state = currentTab == MainTab.SETTINGS,
                            onClick = { currentTab = MainTab.SETTINGS },
                            painter = rememberVectorPainter(Icons.Rounded.Settings),
                            text = "设置"
                        )
                    }
                }
            }

            // Full-screen Now Playing overlay
            AnimatedVisibility(
                visible = showNowPlaying,
                enter = slideInVertically(initialOffsetY = { it }),
                exit = slideOutVertically(targetOffsetY = { it })
            ) {
                NowPlayingScreen(
                    playbackState = playbackState,
                    dynamicBackgroundEnabled = preferences.dynamicPlayerBackground,
                    onDismiss = { showNowPlaying = false },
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

            // Floating toast banner for instant user feedback
            AnimatedVisibility(
                visible = statusBanner != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 12.dp, start = 24.dp, end = 24.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(SaltTheme.colors.highlight)
                        .padding(horizontal = 16.dp, vertical = 8.dp)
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

        val pendingUpdate = updateState.updateInfo
        if (updateState.showDialog && pendingUpdate != null) {
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { if (!updateState.isDownloading) viewModel.dismissUpdateDialog() },
                containerColor = SaltTheme.colors.subBackground,
                title = {
                    Text(
                        text = "发现新版本 ${pendingUpdate.latestVersion}",
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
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
                                text = "安装包大小：${com.helium.musicplayer.ui.components.formatFileSize(pendingUpdate.apkSizeBytes)}",
                                color = SaltTheme.colors.subText,
                                style = SaltTheme.textStyles.sub
                            )
                        }
                        androidx.compose.foundation.layout.Spacer(
                            modifier = Modifier.padding(top = 8.dp)
                        )
                        Text(
                            text = pendingUpdate.releaseNotes.take(600),
                            color = SaltTheme.colors.text,
                            style = SaltTheme.textStyles.sub
                        )
                        if (updateState.isDownloading) {
                            androidx.compose.foundation.layout.Spacer(
                                modifier = Modifier.padding(top = 12.dp)
                            )
                            androidx.compose.material3.LinearProgressIndicator(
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
                    androidx.compose.material3.TextButton(
                        enabled = !updateState.isDownloading,
                        onClick = {
                            if (pendingUpdate.apkDownloadUrl != null) {
                                viewModel.downloadAndInstallUpdate(context)
                            } else {
                                runCatching {
                                    context.startActivity(
                                        android.content.Intent(
                                            android.content.Intent.ACTION_VIEW,
                                            android.net.Uri.parse(pendingUpdate.releaseUrl)
                                        )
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
                    androidx.compose.material3.TextButton(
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
