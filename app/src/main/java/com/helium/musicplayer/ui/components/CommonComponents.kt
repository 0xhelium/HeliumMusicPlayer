package com.helium.musicplayer.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OfflinePin
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import coil.compose.SubcomposeAsyncImage
import com.helium.musicplayer.core.model.PlaybackUiState
import com.helium.musicplayer.core.model.Playlist
import com.helium.musicplayer.core.model.SourceType
import com.helium.musicplayer.core.model.Track
import com.moriafly.salt.ui.Button
import com.moriafly.salt.ui.ButtonType
import com.moriafly.salt.ui.ItemDivider
import com.moriafly.salt.ui.ItemEdit
import com.moriafly.salt.ui.SaltTheme
import com.moriafly.salt.ui.Text
import com.moriafly.salt.ui.UnstableSaltUiApi

private val MonogramPalettes = listOf(
    Color(0xFF4A6FA5) to Color(0xFF284B7A),
    Color(0xFFB84A7A) to Color(0xFF832D58),
    Color(0xFF3E7B67) to Color(0xFF225444),
    Color(0xFF8A731F) to Color(0xFF5D4C12),
    Color(0xFF6B5B95) to Color(0xFF45366B),
    Color(0xFFAD5D3B) to Color(0xFF7B3B21)
)

@Composable
fun CoverArt(
    url: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    cacheKey: String? = null,
    cornerRadius: Dp = 6.dp,
    isAlbumPlaceholder: Boolean = false
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val shape = RoundedCornerShape(cornerRadius)
    val label = contentDescription.orEmpty().trim()
    val monogram = label.firstOrNull()?.uppercaseChar()?.toString()
    val paletteIndex = remember(label) {
        if (label.isEmpty()) 0 else kotlin.math.abs(label.hashCode()) % MonogramPalettes.size
    }
    val (cStart, cEnd) = MonogramPalettes[paletteIndex]

    @Composable
    fun FallbackArtwork() {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    androidx.compose.ui.graphics.Brush.linearGradient(listOf(cStart, cEnd))
                ),
            contentAlignment = Alignment.Center
        ) {
            if (!monogram.isNullOrBlank()) {
                Text(
                    text = monogram,
                    color = Color.White.copy(alpha = 0.92f),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold
                )
            } else {
                Icon(
                    imageVector = if (isAlbumPlaceholder) Icons.Rounded.Album else Icons.Rounded.MusicNote,
                    contentDescription = contentDescription,
                    tint = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(SaltTheme.colors.highlight.copy(alpha = 0.08f)),
        contentAlignment = Alignment.Center
    ) {
        if (url.isNullOrBlank()) {
            FallbackArtwork()
        } else {
            val request = remember(url, cacheKey) {
                coil.request.ImageRequest.Builder(context)
                    .data(url)
                    .apply {
                        if (!cacheKey.isNullOrBlank()) {
                            memoryCacheKey(cacheKey)
                            diskCacheKey(cacheKey)
                        }
                    }
                    .diskCachePolicy(coil.request.CachePolicy.ENABLED)
                    .memoryCachePolicy(coil.request.CachePolicy.ENABLED)
                    .build()
            }
            SubcomposeAsyncImage(
                model = request,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                loading = { FallbackArtwork() },
                error = { FallbackArtwork() }
            )
        }
    }
}

@Composable
fun SourceChipBadge(
    sourceType: SourceType,
    label: String,
    modifier: Modifier = Modifier
) {
    val (bgColor, fgColor, icon) = when (sourceType) {
        SourceType.LOCAL -> Triple(
            SaltTheme.colors.subText.copy(alpha = 0.12f),
            SaltTheme.colors.subText,
            Icons.Rounded.Smartphone
        )

        SourceType.NAVIDROME -> Triple(
            SaltTheme.colors.highlight.copy(alpha = 0.14f),
            SaltTheme.colors.highlight,
            Icons.Rounded.Cloud
        )

        SourceType.JELLYFIN -> Triple(
            Color(0xFF7C3AED).copy(alpha = 0.14f),
            Color(0xFF9F67FF),
            Icons.Rounded.Dns
        )

        SourceType.WEBDAV -> Triple(
            Color(0xFF00897B).copy(alpha = 0.14f),
            Color(0xFF26A69A),
            Icons.Rounded.Folder
        )

        SourceType.GOOGLE_DRIVE -> Triple(
            Color(0xFF0F9D58).copy(alpha = 0.14f),
            Color(0xFF0F9D58),
            Icons.Rounded.Cloud
        )
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bgColor)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fgColor,
            modifier = Modifier.size(11.dp)
        )
        Text(
            text = label,
            color = fgColor,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun AnimatedPlayingIndicator(
    isPlaying: Boolean,
    tint: Color,
    modifier: Modifier = Modifier
) {
    val barHeights = if (isPlaying) {
        val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "playingEqBars")
        val b1 by transition.animateFloat(
            initialValue = 0.25f,
            targetValue = 1.0f,
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                animation = tween(360, easing = androidx.compose.animation.core.FastOutSlowInEasing),
                repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
            ),
            label = "eqBar1"
        )
        val b2 by transition.animateFloat(
            initialValue = 0.95f,
            targetValue = 0.28f,
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                animation = tween(440, easing = androidx.compose.animation.core.FastOutSlowInEasing),
                repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
            ),
            label = "eqBar2"
        )
        val b3 by transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 0.92f,
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                animation = tween(310, easing = androidx.compose.animation.core.FastOutSlowInEasing),
                repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
            ),
            label = "eqBar3"
        )
        listOf(b1, b2, b3)
    } else {
        listOf(0.32f, 0.55f, 0.32f)
    }

    Row(
        modifier = modifier.size(18.dp),
        horizontalArrangement = Arrangement.spacedBy(2.5.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.Bottom
    ) {
        barHeights.forEach { frac ->
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height((16f * frac).dp.coerceAtLeast(3.dp))
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(tint)
            )
        }
    }
}

@Composable
fun TrackRow(
    track: Track,
    isCurrent: Boolean,
    onClick: () -> Unit,
    isPlaying: Boolean = false,
    onToggleStar: (() -> Unit)? = null,
    onPlayNext: (() -> Unit)? = null,
    onAddToQueue: (() -> Unit)? = null,
    onAddToPlaylist: (() -> Unit)? = null,
    onDownloadOffline: (() -> Unit)? = null,
    onDeleteOffline: (() -> Unit)? = null,
    onShowSpecs: (() -> Unit)? = null,
    onRemoveFromPlaylist: (() -> Unit)? = null,
    downloadProgress: Float? = null,
    trackNumberPrefix: Int? = null,
    showSourceBadge: Boolean = true,
    modifier: Modifier = Modifier
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val hasMenu = onPlayNext != null || onAddToQueue != null || onAddToPlaylist != null ||
        onDownloadOffline != null || onShowSpecs != null || onRemoveFromPlaylist != null

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (trackNumberPrefix != null) {
            Box(
                modifier = Modifier.width(28.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (isCurrent) {
                    AnimatedPlayingIndicator(
                        isPlaying = isPlaying,
                        tint = SaltTheme.colors.highlight
                    )
                } else {
                    Text(
                        text = trackNumberPrefix.toString(),
                        color = SaltTheme.colors.subText,
                        style = SaltTheme.textStyles.sub
                    )
                }
            }
        } else {
            Box(modifier = Modifier.size(46.dp)) {
                CoverArt(
                    url = track.coverArtUrl,
                    cacheKey = track.coverArtKey?.let { "cover:${track.sourceId}:$it" },
                    contentDescription = track.title,
                    cornerRadius = 8.dp,
                    modifier = Modifier.fillMaxSize()
                )
                if (isCurrent) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.Black.copy(alpha = 0.48f)),
                        contentAlignment = Alignment.Center
                    ) {
                        AnimatedPlayingIndicator(
                            isPlaying = isPlaying,
                            tint = Color.White
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
        }

        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = track.title,
                    color = if (isCurrent) SaltTheme.colors.highlight else SaltTheme.colors.text,
                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (track.isDownloadedOffline) {
                    Icon(
                        imageVector = Icons.Rounded.OfflinePin,
                        contentDescription = "已离线下载",
                        tint = SaltTheme.colors.highlight,
                        modifier = Modifier.size(14.dp)
                    )
                } else if (downloadProgress != null) {
                    CircularProgressIndicator(
                        progress = { downloadProgress.coerceIn(0.05f, 1f) },
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = SaltTheme.colors.highlight
                    )
                }
            }
            Spacer(modifier = Modifier.height(2.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (showSourceBadge) {
                    SourceChipBadge(
                        sourceType = track.sourceType,
                        label = if (track.sourceType == SourceType.LOCAL) "本地" else track.sourceName
                    )
                }
                Text(
                    text = buildString {
                        append(track.artist)
                        if (track.album.isNotBlank()) {
                            append(" · ")
                            append(track.album)
                        }
                    },
                    color = SaltTheme.colors.subText,
                    style = SaltTheme.textStyles.sub,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
            }
        }

        Spacer(modifier = Modifier.width(6.dp))

        Column(horizontalAlignment = Alignment.End) {
            track.qualityBadge?.let { badge ->
                Text(
                    text = badge,
                    color = SaltTheme.colors.subText,
                    fontSize = 10.sp,
                    maxLines = 1
                )
            }
            if (track.durationMs > 0L) {
                Text(
                    text = formatDuration(track.durationMs),
                    color = SaltTheme.colors.subText,
                    fontSize = 11.sp
                )
            }
        }

        if (onToggleStar != null) {
            IconButton(
                onClick = onToggleStar,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = if (track.isStarred) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = if (track.isStarred) "取消收藏" else "收藏",
                    tint = if (track.isStarred) Color(0xFFE53935) else SaltTheme.colors.subText.copy(alpha = 0.6f),
                    modifier = Modifier.size(17.dp)
                )
            }
        }

        if (hasMenu) {
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "更多操作",
                        tint = SaltTheme.colors.subText,
                        modifier = Modifier.size(18.dp)
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    containerColor = SaltTheme.colors.subBackground
                ) {
                    onPlayNext?.let { action ->
                        DropdownMenuItem(
                            text = { Text("下一首播放") },
                            onClick = { menuExpanded = false; action() }
                        )
                    }
                    onAddToQueue?.let { action ->
                        DropdownMenuItem(
                            text = { Text("加入播放队尾") },
                            onClick = { menuExpanded = false; action() }
                        )
                    }
                    if (onAddToPlaylist != null && track.sourceType == SourceType.NAVIDROME) {
                        DropdownMenuItem(
                            text = { Text("添加到歌单") },
                            onClick = { menuExpanded = false; onAddToPlaylist() }
                        )
                    }
                    if (track.sourceType != SourceType.LOCAL) {
                        if (track.isDownloadedOffline && onDeleteOffline != null) {
                            DropdownMenuItem(
                                text = { Text("删除离线文件") },
                                onClick = { menuExpanded = false; onDeleteOffline() }
                            )
                        } else if (onDownloadOffline != null) {
                            DropdownMenuItem(
                                text = { Text("离线下载到本地") },
                                onClick = { menuExpanded = false; onDownloadOffline() }
                            )
                        }
                    }
                    onRemoveFromPlaylist?.let { action ->
                        DropdownMenuItem(
                            text = { Text("从当前歌单移除", color = Color(0xFFE53935)) },
                            onClick = { menuExpanded = false; action() }
                        )
                    }
                    onShowSpecs?.let { action ->
                        DropdownMenuItem(
                            text = { Text("音频规格详情") },
                            onClick = { menuExpanded = false; action() }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun MiniPlayerBar(
    playbackState: PlaybackUiState,
    style: com.helium.musicplayer.core.model.MiniPlayerStyle = com.helium.musicplayer.core.model.MiniPlayerStyle.FROSTED_GLASS,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onToggleStar: (Track) -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    modifier: Modifier = Modifier
) {
    val track = playbackState.currentTrack ?: return
    val context = androidx.compose.ui.platform.LocalContext.current
    val isDark = SaltTheme.configs.isDarkTheme
    val progress = if (playbackState.durationMs > 0L) {
        (playbackState.positionMs.toFloat() / playbackState.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val dragOffsetX = remember { Animatable(0f) }
    var thresholdHapticFired by remember { mutableStateOf(false) }
    var verticalDragTotal by remember { mutableFloatStateOf(0f) }
    val heartScale = remember { Animatable(1f) }
    val shape = RoundedCornerShape(10.dp)

    // Extract cover accent color for ADAPTIVE_GLOW & FROSTED_GLASS ambient tint
    val coverCacheKey = track.coverArtKey?.let { "cover:${track.sourceId}:$it" }
    var extractedAccent by remember { mutableStateOf<Color?>(null) }
    LaunchedEffect(track.id, coverCacheKey, style) {
        if (
            style != com.helium.musicplayer.core.model.MiniPlayerStyle.ADAPTIVE_GLOW &&
            style != com.helium.musicplayer.core.model.MiniPlayerStyle.FROSTED_GLASS
        ) {
            return@LaunchedEffect
        }
        val url = track.coverArtUrl
        if (url.isNullOrBlank()) {
            extractedAccent = null
            return@LaunchedEffect
        }
        extractedAccent = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val req = coil.request.ImageRequest.Builder(context)
                    .data(url)
                    .apply {
                        if (!coverCacheKey.isNullOrBlank()) {
                            memoryCacheKey(coverCacheKey)
                            diskCacheKey(coverCacheKey)
                        }
                    }
                    .size(96)
                    .allowHardware(false)
                    .build()
                val res = coil.Coil.imageLoader(context).execute(req)
                val bmp = ((res as? coil.request.SuccessResult)?.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap
                    ?: return@runCatching null
                val palette = androidx.palette.graphics.Palette.from(bmp).generate()
                val c = palette.getVibrantColor(
                    palette.getMutedColor(palette.getDominantColor(0))
                )
                if (c == 0) null else Color(c)
            }.getOrNull()
        }
    }

    val animatedGlowAccent by androidx.compose.animation.animateColorAsState(
        targetValue = extractedAccent ?: SaltTheme.colors.highlight,
        animationSpec = tween(500),
        label = "miniBarGlowAccent"
    )

    val useDarkGlowSurface = style == com.helium.musicplayer.core.model.MiniPlayerStyle.ADAPTIVE_GLOW
    val titleColor = if (useDarkGlowSurface) Color.White else SaltTheme.colors.text
    val subTextColor = if (useDarkGlowSurface) Color.White.copy(alpha = 0.76f) else SaltTheme.colors.subText
    val ringTrackColor = if (useDarkGlowSurface) Color.White.copy(alpha = 0.28f) else SaltTheme.colors.stroke
    val ringProgressColor = if (useDarkGlowSurface) Color.White else SaltTheme.colors.highlight
    val playCircleBg = if (useDarkGlowSurface) Color.White else SaltTheme.colors.highlight
    val playIconTint = if (useDarkGlowSurface) Color(0xFF141416) else SaltTheme.colors.onHighlight

    val containerBgBrush: androidx.compose.ui.graphics.Brush = when (style) {
        com.helium.musicplayer.core.model.MiniPlayerStyle.FROSTED_GLASS -> {
            val base = SaltTheme.colors.subBackground
            val tint = animatedGlowAccent
            androidx.compose.ui.graphics.Brush.verticalGradient(
                colors = if (isDark) {
                    listOf(
                        base.copy(alpha = 0.84f),
                        tint.copy(alpha = 0.14f),
                        base.copy(alpha = 0.88f)
                    )
                } else {
                    listOf(
                        Color.White.copy(alpha = 0.86f),
                        base.copy(alpha = 0.82f)
                    )
                }
            )
        }

        com.helium.musicplayer.core.model.MiniPlayerStyle.TRANSLUCENT -> {
            val base = SaltTheme.colors.subBackground
            val alpha = if (isDark) 0.66f else 0.72f
            androidx.compose.ui.graphics.Brush.verticalGradient(
                listOf(base.copy(alpha = alpha), base.copy(alpha = alpha))
            )
        }

        com.helium.musicplayer.core.model.MiniPlayerStyle.ADAPTIVE_GLOW -> {
            val deepBase = Color(0xFF16161A)
            androidx.compose.ui.graphics.Brush.horizontalGradient(
                colors = listOf(
                    animatedGlowAccent.copy(alpha = 0.86f),
                    deepBase.copy(alpha = 0.90f)
                )
            )
        }

        com.helium.musicplayer.core.model.MiniPlayerStyle.CLASSIC_SOLID -> {
            val solid = SaltTheme.colors.subBackground
            androidx.compose.ui.graphics.Brush.verticalGradient(listOf(solid, solid))
        }
    }

    val containerBorderColor = when (style) {
        com.helium.musicplayer.core.model.MiniPlayerStyle.FROSTED_GLASS -> {
            if (isDark) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.75f)
        }
        com.helium.musicplayer.core.model.MiniPlayerStyle.TRANSLUCENT -> {
            SaltTheme.colors.stroke.copy(alpha = 0.65f)
        }
        com.helium.musicplayer.core.model.MiniPlayerStyle.ADAPTIVE_GLOW -> {
            animatedGlowAccent.copy(alpha = 0.55f)
        }
        com.helium.musicplayer.core.model.MiniPlayerStyle.CLASSIC_SOLID -> {
            SaltTheme.colors.stroke
        }
    }

    val containerShadow = when (style) {
        com.helium.musicplayer.core.model.MiniPlayerStyle.CLASSIC_SOLID -> 6.dp
        com.helium.musicplayer.core.model.MiniPlayerStyle.TRANSLUCENT -> 8.dp
        com.helium.musicplayer.core.model.MiniPlayerStyle.FROSTED_GLASS -> 12.dp
        com.helium.musicplayer.core.model.MiniPlayerStyle.ADAPTIVE_GLOW -> 14.dp
    }

    LaunchedEffect(track.id) {
        dragOffsetX.snapTo(0f)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .graphicsLayer {
                shadowElevation = containerShadow.toPx()
                this.shape = shape
                clip = true
                ambientShadowColor = if (useDarkGlowSurface) animatedGlowAccent else Color.Black
                spotShadowColor = if (useDarkGlowSurface) animatedGlowAccent else Color.Black
            }
            .clip(shape)
            .background(containerBgBrush)
            .border(
                width = if (style == com.helium.musicplayer.core.model.MiniPlayerStyle.FROSTED_GLASS) 0.8.dp else Dp.Hairline,
                color = containerBorderColor,
                shape = shape
            )
            .pointerInput(track.id) {
                detectVerticalDragGestures(
                    onDragStart = { verticalDragTotal = 0f },
                    onVerticalDrag = { _, delta -> verticalDragTotal += delta },
                    onDragEnd = {
                        if (verticalDragTotal < -45f) {
                            onOpenNowPlaying()
                        }
                        verticalDragTotal = 0f
                    },
                    onDragCancel = { verticalDragTotal = 0f }
                )
            }
            .clickable(onClick = onOpenNowPlaying)
    ) {
        // Subtle frosted glass specular top highlight sheen
        if (style == com.helium.musicplayer.core.model.MiniPlayerStyle.FROSTED_GLASS) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            0.0f to Color.White.copy(alpha = if (isDark) 0.11f else 0.36f),
                            0.45f to Color.Transparent,
                            1.0f to Color.Black.copy(alpha = if (isDark) 0.10f else 0.03f)
                        )
                    )
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left + center area: follows finger horizontally with spring bounce & directional AnimatedContent
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(6.dp))
                    .pointerInput(track.id) {
                        val triggerPx = 85f
                        detectHorizontalDragGestures(
                            onDragStart = { thresholdHapticFired = false },
                            onHorizontalDrag = { _, delta ->
                                val next = (dragOffsetX.value + delta).coerceIn(-170f, 170f)
                                scope.launch { dragOffsetX.snapTo(next) }
                                if (!thresholdHapticFired && kotlin.math.abs(next) >= triggerPx) {
                                    thresholdHapticFired = true
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            },
                            onDragCancel = {
                                scope.launch {
                                    dragOffsetX.animateTo(
                                        0f,
                                        spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium)
                                    )
                                }
                            },
                            onDragEnd = {
                                val currentOffset = dragOffsetX.value
                                when {
                                    currentOffset <= -triggerPx -> {
                                        scope.launch {
                                            dragOffsetX.animateTo(-220f, tween(110))
                                            onSkipNext()
                                            dragOffsetX.snapTo(0f)
                                        }
                                    }
                                    currentOffset >= triggerPx -> {
                                        scope.launch {
                                            dragOffsetX.animateTo(220f, tween(110))
                                            onSkipPrevious()
                                            dragOffsetX.snapTo(0f)
                                        }
                                    }
                                    else -> {
                                        scope.launch {
                                            dragOffsetX.animateTo(
                                                0f,
                                                spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium)
                                            )
                                        }
                                    }
                                }
                            }
                        )
                    }
            ) {
                AnimatedContent(
                    targetState = track,
                    transitionSpec = {
                        val dir = if (playbackState.lastSkipDirection >= 0) 1 else -1
                        (slideInHorizontally(tween(220)) { width -> dir * (width / 3) } + fadeIn(tween(180)))
                            .togetherWith(
                                slideOutHorizontally(tween(180)) { width -> -dir * (width / 3) } + fadeOut(tween(140))
                            )
                    },
                    label = "miniPlayerTrackSlide"
                ) { displayTrack ->
                    val dragAlpha = (1f - (kotlin.math.abs(dragOffsetX.value) / 260f)).coerceIn(0.45f, 1f)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                translationX = dragOffsetX.value
                                alpha = dragAlpha
                            },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CoverArt(
                            url = displayTrack.coverArtUrl,
                            cacheKey = displayTrack.coverArtKey?.let { "cover:${displayTrack.sourceId}:$it" },
                            contentDescription = displayTrack.title,
                            cornerRadius = 6.dp,
                            modifier = Modifier.size(44.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = displayTrack.title,
                                color = titleColor,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${displayTrack.artist} · ${displayTrack.album}",
                                color = subTextColor,
                                style = SaltTheme.textStyles.sub,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            // Circular progress ring wrapping play/pause button
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onTogglePlayPause()
                    },
                contentAlignment = Alignment.Center
            ) {
                androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokePx = 2.5.dp.toPx()
                    drawArc(
                        color = ringTrackColor,
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = strokePx)
                    )
                    drawArc(
                        color = ringProgressColor,
                        startAngle = -90f,
                        sweepAngle = progress * 360f,
                        useCenter = false,
                        style = androidx.compose.ui.graphics.drawscope.Stroke(
                            width = strokePx,
                            cap = androidx.compose.ui.graphics.StrokeCap.Round
                        )
                    )
                }
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(playCircleBg),
                    contentAlignment = Alignment.Center
                ) {
                    if (playbackState.isBuffering) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = playIconTint
                        )
                    } else {
                        Icon(
                            imageVector = if (playbackState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (playbackState.isPlaying) "暂停" else "播放",
                            tint = playIconTint,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            IconButton(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    scope.launch {
                        heartScale.snapTo(1f)
                        heartScale.animateTo(1.25f, tween(90))
                        heartScale.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium))
                    }
                    onToggleStar(track)
                },
                modifier = Modifier.size(38.dp)
            ) {
                Icon(
                    imageVector = if (track.isStarred) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = if (track.isStarred) "取消收藏" else "收藏",
                    tint = if (track.isStarred) {
                        Color(0xFFE53935)
                    } else if (useDarkGlowSurface) {
                        Color.White.copy(alpha = 0.85f)
                    } else {
                        SaltTheme.colors.text.copy(alpha = 0.8f)
                    },
                    modifier = Modifier
                        .size(21.dp)
                        .graphicsLayer {
                            scaleX = heartScale.value
                            scaleY = heartScale.value
                        }
                )
            }
        }
    }
}

@Composable
fun AlphabetIndexBar(
    letters: List<Char>,
    onSelectLetter: (Char) -> Unit,
    modifier: Modifier = Modifier
) {
    if (letters.size < 4) return
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(SaltTheme.colors.subBackground.copy(alpha = 0.88f))
            .padding(horizontal = 3.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        letters.forEach { ch ->
            Text(
                text = ch.toString(),
                color = SaltTheme.colors.highlight,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clickable { onSelectLetter(ch) }
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            )
        }
    }
}

@Composable
fun AudioSpecsDialog(
    track: Track,
    activeReplayGainDb: Float?,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SaltTheme.colors.subBackground,
        title = { Text("音频规格详情", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SpecLine("曲目", track.title)
                SpecLine("歌手", track.artist)
                SpecLine("专辑", track.album)
                SpecLine("来源", "${track.sourceName} (${track.sourceType.displayLabel})")
                SpecLine("格式", track.suffix?.uppercase() ?: "未知")
                SpecLine("码率", track.bitRateKbps?.let { "$it kbps" } ?: "未知")
                track.sampleRateHz?.let { SpecLine("采样率", "${it / 1000.0} kHz") }
                track.bitDepth?.let { SpecLine("位深", "$it bit") }
                SpecLine("时长", formatDuration(track.durationMs))
                SpecLine(
                    "播放方式",
                    when {
                        track.sourceType == SourceType.LOCAL -> "本地文件"
                        track.isDownloadedOffline -> "离线已下载副本"
                        else -> "流媒体（支持自动边听边缓存）"
                    }
                )
                activeReplayGainDb?.let {
                    SpecLine("ReplayGain", "%+.2f dB".format(it))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭", color = SaltTheme.colors.highlight)
            }
        }
    )
}

@Composable
private fun SpecLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, color = SaltTheme.colors.subText, style = SaltTheme.textStyles.sub)
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            color = SaltTheme.colors.text,
            style = SaltTheme.textStyles.sub,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, UnstableSaltUiApi::class)
@Composable
fun AddToPlaylistSheet(
    track: Track,
    playlists: List<Playlist>,
    onSelectPlaylist: (Playlist) -> Unit,
    onCreateAndAdd: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var newPlaylistName by remember { mutableStateOf("") }
    val matchingPlaylists = playlists.filter { it.sourceId == track.sourceId }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = SaltTheme.colors.subBackground
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Text(
                text = "添加到歌单 · ${track.title}",
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    ItemEdit(
                        text = newPlaylistName,
                        onChange = { newPlaylistName = it },
                        hint = "新建歌单名称"
                    )
                }
                Button(
                    onClick = {
                        if (newPlaylistName.isNotBlank()) {
                            onCreateAndAdd(newPlaylistName.trim())
                            onDismiss()
                        }
                    },
                    text = "新建并加入",
                    enabled = newPlaylistName.isNotBlank(),
                    type = ButtonType.Highlight
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
            ItemDivider(startIndent = 0.dp)

            if (matchingPlaylists.isEmpty()) {
                Text(
                    text = "该服务器暂无歌单，可在上方直接新建",
                    color = SaltTheme.colors.subText,
                    style = SaltTheme.textStyles.sub,
                    modifier = Modifier.padding(vertical = 20.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp)
                ) {
                    items(matchingPlaylists, key = { it.id }) { pl ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectPlaylist(pl)
                                    onDismiss()
                                }
                                .padding(vertical = 12.dp, horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CoverArt(
                                url = pl.coverArtUrl,
                                contentDescription = pl.name,
                                cornerRadius = 6.dp,
                                modifier = Modifier.size(40.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(pl.name, fontWeight = FontWeight.Medium)
                                Text(
                                    "${pl.songCount} 首歌曲",
                                    color = SaltTheme.colors.subText,
                                    style = SaltTheme.textStyles.sub
                                )
                            }
                        }
                        ItemDivider(startIndent = 52.dp)
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
fun FilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bg = if (selected) SaltTheme.colors.highlight else SaltTheme.colors.subBackground
    val fg = if (selected) SaltTheme.colors.onHighlight else SaltTheme.colors.text
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(bg)
            .border(
                width = if (selected) 0.dp else Dp.Hairline,
                color = if (selected) Color.Transparent else SaltTheme.colors.stroke,
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = fg,
            style = SaltTheme.textStyles.sub,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1
        )
    }
}

fun formatDuration(durationMs: Long): String {
    val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%02d:%02d".format(minutes, seconds)
    }
}

fun formatFileSize(bytes: Long): String {
    return when {
        bytes >= 1024L * 1024L * 1024L -> "%.2f GB".format(bytes / (1024.0 * 1024.0 * 1024.0))
        bytes >= 1024L * 1024L -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> "%.1f KB".format(bytes / 1024.0)
        else -> "$bytes B"
    }
}
