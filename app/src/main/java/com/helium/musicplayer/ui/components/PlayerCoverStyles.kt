package com.helium.musicplayer.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.helium.musicplayer.core.model.LyricLine
import com.helium.musicplayer.core.model.PlayerCoverStyle
import com.helium.musicplayer.core.model.Track
import com.moriafly.salt.ui.SaltTheme
import com.moriafly.salt.ui.Text

val PLAYBACK_SPEED_PRESETS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f)

fun formatSpeedLabel(speed: Float): String {
    return when {
        kotlin.math.abs(speed - 1.0f) < 0.01f -> "1.0x"
        kotlin.math.abs(speed - 0.5f) < 0.01f -> "0.5x"
        kotlin.math.abs(speed - 0.75f) < 0.01f -> "0.75x"
        kotlin.math.abs(speed - 1.25f) < 0.01f -> "1.25x"
        kotlin.math.abs(speed - 1.5f) < 0.01f -> "1.5x"
        else -> "${"%.2f".format(speed)}x"
    }
}

@Composable
fun StyledCoverArtView(
    style: PlayerCoverStyle,
    track: Track,
    isPlaying: Boolean,
    coverScale: Float,
    syncedLines: List<LyricLine>,
    positionMs: Long,
    lyricOffsetMs: Long,
    accentColor: Color,
    textColor: Color,
    subTextColor: Color,
    onTapCover: () -> Unit,
    modifier: Modifier = Modifier
) {
    when (style) {
        PlayerCoverStyle.CLASSIC -> {
            Box(
                modifier = modifier
                    .fillMaxWidth(0.84f)
                    .aspectRatio(1f)
                    .graphicsLayer {
                        scaleX = coverScale
                        scaleY = coverScale
                    }
                    .shadow(if (isPlaying) 20.dp else 8.dp, RoundedCornerShape(8.dp))
                    .clickable(onClick = onTapCover)
            ) {
                CoverArt(
                    url = track.coverArtUrl,
                    cacheKey = track.coverArtKey?.let { "cover:${track.sourceId}:$it" },
                    contentDescription = track.title,
                    cornerRadius = 8.dp,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        PlayerCoverStyle.VINYL -> {
            VinylCoverView(
                track = track,
                isPlaying = isPlaying,
                accentColor = accentColor,
                onTapCover = onTapCover,
                modifier = modifier
            )
        }

        PlayerCoverStyle.IMMERSIVE -> {
            ImmersiveCoverView(
                track = track,
                isPlaying = isPlaying,
                coverScale = coverScale,
                syncedLines = syncedLines,
                positionMs = positionMs,
                lyricOffsetMs = lyricOffsetMs,
                onTapCover = onTapCover,
                modifier = modifier
            )
        }

        PlayerCoverStyle.CD_CASE -> {
            CdJewelCaseCoverView(
                track = track,
                isPlaying = isPlaying,
                accentColor = accentColor,
                onTapCover = onTapCover,
                modifier = modifier
            )
        }

        PlayerCoverStyle.LYRICS_FIRST -> {
            LyricsFirstStageCard(
                track = track,
                syncedLines = syncedLines,
                positionMs = positionMs,
                lyricOffsetMs = lyricOffsetMs,
                textColor = textColor,
                subTextColor = subTextColor,
                accentColor = accentColor,
                onTapCover = onTapCover,
                modifier = modifier
            )
        }
    }
}

@Composable
private fun VinylCoverView(
    track: Track,
    isPlaying: Boolean,
    accentColor: Color,
    onTapCover: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Persistent rotation angle that pauses smoothly in place without snapping back to 0°
    val rotation = remember { Animatable(0f) }
    LaunchedEffect(isPlaying, track.id) {
        if (isPlaying) {
            while (true) {
                val start = rotation.value % 360f
                rotation.snapTo(start)
                rotation.animateTo(
                    targetValue = start + 360f,
                    animationSpec = tween(durationMillis = 22_000, easing = LinearEasing)
                )
            }
        }
    }

    val tonearmAngle by animateFloatAsState(
        targetValue = if (isPlaying) 24f else 0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = 260f),
        label = "tonearmAngle"
    )

    Box(
        modifier = modifier
            .fillMaxWidth(0.86f)
            .aspectRatio(1f)
            .clickable(onClick = onTapCover),
        contentAlignment = Alignment.Center
    ) {
        // Spinning Vinyl Disc
        Box(
            modifier = Modifier
                .fillMaxSize(0.92f)
                .graphicsLayer { rotationZ = rotation.value }
                .shadow(18.dp, CircleShape)
                .clip(CircleShape)
                .background(Color(0xFF141518)),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val radius = size.minDimension / 2f
                val center = Offset(size.width / 2f, size.height / 2f)

                // Subtle outer rim & metallic sheen sweep
                drawCircle(
                    brush = Brush.sweepGradient(
                        colors = listOf(
                            Color(0xFF191B20),
                            Color(0xFF2E323A),
                            Color(0xFF141518),
                            Color(0xFF282B33),
                            Color(0xFF191B20)
                        ),
                        center = center
                    ),
                    radius = radius,
                    center = center
                )

                // Concentric micro-grooves
                val grooveRatios = listOf(0.94f, 0.89f, 0.84f, 0.79f, 0.74f, 0.69f, 0.64f)
                grooveRatios.forEachIndexed { idx, ratio ->
                    drawCircle(
                        color = if (idx % 2 == 0) Color.White.copy(alpha = 0.06f) else Color.Black.copy(alpha = 0.35f),
                        radius = radius * ratio,
                        center = center,
                        style = Stroke(width = 1.dp.toPx())
                    )
                }

                // Accent thin ring around label
                drawCircle(
                    color = accentColor.copy(alpha = 0.45f),
                    radius = radius * 0.56f,
                    center = center,
                    style = Stroke(width = 1.5.dp.toPx())
                )
            }

            // Center album art label
            CoverArt(
                url = track.coverArtUrl,
                cacheKey = track.coverArtKey?.let { "cover:${track.sourceId}:$it" },
                contentDescription = track.title,
                cornerRadius = 180.dp,
                modifier = Modifier
                    .fillMaxSize(0.55f)
                    .clip(CircleShape)
            )

            // Center spindle hole
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF111215))
                    .border(2.dp, Color(0xFFB8BCC6), CircleShape)
            )
        }

        // Animated Metallic Tonearm (top-right pivot)
        Canvas(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .size(width = 88.dp, height = 152.dp)
                .offset(x = 4.dp, y = (-6).dp)
                .graphicsLayer {
                    transformOrigin = TransformOrigin(0.78f, 0.14f)
                    rotationZ = tonearmAngle
                }
        ) {
            val pivot = Offset(size.width * 0.78f, size.height * 0.14f)
            val elbow = Offset(size.width * 0.64f, size.height * 0.68f)
            val head = Offset(size.width * 0.36f, size.height * 0.86f)

            // Pivot base
            drawCircle(color = Color(0xFF3A3D45), radius = 13.dp.toPx(), center = pivot)
            drawCircle(color = Color(0xFFD6DAE2), radius = 7.dp.toPx(), center = pivot)
            // Arm shaft
            drawLine(
                color = Color(0xFFD0D4DC),
                start = pivot,
                end = elbow,
                strokeWidth = 4.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawLine(
                color = Color(0xFFC4C8D0),
                start = elbow,
                end = head,
                strokeWidth = 4.dp.toPx(),
                cap = StrokeCap.Round
            )
            // Cartridge headshell
            drawLine(
                color = Color(0xFF23262C),
                start = Offset(head.x + 8.dp.toPx(), head.y - 5.dp.toPx()),
                end = Offset(head.x - 6.dp.toPx(), head.y + 4.dp.toPx()),
                strokeWidth = 8.dp.toPx(),
                cap = StrokeCap.Butt
            )
        }
    }
}

@Composable
private fun ImmersiveCoverView(
    track: Track,
    isPlaying: Boolean,
    coverScale: Float,
    syncedLines: List<LyricLine>,
    positionMs: Long,
    lyricOffsetMs: Long,
    onTapCover: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeIdx = remember(syncedLines, positionMs / 250L, lyricOffsetMs) {
        if (syncedLines.isEmpty()) -1
        else {
            val adj = positionMs + lyricOffsetMs
            syncedLines.indexOfLast { it.timestampMs <= adj + 120L }
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth(0.95f)
            .aspectRatio(0.92f)
            .graphicsLayer {
                val subtle = 0.96f + (coverScale - 0.88f) * 0.33f
                scaleX = subtle.coerceIn(0.95f, 1.0f)
                scaleY = subtle.coerceIn(0.95f, 1.0f)
            }
            .shadow(if (isPlaying) 22.dp else 10.dp, RoundedCornerShape(8.dp))
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onTapCover)
    ) {
        CoverArt(
            url = track.coverArtUrl,
            cacheKey = track.coverArtKey?.let { "cover:${track.sourceId}:$it" },
            contentDescription = track.title,
            cornerRadius = 8.dp,
            modifier = Modifier.fillMaxSize()
        )
        // Rich bottom gradient vignette for legible floating mini-lyrics
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.46f)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.55f),
                            Color.Black.copy(alpha = 0.86f)
                        )
                    )
                )
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (activeIdx >= 0 && syncedLines.isNotEmpty()) {
                val cur = syncedLines[activeIdx]
                val next = syncedLines.getOrNull(activeIdx + 1)
                Text(
                    text = cur.text,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val secondLine = cur.secondaryText?.takeIf { it.isNotBlank() } ?: next?.text
                if (!secondLine.isNullOrBlank()) {
                    Text(
                        text = secondLine,
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else {
                Text(
                    text = track.album.ifBlank { track.artist },
                    color = Color.White.copy(alpha = 0.82f),
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun CdJewelCaseCoverView(
    track: Track,
    isPlaying: Boolean,
    accentColor: Color,
    onTapCover: () -> Unit,
    modifier: Modifier = Modifier
) {
    val discRotation = remember { Animatable(0f) }
    LaunchedEffect(isPlaying, track.id) {
        if (isPlaying) {
            while (true) {
                val start = discRotation.value % 360f
                discRotation.snapTo(start)
                discRotation.animateTo(
                    targetValue = start + 360f,
                    animationSpec = tween(durationMillis = 16_000, easing = LinearEasing)
                )
            }
        }
    }
    val discPeekFraction by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0.35f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = 240f),
        label = "cdPeek"
    )

    Box(
        modifier = modifier
            .fillMaxWidth(0.92f)
            .height(256.dp)
            .clickable(onClick = onTapCover),
        contentAlignment = Alignment.CenterStart
    ) {
        // Spinning metallic CD peeking out of the right side of the jewel case
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .offset(x = (-10 - (1f - discPeekFraction) * 52f).dp)
                .size(218.dp)
                .graphicsLayer { rotationZ = discRotation.value }
                .shadow(12.dp, CircleShape)
                .clip(CircleShape)
                .background(Color(0xFFD8DCE4)),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val r = size.minDimension / 2f
                val c = Offset(size.width / 2f, size.height / 2f)
                drawCircle(
                    brush = Brush.sweepGradient(
                        colors = listOf(
                            Color(0xFFE6EAF2),
                            Color(0xFFB5C4E0),
                            Color(0xFFF3ECE2),
                            Color(0xFFC0D4D8),
                            Color(0xFFE6EAF2)
                        ),
                        center = c
                    ),
                    radius = r,
                    center = c
                )
                drawCircle(
                    color = accentColor.copy(alpha = 0.25f),
                    radius = r * 0.62f,
                    center = c,
                    style = Stroke(width = 1.5.dp.toPx())
                )
                drawCircle(
                    color = Color(0xFF9EA4B0),
                    radius = r * 0.26f,
                    center = c
                )
                drawCircle(
                    color = Color(0xFF181A1F),
                    radius = r * 0.14f,
                    center = c
                )
            }
        }

        // Physical Jewel Case body (left clear ribbed spine + crisp square art)
        Row(
            modifier = Modifier
                .size(width = 244.dp, height = 232.dp)
                .shadow(18.dp, RoundedCornerShape(6.dp))
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0xFF1C1E24))
                .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(6.dp))
        ) {
            // Clear plastic ribbed spine
            Box(
                modifier = Modifier
                    .width(18.dp)
                    .fillMaxHeight()
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.24f),
                                Color.White.copy(alpha = 0.08f),
                                Color.Black.copy(alpha = 0.35f)
                            )
                        )
                    )
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val step = 6.dp.toPx()
                    var y = step
                    while (y < size.height) {
                        drawLine(
                            color = Color.White.copy(alpha = 0.14f),
                            start = Offset(2.dp.toPx(), y),
                            end = Offset(size.width - 2.dp.toPx(), y),
                            strokeWidth = 1.dp.toPx()
                        )
                        y += step
                    }
                }
            }
            CoverArt(
                url = track.coverArtUrl,
                cacheKey = track.coverArtKey?.let { "cover:${track.sourceId}:$it" },
                contentDescription = track.title,
                cornerRadius = 0.dp,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            )
        }
    }
}

@Composable
private fun LyricsFirstStageCard(
    track: Track,
    syncedLines: List<LyricLine>,
    positionMs: Long,
    lyricOffsetMs: Long,
    textColor: Color,
    subTextColor: Color,
    accentColor: Color,
    onTapCover: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeIdx = remember(syncedLines, positionMs / 250L, lyricOffsetMs) {
        if (syncedLines.isEmpty()) -1
        else {
            val adj = positionMs + lyricOffsetMs
            syncedLines.indexOfLast { it.timestampMs <= adj + 120L }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(280.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(textColor.copy(alpha = 0.06f))
            .border(Dp.Hairline, textColor.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
            .clickable(onClick = onTapCover)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Compact header strip with small cover + track title
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CoverArt(
                url = track.coverArtUrl,
                cacheKey = track.coverArtKey?.let { "cover:${track.sourceId}:$it" },
                contentDescription = track.title,
                cornerRadius = 6.dp,
                modifier = Modifier.size(44.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    color = textColor,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${track.artist} · 点击展开完整歌词",
                    color = subTextColor,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Focused 5-line rolling lyric window
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (syncedLines.isEmpty()) {
                Text(
                    text = "暂无同步歌词\n左滑或点击可尝试公开接口匹配",
                    color = subTextColor,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center
                )
            } else {
                val center = activeIdx.coerceAtLeast(0)
                val window = ((center - 2)..(center + 2)).mapNotNull { idx ->
                    syncedLines.getOrNull(idx)?.let { idx to it }
                }
                window.forEach { (idx, line) ->
                    val isCurrent = idx == activeIdx
                    val dist = kotlin.math.abs(idx - center)
                    val lineAlpha = when {
                        isCurrent -> 1f
                        dist == 1 -> 0.55f
                        else -> 0.28f
                    }
                    Text(
                        text = line.text,
                        color = (if (isCurrent) textColor else subTextColor).copy(alpha = lineAlpha),
                        fontSize = if (isCurrent) 18.sp else 14.sp,
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(vertical = 3.dp)
                    )
                    if (isCurrent && !line.secondaryText.isNullOrBlank()) {
                        Text(
                            text = line.secondaryText,
                            color = accentColor.copy(alpha = 0.9f),
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CoverStylePickerSheet(
    currentStyle: PlayerCoverStyle,
    onSelectStyle: (PlayerCoverStyle) -> Unit,
    onOpenCoverPicker: (() -> Unit)? = null,
    onOpenLyricsPicker: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = SaltTheme.colors.subBackground,
        shape = RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "播放页封面样式",
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "实时生效并自动记住你的偏好",
                color = SaltTheme.colors.subText,
                fontSize = 12.sp
            )
            Spacer(modifier = Modifier.height(4.dp))
            PlayerCoverStyle.entries.forEach { style ->
                val selected = style == currentStyle
                val icon = when (style) {
                    PlayerCoverStyle.CLASSIC -> Icons.Rounded.Image
                    PlayerCoverStyle.VINYL -> Icons.Rounded.RadioButtonChecked
                    PlayerCoverStyle.IMMERSIVE -> Icons.Rounded.Fullscreen
                    PlayerCoverStyle.CD_CASE -> Icons.Rounded.Album
                    PlayerCoverStyle.LYRICS_FIRST -> Icons.Rounded.Lyrics
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (selected) SaltTheme.colors.highlight.copy(alpha = 0.14f)
                            else SaltTheme.colors.background
                        )
                        .border(
                            width = if (selected) 1.dp else Dp.Hairline,
                            color = if (selected) SaltTheme.colors.highlight else SaltTheme.colors.stroke,
                            shape = RoundedCornerShape(8.dp)
                        )
                        .clickable {
                            onSelectStyle(style)
                            onDismiss()
                        }
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (selected) SaltTheme.colors.highlight else SaltTheme.colors.subText,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = style.label,
                            fontSize = 14.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) SaltTheme.colors.highlight else SaltTheme.colors.text
                        )
                        Text(
                            text = style.subtitle,
                            fontSize = 11.sp,
                            color = SaltTheme.colors.subText
                        )
                    }
                    if (selected) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = SaltTheme.colors.highlight,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            if (onOpenCoverPicker != null || onOpenLyricsPicker != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (onOpenCoverPicker != null) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(SaltTheme.colors.background)
                                .border(Dp.Hairline, SaltTheme.colors.stroke, RoundedCornerShape(8.dp))
                                .clickable {
                                    onDismiss()
                                    onOpenCoverPicker()
                                }
                                .padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Image,
                                contentDescription = null,
                                tint = SaltTheme.colors.highlight,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("更换封面", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (onOpenLyricsPicker != null) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(SaltTheme.colors.background)
                                .border(Dp.Hairline, SaltTheme.colors.stroke, RoundedCornerShape(8.dp))
                                .clickable {
                                    onDismiss()
                                    onOpenLyricsPicker()
                                }
                                .padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lyrics,
                                contentDescription = null,
                                tint = SaltTheme.colors.highlight,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("更换歌词", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaybackSpeedSheet(
    currentSpeed: Float,
    onSelectSpeed: (Float) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = SaltTheme.colors.subBackground,
        shape = RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Speed,
                    contentDescription = null,
                    tint = SaltTheme.colors.highlight,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = "倍速播放（当前 ${formatSpeedLabel(currentSpeed)}）",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                text = "适合练耳扒谱、播客或慢速跟唱，切换后实时生效",
                color = SaltTheme.colors.subText,
                fontSize = 12.sp
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PLAYBACK_SPEED_PRESETS.forEach { preset ->
                    val selected = kotlin.math.abs(currentSpeed - preset) < 0.02f
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(6.dp))
                            .background(
                                if (selected) SaltTheme.colors.highlight
                                else SaltTheme.colors.background
                            )
                            .border(
                                width = Dp.Hairline,
                                color = if (selected) SaltTheme.colors.highlight else SaltTheme.colors.stroke,
                                shape = RoundedCornerShape(6.dp)
                            )
                            .clickable {
                                onSelectSpeed(preset)
                                onDismiss()
                            }
                            .padding(vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = formatSpeedLabel(preset),
                            color = if (selected) SaltTheme.colors.onHighlight else SaltTheme.colors.text,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        )
                        if (kotlin.math.abs(preset - 1.0f) < 0.01f) {
                            Text(
                                text = "原速",
                                color = if (selected) SaltTheme.colors.onHighlight.copy(alpha = 0.85f) else SaltTheme.colors.subText,
                                fontSize = 10.sp
                            )
                        }
                    }
                }
            }
        }
    }
}
