package com.helium.musicplayer.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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

@OptIn(UnstableSaltUiApi::class)
@Composable
fun SearchScreen(
    state: SearchUiState,
    currentTrackId: String?,
    activeDownloads: Map<String, Float>,
    onBack: () -> Unit = {},
    onQueryChange: (String) -> Unit,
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
            ItemEdit(
                text = state.query,
                onChange = onQueryChange,
                hint = "搜索本地、Navidrome、Jellyfin、WebDAV 中的音乐",
                actionContent = if (state.query.isNotEmpty()) {
                    {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(
                                imageVector = Icons.Rounded.Clear,
                                contentDescription = "清除",
                                tint = SaltTheme.colors.subText
                            )
                        }
                    }
                } else null
            )
        }

        when {
            state.isSearching -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = SaltTheme.colors.highlight)
                }
            }

            state.query.isBlank() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "输入关键词，同时检索本地与全部远程音乐源",
                        color = SaltTheme.colors.subText,
                        style = SaltTheme.textStyles.sub
                    )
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
                    contentPadding = PaddingValues(bottom = 24.dp)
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
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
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
