package com.helium.musicplayer.ui.screens

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.HeartBroken
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.helium.musicplayer.core.model.Album
import com.helium.musicplayer.core.model.Artist
import com.helium.musicplayer.core.model.Playlist
import com.helium.musicplayer.core.model.Track
import com.helium.musicplayer.data.AppPreferences
import com.helium.musicplayer.data.ListeningStatsSummary
import com.helium.musicplayer.data.MixKind
import com.helium.musicplayer.data.RecentShortcut
import com.helium.musicplayer.data.SmartRediscoveryBuckets
import com.helium.musicplayer.ui.LibraryTab
import com.helium.musicplayer.ui.LibraryUiState
import com.helium.musicplayer.ui.components.CoverArt
import com.helium.musicplayer.ui.components.TrackRow
import com.moriafly.salt.ui.ItemDivider
import com.moriafly.salt.ui.SaltTheme
import com.moriafly.salt.ui.Text
import java.net.URI
import java.time.LocalTime

data class HomeDashboardUiState(
    val buckets: SmartRediscoveryBuckets = SmartRediscoveryBuckets(),
    val stats: ListeningStatsSummary = ListeningStatsSummary(),
    val recentShortcuts: List<RecentShortcut> = emptyList(),
    val statsWindowDays: Int = 7
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    preferences: AppPreferences,
    libraryState: LibraryUiState,
    dashboardState: HomeDashboardUiState,
    aiInsightState: com.helium.musicplayer.ui.AiInsightUiState,
    moodTagBuckets: Map<String, List<Track>> = emptyMap(),
    taggedTrackCount: Int = 0,
    isTaggingMoods: Boolean = false,
    moodTagProgressText: String? = null,
    moodTagError: String? = null,
    currentTrackId: String?,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onRefresh: () -> Unit,
    onToggleOfflineMode: (Boolean) -> Unit = {},
    onNavigateLibraryTab: (LibraryTab) -> Unit,
    onNavigatePlaylistsTab: () -> Unit,
    onPlayMix: (MixKind) -> Unit,
    onOpenAiPlaylist: () -> Unit,
    onGenerateAiInsight: () -> Unit,
    onTagMoods: () -> Unit = {},
    onOpenMonthlyReport: () -> Unit = {},
    onSaveBucketAsPlaylist: (title: String, tracks: List<Track>) -> Unit = { _, _ -> },
    onPlayTracks: (List<Track>, Int) -> Unit,
    onToggleStar: (Track) -> Unit,
    onOpenAlbum: (Album) -> Unit,
    onOpenArtist: (Artist) -> Unit,
    onOpenPlaylist: (Playlist) -> Unit,
    onSelectStatsWindow: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var arrivalMode by remember { mutableStateOf(0) } // 0 = 入库, 1 = 收藏
    var inspectedBucket by remember { mutableStateOf<Pair<String, List<Track>>?>(null) }
    var showAiLogDialog by remember { mutableStateOf(false) }

    val enabledServers = preferences.servers.filter { it.enabled }
    val primaryServer = enabledServers.firstOrNull { it.id == preferences.selectedSourceFilter }
        ?: enabledServers.firstOrNull()
    val serverHostLabel = remember(primaryServer, preferences.offlineModeEnabled) {
        if (preferences.offlineModeEnabled) {
            "纯离线曲库"
        } else {
            primaryServer?.baseUrl?.let { raw ->
                runCatching { URI(raw).host }.getOrNull()?.takeIf { it.isNotBlank() } ?: primaryServer.name
            } ?: "本地曲库"
        }
    }

    val hour = remember { LocalTime.now().hour }
    val greeting = when (hour) {
        in 5..10 -> "早上好"
        in 11..13 -> "中午好"
        in 14..17 -> "下午好"
        in 18..22 -> "晚上好"
        else -> "夜深了"
    }
    val displayUsername = primaryServer?.username?.trim()?.takeIf { it.isNotBlank() }
    val heroGreeting = if (displayUsername != null) "$greeting，$displayUsername" else greeting

    val cardShape = RoundedCornerShape(8.dp)
    val smallShape = RoundedCornerShape(6.dp)

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(SaltTheme.colors.background),
        contentPadding = PaddingValues(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Top Header Bar with live connection/offline status badge & quick actions
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "音乐",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.width(8.dp))
                val isOffline = preferences.offlineModeEnabled
                val isConnected = !isOffline && enabledServers.isNotEmpty() && libraryState.errors.isEmpty()
                val statusBg = when {
                    isOffline -> SaltTheme.colors.highlight.copy(alpha = 0.16f)
                    isConnected -> Color(0xFF2E7D32).copy(alpha = 0.14f)
                    else -> SaltTheme.colors.subText.copy(alpha = 0.12f)
                }
                val statusFg = when {
                    isOffline -> SaltTheme.colors.highlight
                    isConnected -> Color(0xFF2E7D32)
                    else -> SaltTheme.colors.subText
                }
                Row(
                    modifier = Modifier
                        .clip(smallShape)
                        .background(statusBg)
                        .clickable {
                            if (isOffline) onToggleOfflineMode(false) else onOpenSettings()
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = if (isConnected) Icons.Rounded.CloudDone else Icons.Rounded.CloudOff,
                        contentDescription = null,
                        tint = statusFg,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = when {
                            isOffline -> "离线模式 · 点此退出"
                            enabledServers.isEmpty() -> "仅本地"
                            libraryState.errors.isNotEmpty() -> "连接异常"
                            else -> "已连接"
                        },
                        color = statusFg,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                Spacer(modifier = Modifier.weight(1f))

                IconButton(onClick = onOpenSearch) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = "搜索",
                        tint = SaltTheme.colors.text
                    )
                }
                IconButton(onClick = onRefresh) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "刷新",
                        tint = SaltTheme.colors.text
                    )
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = "设置",
                        tint = SaltTheme.colors.text
                    )
                }
            }
        }

        // 2. Hero Overview Card (subtle 8dp corner, warm gradient + 4 crisp stat blocks)
        item {
            val accent = SaltTheme.colors.highlight
            val heroBrush = Brush.linearGradient(
                colors = listOf(
                    accent.copy(alpha = 0.94f),
                    accent.copy(alpha = 0.72f)
                )
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp)
                    .clip(cardShape)
                    .background(heroBrush)
                    .padding(14.dp)
            ) {
                Text(
                    text = heroGreeting,
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HeroStatBlock(
                        count = libraryState.displayTrackCount,
                        label = "曲目",
                        accent = Color(0xFF6B5A14),
                        onClick = { onNavigateLibraryTab(LibraryTab.TRACKS) },
                        modifier = Modifier.weight(1f)
                    )
                    HeroStatBlock(
                        count = libraryState.displayAlbumCount,
                        label = "专辑",
                        accent = Color(0xFFB33A2B),
                        onClick = { onNavigateLibraryTab(LibraryTab.ALBUMS) },
                        modifier = Modifier.weight(1f)
                    )
                    HeroStatBlock(
                        count = libraryState.displayArtistCount,
                        label = "歌手",
                        accent = Color(0xFF7D6515),
                        onClick = { onNavigateLibraryTab(LibraryTab.ARTISTS) },
                        modifier = Modifier.weight(1f)
                    )
                    HeroStatBlock(
                        count = libraryState.displayPlaylistCount,
                        label = "歌单",
                        accent = Color(0xFF4F5D3A),
                        onClick = onNavigatePlaylistsTab,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // 3. Mixes ("混音 · 每次重新采样")
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(title = "混音", subtitle = "每次重新采样")
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        Row(
                            modifier = Modifier
                                .clip(smallShape)
                                .background(SaltTheme.colors.highlight.copy(alpha = 0.14f))
                                .border(1.dp, SaltTheme.colors.highlight.copy(alpha = 0.6f), smallShape)
                                .clickable(onClick = onOpenAiPlaylist)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(SaltTheme.colors.highlight),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = SaltTheme.colors.onHighlight,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Text(
                                text = "AI 歌单",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = SaltTheme.colors.highlight
                            )
                        }
                    }
                    val itemsData = listOf(
                        Triple(MixKind.FREQUENT_HITS, Icons.Rounded.LocalFireDepartment, Color(0xFF8A731F)),
                        Triple(MixKind.FAVORITE_MIX, Icons.Rounded.Favorite, Color(0xFFB82B36)),
                        Triple(MixKind.RECENT_MIX, Icons.Rounded.AutoAwesome, Color(0xFF3E6B52)),
                        Triple(MixKind.RANDOM_ROAM, Icons.Rounded.Shuffle, Color(0xFF5D6B9E))
                    )
                    items(itemsData) { (kind, icon, color) ->
                        Row(
                            modifier = Modifier
                                .clip(smallShape)
                                .background(SaltTheme.colors.subBackground)
                                .border(Dp.Hairline, SaltTheme.colors.stroke, smallShape)
                                .clickable { onPlayMix(kind) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(color),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Text(
                                text = kind.title,
                                fontWeight = FontWeight.Medium,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }
        }

        // 3.5 Scene Radio ("场景电台 · 按心情与场景一键开听")
        if (preferences.showHomeMoodRadio) {
            item {
                val totalKnown = libraryState.tracks.size.coerceAtLeast(taggedTrackCount)
                val progressFraction = if (totalKnown > 0) {
                    (taggedTrackCount.toFloat() / totalKnown.toFloat()).coerceIn(0f, 1f)
                } else 0f

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "场景电台",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (taggedTrackCount > 0) {
                                    "已智能归类 $taggedTrackCount / $totalKnown 首 · 曲库筛选也已联动"
                                } else {
                                    "按心情与场景一键开听 · 离线秒开"
                                },
                                color = SaltTheme.colors.subText,
                                fontSize = 11.sp
                            )
                        }
                        val remainingCount = (totalKnown - taggedTrackCount).coerceAtLeast(0)
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(
                                    if (isTaggingMoods) Color(0xFFE53935).copy(alpha = 0.14f)
                                    else SaltTheme.colors.highlight.copy(alpha = 0.14f)
                                )
                                .clickable {
                                    if (isTaggingMoods) {
                                        onTagMoods()
                                    } else if (preferences.hasDeepSeekConfigured) {
                                        onTagMoods()
                                    } else {
                                        onOpenSettings()
                                    }
                                }
                                .padding(horizontal = 9.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = when {
                                    isTaggingMoods -> moodTagProgressText ?: "归类中 · 点此停止"
                                    taggedTrackCount == 0 -> "一键全量分类"
                                    remainingCount > 0 -> "继续分类 (剩 $remainingCount 首)"
                                    else -> "已完成"
                                },
                                color = if (isTaggingMoods) Color(0xFFE53935) else SaltTheme.colors.highlight,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    if (!moodTagError.isNullOrBlank()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp)
                                .clip(cardShape)
                                .background(Color(0xFFE53935).copy(alpha = 0.08f))
                                .border(Dp.Hairline, Color(0xFFE53935).copy(alpha = 0.35f), cardShape)
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "场景分类失败：$moodTagError",
                                color = SaltTheme.colors.text,
                                fontSize = 12.sp
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "查看诊断日志",
                                    color = SaltTheme.colors.highlight,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(SaltTheme.colors.highlight.copy(alpha = 0.14f))
                                        .clickable { showAiLogDialog = true }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }

                    if (moodTagBuckets.isEmpty()) {
                        // Clear onboarding card explaining what AI categorization does and how to use it
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp)
                                .clip(cardShape)
                                .background(SaltTheme.colors.subBackground)
                                .border(Dp.Hairline, SaltTheme.colors.stroke, cardShape)
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "让 AI 帮你的曲库自动分好场景电台",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp
                            )
                            Text(
                                text = "点击「开始分类」后，DeepSeek 会把曲库按 深夜 / 通勤 / 治愈 / 专注 / 复古 / 器乐 / 高燃 归类并永久存在本地。之后首页可一键随机连播，曲库页也可直接按场景筛选。",
                                color = SaltTheme.colors.subText,
                                fontSize = 11.sp
                            )
                        }
                    } else {
                        // Subtle progress bar showing categorization coverage
                        if (taggedTrackCount < totalKnown) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp)
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(SaltTheme.colors.stroke)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(progressFraction)
                                        .height(3.dp)
                                        .background(SaltTheme.colors.highlight)
                                )
                            }
                        }

                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(moodTagBuckets.entries.toList(), key = { "mood_${it.key}" }) { (tag, tracks) ->
                                val sampleCover = tracks.firstOrNull { !it.coverArtUrl.isNullOrBlank() }
                                val moodEmoji = when (tag) {
                                    "深夜" -> "🌙"
                                    "通勤" -> "🚇"
                                    "治愈" -> "🌿"
                                    "专注" -> "☕"
                                    "复古" -> "📼"
                                    "器乐" -> "🎹"
                                    "高燃" -> "⚡"
                                    else -> "🎵"
                                }
                                Row(
                                    modifier = Modifier
                                        .width(172.dp)
                                        .clip(cardShape)
                                        .background(SaltTheme.colors.subBackground)
                                        .border(Dp.Hairline, SaltTheme.colors.stroke, cardShape)
                                        .clickable { inspectedBucket = "$moodEmoji $tag 电台" to tracks }
                                        .padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CoverArt(
                                        url = sampleCover?.coverArtUrl,
                                        cacheKey = sampleCover?.coverArtKey?.let { "cover:${sampleCover.sourceId}:$it" },
                                        contentDescription = tag,
                                        cornerRadius = 6.dp,
                                        modifier = Modifier.size(40.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "$moodEmoji $tag",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${tracks.size} 首 · 点▶连播",
                                            fontSize = 10.sp,
                                            color = SaltTheme.colors.subText,
                                            maxLines = 1
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(SaltTheme.colors.highlight)
                                            .clickable {
                                                if (tracks.isNotEmpty()) onPlayTracks(tracks.shuffled(), 0)
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.PlayArrow,
                                            contentDescription = "连播 $tag 电台",
                                            tint = SaltTheme.colors.onHighlight,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. Smart Rediscovery ("拾遗 · 从曲库和 60 天的播放记录里") 2x2 Grid
        item {
            val buckets = dashboardState.buckets
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(title = "拾遗", subtitle = "从曲库和 60 天的播放记录里")
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        RediscoveryCard(
                            icon = Icons.Rounded.NewReleases,
                            iconTint = Color(0xFF4A6B5D),
                            count = buckets.unheardNew.size,
                            title = "没听过的新歌",
                            subtitle = "近 30 天入库、一次没放",
                            onPlay = {
                                if (buckets.unheardNew.isNotEmpty()) onPlayTracks(buckets.unheardNew.shuffled(), 0)
                            },
                            onOpen = { inspectedBucket = "没听过的新歌" to buckets.unheardNew },
                            modifier = Modifier.weight(1f)
                        )
                        RediscoveryCard(
                            icon = Icons.Rounded.HeartBroken,
                            iconTint = Color(0xFFB54E5A),
                            count = buckets.forgottenFavorites.size,
                            title = "冷落的收藏",
                            subtitle = "收藏了、60 天没放",
                            onPlay = {
                                if (buckets.forgottenFavorites.isNotEmpty()) {
                                    onPlayTracks(buckets.forgottenFavorites.shuffled(), 0)
                                }
                            },
                            onOpen = { inspectedBucket = "冷落的收藏" to buckets.forgottenFavorites },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        RediscoveryCard(
                            icon = Icons.Rounded.History,
                            iconTint = Color(0xFF8A731F),
                            count = buckets.nostalgicOldies.size,
                            title = "久违的老歌",
                            subtitle = "放过 5 次以上、60 天没放",
                            onPlay = {
                                if (buckets.nostalgicOldies.isNotEmpty()) {
                                    onPlayTracks(buckets.nostalgicOldies.shuffled(), 0)
                                }
                            },
                            onOpen = { inspectedBucket = "久违的老歌" to buckets.nostalgicOldies },
                            modifier = Modifier.weight(1f)
                        )
                        RediscoveryCard(
                            icon = Icons.Rounded.Favorite,
                            iconTint = Color(0xFF6B5B45),
                            count = buckets.frequentUnstarred.size,
                            title = "常听但没收藏",
                            subtitle = "60 天里放了 5 次以上",
                            onPlay = { inspectedBucket = "常听但没收藏" to buckets.frequentUnstarred },
                            onOpen = { inspectedBucket = "常听但没收藏" to buckets.frequentUnstarred },
                            showChevronInsteadOfPlay = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // 5. Recent Shortcuts ("最近播放") 2-column compact cards
        if (dashboardState.recentShortcuts.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionHeader(
                        title = "最近播放",
                        actionText = "全部",
                        onActionClick = { onNavigateLibraryTab(LibraryTab.TRACKS) }
                    )
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        dashboardState.recentShortcuts.chunked(2).forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                pair.forEach { shortcut ->
                                    RecentShortcutCard(
                                        shortcut = shortcut,
                                        onClick = {
                                            when (shortcut) {
                                                is RecentShortcut.ArtistShortcut -> onOpenArtist(shortcut.artist)
                                                is RecentShortcut.AlbumShortcut -> onOpenAlbum(shortcut.album)
                                                is RecentShortcut.PlaylistShortcut -> onOpenPlaylist(shortcut.playlist)
                                                is RecentShortcut.SmartBucketShortcut -> {
                                                    if (shortcut.tracks.isNotEmpty()) {
                                                        onPlayTracks(shortcut.tracks.shuffled(), 0)
                                                    }
                                                }
                                            }
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (pair.size == 1) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }

        // 6. Newly Arrived / Starred Horizontal Cover Cards ("新到的 · 入库 / 收藏")
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "新到的",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    // Compact segmented toggle (入库 / 收藏)
                    Row(
                        modifier = Modifier
                            .clip(smallShape)
                            .background(SaltTheme.colors.subBackground)
                            .border(Dp.Hairline, SaltTheme.colors.stroke, smallShape)
                            .padding(2.dp)
                    ) {
                        listOf("入库", "收藏").forEachIndexed { idx, label ->
                            val selected = arrivalMode == idx
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (selected) SaltTheme.colors.highlight else Color.Transparent)
                                    .clickable { arrivalMode = idx }
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = label,
                                    color = if (selected) SaltTheme.colors.onHighlight else SaltTheme.colors.subText,
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "全部 >",
                        color = SaltTheme.colors.subText,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .clickable {
                                onNavigateLibraryTab(if (arrivalMode == 0) LibraryTab.ALBUMS else LibraryTab.STARRED)
                            }
                            .padding(vertical = 4.dp)
                    )
                }

                if (arrivalMode == 0) {
                    val newestAlbums = libraryState.albums.take(12)
                    val newestTracks = libraryState.tracks.take(12)
                    if (newestAlbums.isNotEmpty() || newestTracks.isNotEmpty()) {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(newestTracks.take(4), key = { "new_t_${it.id}" }) { track ->
                                ArrivalCoverCard(
                                    badge = "单曲",
                                    title = track.title,
                                    subtitle = track.artist,
                                    coverUrl = track.coverArtUrl,
                                    cacheKey = track.coverArtKey?.let { "cover:${track.sourceId}:$it" },
                                    onClick = { onPlayTracks(listOf(track), 0) }
                                )
                            }
                            items(newestAlbums.take(8), key = { "new_a_${it.id}" }) { album ->
                                ArrivalCoverCard(
                                    badge = "专辑",
                                    title = album.title,
                                    subtitle = album.artist,
                                    coverUrl = album.coverArtUrl,
                                    cacheKey = album.coverArtKey?.let { "cover:${album.sourceId}:$it" },
                                    onClick = { onOpenAlbum(album) }
                                )
                            }
                        }
                    }
                } else {
                    val favs = libraryState.starredTracks.take(12)
                    if (favs.isEmpty()) {
                        Text(
                            text = "还没有收藏的歌曲，点击红心即可加入",
                            color = SaltTheme.colors.subText,
                            style = SaltTheme.textStyles.sub,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                    } else {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(favs, key = { "fav_t_${it.id}" }) { track ->
                                ArrivalCoverCard(
                                    badge = "收藏",
                                    title = track.title,
                                    subtitle = track.artist,
                                    coverUrl = track.coverArtUrl,
                                    cacheKey = track.coverArtKey?.let { "cover:${track.sourceId}:$it" },
                                    onClick = { onPlayTracks(favs, favs.indexOf(track).coerceAtLeast(0)) }
                                )
                            }
                        }
                    }
                }
            }
        }

        // 7. Listening Statistics Card ("听歌统计" + 7d/30d dual curve chart + 6 tiles + insight)
        item {
            ListeningStatsCard(
                stats = dashboardState.stats,
                windowDays = dashboardState.statsWindowDays,
                aiInsightState = aiInsightState,
                hasDeepSeekConfigured = preferences.hasDeepSeekConfigured,
                onSelectWindow = onSelectStatsWindow,
                onGenerateAiInsight = onGenerateAiInsight,
                onOpenMonthlyReport = onOpenMonthlyReport,
                onOpenSettings = onOpenSettings,
                modifier = Modifier.padding(horizontal = 14.dp)
            )
        }
    }

    // Smart bucket bottom sheet inspection
    if (showAiLogDialog) {
        com.helium.musicplayer.ui.components.AiDiagnosticsLogDialog(
            onDismiss = { showAiLogDialog = false }
        )
    }

    inspectedBucket?.let { (bucketTitle, tracks) ->
        ModalBottomSheet(
            onDismissRequest = { inspectedBucket = null },
            containerColor = SaltTheme.colors.subBackground,
            shape = RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "$bucketTitle (${tracks.size} 首)",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                    if (tracks.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(SaltTheme.colors.background)
                                    .border(Dp.Hairline, SaltTheme.colors.stroke, RoundedCornerShape(6.dp))
                                    .clickable {
                                        onSaveBucketAsPlaylist(bucketTitle, tracks)
                                        inspectedBucket = null
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = "存为歌单",
                                    color = SaltTheme.colors.text,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(SaltTheme.colors.highlight)
                                    .clickable {
                                        onPlayTracks(tracks.shuffled(), 0)
                                        inspectedBucket = null
                                    }
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = "随机连播",
                                    color = SaltTheme.colors.onHighlight,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
                ItemDivider(startIndent = 0.dp)
                if (tracks.isEmpty()) {
                    Text(
                        text = "当前条件暂无符合的曲目，多听几首歌后会自动汇聚在这里",
                        color = SaltTheme.colors.subText,
                        style = SaltTheme.textStyles.sub,
                        modifier = Modifier.padding(20.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(360.dp)
                    ) {
                        items(tracks, key = { it.id }) { t ->
                            TrackRow(
                                track = t,
                                isCurrent = t.id == currentTrackId,
                                onClick = {
                                    onPlayTracks(tracks, tracks.indexOf(t).coerceAtLeast(0))
                                    inspectedBucket = null
                                },
                                onToggleStar = { onToggleStar(t) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroStatBlock(
    count: Int,
    label: String,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color.White.copy(alpha = 0.94f))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Text(
            text = count.toString(),
            color = accent,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
        Text(
            text = label,
            color = Color(0xFF6B6559),
            fontSize = 11.sp
        )
    }
}

@Composable
private fun SectionHeader(
    title: String,
    subtitle: String? = null,
    actionText: String? = null,
    onActionClick: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold
        )
        if (!subtitle.isNullOrBlank()) {
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = subtitle,
                color = SaltTheme.colors.subText,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
        }
        Spacer(modifier = Modifier.weight(1f))
        if (!actionText.isNullOrBlank() && onActionClick != null) {
            Text(
                text = "$actionText >",
                color = SaltTheme.colors.subText,
                fontSize = 12.sp,
                modifier = Modifier
                    .clickable(onClick = onActionClick)
                    .padding(vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun RediscoveryCard(
    icon: ImageVector,
    iconTint: Color,
    count: Int,
    title: String,
    subtitle: String,
    onPlay: () -> Unit,
    onOpen: () -> Unit,
    showChevronInsteadOfPlay: Boolean = false,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(8.dp)
    val muted = count == 0
    Column(
        modifier = modifier
            .clip(shape)
            .background(SaltTheme.colors.subBackground.copy(alpha = if (muted) 0.72f else 1f))
            .border(Dp.Hairline, SaltTheme.colors.stroke, shape)
            .clickable(onClick = onOpen)
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(iconTint.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(16.dp)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = count.toString(),
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
                color = if (muted) SaltTheme.colors.subText else SaltTheme.colors.text
            )
            Spacer(modifier = Modifier.width(3.dp))
            Text(
                text = "首",
                color = SaltTheme.colors.subText,
                fontSize = 11.sp
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    color = SaltTheme.colors.subText,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            if (showChevronInsteadOfPlay) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = "查看",
                    tint = SaltTheme.colors.subText,
                    modifier = Modifier.size(20.dp)
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(
                            if (muted) SaltTheme.colors.subText.copy(alpha = 0.25f)
                            else SaltTheme.colors.highlight
                        )
                        .clickable(enabled = !muted, onClick = onPlay),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "播放",
                        tint = Color.White,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun RecentShortcutCard(
    shortcut: RecentShortcut,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(SaltTheme.colors.subBackground)
            .border(Dp.Hairline, SaltTheme.colors.stroke, shape)
            .clickable(onClick = onClick)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CoverArt(
            url = shortcut.coverArtUrl,
            cacheKey = shortcut.coverArtKey,
            contentDescription = shortcut.title,
            cornerRadius = 6.dp,
            modifier = Modifier.size(38.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = shortcut.title,
                fontWeight = FontWeight.Medium,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = shortcut.subtitle,
                color = SaltTheme.colors.subText,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ArrivalCoverCard(
    badge: String,
    title: String,
    subtitle: String,
    coverUrl: String?,
    cacheKey: String?,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(126.dp)
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
        ) {
            CoverArt(
                url = coverUrl,
                cacheKey = cacheKey,
                contentDescription = title,
                cornerRadius = 8.dp,
                isAlbumPlaceholder = badge == "专辑",
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.Black.copy(alpha = 0.56f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = badge,
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(SaltTheme.colors.highlight),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "播放",
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = title,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = subtitle,
            color = SaltTheme.colors.subText,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ListeningStatsCard(
    stats: ListeningStatsSummary,
    windowDays: Int,
    aiInsightState: com.helium.musicplayer.ui.AiInsightUiState,
    hasDeepSeekConfigured: Boolean,
    onSelectWindow: (Int) -> Unit,
    onGenerateAiInsight: () -> Unit,
    onOpenMonthlyReport: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cardShape = RoundedCornerShape(8.dp)
    val smallShape = RoundedCornerShape(6.dp)
    val accent = SaltTheme.colors.highlight
    val mutedLine = SaltTheme.colors.subText.copy(alpha = 0.45f)
    val gridColor = SaltTheme.colors.stroke

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(SaltTheme.colors.subBackground)
            .border(Dp.Hairline, SaltTheme.colors.stroke, cardShape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header + 7d / 30d segmented switch
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(smallShape)
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.TrendingUp,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("听歌统计", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(
                    "每日播放首数 · 本地与远程曲库",
                    color = SaltTheme.colors.subText,
                    fontSize = 11.sp
                )
            }
            Row(
                modifier = Modifier
                    .clip(smallShape)
                    .background(SaltTheme.colors.background)
                    .border(Dp.Hairline, SaltTheme.colors.stroke, smallShape)
                    .padding(2.dp)
            ) {
                listOf(7 to "7天", 30 to "30天").forEach { (days, label) ->
                    val selected = windowDays == days
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (selected) accent else Color.Transparent)
                            .clickable { onSelectWindow(days) }
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = label,
                            color = if (selected) SaltTheme.colors.onHighlight else SaltTheme.colors.subText,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
            }
        }

        // Smooth Dual-Curve Line Chart
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(smallShape)
                .background(SaltTheme.colors.background.copy(alpha = 0.7f))
                .padding(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .width(12.dp)
                        .height(2.5.dp)
                        .background(accent)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = if (windowDays == 7) "本周" else "近30天",
                    fontSize = 10.sp,
                    color = SaltTheme.colors.subText
                )
                Spacer(modifier = Modifier.width(10.dp))
                Box(
                    modifier = Modifier
                        .width(12.dp)
                        .height(2.dp)
                        .background(mutedLine)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = if (windowDays == 7) "上周" else "前30天",
                    fontSize = 10.sp,
                    color = SaltTheme.colors.subText
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            val curData = stats.currentDailyCounts.ifEmpty { List(7) { 0 } }
            val prevData = stats.previousDailyCounts.ifEmpty { List(curData.size) { 0 } }
            val maxVal = maxOf(
                curData.maxOrNull() ?: 0,
                prevData.maxOrNull() ?: 0,
                4
            ).toFloat()

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(110.dp)
            ) {
                val w = size.width
                val h = size.height
                val topPad = 8.dp.toPx()
                val bottomPad = 6.dp.toPx()
                val usableH = (h - topPad - bottomPad).coerceAtLeast(1f)

                // 3 horizontal dashed grid lines
                for (i in 0..2) {
                    val y = topPad + usableH * (i / 2f)
                    drawLine(
                        color = gridColor,
                        start = Offset(0f, y),
                        end = Offset(w, y),
                        strokeWidth = 1.dp.toPx()
                    )
                }

                fun pointsFor(values: List<Int>): List<Offset> {
                    if (values.size <= 1) return listOf(Offset(0f, topPad + usableH))
                    val stepX = w / (values.size - 1).toFloat()
                    return values.mapIndexed { idx, v ->
                        val x = idx * stepX
                        val y = topPad + usableH * (1f - (v / maxVal).coerceIn(0f, 1f))
                        Offset(x, y)
                    }
                }

                fun smoothPath(pts: List<Offset>): Path {
                    val p = Path()
                    if (pts.isEmpty()) return p
                    p.moveTo(pts.first().x, pts.first().y)
                    for (i in 0 until pts.lastIndex) {
                        val p0 = pts[i]
                        val p1 = pts[i + 1]
                        val midX = (p0.x + p1.x) / 2f
                        p.cubicTo(midX, p0.y, midX, p1.y, p1.x, p1.y)
                    }
                    return p
                }

                val prevPts = pointsFor(prevData)
                val prevPath = smoothPath(prevPts)
                drawPath(
                    path = prevPath,
                    color = mutedLine,
                    style = Stroke(
                        width = 1.5.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                    )
                )

                val curPts = pointsFor(curData)
                val curPath = smoothPath(curPts)
                if (curPts.size >= 2) {
                    val fillPath = Path().apply {
                        addPath(curPath)
                        lineTo(curPts.last().x, topPad + usableH)
                        lineTo(curPts.first().x, topPad + usableH)
                        close()
                    }
                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(accent.copy(alpha = 0.24f), Color.Transparent),
                            startY = topPad,
                            endY = topPad + usableH
                        )
                    )
                }
                drawPath(
                    path = curPath,
                    color = accent,
                    style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
                )
                curPts.lastOrNull()?.let { endPt ->
                    drawCircle(color = accent, radius = 3.5.dp.toPx(), center = endPt)
                }
            }

            // Date labels row
            if (stats.dateLabels.isNotEmpty()) {
                val labelsToShow = if (stats.dateLabels.size <= 7) {
                    stats.dateLabels
                } else {
                    listOf(
                        stats.dateLabels.first(),
                        stats.dateLabels[stats.dateLabels.size / 3],
                        stats.dateLabels[(stats.dateLabels.size * 2) / 3],
                        stats.dateLabels.last()
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    labelsToShow.forEach { label ->
                        Text(
                            text = label,
                            color = SaltTheme.colors.subText,
                            fontSize = 10.sp
                        )
                    }
                }
            }
        }

        // 6 stat tiles (3x2 grid)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatsMetricTile(
                    icon = Icons.Rounded.PlayArrow,
                    label = "播放",
                    value = "${stats.totalPlays}",
                    unit = "首",
                    highlighted = true,
                    modifier = Modifier.weight(1f)
                )
                StatsMetricTile(
                    icon = Icons.Rounded.Schedule,
                    label = "时长",
                    value = "%.1f".format(stats.totalHours),
                    unit = "小时",
                    modifier = Modifier.weight(1f)
                )
                StatsMetricTile(
                    icon = Icons.Rounded.Mic,
                    label = "歌手",
                    value = "${stats.uniqueArtists}",
                    unit = "位",
                    modifier = Modifier.weight(1f)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatsMetricTile(
                    icon = Icons.Rounded.Album,
                    label = "专辑",
                    value = "${stats.uniqueAlbums}",
                    unit = "张",
                    modifier = Modifier.weight(1f)
                )
                StatsMetricTile(
                    icon = Icons.Rounded.Favorite,
                    label = "收藏",
                    value = "${stats.starredCount}",
                    unit = "首",
                    modifier = Modifier.weight(1f)
                )
                StatsMetricTile(
                    icon = Icons.Rounded.LocalFireDepartment,
                    label = "连续",
                    value = "${stats.streakDays}",
                    unit = "天",
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Bottom natural-language habit insight bar + AI taste commentary
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(smallShape)
                .background(SaltTheme.colors.background)
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = stats.peakInsight,
                    color = SaltTheme.colors.text,
                    fontSize = 12.sp,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(SaltTheme.colors.subBackground)
                        .border(Dp.Hairline, SaltTheme.colors.stroke, RoundedCornerShape(4.dp))
                        .clickable(onClick = onOpenMonthlyReport)
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "生成月报",
                        color = SaltTheme.colors.text,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(accent.copy(alpha = 0.14f))
                        .clickable(enabled = !aiInsightState.isGenerating) {
                            if (hasDeepSeekConfigured) onGenerateAiInsight() else onOpenSettings()
                        }
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = when {
                            aiInsightState.isGenerating -> "点评中..."
                            aiInsightState.insight != null -> "刷新 AI 点评"
                            else -> "AI 口味点评"
                        },
                        color = accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            aiInsightState.error?.let { err ->
                Text(
                    text = err,
                    color = Color(0xFFD32F2F),
                    fontSize = 11.sp
                )
            }

            aiInsightState.insight?.let { insight ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(accent.copy(alpha = 0.08f))
                        .border(Dp.Hairline, accent.copy(alpha = 0.3f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "DeepSeek 画像 · ${insight.personaTag}",
                        color = accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = insight.summary,
                        color = SaltTheme.colors.text,
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun StatsMetricTile(
    icon: ImageVector,
    label: String,
    value: String,
    unit: String,
    highlighted: Boolean = false,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(6.dp)
    val accent = SaltTheme.colors.highlight
    Column(
        modifier = modifier
            .clip(shape)
            .background(
                if (highlighted) accent.copy(alpha = 0.08f)
                else SaltTheme.colors.background
            )
            .border(
                width = if (highlighted) 1.dp else Dp.Hairline,
                color = if (highlighted) accent.copy(alpha = 0.55f) else SaltTheme.colors.stroke,
                shape = shape
            )
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (highlighted) accent else SaltTheme.colors.subText,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = label,
                color = SaltTheme.colors.subText,
                fontSize = 11.sp
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = SaltTheme.colors.text,
                maxLines = 1
            )
            Spacer(modifier = Modifier.width(3.dp))
            Text(
                text = unit,
                color = SaltTheme.colors.subText,
                fontSize = 10.sp
            )
        }
    }
}
