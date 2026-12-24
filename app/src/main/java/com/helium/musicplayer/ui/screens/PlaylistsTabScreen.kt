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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.helium.musicplayer.core.model.Playlist
import com.helium.musicplayer.data.MixKind
import com.helium.musicplayer.ui.components.CoverArt
import com.helium.musicplayer.ui.components.FilterPill
import com.helium.musicplayer.ui.components.SourceChipBadge
import com.moriafly.salt.ui.ItemDivider
import com.moriafly.salt.ui.ItemEdit
import com.moriafly.salt.ui.ItemOuterTitle
import com.moriafly.salt.ui.SaltTheme
import com.moriafly.salt.ui.Text
import com.moriafly.salt.ui.UnstableSaltUiApi

@OptIn(UnstableSaltUiApi::class)
@Composable
fun PlaylistsTabScreen(
    playlists: List<Playlist>,
    writableSources: List<Pair<String, String>>,
    hasDeepSeekConfigured: Boolean,
    onOpenSearch: () -> Unit = {},
    onOpenPlaylist: (Playlist) -> Unit,
    onCreatePlaylist: (String, String) -> Unit,
    onPlayMix: (MixKind) -> Unit,
    onOpenAiPlaylist: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showCreateDialog by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var selectedSourceId by remember(writableSources) { mutableStateOf(writableSources.firstOrNull()?.first.orEmpty()) }

    val cardShape = RoundedCornerShape(8.dp)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SaltTheme.colors.background)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("歌单", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = "${playlists.size} 个在线歌单 · 4 个智能混音 · DeepSeek AI",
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
            if (writableSources.isNotEmpty()) {
                IconButton(
                    onClick = {
                        newName = ""
                        selectedSourceId = writableSources.first().first
                        showCreateDialog = true
                    }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "新建歌单",
                        tint = SaltTheme.colors.text
                    )
                }
            }
            IconButton(onClick = onRefresh) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "刷新",
                    tint = SaltTheme.colors.text
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 20.dp)
        ) {
            item { ItemOuterTitle(text = "智能混音与 AI 策展") }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        Column(
                            modifier = Modifier
                                .width(152.dp)
                                .clip(cardShape)
                                .background(SaltTheme.colors.highlight.copy(alpha = 0.12f))
                                .border(1.dp, SaltTheme.colors.highlight.copy(alpha = 0.55f), cardShape)
                                .clickable(onClick = onOpenAiPlaylist)
                                .padding(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = SaltTheme.colors.highlight,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "AI 智能歌单",
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                color = SaltTheme.colors.highlight
                            )
                            Text(
                                text = if (hasDeepSeekConfigured) "DeepSeek 按常听/场景生成" else "点击配置 DeepSeek API",
                                color = SaltTheme.colors.subText,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    items(MixKind.entries) { kind ->
                        Column(
                            modifier = Modifier
                                .width(136.dp)
                                .clip(cardShape)
                                .background(SaltTheme.colors.subBackground)
                                .border(Dp.Hairline, SaltTheme.colors.stroke, cardShape)
                                .clickable { onPlayMix(kind) }
                                .padding(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = SaltTheme.colors.highlight,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(kind.title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(
                                kind.subtitle,
                                color = SaltTheme.colors.subText,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            item { ItemOuterTitle(text = "在线歌单 (${playlists.size})") }

            if (playlists.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                contentDescription = null,
                                tint = SaltTheme.colors.subText,
                                modifier = Modifier.size(36.dp)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "暂无在线歌单，点击右上角 + 可直接在 Navidrome 新建",
                                color = SaltTheme.colors.subText,
                                style = SaltTheme.textStyles.sub
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(playlists, key = { _, p -> p.id }) { index, playlist ->
                    Column(
                        modifier = Modifier
                            .padding(horizontal = 14.dp)
                            .background(SaltTheme.colors.subBackground)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenPlaylist(playlist) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CoverArt(
                                url = playlist.coverArtUrl,
                                cacheKey = playlist.coverArtKey?.let { "cover:${playlist.sourceId}:$it" },
                                contentDescription = playlist.name,
                                cornerRadius = 6.dp,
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
                            ItemDivider(startIndent = 72.dp)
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
            shape = cardShape,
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
