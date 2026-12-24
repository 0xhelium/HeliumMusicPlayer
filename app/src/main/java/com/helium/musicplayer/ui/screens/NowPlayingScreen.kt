package com.helium.musicplayer.ui.screens

import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.palette.graphics.Palette
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.helium.musicplayer.core.model.EqualizerUiState
import com.helium.musicplayer.core.model.PlaybackUiState
import com.helium.musicplayer.core.model.RepeatMode
import com.helium.musicplayer.core.model.SourceType
import com.helium.musicplayer.core.model.Track
import com.helium.musicplayer.ui.components.AudioSpecsDialog
import com.helium.musicplayer.ui.components.CoverArt
import com.helium.musicplayer.ui.components.FilterPill
import com.helium.musicplayer.ui.components.SourceChipBadge
import com.helium.musicplayer.ui.components.formatDuration
import com.moriafly.salt.ui.Button
import com.moriafly.salt.ui.ButtonType
import com.moriafly.salt.ui.ItemDivider
import com.moriafly.salt.ui.ItemSwitcher
import com.moriafly.salt.ui.SaltTheme
import com.moriafly.salt.ui.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingScreen(
    playbackState: PlaybackUiState,
    dynamicBackgroundEnabled: Boolean,
    onDismiss: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleStar: (Track) -> Unit,
    onAdjustLyricOffset: (Long) -> Unit,
    onResetLyricOffset: () -> Unit,
    onSelectQueueIndex: (Int) -> Unit,
    onMoveQueueItem: (Int, Int) -> Unit,
    onRemoveQueueItem: (Int) -> Unit,
    onClearQueue: () -> Unit,
    onSetSleepTimerMinutes: (Int) -> Unit,
    onSetSleepAfterCurrentTrack: () -> Unit,
    onCancelSleepTimer: () -> Unit,
    onSetEqualizerEnabled: (Boolean) -> Unit,
    onSelectEqualizerPreset: (Int) -> Unit,
    onSetEqualizerBandLevel: (Int, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val track = playbackState.currentTrack
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })
    val coroutineScope = rememberCoroutineScope()
    val showLyrics = pagerState.currentPage == 1
    var showQueueSheet by remember { mutableStateOf(false) }
    var showSleepSheet by remember { mutableStateOf(false) }
    var showEqSheet by remember { mutableStateOf(false) }
    var showSpecsDialog by remember { mutableStateOf(false) }

    var isDraggingSlider by remember { mutableStateOf(false) }
    var sliderDragFraction by remember { mutableFloatStateOf(0f) }
    var verticalDragTotal by remember { mutableFloatStateOf(0f) }

    // Dynamic palette extraction from current cover art for Salt-style flowing backdrop
    val baseBg = SaltTheme.colors.background
    val defaultAccent = SaltTheme.colors.highlight
    var extractedTop by remember { mutableStateOf<Color?>(null) }
    var extractedMid by remember { mutableStateOf<Color?>(null) }

    val coverCacheKey = track?.coverArtKey?.let { "cover:${track.sourceId}:$it" }

    LaunchedEffect(track?.id, coverCacheKey, dynamicBackgroundEnabled) {
        if (!dynamicBackgroundEnabled || track?.coverArtUrl.isNullOrBlank()) {
            extractedTop = null
            extractedMid = null
            return@LaunchedEffect
        }
        val colors = withContext(Dispatchers.IO) {
            runCatching {
                val request = ImageRequest.Builder(context)
                    .data(track.coverArtUrl)
                    .apply {
                        if (!coverCacheKey.isNullOrBlank()) {
                            memoryCacheKey(coverCacheKey)
                            diskCacheKey(coverCacheKey)
                        }
                    }
                    .allowHardware(false)
                    .size(200)
                    .build()
                val res = context.imageLoader.execute(request)
                val bitmap = ((res as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap
                    ?: return@runCatching null
                val palette = Palette.from(bitmap).generate()
                val c1 = palette.getVibrantColor(
                    palette.getMutedColor(palette.getDominantColor(0))
                )
                val c2 = palette.getDarkVibrantColor(
                    palette.getDarkMutedColor(c1)
                )
                if (c1 == 0) null else (Color(c1) to Color(c2))
            }.getOrNull()
        }
        extractedTop = colors?.first
        extractedMid = colors?.second
    }

    val topGlowColor by animateColorAsState(
        targetValue = if (dynamicBackgroundEnabled && extractedTop != null) {
            extractedTop!!.copy(alpha = if (SaltTheme.configs.isDarkTheme) 0.42f else 0.24f)
        } else {
            defaultAccent.copy(alpha = if (dynamicBackgroundEnabled) 0.14f else 0f)
        },
        animationSpec = tween(700),
        label = "topGlow"
    )
    val midGlowColor by animateColorAsState(
        targetValue = if (dynamicBackgroundEnabled && extractedMid != null) {
            extractedMid!!.copy(alpha = if (SaltTheme.configs.isDarkTheme) 0.30f else 0.14f)
        } else {
            baseBg
        },
        animationSpec = tween(700),
        label = "midGlow"
    )

    val bgBrush = Brush.verticalGradient(
        colorStops = arrayOf(
            0.0f to topGlowColor,
            0.48f to midGlowColor,
            1.0f to baseBg
        )
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(baseBg)
            .background(bgBrush)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
        ) {
            // Top Bar with swipe-down-to-dismiss
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragStart = { verticalDragTotal = 0f },
                            onVerticalDrag = { _, delta -> verticalDragTotal += delta },
                            onDragEnd = {
                                if (verticalDragTotal > 80f) onDismiss()
                                verticalDragTotal = 0f
                            }
                        )
                    }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "收起播放页",
                        tint = SaltTheme.colors.text,
                        modifier = Modifier.size(30.dp)
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (track != null) {
                        SourceChipBadge(
                            sourceType = track.sourceType,
                            label = if (track.isDownloadedOffline) "${track.sourceName} · 离线"
                            else if (track.sourceType == SourceType.LOCAL) "本地播放"
                            else track.sourceName
                        )
                        track.qualityBadge?.let { badge ->
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = badge,
                                color = SaltTheme.colors.subText,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
                IconButton(
                    onClick = {
                        coroutineScope.launch {
                            pagerState.animateScrollToPage(if (showLyrics) 0 else 1)
                        }
                    }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lyrics,
                        contentDescription = "切换歌词",
                        tint = if (showLyrics) SaltTheme.colors.highlight else SaltTheme.colors.subText
                    )
                }
                IconButton(onClick = { showQueueSheet = true }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                        contentDescription = "播放队列",
                        tint = SaltTheme.colors.text
                    )
                }
            }

            if (track == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "当前没有正在播放的曲目",
                        color = SaltTheme.colors.subText
                    )
                }
                return@Column
            }

            // Center stage: HorizontalPager (Left = Artwork, Right = Synced Lyrics)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) { page ->
                    if (page == 0) {
                        var coverDragY by remember { mutableFloatStateOf(0f) }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(Unit) {
                                    detectVerticalDragGestures(
                                        onDragStart = { coverDragY = 0f },
                                        onVerticalDrag = { _, dragAmount -> coverDragY += dragAmount },
                                        onDragEnd = {
                                            when {
                                                coverDragY < -75f -> showQueueSheet = true
                                                coverDragY > 100f -> onDismiss()
                                            }
                                            coverDragY = 0f
                                        },
                                        onDragCancel = { coverDragY = 0f }
                                    )
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            CoverArt(
                                url = track.coverArtUrl,
                                cacheKey = coverCacheKey,
                                contentDescription = track.title,
                                cornerRadius = 8.dp,
                                modifier = Modifier
                                    .fillMaxWidth(0.84f)
                                    .aspectRatio(1f)
                                    .clickable {
                                        coroutineScope.launch { pagerState.animateScrollToPage(1) }
                                    }
                            )
                        }
                    } else {
                        val activeLyricIndex = remember(
                            playbackState.lyrics,
                            playbackState.positionMs,
                            playbackState.lyricOffsetMs
                        ) {
                            val lines = playbackState.lyrics?.syncedLines
                            if (lines.isNullOrEmpty()) {
                                0
                            } else {
                                val effectivePos = playbackState.positionMs + playbackState.lyricOffsetMs
                                lines.indexOfLast { it.timestampMs <= effectivePos + 150L }.coerceAtLeast(0)
                            }
                        }
                        LyricsPanel(
                            trackId = track.id,
                            lyrics = playbackState.lyrics,
                            isLoadingLyrics = playbackState.isLoadingLyrics,
                            activeIndex = activeLyricIndex,
                            lyricOffsetMs = playbackState.lyricOffsetMs,
                            onSeekTo = onSeekTo,
                            onAdjustOffset = onAdjustLyricOffset,
                            onResetOffset = onResetLyricOffset,
                            onSwitchToCover = {
                                coroutineScope.launch { pagerState.animateScrollToPage(0) }
                            }
                        )
                    }
                }

                // Subtle 2-page indicator (Cover / Lyrics)
                Row(
                    modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    repeat(2) { idx ->
                        val active = pagerState.currentPage == idx
                        Box(
                            modifier = Modifier
                                .width(if (active) 16.dp else 5.dp)
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(
                                    if (active) SaltTheme.colors.highlight
                                    else SaltTheme.colors.subText.copy(alpha = 0.35f)
                                )
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Track metadata + favorite (supports swipe-up to open queue sheet from both cover & lyrics)
            var bottomDragY by remember { mutableFloatStateOf(0f) }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragStart = { bottomDragY = 0f },
                            onVerticalDrag = { _, dragAmount -> bottomDragY += dragAmount },
                            onDragEnd = {
                                if (bottomDragY < -65f) showQueueSheet = true
                                bottomDragY = 0f
                            },
                            onDragCancel = { bottomDragY = 0f }
                        )
                    },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "${track.artist} · ${track.album}",
                        color = SaltTheme.colors.subText,
                        style = SaltTheme.textStyles.sub,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = { onToggleStar(track) }) {
                    Icon(
                        imageVector = if (track.isStarred) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = if (track.isStarred) "取消收藏" else "收藏",
                        tint = if (track.isStarred) Color(0xFFE53935) else SaltTheme.colors.subText
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            // Progress Slider
            val duration = playbackState.durationMs.coerceAtLeast(1L)
            val liveFraction = (playbackState.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
            val sliderValue = if (isDraggingSlider) sliderDragFraction else liveFraction
            val displayedPositionMs = if (isDraggingSlider) {
                (sliderDragFraction * duration).toLong()
            } else {
                playbackState.positionMs
            }

            Slider(
                value = sliderValue,
                onValueChange = {
                    isDraggingSlider = true
                    sliderDragFraction = it
                },
                onValueChangeFinished = {
                    isDraggingSlider = false
                    onSeekTo((sliderDragFraction * duration).toLong())
                },
                colors = SliderDefaults.colors(
                    thumbColor = SaltTheme.colors.highlight,
                    activeTrackColor = SaltTheme.colors.highlight,
                    inactiveTrackColor = SaltTheme.colors.stroke
                ),
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = formatDuration(displayedPositionMs),
                    color = SaltTheme.colors.subText,
                    fontSize = 12.sp
                )
                Text(
                    text = formatDuration(playbackState.durationMs),
                    color = SaltTheme.colors.subText,
                    fontSize = 12.sp
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Transport controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onToggleShuffle) {
                    Icon(
                        imageVector = Icons.Rounded.Shuffle,
                        contentDescription = "随机播放",
                        tint = if (playbackState.shuffleEnabled) SaltTheme.colors.highlight else SaltTheme.colors.subText
                    )
                }
                IconButton(
                    onClick = onSkipPrevious,
                    modifier = Modifier.size(52.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = "上一曲",
                        tint = SaltTheme.colors.text,
                        modifier = Modifier.size(34.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .size(66.dp)
                        .clip(CircleShape)
                        .background(SaltTheme.colors.highlight)
                        .clickable(onClick = onTogglePlayPause),
                    contentAlignment = Alignment.Center
                ) {
                    if (playbackState.isBuffering) {
                        CircularProgressIndicator(
                            color = SaltTheme.colors.onHighlight,
                            strokeWidth = 3.dp,
                            modifier = Modifier.size(26.dp)
                        )
                    } else {
                        Icon(
                            imageVector = if (playbackState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (playbackState.isPlaying) "暂停" else "播放",
                            tint = SaltTheme.colors.onHighlight,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                }
                IconButton(
                    onClick = onSkipNext,
                    modifier = Modifier.size(52.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "下一曲",
                        tint = SaltTheme.colors.text,
                        modifier = Modifier.size(34.dp)
                    )
                }
                IconButton(onClick = onCycleRepeat) {
                    Icon(
                        imageVector = when (playbackState.repeatMode) {
                            RepeatMode.ONE -> Icons.Rounded.RepeatOne
                            else -> Icons.Rounded.Repeat
                        },
                        contentDescription = "循环模式",
                        tint = if (playbackState.repeatMode != RepeatMode.OFF) {
                            SaltTheme.colors.highlight
                        } else {
                            SaltTheme.colors.subText
                        }
                    )
                }
            }

            // Utility strip: Equalizer, Sleep Timer, Specs (also supports swipe-up for queue)
            var footerDragY by remember { mutableFloatStateOf(0f) }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragStart = { footerDragY = 0f },
                            onVerticalDrag = { _, dragAmount -> footerDragY += dragAmount },
                            onDragEnd = {
                                if (footerDragY < -55f) showQueueSheet = true
                                footerDragY = 0f
                            },
                            onDragCancel = { footerDragY = 0f }
                        )
                    },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp, bottom = 6.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { showEqSheet = true }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Equalizer,
                            contentDescription = "均衡器",
                            tint = if (playbackState.equalizer.enabled) SaltTheme.colors.highlight else SaltTheme.colors.subText,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (playbackState.equalizer.enabled) "EQ 开" else "均衡器",
                            color = if (playbackState.equalizer.enabled) SaltTheme.colors.highlight else SaltTheme.colors.subText,
                            fontSize = 12.sp
                        )
                    }

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { showSleepSheet = true }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bedtime,
                            contentDescription = "睡眠定时",
                            tint = if (playbackState.sleepTimer.active) SaltTheme.colors.highlight else SaltTheme.colors.subText,
                            modifier = Modifier.size(18.dp)
                        )
                        val timerLabel = when {
                            playbackState.sleepTimer.stopAfterCurrentTrack -> "播完本曲"
                            playbackState.sleepTimer.active -> formatDuration(playbackState.sleepTimer.remainingMs)
                            else -> "定时关闭"
                        }
                        Text(
                            text = timerLabel,
                            color = if (playbackState.sleepTimer.active) SaltTheme.colors.highlight else SaltTheme.colors.subText,
                            fontSize = 12.sp
                        )
                    }

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { showSpecsDialog = true }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = "规格",
                            tint = SaltTheme.colors.subText,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "音质规格",
                            color = SaltTheme.colors.subText,
                            fontSize = 12.sp
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .clickable { showQueueSheet = true }
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .width(34.dp)
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(SaltTheme.colors.subText.copy(alpha = 0.35f))
                    )
                }
            }
        }
    }

    if (showSpecsDialog && track != null) {
        AudioSpecsDialog(
            track = track,
            activeReplayGainDb = playbackState.activeReplayGainDb,
            onDismiss = { showSpecsDialog = false }
        )
    }

    if (showQueueSheet) {
        ModalBottomSheet(
            onDismissRequest = { showQueueSheet = false },
            containerColor = SaltTheme.colors.subBackground
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "播放队列 (${playbackState.queue.size})",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                    if (playbackState.queue.isNotEmpty()) {
                        Text(
                            text = "清空",
                            color = Color(0xFFE53935),
                            style = SaltTheme.textStyles.sub,
                            modifier = Modifier
                                .clickable {
                                    onClearQueue()
                                    showQueueSheet = false
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
                ItemDivider(startIndent = 0.dp)
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(380.dp)
                ) {
                    itemsIndexed(playbackState.queue, key = { idx, t -> "${idx}_${t.id}" }) { index, qTrack ->
                        val isCur = index == playbackState.currentIndex
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectQueueIndex(index)
                                    showQueueSheet = false
                                }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = qTrack.title,
                                    color = if (isCur) SaltTheme.colors.highlight else SaltTheme.colors.text,
                                    fontWeight = if (isCur) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = qTrack.artist,
                                    color = SaltTheme.colors.subText,
                                    style = SaltTheme.textStyles.sub,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (index > 0) {
                                IconButton(
                                    onClick = { onMoveQueueItem(index, index - 1) },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ArrowUpward,
                                        contentDescription = "上移",
                                        tint = SaltTheme.colors.subText,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                            if (index < playbackState.queue.lastIndex) {
                                IconButton(
                                    onClick = { onMoveQueueItem(index, index + 1) },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ArrowDownward,
                                        contentDescription = "下移",
                                        tint = SaltTheme.colors.subText,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                            IconButton(
                                onClick = { onRemoveQueueItem(index) },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "移除",
                                    tint = SaltTheme.colors.subText,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                        ItemDivider(startIndent = 14.dp)
                    }
                }
            }
        }
    }

    if (showSleepSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSleepSheet = false },
            containerColor = SaltTheme.colors.subBackground
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("睡眠定时器", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                val presets = listOf(15, 30, 45, 60)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    presets.forEach { mins ->
                        FilterPill(
                            label = "${mins}分钟",
                            selected = false,
                            onClick = {
                                onSetSleepTimerMinutes(mins)
                                showSleepSheet = false
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Button(
                    onClick = {
                        onSetSleepAfterCurrentTrack()
                        showSleepSheet = false
                    },
                    text = "播完当前曲目后停止",
                    type = ButtonType.Highlight,
                    modifier = Modifier.fillMaxWidth()
                )
                if (playbackState.sleepTimer.active) {
                    Button(
                        onClick = {
                            onCancelSleepTimer()
                            showSleepSheet = false
                        },
                        text = "取消定时",
                        type = ButtonType.Sub,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    if (showEqSheet) {
        ModalBottomSheet(
            onDismissRequest = { showEqSheet = false },
            containerColor = SaltTheme.colors.subBackground
        ) {
            EqualizerSheetContent(
                eq = playbackState.equalizer,
                onSetEnabled = onSetEqualizerEnabled,
                onSelectPreset = onSelectEqualizerPreset,
                onSetBandLevel = onSetEqualizerBandLevel
            )
        }
    }
}

@Composable
private fun EqualizerSheetContent(
    eq: EqualizerUiState,
    onSetEnabled: (Boolean) -> Unit,
    onSelectPreset: (Int) -> Unit,
    onSetBandLevel: (Int, Int) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Text("多段均衡器 (Equalizer)", fontWeight = FontWeight.Bold, fontSize = 17.sp)
        Spacer(modifier = Modifier.height(6.dp))
        if (!eq.available) {
            Text(
                text = "请先开始播放音频，或在支持系统音频音效的设备上使用均衡器。",
                color = SaltTheme.colors.subText,
                style = SaltTheme.textStyles.sub,
                modifier = Modifier.padding(vertical = 18.dp)
            )
            return
        }

        ItemSwitcher(
            state = eq.enabled,
            onChange = onSetEnabled,
            text = "启用均衡器",
            sub = "实时作用于当前播放音频会话"
        )

        if (eq.presets.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(eq.presets) { idx, presetName ->
                    FilterPill(
                        label = presetName.ifBlank { "预设 ${idx + 1}" },
                        selected = eq.presetIndex == idx,
                        onClick = { onSelectPreset(idx) }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        eq.bands.forEach { band ->
            val freqLabel = if (band.centerFreqHz >= 1000) {
                "${band.centerFreqHz / 1000} kHz"
            } else {
                "${band.centerFreqHz} Hz"
            }
            val dbValue = band.currentLevelMb / 100f
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = freqLabel,
                    color = SaltTheme.colors.subText,
                    fontSize = 12.sp,
                    modifier = Modifier.width(56.dp)
                )
                Slider(
                    value = band.currentLevelMb.toFloat(),
                    onValueChange = { onSetBandLevel(band.bandIndex, it.toInt()) },
                    valueRange = band.minLevelMb.toFloat()..band.maxLevelMb.toFloat(),
                    enabled = eq.enabled,
                    colors = SliderDefaults.colors(
                        thumbColor = SaltTheme.colors.highlight,
                        activeTrackColor = SaltTheme.colors.highlight
                    ),
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "%+.1f".format(dbValue),
                    color = SaltTheme.colors.subText,
                    fontSize = 11.sp,
                    modifier = Modifier.width(40.dp),
                    textAlign = TextAlign.End
                )
            }
        }
        Spacer(modifier = Modifier.height(20.dp))
    }
}

@Composable
private fun LyricsPanel(
    trackId: String,
    lyrics: com.helium.musicplayer.core.model.Lyrics?,
    isLoadingLyrics: Boolean,
    activeIndex: Int,
    lyricOffsetMs: Long,
    onSeekTo: (Long) -> Unit,
    onAdjustOffset: (Long) -> Unit,
    onResetOffset: () -> Unit,
    onSwitchToCover: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        if (lyrics != null && lyrics.isSynced) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterPill(
                    label = "-0.5s",
                    selected = false,
                    onClick = { onAdjustOffset(-500L) }
                )
                Spacer(modifier = Modifier.width(6.dp))
                FilterPill(
                    label = if (lyricOffsetMs == 0L) "时间轴正常"
                    else "%+.1fs".format(lyricOffsetMs / 1000f),
                    selected = lyricOffsetMs != 0L,
                    onClick = onResetOffset
                )
                Spacer(modifier = Modifier.width(6.dp))
                FilterPill(
                    label = "+0.5s",
                    selected = false,
                    onClick = { onAdjustOffset(500L) }
                )
                Spacer(modifier = Modifier.width(6.dp))
                FilterPill(
                    label = "封面",
                    selected = false,
                    onClick = onSwitchToCover
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentAlignment = Alignment.Center
        ) {
            when {
                isLoadingLyrics -> {
                    CircularProgressIndicator(color = SaltTheme.colors.highlight)
                }

                lyrics == null || lyrics.isEmpty -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable(onClick = onSwitchToCover)
                            .padding(24.dp),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = "暂无歌词",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = SaltTheme.colors.subText
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "轻触空白处切回专辑封面",
                            color = SaltTheme.colors.subText,
                            style = SaltTheme.textStyles.sub
                        )
                    }
                }

                lyrics.isSynced -> {
                    val listState = remember(trackId) { androidx.compose.foundation.lazy.LazyListState() }
                    var selectedLineIndex by remember(trackId) { mutableStateOf<Int?>(null) }

                    LaunchedEffect(selectedLineIndex) {
                        if (selectedLineIndex != null) {
                            delay(4500L)
                            selectedLineIndex = null
                        }
                    }

                    LaunchedEffect(trackId, activeIndex, selectedLineIndex) {
                        if (selectedLineIndex != null) return@LaunchedEffect
                        val target = (activeIndex - 2).coerceAtLeast(0)
                        if (target < lyrics.syncedLines.size) {
                            listState.animateScrollToItem(target)
                        }
                    }

                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(vertical = 48.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        itemsIndexed(
                            items = lyrics.syncedLines,
                            key = { idx, line -> "${idx}_${line.timestampMs}" }
                        ) { index, line ->
                            val isActive = index == activeIndex
                            val isSelected = index == selectedLineIndex
                            val mainColor by animateColorAsState(
                                targetValue = if (isActive || isSelected) {
                                    SaltTheme.colors.highlight
                                } else {
                                    SaltTheme.colors.subText
                                },
                                animationSpec = tween(220),
                                label = "lyricMainColor"
                            )
                            val rowShape = RoundedCornerShape(6.dp)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(rowShape)
                                    .then(
                                        if (isSelected) {
                                            Modifier
                                                .background(SaltTheme.colors.highlight.copy(alpha = 0.10f))
                                                .border(
                                                    width = Dp.Hairline,
                                                    color = SaltTheme.colors.highlight.copy(alpha = 0.35f),
                                                    shape = rowShape
                                                )
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .clickable {
                                        selectedLineIndex = if (isSelected) null else index
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AnimatedVisibility(
                                    visible = isSelected,
                                    enter = fadeIn(tween(150)),
                                    exit = fadeOut(tween(150))
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .padding(end = 8.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(SaltTheme.colors.highlight)
                                            .clickable {
                                                onSeekTo(line.timestampMs)
                                                selectedLineIndex = null
                                            }
                                            .padding(horizontal = 7.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.PlayArrow,
                                            contentDescription = "跳转到此句",
                                            tint = SaltTheme.colors.onHighlight,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = formatDuration(line.timestampMs),
                                            color = SaltTheme.colors.onHighlight,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    horizontalAlignment = if (isSelected) Alignment.Start else Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = line.text,
                                        color = mainColor,
                                        fontSize = if (isActive) 19.sp else 16.sp,
                                        fontWeight = if (isActive || isSelected) FontWeight.Bold else FontWeight.Normal,
                                        textAlign = if (isSelected) TextAlign.Start else TextAlign.Center
                                    )
                                    line.secondaryText?.let { subLine ->
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = subLine,
                                            color = if (isActive || isSelected) {
                                                SaltTheme.colors.text.copy(alpha = 0.85f)
                                            } else {
                                                SaltTheme.colors.subText.copy(alpha = 0.72f)
                                            },
                                            fontSize = 13.sp,
                                            textAlign = if (isSelected) TextAlign.Start else TextAlign.Center
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable(onClick = onSwitchToCover),
                        contentPadding = PaddingValues(vertical = 24.dp)
                    ) {
                        item {
                            Text(
                                text = lyrics.plainText.orEmpty(),
                                color = SaltTheme.colors.text,
                                fontSize = 16.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
