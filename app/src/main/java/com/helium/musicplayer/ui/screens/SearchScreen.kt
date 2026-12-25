package com.helium.musicplayer.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.helium.musicplayer.core.model.Album
import com.helium.musicplayer.core.model.Artist
import com.helium.musicplayer.core.model.Track
import com.helium.musicplayer.ui.SearchUiState
import com.helium.musicplayer.ui.components.CoverArt
import com.helium.musicplayer.ui.components.TrackRow
import com.moriafly.salt.ui.ItemDivider
import com.moriafly.salt.ui.ItemEdit
import com.moriafly.salt.ui.ItemOuterTitle
import com.moriafly.salt.ui.RoundedColumn
import com.moriafly.salt.ui.SaltTheme
import com.moriafly.salt.ui.Text
import com.moriafly.salt.ui.TitleBar
import com.moriafly.salt.ui.UnstableSaltUiApi

@OptIn(UnstableSaltUiApi::class, ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    state: SearchUiState,
    searchHistory: List<String> = emptyList(),
    artistAvatarMap: Map<String, String> = emptyMap(),
    currentTrackId: String?,
    isPlaying: Boolean = false,
    activeDownloads: Map<String, Float>,
    onBack: () -> Unit = {},
    onQueryChange: (String) -> Unit,
    onRemoveHistory: (String) -> Unit = {},
    onClearHistory: () -> Unit = {},
    onPlayTracks: (List<Track>, Int) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onDownloadOffline: (Track) -> Unit,
    onDeleteOffline: (String) -> Unit,
    onShowSpecs: (Track) -> Unit,
    onToggleStar: (Track) -> Unit,
    onOpenAlbum: (Album) -> Unit,
    onOpenArtist: (Artist) -> Unit,
    modifier: Modifier = Modifier
) {
    val focusRequester = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
    val keyboardController = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current

    androidx.compose.runtime.LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(90L)
        runCatching {
            focusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SaltTheme.colors.background)
    ) {
        TitleBar(
            onBack = onBack,
            text = "搜索",
            showBackBtn = true
        )

        RoundedColumn {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    if (state.query.isEmpty()) {
                        Text(
                            text = "搜索歌名/歌手/专辑，支持拼音首字母（如 zjl）",
                            color = SaltTheme.colors.subText,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    androidx.compose.foundation.text.BasicTextField(
                        value = state.query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = androidx.compose.ui.text.TextStyle(
                            color = SaltTheme.colors.text,
                            fontSize = 15.sp
                        ),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(SaltTheme.colors.highlight),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            imeAction = androidx.compose.ui.text.input.ImeAction.Search
                        ),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                            onSearch = { keyboardController?.hide() }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                    )
                }
                if (state.query.isNotEmpty()) {
                    IconButton(
                        onClick = { onQueryChange("") },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Clear,
                            contentDescription = "清除",
                            tint = SaltTheme.colors.subText,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        when {
            state.isSearching -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = SaltTheme.colors.highlight)
                }
            }

            state.query.isBlank() -> {
                if (searchHistory.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "最近搜索",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp
                            )
                            Text(
                                text = "清空",
                                color = SaltTheme.colors.subText,
                                fontSize = 12.sp,
                                modifier = Modifier
                                    .clickable(onClick = onClearHistory)
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        val chipShape = RoundedCornerShape(6.dp)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            searchHistory.forEach { keyword ->
                                Row(
                                    modifier = Modifier
                                        .clip(chipShape)
                                        .background(SaltTheme.colors.subBackground)
                                        .border(Dp.Hairline, SaltTheme.colors.stroke, chipShape)
                                        .clickable { onQueryChange(keyword) }
                                        .padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.History,
                                        contentDescription = null,
                                        tint = SaltTheme.colors.subText,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = keyword,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "删除记录",
                                        tint = SaltTheme.colors.subText,
                                        modifier = Modifier
                                            .size(15.dp)
                                            .clickable { onRemoveHistory(keyword) }
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "提示：本地与已加载曲库均支持中文拼音首字母瞬间检索（例如输入 zjl 搜周杰伦）",
                            color = SaltTheme.colors.subText,
                            style = SaltTheme.textStyles.sub
                        )
                    }
                } else {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = "输入关键词或拼音首字母（如 zjl），检索本地与全部远程音乐源",
                            color = SaltTheme.colors.subText,
                            style = SaltTheme.textStyles.sub
                        )
                    }
                }
            }

            state.result.tracks.isEmpty() && state.result.albums.isEmpty() && state.result.artists.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "未找到与“${state.query}”相关的内容",
                        color = SaltTheme.colors.subText,
                        style = SaltTheme.textStyles.sub
                    )
                }
            }

            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 96.dp)
                ) {
                    if (state.result.tracks.isNotEmpty()) {
                        item { ItemOuterTitle(text = "歌曲 (${state.result.tracks.size})") }
                        itemsIndexed(state.result.tracks, key = { _, t -> "s_t_${t.id}" }) { index, track ->
                            Column(
                                modifier = Modifier
                                    .padding(horizontal = 12.dp)
                                    .background(SaltTheme.colors.subBackground)
                            ) {
                                TrackRow(
                                    track = track,
                                    isCurrent = track.id == currentTrackId,
                                    isPlaying = isPlaying,
                                    downloadProgress = activeDownloads[track.id],
                                    onClick = { onPlayTracks(state.result.tracks, index) },
                                    onToggleStar = { onToggleStar(track) },
                                    onPlayNext = { onPlayNext(track) },
                                    onAddToQueue = { onAddToQueue(track) },
                                    onAddToPlaylist = { onAddToPlaylist(track) },
                                    onDownloadOffline = { onDownloadOffline(track) },
                                    onDeleteOffline = { onDeleteOffline(track.id) },
                                    onShowSpecs = { onShowSpecs(track) }
                                )
                                if (index < state.result.tracks.lastIndex) {
                                    ItemDivider(startIndent = 72.dp)
                                }
                            }
                        }
                    }

                    if (state.result.albums.isNotEmpty()) {
                        item { ItemOuterTitle(text = "专辑 (${state.result.albums.size})") }
                        itemsIndexed(state.result.albums, key = { _, a -> "s_a_${a.id}" }) { index, album ->
                            Column(
                                modifier = Modifier
                                    .padding(horizontal = 12.dp)
                                    .background(SaltTheme.colors.subBackground)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onOpenAlbum(album) }
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    CoverArt(
                                        url = album.coverArtUrl,
                                        contentDescription = album.title,
                                        cornerRadius = 8.dp,
                                        isAlbumPlaceholder = true,
                                        modifier = Modifier.size(46.dp)
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = album.title,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${album.artist} · ${album.sourceName}",
                                            color = SaltTheme.colors.subText,
                                            style = SaltTheme.textStyles.sub,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                if (index < state.result.albums.lastIndex) {
                                    ItemDivider(startIndent = 72.dp)
                                }
                            }
                        }
                    }

                    if (state.result.artists.isNotEmpty()) {
                        item { ItemOuterTitle(text = "歌手 (${state.result.artists.size})") }
                        itemsIndexed(state.result.artists, key = { _, ar -> "s_ar_${ar.id}" }) { index, artist ->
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
                                    val avatarUrl = artistAvatarMap[artist.name.trim().lowercase()]
                                        ?: artist.coverArtUrl?.takeIf { it.isNotBlank() }
                                    if (!avatarUrl.isNullOrBlank()) {
                                        CoverArt(
                                            url = avatarUrl,
                                            cacheKey = "artist_avatar:${artist.name.trim().lowercase()}",
                                            contentDescription = artist.name,
                                            cornerRadius = 20.dp,
                                            modifier = Modifier.size(40.dp)
                                        )
                                        Spacer(modifier = Modifier.width(12.dp))
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = artist.name,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Text(
                                            text = "${artist.albumCount} 张专辑 · ${artist.sourceName}",
                                            color = SaltTheme.colors.subText,
                                            style = SaltTheme.textStyles.sub
                                        )
                                    }
                                }
                                if (index < state.result.artists.lastIndex) {
                                    ItemDivider()
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
