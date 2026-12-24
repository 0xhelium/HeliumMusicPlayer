package com.helium.musicplayer.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.helium.musicplayer.core.model.Album
import com.helium.musicplayer.core.model.AlbumListType
import com.helium.musicplayer.core.model.Artist
import com.helium.musicplayer.core.model.Playlist
import com.helium.musicplayer.core.model.SourceType
import com.helium.musicplayer.core.model.Track
import com.helium.musicplayer.data.AppPreferences
import com.helium.musicplayer.source.local.LocalMusicSource
import com.helium.musicplayer.ui.LibraryTab
import com.helium.musicplayer.ui.LibraryUiState
import com.helium.musicplayer.ui.components.AlphabetIndexBar
import com.helium.musicplayer.ui.components.CoverArt
import com.helium.musicplayer.ui.components.FilterPill
import com.helium.musicplayer.ui.components.SourceChipBadge
import com.helium.musicplayer.ui.components.TrackRow
import com.moriafly.salt.ui.Button
import com.moriafly.salt.ui.ButtonType
import com.moriafly.salt.ui.Item
import com.moriafly.salt.ui.ItemDivider
import com.moriafly.salt.ui.ItemEdit
import com.moriafly.salt.ui.ItemInfo
import com.moriafly.salt.ui.ItemInfoType
import com.moriafly.salt.ui.RoundedColumn
import com.moriafly.salt.ui.SaltTheme
import com.moriafly.salt.ui.Text
import com.moriafly.salt.ui.UnstableSaltUiApi
import kotlinx.coroutines.launch

private enum class TrackSortOption(val label: String) {
    DEFAULT("默认"),
    RECENT_ADDED("最近添加"),
    MOST_PLAYED("播放最多"),
    TITLE("按标题"),
    ARTIST("按歌手")
}

private enum class TrackFilterOption(val label: String) {
    ALL("全部"),
    LOSSLESS("无损"),
    OFFLINE("已离线")
}

@OptIn(UnstableSaltUiApi::class)
@Composable
fun LibraryScreen(
    preferences: AppPreferences,
    libraryState: LibraryUiState,
    moodTagBuckets: Map<String, List<Track>> = emptyMap(),
    artistAvatarMap: Map<String, String> = emptyMap(),
    currentTrackId: String?,
    isPlaying: Boolean = false,
    activeDownloads: Map<String, Float>,
    writablePlaylistSources: List<Pair<String, String>>,
    hasLocalAudioPermission: Boolean,
    onOpenSearch: () -> Unit = {},
    onEnsureArtistAvatar: (Artist) -> Unit = {},
    onRequestLocalPermission: () -> Unit,
    onRefresh: () -> Unit,
    onLoadMoreTracks: () -> Unit,
    onLoadMoreAlbums: () -> Unit,
    onSelectSourceFilter: (String) -> Unit,
    onSelectTab: (LibraryTab) -> Unit,
    onSelectAlbumListType: (AlbumListType) -> Unit,
    onPlayTracks: (List<Track>, Int) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onPlayNextBatch: (List<Track>) -> Unit = {},
    onAddToQueueBatch: (List<Track>) -> Unit = {},
    onDownloadBatch: (List<Track>, String) -> Unit = { _, _ -> },
    onAddToPlaylist: (Track) -> Unit,
    onDownloadOffline: (Track) -> Unit,
    onDeleteOffline: (String) -> Unit,
    onShowSpecs: (Track) -> Unit,
    onToggleStar: (Track) -> Unit,
    onOpenAlbum: (Album) -> Unit,
    onOpenArtist: (Artist) -> Unit,
    onOpenPlaylist: (Playlist) -> Unit,
    onCreatePlaylist: (String, String) -> Unit,
    onAddServer: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SaltTheme.colors.background)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Helium Music",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )
                val remoteCount = preferences.servers.count { it.enabled }
                Text(
                    text = buildString {
                        if (preferences.localEnabled) append("本地音乐")
                        if (preferences.localEnabled && remoteCount > 0) append(" · ")
                        if (remoteCount > 0) append("$remoteCount 个远程音乐源")
                        if (!preferences.localEnabled && remoteCount == 0) append("尚未启用音乐源")
                    },
                    color = SaltTheme.colors.subText,
                    style = SaltTheme.textStyles.sub
                )
            }
            IconButton(onClick = onOpenSearch) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = "搜索",
                    tint = SaltTheme.colors.text
                )
            }
            IconButton(onClick = onAddServer) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "添加远程服务器",
                    tint = SaltTheme.colors.text
                )
            }
            IconButton(onClick = onRefresh) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "刷新曲库",
                    tint = SaltTheme.colors.text
                )
            }
        }

        // Source switcher pills
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                FilterPill(
                    label = "全部来源",
                    selected = preferences.selectedSourceFilter == AppPreferences.SOURCE_FILTER_ALL,
                    onClick = { onSelectSourceFilter(AppPreferences.SOURCE_FILTER_ALL) }
                )
            }
            if (preferences.localEnabled) {
                item {
                    FilterPill(
                        label = "本地音乐",
                        selected = preferences.selectedSourceFilter == LocalMusicSource.SOURCE_ID,
                        onClick = { onSelectSourceFilter(LocalMusicSource.SOURCE_ID) }
                    )
                }
            }
            items(preferences.servers.filter { it.enabled }, key = { it.id }) { server ->
                FilterPill(
                    label = server.name.ifBlank { server.type.displayLabel },
                    selected = preferences.selectedSourceFilter == server.id,
                    onClick = { onSelectSourceFilter(server.id) }
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            items(LibraryTab.entries) { tab ->
                val selected = tab == libraryState.selectedTab
                Column(
                    modifier = Modifier
                        .clickable { onSelectTab(tab) }
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = tab.label,
                        color = if (selected) SaltTheme.colors.highlight else SaltTheme.colors.subText,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 15.sp
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .width(20.dp)
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(
                                if (selected) SaltTheme.colors.highlight else SaltTheme.colors.background
                            )
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        if (preferences.localEnabled && !hasLocalAudioPermission &&
            (preferences.selectedSourceFilter == AppPreferences.SOURCE_FILTER_ALL ||
                preferences.selectedSourceFilter == LocalMusicSource.SOURCE_ID)
        ) {
            RoundedColumn {
                Item(
                    onClick = onRequestLocalPermission,
                    text = "授予本地音频权限",
                    sub = "允许扫描设备中的本地音乐文件",
                    iconPainter = rememberVectorPainter(Icons.Rounded.FolderOpen)
                )
            }
        }

        if (libraryState.errors.isNotEmpty()) {
            RoundedColumn {
                ItemInfo(
                    text = libraryState.errors.joinToString("\n"),
                    infoType = ItemInfoType.Warning
                )
            }
        }

        if (libraryState.isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = SaltTheme.colors.highlight)
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "正在加载曲库...",
                        color = SaltTheme.colors.subText,
                        style = SaltTheme.textStyles.sub
                    )
                }
            }
        } else {
            Box(modifier = Modifier.weight(1f)) {
                val showAddServerAction = preferences.servers.none { it.enabled }
                when (libraryState.selectedTab) {
                    LibraryTab.TRACKS -> TracksListContent(
                        tracks = libraryState.tracks,
                        totalCount = libraryState.displayTrackCount,
                        moodTagBuckets = moodTagBuckets,
                        currentTrackId = currentTrackId,
                        isPlaying = isPlaying,
                        activeDownloads = activeDownloads,
                        hasMore = libraryState.hasMoreTracks,
                        isLoadingMore = libraryState.isLoadingMoreTracks,
                        showAddServerAction = showAddServerAction,
                        enableSortAndFilter = true,
                        onLoadMore = onLoadMoreTracks,
                        onPlayTracks = onPlayTracks,
                        onPlayNext = onPlayNext,
                        onAddToQueue = onAddToQueue,
                        onPlayNextBatch = onPlayNextBatch,
                        onAddToQueueBatch = onAddToQueueBatch,
                        onDownloadBatch = onDownloadBatch,
                        onAddToPlaylist = onAddToPlaylist,
                        onDownloadOffline = onDownloadOffline,
                        onDeleteOffline = onDeleteOffline,
                        onShowSpecs = onShowSpecs,
                        onToggleStar = onToggleStar,
                        onAddServer = onAddServer
                    )

                    LibraryTab.ALBUMS -> AlbumsGridContent(
                        albums = libraryState.albums,
                        selectedType = libraryState.albumListType,
                        hasMore = libraryState.hasMoreAlbums,
                        isLoadingMore = libraryState.isLoadingMoreAlbums,
                        showAddServerAction = showAddServerAction,
                        onLoadMore = onLoadMoreAlbums,
                        onSelectType = onSelectAlbumListType,
                        onOpenAlbum = onOpenAlbum,
                        onAddServer = onAddServer
                    )

                    LibraryTab.ARTISTS -> ArtistsListContent(
                        artists = libraryState.artists,
                        artistAvatarMap = artistAvatarMap,
                        showAddServerAction = showAddServerAction,
                        onOpenArtist = onOpenArtist,
                        onEnsureArtistAvatar = onEnsureArtistAvatar,
                        onAddServer = onAddServer
                    )

                    LibraryTab.PLAYLISTS -> PlaylistsListContent(
                        playlists = libraryState.playlists,
                        writableSources = writablePlaylistSources,
                        showAddServerAction = showAddServerAction,
                        onOpenPlaylist = onOpenPlaylist,
                        onCreatePlaylist = onCreatePlaylist,
                        onAddServer = onAddServer
                    )

                    LibraryTab.STARRED -> TracksListContent(
                        tracks = libraryState.starredTracks,
                        totalCount = libraryState.starredTracks.size,
                        currentTrackId = currentTrackId,
                        isPlaying = isPlaying,
                        activeDownloads = activeDownloads,
                        hasMore = false,
                        isLoadingMore = false,
                        showAddServerAction = false,
                        enableSortAndFilter = true,
                        onLoadMore = {},
                        onPlayTracks = onPlayTracks,
                        onPlayNext = onPlayNext,
                        onAddToQueue = onAddToQueue,
                        onPlayNextBatch = onPlayNextBatch,
                        onAddToQueueBatch = onAddToQueueBatch,
                        onDownloadBatch = onDownloadBatch,
                        onAddToPlaylist = onAddToPlaylist,
                        onDownloadOffline = onDownloadOffline,
                        onDeleteOffline = onDeleteOffline,
                        onShowSpecs = onShowSpecs,
                        onToggleStar = onToggleStar,
                        onAddServer = onAddServer,
                        emptyTitle = "暂无收藏歌曲",
                        emptySubtitle = "点击红心即可收藏，本地收藏自动持久化，远程收藏同步至服务器"
                    )
                }
            }
        }
    }
}

@Composable
private fun TracksListContent(
    tracks: List<Track>,
    totalCount: Int,
    moodTagBuckets: Map<String, List<Track>> = emptyMap(),
    currentTrackId: String?,
    isPlaying: Boolean = false,
    activeDownloads: Map<String, Float>,
    hasMore: Boolean,
    isLoadingMore: Boolean,
    showAddServerAction: Boolean,
    enableSortAndFilter: Boolean = false,
    onLoadMore: () -> Unit,
    onPlayTracks: (List<Track>, Int) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onPlayNextBatch: (List<Track>) -> Unit = {},
    onAddToQueueBatch: (List<Track>) -> Unit = {},
    onDownloadBatch: (List<Track>, String) -> Unit = { _, _ -> },
    onAddToPlaylist: (Track) -> Unit,
    onDownloadOffline: (Track) -> Unit,
    onDeleteOffline: (String) -> Unit,
    onShowSpecs: (Track) -> Unit,
    onToggleStar: (Track) -> Unit,
    onAddServer: () -> Unit,
    emptyTitle: String = "曲库还是空的",
    emptySubtitle: String = "你可以添加 Navidrome / Jellyfin / WebDAV / Google Drive 远程源，或授予本地音频权限扫描设备歌曲"
) {
    if (tracks.isEmpty()) {
        EmptyLibraryCard(
            title = emptyTitle,
            subtitle = emptySubtitle,
            showAddServerAction = showAddServerAction,
            onAddServer = onAddServer
        )
        return
    }

    var sortOption by remember { mutableStateOf(TrackSortOption.DEFAULT) }
    var filterOption by remember { mutableStateOf(TrackFilterOption.ALL) }
    var selectedMoodTag by remember { mutableStateOf<String?>(null) }
    var multiSelectMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val displayedTracks = remember(tracks, sortOption, filterOption, selectedMoodTag, moodTagBuckets) {
        val moodFiltered = if (selectedMoodTag != null) {
            val allowedIds = moodTagBuckets[selectedMoodTag]?.map { it.id }?.toSet().orEmpty()
            tracks.filter { it.id in allowedIds }
        } else {
            tracks
        }
        val filtered = when (filterOption) {
            TrackFilterOption.ALL -> moodFiltered
            TrackFilterOption.LOSSLESS -> moodFiltered.filter { t ->
                val ext = t.suffix?.lowercase().orEmpty()
                ext in setOf("flac", "alac", "wav", "ape", "dsf", "dff") || (t.bitDepth ?: 0) >= 16
            }
            TrackFilterOption.OFFLINE -> moodFiltered.filter { t ->
                t.sourceType == SourceType.LOCAL || t.isDownloadedOffline
            }
        }
        when (sortOption) {
            TrackSortOption.DEFAULT -> filtered
            TrackSortOption.RECENT_ADDED -> filtered.sortedByDescending { it.createdMs ?: 0L }
            TrackSortOption.MOST_PLAYED -> filtered.sortedByDescending { it.playCount }
            TrackSortOption.TITLE -> filtered.sortedBy { it.title.lowercase() }
            TrackSortOption.ARTIST -> filtered.sortedBy { it.artist.lowercase() }
        }
    }

    val currentTrackListIndex = remember(displayedTracks, currentTrackId) {
        if (currentTrackId.isNullOrBlank()) -1
        else displayedTracks.indexOfFirst { it.id == currentTrackId }
    }
    val headerItemCount = remember(enableSortAndFilter, moodTagBuckets.isNotEmpty()) {
        (if (enableSortAndFilter) 1 else 0) +
            (if (enableSortAndFilter && moodTagBuckets.isNotEmpty()) 1 else 0) +
            1 // count / multiselect header row
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 72.dp)
        ) {
            if (enableSortAndFilter) {
                // Row 1: Filter & Sort pills
                item(key = "filter_sort_row") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(TrackFilterOption.entries) { opt ->
                            FilterPill(
                                label = opt.label,
                                selected = filterOption == opt,
                                onClick = { filterOption = opt }
                            )
                        }
                        items(TrackSortOption.entries) { opt ->
                            FilterPill(
                                label = opt.label,
                                selected = sortOption == opt,
                                onClick = { sortOption = opt }
                            )
                        }
                    }
                }
                // Row 2: Dedicated AI Scene / Mood Tag pills
                if (moodTagBuckets.isNotEmpty()) {
                    item(key = "mood_tag_row") {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            item(key = "lib_mood_all") {
                                FilterPill(
                                    label = "全部场景",
                                    selected = selectedMoodTag == null,
                                    onClick = { selectedMoodTag = null }
                                )
                            }
                            items(moodTagBuckets.entries.toList(), key = { "lib_mood_${it.key}" }) { (tag, list) ->
                                FilterPill(
                                    label = "#$tag (${list.size})",
                                    selected = selectedMoodTag == tag,
                                    onClick = {
                                        selectedMoodTag = if (selectedMoodTag == tag) null else tag
                                    }
                                )
                            }
                        }
                    }
                }
            }

            if (multiSelectMode) {
                item(key = "multiselect_bar") {
                    val chosenTracks = displayedTracks.filter { it.id in selectedIds }
                    val barShape = RoundedCornerShape(8.dp)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                            .clip(barShape)
                            .background(SaltTheme.colors.highlight.copy(alpha = 0.12f))
                            .border(Dp.Hairline, SaltTheme.colors.highlight.copy(alpha = 0.4f), barShape)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "已选 ${chosenTracks.size} 首歌曲",
                                fontWeight = FontWeight.SemiBold,
                                color = SaltTheme.colors.highlight,
                                fontSize = 13.sp
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(
                                    text = if (selectedIds.size == displayedTracks.size) "全不选" else "全选",
                                    color = SaltTheme.colors.highlight,
                                    fontSize = 12.sp,
                                    modifier = Modifier.clickable {
                                        selectedIds = if (selectedIds.size == displayedTracks.size) {
                                            emptySet()
                                        } else {
                                            displayedTracks.map { it.id }.toSet()
                                        }
                                    }
                                )
                                Text(
                                    text = "完成",
                                    color = SaltTheme.colors.subText,
                                    fontSize = 12.sp,
                                    modifier = Modifier.clickable {
                                        multiSelectMode = false
                                        selectedIds = emptySet()
                                    }
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterPill(
                                label = "下一首播",
                                selected = chosenTracks.isNotEmpty(),
                                onClick = {
                                    if (chosenTracks.isNotEmpty()) {
                                        onPlayNextBatch(chosenTracks)
                                        multiSelectMode = false
                                        selectedIds = emptySet()
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            )
                            FilterPill(
                                label = "加入队列",
                                selected = chosenTracks.isNotEmpty(),
                                onClick = {
                                    if (chosenTracks.isNotEmpty()) {
                                        onAddToQueueBatch(chosenTracks)
                                        multiSelectMode = false
                                        selectedIds = emptySet()
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            )
                            FilterPill(
                                label = "批量下载",
                                selected = chosenTracks.isNotEmpty(),
                                onClick = {
                                    if (chosenTracks.isNotEmpty()) {
                                        onDownloadBatch(chosenTracks, "已选 ${chosenTracks.size} 首")
                                        multiSelectMode = false
                                        selectedIds = emptySet()
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            } else {
                item(key = "count_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = when {
                                selectedMoodTag != null -> "#$selectedMoodTag · ${displayedTracks.size} 首"
                                filterOption != TrackFilterOption.ALL -> "筛选出 ${displayedTracks.size} 首歌曲"
                                totalCount > tracks.size -> "已加载 ${tracks.size} / 共 $totalCount 首歌曲"
                                else -> "共 ${tracks.size} 首歌曲"
                            },
                            color = SaltTheme.colors.subText,
                            style = SaltTheme.textStyles.sub
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(SaltTheme.colors.subBackground)
                                    .border(Dp.Hairline, SaltTheme.colors.stroke, RoundedCornerShape(6.dp))
                                    .clickable {
                                        multiSelectMode = true
                                        selectedIds = emptySet()
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = "多选",
                                    color = SaltTheme.colors.text,
                                    style = SaltTheme.textStyles.sub
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(SaltTheme.colors.highlight.copy(alpha = 0.12f))
                                    .clickable {
                                        if (displayedTracks.isNotEmpty()) onPlayTracks(displayedTracks.shuffled(), 0)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Shuffle,
                                    contentDescription = "随机播放",
                                    tint = SaltTheme.colors.highlight,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "随机播放",
                                    color = SaltTheme.colors.highlight,
                                    style = SaltTheme.textStyles.sub,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }

            itemsIndexed(displayedTracks, key = { _, t -> t.id }) { index, track ->
                if (hasMore && filterOption == TrackFilterOption.ALL && selectedMoodTag == null && index >= displayedTracks.lastIndex - 10) {
                    LaunchedEffect(displayedTracks.size) { onLoadMore() }
                }
                val isSelected = track.id in selectedIds
                Column(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .background(
                            if (multiSelectMode && isSelected) {
                                SaltTheme.colors.highlight.copy(alpha = 0.08f)
                            } else {
                                SaltTheme.colors.subBackground
                            }
                        )
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (multiSelectMode) {
                            Icon(
                                imageVector = if (isSelected) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
                                contentDescription = "选择",
                                tint = if (isSelected) SaltTheme.colors.highlight else SaltTheme.colors.subText,
                                modifier = Modifier
                                    .padding(start = 10.dp)
                                    .size(22.dp)
                                    .clickable {
                                        selectedIds = if (isSelected) selectedIds - track.id else selectedIds + track.id
                                    }
                            )
                        }
                        Box(modifier = Modifier.weight(1f)) {
                            TrackRow(
                                track = track,
                                isCurrent = track.id == currentTrackId,
                                isPlaying = isPlaying,
                                downloadProgress = activeDownloads[track.id],
                                onClick = {
                                    if (multiSelectMode) {
                                        selectedIds = if (isSelected) selectedIds - track.id else selectedIds + track.id
                                    } else {
                                        onPlayTracks(displayedTracks, index)
                                    }
                                },
                                onToggleStar = { onToggleStar(track) },
                                onPlayNext = { onPlayNext(track) },
                                onAddToQueue = { onAddToQueue(track) },
                                onAddToPlaylist = { onAddToPlaylist(track) },
                                onDownloadOffline = { onDownloadOffline(track) },
                                onDeleteOffline = { onDeleteOffline(track.id) },
                                onShowSpecs = { onShowSpecs(track) }
                            )
                        }
                    }
                    if (index < displayedTracks.lastIndex) {
                        ItemDivider(startIndent = 72.dp)
                    }
                }
            }

            if (isLoadingMore) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            color = SaltTheme.colors.highlight,
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.dp
                        )
                    }
                }
            }
        }

        // Floating button to jump directly to currently playing track in list
        if (currentTrackListIndex >= 0) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 14.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(SaltTheme.colors.highlight)
                    .clickable {
                        scope.launch {
                            val target = (headerItemCount + currentTrackListIndex - 2).coerceAtLeast(0)
                            listState.animateScrollToItem(target)
                        }
                    }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = androidx.compose.material.icons.Icons.Rounded.MyLocation,
                    contentDescription = "定位到正在播放",
                    tint = SaltTheme.colors.onHighlight,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "定位当前",
                    color = SaltTheme.colors.onHighlight,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun AlbumsGridContent(
    albums: List<Album>,
    selectedType: AlbumListType,
    hasMore: Boolean,
    isLoadingMore: Boolean,
    showAddServerAction: Boolean,
    onLoadMore: () -> Unit,
    onSelectType: (AlbumListType) -> Unit,
    onOpenAlbum: (Album) -> Unit,
    onAddServer: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        val sortOptions = listOf(
            AlbumListType.RECENT to "最近播放",
            AlbumListType.NEWEST to "最新添加",
            AlbumListType.FREQUENT to "最常播放",
            AlbumListType.ALPHABETICAL to "按名称",
            AlbumListType.RANDOM to "随机发现"
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(sortOptions) { (type, label) ->
                FilterPill(
                    label = label,
                    selected = type == selectedType,
                    onClick = { onSelectType(type) }
                )
            }
        }

        if (albums.isEmpty()) {
            EmptyLibraryCard(
                title = "暂无专辑",
                subtitle = "连接远程服务器或扫描本地歌曲后将在此展示专辑",
                showAddServerAction = showAddServerAction,
                onAddServer = onAddServer
            )
            return
        }

        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(albums.size, key = { albums[it].id }) { index ->
                val album = albums[index]
                if (hasMore && index >= albums.lastIndex - 6) {
                    LaunchedEffect(albums.size) { onLoadMore() }
                }
                Column(
                    modifier = Modifier
                        .clip(SaltTheme.shapes.medium)
                        .background(SaltTheme.colors.subBackground)
                        .border(Dp.Hairline, SaltTheme.colors.stroke, SaltTheme.shapes.medium)
                        .clickable { onOpenAlbum(album) }
                        .padding(10.dp)
                ) {
                    CoverArt(
                        url = album.coverArtUrl,
                        cacheKey = album.coverArtKey?.let { "cover:${album.sourceId}:$it" },
                        contentDescription = album.title,
                        cornerRadius = 10.dp,
                        isAlbumPlaceholder = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = album.title,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = album.artist,
                        color = SaltTheme.colors.subText,
                        style = SaltTheme.textStyles.sub,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SourceChipBadge(
                            sourceType = album.sourceType,
                            label = if (album.sourceType == SourceType.LOCAL) "本地" else album.sourceName
                        )
                        album.year?.let { year ->
                            Text(
                                text = year.toString(),
                                color = SaltTheme.colors.subText,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }

            if (isLoadingMore) {
                item(span = { GridItemSpan(2) }) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            color = SaltTheme.colors.highlight,
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.dp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtistsListContent(
    artists: List<Artist>,
    artistAvatarMap: Map<String, String> = emptyMap(),
    showAddServerAction: Boolean,
    onOpenArtist: (Artist) -> Unit,
    onEnsureArtistAvatar: (Artist) -> Unit = {},
    onAddServer: () -> Unit
) {
    if (artists.isEmpty()) {
        EmptyLibraryCard(
            title = "暂无歌手",
            subtitle = "连接远程服务器或扫描本地歌曲后将在此展示歌手列表",
            showAddServerAction = showAddServerAction,
            onAddServer = onAddServer
        )
        return
    }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val indexByLetter = remember(artists) {
        buildMap<Char, Int> {
            artists.forEachIndexed { idx, artist ->
                val ch = artist.name.trim().firstOrNull()?.uppercaseChar()?.let {
                    if (it in 'A'..'Z') it else '#'
                } ?: '#'
                putIfAbsent(ch, idx)
            }
        }
    }
    val letters = remember(indexByLetter) { indexByLetter.keys.sortedBy { if (it == '#') 'Z' + 1 else it } }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp, end = 24.dp)
        ) {
            itemsIndexed(artists, key = { _, a -> a.id }) { index, artist ->
                val artistKey = artist.name.trim().lowercase()
                val avatarUrl = artistAvatarMap[artistKey]?.takeIf { it.isNotBlank() }
                    ?: artist.coverArtUrl?.takeIf { it.isNotBlank() }
                LaunchedEffect(artistKey) {
                    onEnsureArtistAvatar(artist)
                }
                Column(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .background(SaltTheme.colors.subBackground)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenArtist(artist) }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!avatarUrl.isNullOrBlank()) {
                            CoverArt(
                                url = avatarUrl,
                                cacheKey = "artist_avatar:$artistKey:$avatarUrl",
                                contentDescription = artist.name,
                                cornerRadius = 22.dp,
                                modifier = Modifier.size(44.dp)
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(22.dp))
                                    .background(SaltTheme.colors.highlight.copy(alpha = 0.12f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Person,
                                    contentDescription = null,
                                    tint = SaltTheme.colors.highlight
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = artist.name,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${artist.albumCount} 张专辑",
                                color = SaltTheme.colors.subText,
                                style = SaltTheme.textStyles.sub
                            )
                        }
                        SourceChipBadge(
                            sourceType = artist.sourceType,
                            label = if (artist.sourceType == SourceType.LOCAL) "本地" else artist.sourceName
                        )
                    }
                    if (index < artists.lastIndex) {
                        ItemDivider(startIndent = 68.dp)
                    }
                }
            }
        }

        AlphabetIndexBar(
            letters = letters,
            onSelectLetter = { ch ->
                indexByLetter[ch]?.let { idx ->
                    scope.launch { listState.scrollToItem(idx) }
                }
            },
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 4.dp)
        )
    }
}

@OptIn(UnstableSaltUiApi::class)
@Composable
private fun PlaylistsListContent(
    playlists: List<Playlist>,
    writableSources: List<Pair<String, String>>,
    showAddServerAction: Boolean,
    onOpenPlaylist: (Playlist) -> Unit,
    onCreatePlaylist: (String, String) -> Unit,
    onAddServer: () -> Unit
) {
    var showCreateDialog by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var selectedSourceId by remember(writableSources) { mutableStateOf(writableSources.firstOrNull()?.first.orEmpty()) }

    Column(modifier = Modifier.fillMaxSize()) {
        if (writableSources.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "共 ${playlists.size} 个歌单",
                    color = SaltTheme.colors.subText,
                    style = SaltTheme.textStyles.sub
                )
                FilterPill(
                    label = "+ 新建在线歌单",
                    selected = true,
                    onClick = {
                        newName = ""
                        selectedSourceId = writableSources.first().first
                        showCreateDialog = true
                    }
                )
            }
        }

        if (playlists.isEmpty()) {
            EmptyLibraryCard(
                title = "暂无歌单",
                subtitle = "连接 Navidrome 或 Jellyfin 服务器后会自动同步在线歌单，也支持直接新建歌单",
                showAddServerAction = showAddServerAction,
                onAddServer = onAddServer
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 8.dp)
            ) {
                itemsIndexed(playlists, key = { _, p -> p.id }) { index, playlist ->
                    Column(
                        modifier = Modifier
                            .padding(horizontal = 12.dp)
                            .background(SaltTheme.colors.subBackground)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenPlaylist(playlist) }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CoverArt(
                                url = playlist.coverArtUrl,
                                contentDescription = playlist.name,
                                cornerRadius = 8.dp,
                                modifier = Modifier.size(48.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = playlist.name,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${playlist.songCount} 首歌曲",
                                    color = SaltTheme.colors.subText,
                                    style = SaltTheme.textStyles.sub
                                )
                            }
                            SourceChipBadge(
                                sourceType = playlist.sourceType,
                                label = playlist.sourceName
                            )
                        }
                        if (index < playlists.lastIndex) {
                            ItemDivider(startIndent = 74.dp)
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            containerColor = SaltTheme.colors.subBackground,
            title = { Text("新建 Navidrome 歌单", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (writableSources.size > 1) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(writableSources) { (id, label) ->
                                FilterPill(
                                    label = label,
                                    selected = selectedSourceId == id,
                                    onClick = { selectedSourceId = id }
                                )
                            }
                        }
                    }
                    ItemEdit(
                        text = newName,
                        onChange = { newName = it },
                        hint = "输入歌单名称"
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (newName.isNotBlank() && selectedSourceId.isNotBlank()) {
                            onCreatePlaylist(selectedSourceId, newName.trim())
                            showCreateDialog = false
                        }
                    }
                ) {
                    Text("创建", color = SaltTheme.colors.highlight)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) {
                    Text("取消", color = SaltTheme.colors.subText)
                }
            }
        )
    }
}

@Composable
private fun EmptyLibraryCard(
    title: String,
    subtitle: String,
    showAddServerAction: Boolean = true,
    onAddServer: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        RoundedColumn(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Rounded.CloudQueue,
                    contentDescription = null,
                    tint = SaltTheme.colors.highlight,
                    modifier = Modifier.size(44.dp)
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = title,
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = subtitle,
                    color = SaltTheme.colors.subText,
                    style = SaltTheme.textStyles.sub
                )
                if (showAddServerAction) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = onAddServer,
                        text = "添加远程音乐服务器",
                        type = ButtonType.Highlight,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}
